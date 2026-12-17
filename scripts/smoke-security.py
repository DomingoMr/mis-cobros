#!/usr/bin/env python3
"""Exercise the real JWT decoder and organization boundary on a dedicated local mock backend."""
import argparse
import json
import sys
import uuid
from datetime import date
from pathlib import Path
from urllib.error import HTTPError
from urllib.parse import urlparse
from urllib.request import ProxyHandler, Request, build_opener


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--api", default="http://127.0.0.1:18080")
    parser.add_argument("--tokens", default=".local-validation/security-jwt-fixture.json")
    parser.add_argument("--confirm-mock", action="store_true", required=True)
    args = parser.parse_args()
    parsed = urlparse(args.api)
    if parsed.scheme != "http" or parsed.hostname not in {"127.0.0.1", "localhost", "::1"} or parsed.username or parsed.password:
        raise RuntimeError("Use a disposable loopback backend")
    tokens = json.loads(Path(args.tokens).read_text())
    opener = build_opener(ProxyHandler({}))
    checks = []

    def request(path, expected, method="GET", token=None, body=None, headers=None):
        options = dict(headers or {})
        if token:
            options["Authorization"] = "Bearer " + tokens[token]
        data = None
        if body is not None:
            data = body if isinstance(body, bytes) else json.dumps(body).encode()
            options["Content-Type"] = "application/json"
        try:
            response = opener.open(Request(args.api + path, data=data, method=method, headers=options), timeout=10)
        except HTTPError as error:
            response = error
        with response:
            content = response.read()
            if response.status != expected:
                # Never print tokens, request headers or full payloads.
                raise RuntimeError(f"{method} {path}: expected {expected}, got {response.status}")
            return content, response.headers

    def passed(label, condition=True):
        if not condition:
            raise RuntimeError(label)
        checks.append(label)
        print("PASS", label, flush=True)

    api = "/api/v1/case-files"
    request(api, 401)
    passed("anonymous requests rejected")
    request(api, 401, headers={"Cookie": "Authorization=Bearer " + tokens["writer"]})
    passed("cookie cannot authenticate")
    for invalid in ["expired", "future", "wrongAudience", "wrongIssuer", "wrongSignature", "missingOrganization", "reservedOrganization"]:
        request(api, 401, token=invalid)
        passed("reject " + invalid)
    context, _ = request("/api/v1/security/context", 200, token="scopeless")
    identity = json.loads(context)
    passed("context comes from verified JWT", identity["organizationId"] == "organization-a" and identity["mode"] == "jwt"
           and identity["manualNotificationsEnabled"] is False)
    request(api, 403, token="scopeless")
    passed("missing scope cannot read cases")
    unique = str(uuid.uuid4())
    payload = {
        "caseFile": {"caseNumber": "SECURITY-" + unique, "procedureType": "Test", "documentCategory": "Test",
                     "subject": "Synthetic security test", "description": "Synthetic data", "responsibleUnit": "Test", "responsiblePerson": "Test"},
        "recipient": {"name": "Synthetic recipient", "taxId": "TEST", "postalAddress": "Test", "email": "recipient@example.invalid", "phone": "+34000000000"},
        "sender": {"administrationName": "Synthetic organization", "unitName": "Test", "email": "sender@example.invalid", "phone": "+34000000000"},
        "communication": {"title": "Test", "body": "Synthetic text", "templateName": "Test", "priority": "NORMAL", "responseDeadline": date.today().isoformat()},
        "evidenceNoticeAccepted": True,
    }
    key = {"Idempotency-Key": unique, "X-Organization-Id": "organization-b"}
    created, _ = request(api, 201, "POST", "writer", payload, key)
    first = json.loads(created)
    passed("writer creates scoped case")
    own = api + "/" + first["id"]
    request(own, 200, token="reader")
    pdf, headers = request(own + "/pdf", 200, token="reader")
    passed("reader can read own case and PDF", pdf.startswith(b"%PDF") and headers.get("Cache-Control") == "no-store")
    request(own + "/pause", 403, "POST", "reader")
    passed("reader cannot mutate")
    request(own + "/pause", 403, "POST", "writeOnly")
    passed("write scope alone cannot bypass read access through mutation responses")
    listed, _ = request(api, 200, token="other")
    passed("other organization cannot list case", all(item["id"] != first["id"] for item in json.loads(listed)))
    for suffix in ["", "/pdf", "/pause", "/resume", "/close", "/cancel", "/notifications/simulate?sequenceNumber=1"]:
        request(own + suffix, 404, "GET" if suffix in {"", "/pdf"} else "POST", "other")
    passed("all foreign ID routes return 404")
    repeated, _ = request(api, 201, "POST", "writer", payload, key)
    passed("same organization reuses idempotent result", json.loads(repeated)["id"] == first["id"])
    another, _ = request(api, 201, "POST", "other", payload, key)
    passed("same idempotency key is independent across organizations", json.loads(another)["id"] != first["id"])
    request(own + "/notifications/simulate?sequenceNumber=1", 403, "POST", "writer")
    passed("manual delivery disabled in secured API")
    request(api, 413, "POST", "writer", b"x" * (128 * 1024 + 1), {"Idempotency-Key": str(uuid.uuid4())})
    passed("oversized JSON rejected")
    payload["communication"]["responseDeadline"] = "9999-12-31"
    request(api, 400, "POST", "writer", payload, {"Idempotency-Key": str(uuid.uuid4())})
    passed("unbounded schedule rejected")
    request(api + "?limit=201", 400, token="writer")
    passed("list page bounded")
    request(api, 403, token="reader", headers={"Origin": "https://untrusted.example.invalid"})
    passed("untrusted browser origin rejected")
    marker = "private-rejected-marker-" + str(uuid.uuid4())
    payload["communication"]["responseDeadline"] = date.today().isoformat()
    payload["recipient"]["email"] = marker
    invalid, _ = request(api, 400, "POST", "writer", payload, {"Idempotency-Key": str(uuid.uuid4())})
    passed("invalid personal values are absent from validation response", marker.encode() not in invalid)
    malformed, _ = request(api, 400, "POST", "writer", ('{"recipient":"' + marker).encode(),
                           {"Idempotency-Key": str(uuid.uuid4())})
    passed("malformed JSON receives a sanitized response", marker.encode() not in malformed)
    print(json.dumps({"checks": len(checks), "organizationACaseId": first["id"],
                      "organizationBCaseId": json.loads(another)["id"]}, indent=2))


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print("FAIL", error, file=sys.stderr)
        sys.exit(1)
