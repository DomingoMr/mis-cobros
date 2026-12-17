#!/usr/bin/env python3
"""Run disposable loopback integration checks; never use real delivery providers.

Requires Java 21+, Node 22, installed npm dependencies, a packaged backend and
PostgreSQL 18. Supply PGHOST/PGPORT/PGUSER/PGPASSWORD for a disposable local
PostgreSQL service whose role can create databases. No Python packages needed.
"""

import argparse
import json
import os
from pathlib import Path
import re
import shutil
import signal
import socket
import subprocess
import sys
import tempfile
import time
from urllib.error import URLError
from urllib.request import ProxyHandler, Request, build_opener
from uuid import uuid4


ROOT = Path(__file__).resolve().parents[1]
ADMIN = "0xf39Fd6e51aad88F6F4ce6aB8827279cffFb92266"
# Public account 0 from Hardhat. Valid only on the fresh loopback chain below.
DEVELOPMENT_KEY = "0xac0974bec39a17e36ba4a6b4d238ff944bacb478cbed5efcae784d7bf4f2ff80"
REGISTRY = "0x5FbDB2315678afecb367f032d93F642f64180aa3"


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def clean_environment():
    """Do not inherit provider credentials, JVM flags or application overrides."""
    allowed = {"PATH", "HOME", "TMPDIR", "TMP", "TEMP", "LANG", "LC_ALL",
               "HTTP_PROXY", "HTTPS_PROXY", "ALL_PROXY", "NO_PROXY",
               "http_proxy", "https_proxy", "all_proxy", "no_proxy"}
    result = {key: value for key, value in os.environ.items() if key in allowed}
    result.update({"CI": "true", "TZ": "UTC", "CHOKIDAR_USEPOLLING": "1",
                   "HARDHAT_LOCAL_RPC_URL": "http://127.0.0.1:8545",
                   "LOCAL_ADMIN_ADDRESS": ADMIN, "REPORT_GAS": "false",
                   # Empty values also prevent dotenv from loading real network keys.
                   "POLYGON_AMOY_RPC_URL": "", "POLYGON_MAINNET_RPC_URL": "",
                   "DEPLOYER_PRIVATE_KEY": "", "POLYGONSCAN_API_KEY": ""})
    return result


