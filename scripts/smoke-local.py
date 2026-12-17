#!/usr/bin/env python3
"""Exercise a disposable local stack with mock delivery and Hardhat chain 31337.

Creates two synthetic case files. Run only against a fresh local database with
NOTIFICATION_PROVIDER=mock and NOTIFICATION_SIMULATION_ENABLED=false.
No third-party Python packages are required.
"""

import argparse
import json
import sys
import time
import uuid
from datetime import date, timedelta
from urllib.error import HTTPError
from urllib.parse import urlparse
from urllib.request import ProxyHandler, Request, build_opener


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def loopback_url(value):
    parsed = urlparse(value)
    if (
        parsed.scheme != "http"
        or parsed.hostname not in {"localhost", "127.0.0.1", "::1"}
        or parsed.username
        or parsed.password
        or parsed.path not in {"", "/"}
        or parsed.query
        or parsed.fragment
    ):
        raise argparse.ArgumentTypeError("Use an HTTP loopback origin without credentials or a path")
    return value.rstrip("/")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--api", type=loopback_url, default="http://127.0.0.1:8080")
    parser.add_argument("--rpc", type=loopback_url, default="http://127.0.0.1:8545")
    parser.add_argument("--frontend", type=loopback_url, default="http://127.0.0.1:5173")
    parser.add_argument("--confirm-mock", action="store_true", required=True,
                        help="Confirm that this disposable backend uses mock notification delivery")
    parser.add_argument("--exercise-failures", action="store_true",
                        help="Also change mining, relayer balance and contract pause on this disposable Hardhat node")
    args = parser.parse_args()
    opener = build_opener(ProxyHandler({}))
    checks = []

    def checked(label, condition):
        require(condition, label)
        checks.append(label)
        print("PASS", label, flush=True)

    def request(url, method="GET", body=None, headers=None, expected=200):
        request_headers = dict(headers or {})
        data = None
        if body is not None:
            data = json.dumps(body).encode()
            request_headers["Content-Type"] = "application/json"
        req = Request(url, data=data, method=method, headers=request_headers)
        try:
            response = opener.open(req, timeout=20)
        except HTTPError as error:
            response = error
        with response:
            content = response.read()
            require(response.status == expected,
                    f"{method} {url}: expected {expected}, got {response.status}: {content[:300]!r}")
            return content, response.headers

    def api(path, method="GET", body=None, headers=None, expected=200):
        content, _ = request(args.api + path, method, body, headers, expected)
        return json.loads(content) if content else None

    def rpc(method, params):
        content, _ = request(args.rpc, "POST", {
            "jsonrpc": "2.0", "id": 1, "method": method, "params": params,
        })
        result = json.loads(content)
        require("error" not in result, f"RPC {method}: {result.get('error')}")
        return result["result"]

    def receipt(tx_hash, contract, record_id):
        require(tx_hash and len(tx_hash) == 66, "Missing transaction hash")
        deadline = time.monotonic() + 10
        result = None
        while time.monotonic() < deadline:
            result = rpc("eth_getTransactionReceipt", [tx_hash])
            if result:
                break
            time.sleep(0.1)
        require(result and result["status"] == "0x1", f"Transaction not mined successfully: {tx_hash}")
        require(result["to"].lower() == contract.lower(), "Unexpected receipt contract")
        require(any(log["address"].lower() == contract.lower()
                    and len(log["topics"]) > 1
                    and log["topics"][1].lower() == record_id.lower()
                    for log in result["logs"]), "Missing event for the case file")

    def state(contract, record_id):
        signature = rpc("web3_sha3", ["0x" + b"getCaseFile(bytes32)".hex()])[:10]
        raw = rpc("eth_call", [{"to": contract, "data": signature + record_id[2:]}, "latest"])[2:]
        require(len(raw) == 64 * 6, "Unexpected getCaseFile ABI result")
        return [raw[index:index + 64] for index in range(0, len(raw), 64)]

    checked("health", api("/actuator/health")["status"] == "UP")
    checked("Hardhat chain 31337", int(rpc("eth_chainId", []), 16) == 31337)
    page, _ = request(args.frontend + "/")
    checked("frontend HTTP", b"MC Fintech Notificaciones" in page)
    _, cors = request(args.api + "/api/v1/case-files", "OPTIONS", headers={
        "Origin": args.frontend,
        "Access-Control-Request-Method": "POST",
        "Access-Control-Request-Headers": "content-type,idempotency-key",
    })
    checked("frontend CORS preflight", cors.get("Access-Control-Allow-Origin") == args.frontend)

    run_id = str(uuid.uuid4())
    payload = {
        "caseFile": {
            "caseNumber": "SMOKE-" + run_id,
            "procedureType": "Validacion local", "documentCategory": "Prueba",
            "subject": "Expediente sintetico", "description": "Datos ficticios de validacion local",
            "responsibleUnit": "Equipo de pruebas", "responsiblePerson": "Persona de prueba",
        },
        "recipient": {
            "name": "Destinatario de prueba", "taxId": "TEST-LOCAL",
            "postalAddress": "Direccion ficticia", "email": "recipient@example.invalid",
            "phone": "+34000000000",
        },
        "sender": {
            "administrationName": "Entidad ficticia", "unitName": "Pruebas",
            "email": "sender@example.invalid", "phone": "+34000000000",
        },
        "communication": {
            "title": "Notificacion de prueba", "body": "Contenido sintetico",
            "templateName": "Prueba local", "priority": "NORMAL",
            "responseDeadline": (date.today() + timedelta(days=14)).isoformat(),
        },
        "evidenceNoticeAccepted": True,
    }
    path = "/api/v1/case-files"
    api(path, "POST", payload, expected=400)
    checked("missing idempotency key rejected", True)
    headers = {"Idempotency-Key": run_id}
    created = api(path, "POST", payload, headers, 201)
    checked("create case file", created["status"] == "ACTIVE" and created["blockchainStatus"] == "CONFIRMED")
    case_path = path + "/" + created["id"]
    detail = api(case_path)
    contract = detail["blockchainTransactions"][0]["contractAddress"]
    record_id = detail["onchainRecordId"]
    require(rpc("eth_getCode", [contract, "latest"]) != "0x", "No deployed registry code")
    receipt(created["transactionHash"], contract, record_id)
    stored = state(contract, record_id)
    checked("creation mined and commitment stored", "0x" + stored[0] == created["commitment"]
            and int(stored[1], 16) == 1 and int(stored[2], 16) == 1)
    replay = api(path, "POST", payload, headers, 201)
    checked("idempotent replay", replay["id"] == created["id"]
            and replay["transactionHash"] == created["transactionHash"])
    conflict = json.loads(json.dumps(payload))
    conflict["caseFile"]["subject"] = "Peticion distinta"
    api(path, "POST", conflict, headers, 409)
    checked("idempotency conflict rejected", True)
    checked("list and detail", any(item["id"] == created["id"] for item in api(path)))
    notified = api(case_path + "/notifications/simulate?sequenceNumber=1", "POST")
    checked("mock notification", notified["completedNotifications"] == 1
            and notified["notificationSchedule"][0]["status"] == "SENT")
    tx = next(item for item in notified["blockchainTransactions"] if item["action"] == "REGISTER_NOTIFICATION")
    receipt(tx["transactionHash"], contract, record_id)
    checked("notification mined and counter stored", int(state(contract, record_id)[3], 16) == 1)
    pdf, pdf_headers = request(args.api + case_path + "/pdf")
    checked("PDF download", pdf.startswith(b"%PDF") and len(pdf) > 100
            and pdf_headers.get("Content-Type", "").startswith("application/pdf"))
    checked("pause", api(case_path + "/pause", "POST")["status"] == "PAUSED")
    checked("resume", api(case_path + "/resume", "POST")["status"] == "ACTIVE")
    closed = api(case_path + "/close", "POST")
    close_tx = next(item for item in closed["blockchainTransactions"] if item["action"] == "CLOSE_CASE_FILE")
    receipt(close_tx["transactionHash"], contract, record_id)
    checked("close mined", closed["status"] == "CLOSED" and int(state(contract, record_id)[1], 16) == 2)
    second = api(path, "POST", payload, {"Idempotency-Key": run_id + "-cancel"}, 201)
    cancelled = api(path + "/" + second["id"] + "/cancel", "POST")
    cancel_tx = next(item for item in cancelled["blockchainTransactions"] if item["action"] == "CANCEL_CASE_FILE")
    receipt(cancel_tx["transactionHash"], contract, cancelled["onchainRecordId"])
    checked("cancel mined", cancelled["status"] == "CANCELLED"
            and int(state(contract, cancelled["onchainRecordId"])[1], 16) == 3)
    api(path + "/" + second["id"] + "/resume", "POST", expected=409)
    checked("terminal lifecycle rejected", True)
    if args.exercise_failures:
        def wait_case(case_id, predicate):
            deadline = time.monotonic() + 60
            while time.monotonic() < deadline:
                result = api(path + "/" + case_id)
                if predicate(result):
                    return result
                time.sleep(1)
            raise RuntimeError("Timed out waiting for durable worker state")

        def operation(case_file, action):
            return next(item for item in case_file["blockchainTransactions"] if item["action"] == action)

        sender = detail["blockchainTransactions"][0]["fromAddress"]
        original_balance = None
        paused = False
        try:
            rpc("evm_setAutomine", [False])
            pending = api(path, "POST", payload, {"Idempotency-Key": run_id + "-pending"}, 201)
            pending_path = path + "/" + pending["id"]
            checked("unmined creation stays submitted", pending["blockchainStatus"] == "SUBMITTED"
                    and rpc("eth_getTransactionReceipt", [pending["transactionHash"]]) is None)
            api(pending_path + "/notifications/simulate?sequenceNumber=1", "POST", expected=409)
            checked("unconfirmed creation blocks notification", True)
            rpc("evm_mine", [])
            wait_case(pending["id"], lambda item: item["blockchainStatus"] == "CONFIRMED")
            checked("worker confirms mined creation", True)
            notification = api(pending_path + "/notifications/simulate?sequenceNumber=1", "POST")
            notification_tx = operation(notification, "REGISTER_NOTIFICATION")
            checked("provider accepted before chain confirmation", notification["completedNotifications"] == 1
                    and notification_tx["status"] == "SUBMITTED"
                    and int(state(contract, pending["onchainRecordId"])[3], 16) == 0)
            repeated = api(pending_path + "/notifications/simulate?sequenceNumber=1", "POST")
            checked("repeating sequence keeps one blockchain operation",
                    len([item for item in repeated["blockchainTransactions"] if item["action"] == "REGISTER_NOTIFICATION"]) == 1
                    and operation(repeated, "REGISTER_NOTIFICATION")["transactionHash"] == notification_tx["transactionHash"])
            rpc("evm_mine", [])
            mined = wait_case(pending["id"], lambda item: operation(item, "REGISTER_NOTIFICATION")["status"] == "CONFIRMED")
            receipt(notification_tx["transactionHash"], contract, pending["onchainRecordId"])
            checked("one notification mined after repeated request", int(state(contract, pending["onchainRecordId"])[3], 16) == 1)
            closing = api(pending_path + "/close", "POST")
            checked("unmined close stays closing", closing["status"] == "CLOSING"
                    and operation(closing, "CLOSE_CASE_FILE")["status"] == "SUBMITTED")
            same_close = api(pending_path + "/close", "POST")
            checked("pending close request is idempotent",
                    len([item for item in same_close["blockchainTransactions"] if item["action"] == "CLOSE_CASE_FILE"]) == 1)
            rpc("evm_mine", [])
            wait_case(pending["id"], lambda item: item["status"] == "CLOSED")
            checked("worker finalizes only after close confirmation", int(state(contract, pending["onchainRecordId"])[1], 16) == 2)

            rpc("evm_setAutomine", [True])
            recovery = api(path, "POST", payload, {"Idempotency-Key": run_id + "-recovery"}, 201)
            require(recovery["blockchainStatus"] == "CONFIRMED", "Recovery fixture creation did not confirm")
            recovery_path = path + "/" + recovery["id"]
            original_balance = rpc("eth_getBalance", [sender, "latest"])
            rpc("hardhat_setBalance", [sender, "0x0"])
            rejected = api(recovery_path + "/notifications/simulate?sequenceNumber=1", "POST")
            rejected_tx = operation(rejected, "REGISTER_NOTIFICATION")
            checked("chain rejection preserves accepted notification", rejected["completedNotifications"] == 1
                    and rejected_tx["status"] == "SUBMITTED" and rejected_tx["transactionHash"] is not None)
            rpc("hardhat_setBalance", [sender, original_balance])
            original_balance = None
            recovered = wait_case(recovery["id"], lambda item: operation(item, "REGISTER_NOTIFICATION")["status"] == "CONFIRMED")
            checked("recovery keeps the original transaction hash", operation(recovered, "REGISTER_NOTIFICATION")["transactionHash"]
                    == rejected_tx["transactionHash"] and recovered["completedNotifications"] == 1)
            checked("recovery registers exactly one on-chain notification",
                    int(state(contract, recovery["onchainRecordId"])[3], 16) == 1)

            failed_close = api(path, "POST", payload, {"Idempotency-Key": run_id + "-reverted-close"}, 201)
            require(failed_close["blockchainStatus"] == "CONFIRMED", "Revert fixture creation did not confirm")
            selector = rpc("web3_sha3", ["0x" + b"pause()".hex()])[:10]
            pause_hash = rpc("eth_sendTransaction", [{"from": sender, "to": contract, "data": selector, "gas": "0x3d090"}])
            require(rpc("eth_getTransactionReceipt", [pause_hash])["status"] == "0x1", "Could not pause contract fixture")
            paused = True
            api(path + "/" + failed_close["id"] + "/close", "POST")
            failed = wait_case(failed_close["id"], lambda item: operation(item, "CLOSE_CASE_FILE")["status"] == "FAILED_FINAL")
            checked("reverted close never becomes closed", failed["status"] == "PAUSED"
                    and int(state(contract, failed_close["onchainRecordId"])[1], 16) == 1)
            failed_tx = operation(failed, "CLOSE_CASE_FILE")
            checked("reverted receipt retained for review", rpc("eth_getTransactionReceipt", [failed_tx["transactionHash"]])["status"] == "0x0")
            print(json.dumps({"pendingCaseFileId": pending["id"], "recoveryCaseFileId": recovery["id"],
                              "revertedCloseCaseFileId": failed_close["id"]}, indent=2))
        finally:
            rpc("evm_setAutomine", [True])
            if original_balance is not None:
                rpc("hardhat_setBalance", [sender, original_balance])
            if paused:
                selector = rpc("web3_sha3", ["0x" + b"unpause()".hex()])[:10]
                rpc("eth_sendTransaction", [{"from": sender, "to": contract, "data": selector, "gas": "0x3d090"}])
    print(json.dumps({"checks": len(checks), "caseFileId": created["id"],
                      "cancelledCaseFileId": second["id"], "registry": contract,
                      "creationTransaction": created["transactionHash"],
                      "notificationTransaction": tx["transactionHash"]}, indent=2))


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(f"FAIL {error}", file=sys.stderr)
        sys.exit(1)