class Integration:
    def __init__(self, args):
        self.jar = (ROOT / args.jar).resolve()
        self.log_dir = (ROOT / args.log_dir).resolve()
        self.env = clean_environment()
        self.children = []
        self.handles = []
        self.databases = []
        self.workspace = None
        self.opener = build_opener(ProxyHandler({}))
        self.summary = {"status": "failed", "checks": {}, "cleanup": False}
        self.started = time.monotonic()

    def psql(self, statement):
        result = subprocess.run(
            ["psql", "-X", "--no-password", "--dbname", "postgres", "--tuples-only",
             "--no-align", "--set", "ON_ERROR_STOP=1", "--command", statement],
            env=self.pg_env, capture_output=True, text=True, timeout=30, check=False,
        )
        # Do not echo stderr: connection errors may contain local connection details.
        require(result.returncode == 0, "PostgreSQL command failed; check the disposable service and database role")
        return result.stdout.strip()

    def preflight(self):
        require(self.jar.is_file(), "Package the backend first (bash scripts/check.sh backend-h2)")
        for tool in ("node", "npm", "psql"):
            require(shutil.which(tool), f"Required command is missing: {tool}")
        java_home = os.environ.get("JAVA_HOME")
        self.java = str(Path(java_home) / "bin/java") if java_home else shutil.which("java")
        require(self.java and Path(self.java).is_file(), "Select Java 21+ through JAVA_HOME or PATH")
        node = subprocess.run(["node", "--version"], env=self.env, capture_output=True, text=True, check=True)
        require(node.stdout.startswith("v22."), "Select Node 22 from .nvmrc")
        java = subprocess.run([self.java, "-version"], env=self.env, capture_output=True, text=True, check=True)
        match = re.search(r'version "(\d+)', java.stderr + java.stdout)
        require(match and int(match[1]) >= 21, "Select Java 21+ through JAVA_HOME or PATH")
        for folder in ("FrontEnd", "Blockchain"):
            require((ROOT / folder / "node_modules").is_dir(), f"Run npm ci in {folder} first")
        require(os.environ.get("PGHOST", "127.0.0.1") in {"127.0.0.1", "localhost"},
                "PostgreSQL must be a loopback service")
        port = os.environ.get("PGPORT", "5432")
        require(port.isdigit() and 0 < int(port) < 65536, "PGPORT must be a TCP port")
        require(os.environ.get("PGUSER") and os.environ.get("PGPASSWORD"), "Set PGUSER and PGPASSWORD for the disposable service")
        self.pg_env = {**self.env, "PGHOST": "127.0.0.1", "PGPORT": port,
                       "PGUSER": os.environ["PGUSER"], "PGPASSWORD": os.environ["PGPASSWORD"],
                       "PGCONNECT_TIMEOUT": "5", "PGSSLMODE": "disable"}
        version = self.psql("SHOW server_version_num")
        require(version.isdigit() and 180000 <= int(version) < 190000, "This integration requires PostgreSQL 18")
        self.summary["postgresVersion"] = self.psql("SHOW server_version")
        # Refuse occupied ports, rather than killing an unrelated service.
        for service_port in (8080, 5173, 8545, 18080, 18081):
            with socket.socket() as probe:
                probe.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
                try:
                    probe.bind(("127.0.0.1", service_port))
                except OSError:
                    raise RuntimeError(f"Port {service_port} is busy; stop that service before running integration") from None
        require(not self.log_dir.exists() or not any(self.log_dir.iterdir()),
                "Use a new or empty --log-dir; old diagnostics are preserved")
        self.logs = self.log_dir / "logs"
        self.logs.mkdir(parents=True)
        temporary_root = ROOT / ".local-validation"
        temporary_root.mkdir(exist_ok=True)
        self.workspace = Path(tempfile.mkdtemp(prefix="ci-work-", dir=temporary_root))

    def start(self, name, command, cwd, env=None):
        handle = (self.logs / f"{name}.log").open("w")
        self.handles.append(handle)
        process = subprocess.Popen(command, cwd=cwd, env=env or self.env,
                                   stdout=handle, stderr=subprocess.STDOUT, start_new_session=True)
        self.children.append((name, process))
        return process

    def run(self, name, command, cwd, env=None, timeout=180):
        process = self.start(name, command, cwd, env)
        try:
            code = process.wait(timeout=timeout)
        except subprocess.TimeoutExpired:
            raise RuntimeError(f"{name} timed out; see logs/{name}.log") from None
        require(code == 0, f"{name} failed (exit {code}); see logs/{name}.log")
        return self.logs / f"{name}.log"

    def wait_http(self, name, process, url, timeout=90):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            require(process.poll() is None, f"{name} exited during startup; see logs/{name}.log")
            try:
                with self.opener.open(url, timeout=2) as response:
                    if response.status == 200:
                        return
            except (OSError, URLError):
                pass
            time.sleep(0.5)
        raise RuntimeError(f"{name} did not become ready; see logs/{name}.log")

    def rpc(self, method, params):
        body = json.dumps({"jsonrpc": "2.0", "id": 1, "method": method, "params": params}).encode()
        request = Request("http://127.0.0.1:8545", data=body, headers={"Content-Type": "application/json"})
        with self.opener.open(request, timeout=5) as response:
            result = json.load(response)
        require("error" not in result, "Local Hardhat RPC failed")
        return result["result"]

    def create_database(self, kind):
        name = f"notificaciones_ci_{kind}_{uuid4().hex[:12]}"
        self.psql(f'CREATE DATABASE "{name}"')
        self.databases.append(name)  # Only databases successfully created by this process.
        return name

    def backend_env(self, database, jwt=False):
        return {**self.env,
                "DATABASE_URL": f"jdbc:postgresql://127.0.0.1:{self.pg_env['PGPORT']}/{database}",
                "DATABASE_USERNAME": self.pg_env["PGUSER"], "DATABASE_PASSWORD": self.pg_env["PGPASSWORD"],
                "SPRING_CONFIG_IMPORT": "optional:file:no-ci-env.properties",
                "SPRING_PROFILES_ACTIVE": "" if jwt else "local,hardhat",
                "SERVER_ADDRESS": "127.0.0.1", "SERVER_PORT": "18080" if jwt else "8080",
                "SECURITY_MODE": "jwt" if jwt else "demo",
                "OIDC_ISSUER_URI": "http://127.0.0.1:18081" if jwt else "",
                "OIDC_AUDIENCE": "notifications-api" if jwt else "",
                "CORS_ALLOWED_ORIGINS": "http://localhost:5173,http://127.0.0.1:5173",
                "NOTIFICATION_PROVIDER": "mock", "NOTIFICATION_SIMULATION_ENABLED": "false",
                "NOTIFICATION_MANUAL_ENABLED": "false" if jwt else "true",
                "NOTIFICATION_ENABLED_CHANNELS": "EMAIL,SMS", "NOTIFICATION_EMAIL_ENABLED": "true",
                "NOTIFICATION_SMS_ENABLED": "true", "NOTIFICATION_PORTAL_BASE_URL": "http://127.0.0.1:5173",
                "BLOCKCHAIN_ENABLED": "false" if jwt else "true", "BLOCKCHAIN_CHAIN_ID": "31337",
                "BLOCKCHAIN_RPC_URL": "http://127.0.0.1:8545", "BLOCKCHAIN_GAS_LIMIT": "250000",
                "BLOCKCHAIN_NOTIFICATION_REGISTRY_ADDRESS": REGISTRY,
                "BLOCKCHAIN_RELAYER_FROM_ADDRESS": ADMIN, "BLOCKCHAIN_RELAYER_PRIVATE_KEY": DEVELOPMENT_KEY}

    def record_checks(self, name, path, expected):
        content = path.read_text()
        # Smoke scripts finish with a pretty-printed JSON summary after PASS lines.
        marker = content.rfind('\n{')
        result = json.loads(content[marker + 1:])
        require(result.get("checks") == expected, f"{name} returned an unexpected number of checks")
        self.summary["checks"][name] = expected
        print(f"PASS {name}: {expected} checks", flush=True)

    def exercise(self):
        demo_db = self.create_database("demo")
        jwt_db = self.create_database("jwt")
        hardhat = self.start("hardhat", ["npm", "run", "node:local", "--", "--hostname", "127.0.0.1"], ROOT / "Blockchain")
        # JSON-RPC is POST-only; wait for TCP, checking the owned process throughout.
        deadline = time.monotonic() + 60
        while True:
            require(hardhat.poll() is None, "Hardhat exited during startup; see logs/hardhat.log")
            try:
                require(int(self.rpc("eth_chainId", []), 16) == 31337, "Unexpected Hardhat chain")
                break
            except (OSError, URLError):
                require(time.monotonic() < deadline, "Hardhat did not become ready")
                time.sleep(0.5)
        self.run("deploy", ["npm", "run", "deploy:local"], ROOT / "Blockchain")
        require(len(self.rpc("eth_getCode", [REGISTRY, "latest"])) > 2, "Registry was not deployed to the fresh chain")
        frontend_env = {**self.env, "VITE_AUTH_MODE": "demo", "VITE_API_BASE_URL": "http://127.0.0.1:8080"}
        # Keep Vite as our direct child instead of leaving npm's shell in between.
        frontend = self.start("frontend", ["node", str(ROOT / "FrontEnd/node_modules/vite/bin/vite.js"),
                                           "--host", "127.0.0.1"], ROOT / "FrontEnd", frontend_env)
        self.wait_http("frontend", frontend, "http://127.0.0.1:5173")
        java_command = [self.java, "-Djava.net.preferIPv4Stack=true", "-jar", str(self.jar)]
        demo = self.start("backend-demo", java_command, self.workspace, self.backend_env(demo_db))
        self.wait_http("backend-demo", demo, "http://127.0.0.1:8080/actuator/health")
        log = self.run("smoke-local", [sys.executable, str(ROOT / "scripts/smoke-local.py"),
                                      "--confirm-mock", "--exercise-failures"], self.workspace, timeout=420)
        self.record_checks("delivery", log, 32)
        fixture = self.start("jwt-fixture", ["node", str(ROOT / "scripts/local-jwt-fixture.mjs")], self.workspace)
        self.wait_http("jwt-fixture", fixture, "http://127.0.0.1:18081/.well-known/openid-configuration")
        jwt = self.start("backend-jwt", java_command, self.workspace, self.backend_env(jwt_db, jwt=True))
        self.wait_http("backend-jwt", jwt, "http://127.0.0.1:18080/actuator/health")
        log = self.run("smoke-security", [sys.executable, str(ROOT / "scripts/smoke-security.py"),
                     "--api", "http://127.0.0.1:18080", "--tokens",
                     str(self.workspace / ".local-validation/security-jwt-fixture.json"), "--confirm-mock"],
                     self.workspace)
        self.record_checks("jwt", log, 26)
        for name, process in (("hardhat", hardhat), ("frontend", frontend), ("demo API", demo),
                              ("JWT fixture", fixture), ("JWT API", jwt)):
            require(process.poll() is None, f"{name} exited unexpectedly")

    def cleanup(self):
        errors = []
        for name, process in reversed(self.children):
            try:
                # npm spawns grandchildren: signal our whole session, even if npm exited.
                os.killpg(process.pid, signal.SIGTERM)
            except ProcessLookupError:
                continue
            except OSError:
                errors.append(f"Could not stop owned process group: {name}")
                continue
            try:
                process.wait(timeout=8)
            except subprocess.TimeoutExpired:
                pass
            # A parent can exit before its grandchildren finish handling SIGTERM.
            # Give those children time to exit before sending a final group signal.
            deadline = time.monotonic() + 3
            while time.monotonic() < deadline:
                try:
                    os.killpg(process.pid, 0)
                except ProcessLookupError:
                    break
                except PermissionError:
                    pass  # A sandbox may temporarily deny a child that is exiting.
                time.sleep(0.1)
            try:
                os.killpg(process.pid, 0)
                os.killpg(process.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            except OSError:
                errors.append(f"Could not finish owned process group: {name}")
            try:
                process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                errors.append(f"Owned process did not exit: {name}")
        for handle in self.handles:
            handle.close()
        for database in reversed(self.databases):
            try:
                self.psql(f'DROP DATABASE "{database}" WITH (FORCE)')
            except Exception:
                errors.append("Could not remove a database created by this run")
        if self.workspace:
            try:
                shutil.rmtree(self.workspace)
            except OSError:
                errors.append("Could not remove this run's private workspace")
        if hasattr(self, "logs"):
            for path in self.logs.glob("*.log"):
                content = path.read_text(errors="replace")
                content = re.sub(r"(?m)^Private Key:.*$", "Private Key: [development key redacted]", content)
                content = content.replace(DEVELOPMENT_KEY, "[development key redacted]")
                content = re.sub(r"eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+", "[JWT redacted]", content)
                path.write_text(content)
        self.summary["cleanup"] = not errors
        if errors:
            raise RuntimeError("; ".join(errors))

    def execute(self):
        try:
            self.preflight()
            self.exercise()
            self.summary["status"] = "passed"
        except Exception as error:
            self.summary["error"] = str(error)
        finally:
            try:
                self.cleanup()
            except Exception as error:
                self.summary["status"] = "failed"
                self.summary["cleanupError"] = str(error)
            self.summary["durationSeconds"] = round(time.monotonic() - self.started, 2)
            if hasattr(self, "logs"):
                (self.log_dir / "summary.json").write_text(json.dumps(self.summary, indent=2) + "\n")
        print(json.dumps(self.summary, indent=2), flush=True)
        return 0 if self.summary["status"] == "passed" else 1


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", default="Backend/target/mcfintech-notificaciones-backend-0.1.0-SNAPSHOT.jar")
    parser.add_argument("--log-dir", default=".local-validation/ci-integration")
    args = parser.parse_args()

    def interrupted(signum, _frame):
        raise RuntimeError(f"Integration interrupted by signal {signum}")

    signal.signal(signal.SIGTERM, interrupted)
    signal.signal(signal.SIGINT, interrupted)
    return Integration(args).execute()


if __name__ == "__main__":
    sys.exit(main())
