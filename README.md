# Notificaciones

**Notification workflows, reliable delivery attempts and verifiable EVM records.**

[![CI](https://github.com/DomingoMr/verifiable-notifications/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/DomingoMr/verifiable-notifications/actions/workflows/ci.yml)

[English](README.md) · [Español](README.es.md) · [Documentation index](docs/README.md) · [Demo (Spanish)](docs/DEMO.md) · [API (Spanish)](docs/API.md) · [Architecture (Spanish)](docs/ARQUITECTURA_APLICACION.md)

A Java/Spring Boot application for managing administrative case files, scheduling email/SMS
reminders and recording their lifecycle on an EVM smart contract. Recipient details and message
content stay in PostgreSQL; the contract stores opaque record IDs, commitments and timestamps.

The repository identifier is `verifiable-notifications`. The web interface retains the MC FINTECH name and logo.

The main engineering challenge is coordinating a database, a notification provider and a blockchain
without treating a timeout as a failed delivery or a transaction hash as a confirmed transaction.

## What the application does

- Creates case files with a recipient, communication, response deadline and reminder schedule.
- Tracks provider acceptance separately from blockchain confirmation.
- Supports pause, resume, close and cancel, with a downloadable evidence PDF.
- Restricts access by JWT permissions and the organization in the signed token.
- Provides a loopback-only demo with mock delivery and a real local Hardhat contract.

This is a working MVP with automated verification. The reproducible demo sends no real email/SMS
and uses no paid RPC, wallet funds or external identity provider. A blockchain record does not,
by itself, establish delivery, readership or legal validity.

## Engineering decisions

| Problem | Implementation |
| --- | --- |
| Retried HTTP requests | Organization-scoped idempotency keys; replay returns the same case, changed content returns `409`. |
| A provider may accept a request before a timeout | Persisted channel attempts and `DELIVERY_UNKNOWN`; uncertain outcomes are not automatically resent. |
| The RPC response may be lost | Signed bytes, hash and nonce are stored before broadcast; retries reuse the same transaction. |
| A transaction hash is not confirmation | The worker checks receipts, canonical block and configured confirmation depth before finalizing. |
| Organizations must not share records | Ownership checks on every case/PDF/action route; foreign IDs return `404`. |
| Personal data should stay off-chain | Opaque identifiers and versioned commitments on-chain; recipient and message data off-chain. |

Details: [architecture](docs/ARQUITECTURA_APLICACION.md),
[delivery reliability](docs/FIABILIDAD_NOTIFICACIONES.md) and [security](docs/SEGURIDAD.md).

## Architecture

```mermaid
flowchart TB
    UI["React application"] -->|"HTTP / JWT"| API["Spring Boot API"]
    API <-->|"Case files and pending work"| DB["PostgreSQL"]
    WORKER["Delivery and blockchain workers"] <-->|"Claims and results"| DB
    WORKER -->|"Email / SMS"| PROVIDERS["SES / Twilio or mock"]
    WORKER -->|"Signed transactions and receipts"| EVM["EVM registry"]
```

The API and workers run in the same Java application. The browser uses OIDC Authorization Code
with PKCE for authenticated deployments; the explicit local demo does not need a login server.
Provider and blockchain operations have independent persisted states.

| Layer | Technologies |
| --- | --- |
| Backend | Java 21, Spring Boot 4, Web3j, Spring Security, JUnit |
| Persistence | PostgreSQL 18, Flyway V1–V7, Spring JDBC |
| Contract | Solidity 0.8.24, OpenZeppelin 5, Hardhat, TypeScript |
| Web application | React 19, TypeScript, Vite, TanStack Query, OIDC/PKCE |
| Verification | GitHub Actions on Ubuntu, H2/PostgreSQL, Vitest, contract coverage, HTTP smoke checks |

## Try it locally

**Prerequisites:** Java 21, Maven 3.9+, Node 22 (`.nvmrc`), Python 3, a PostgreSQL `psql` client
and Docker Compose for the dedicated local database. No Python packages are required.

From a fresh clone, run at the repository root:

```bash
git clone https://github.com/DomingoMr/verifiable-notifications.git notification-evidence
cd notification-evidence
docker compose -f infra/compose.validation.yml up -d --wait postgres
bash scripts/check.sh all
```

Then run the disposable integration stack:

```bash
PGHOST=127.0.0.1 PGPORT=15433 PGUSER=miscobros \
PGPASSWORD=local_validation_password python3 scripts/ci-integration.py
```

The password is only for the local Compose service. The runner creates fresh databases, deploys
the contract on chain `31337`, starts the APIs and frontend, exercises delivery and signed JWT
access, then stops its processes and removes its databases and ephemeral tokens. Results are in
`.local-validation/ci-integration/summary.json`. Use a new `--log-dir` for subsequent runs.

**Want to explore the interface?** Follow the [interactive demo](docs/DEMO.md). It keeps the
application running and walks through creation, mock delivery, PDF download and confirmed close.

Setup, ports and troubleshooting: [demo guide](docs/DEMO.md) and [CI guide](docs/CI.md).
Java 21 must be selected through `JAVA_HOME` or `PATH`; select Node 22 before running npm.

## Verified behavior

[GitHub Actions](https://github.com/DomingoMr/verifiable-notifications/actions/workflows/ci.yml) runs five jobs:
backend/H2, backend/PostgreSQL, frontend, contracts and integration.

| Check | Verified result |
| --- | --- |
| Backend | 153 tests on H2 and the same 153 on PostgreSQL 18 |
| Frontend | 84 tests, lint and production build |
| Contract | 19 tests; 100% statement, branch, function and line coverage |
| Delivery integration | 32 checks, including pending mining, retry recovery and reverted close |
| JWT integration | 26 checks for token validation, permissions, organization isolation and input limits |

These are results from the [verified CI run](https://github.com/DomingoMr/verifiable-notifications/actions/runs/50137383286),
not performance or production-usage figures. JUnit, coverage and integration diagnostics are available
as workflow artifacts. [Scope and dependency findings](docs/CI.md#validación-y-límites).

## Read the implementation

The [documentation index](docs/README.md) maps the guides by topic and language. The root overview,
contract guide and development guide are in English; the detailed application guides are in Spanish.

The [technical handbook (Spanish)](docs/MANUAL_TECNICO.md) follows the implementation from domain
and SQL through delivery recovery, EVM transactions, identity and tests. It includes trade-offs,
code references, worked examples and a [technical walkthrough reference](docs/RECORRIDOS_TECNICOS.md).

| Start here | Focus | Language |
| --- | --- | --- |
| [Backend](Backend/README.md) | API, application services, delivery adapters and durable blockchain work | Spanish |
| [Contracts](Blockchain/README.md) | Registry lifecycle, roles, events and tests | English |
| [Frontend](FrontEnd/README.md) | Case management, access control and pending/error states | Spanish |
| [API reference](docs/API.md) | HTTP routes, payloads, permissions and error responses | Spanish |
| [Development guide](CONTRIBUTING.md) | Local changes, migrations and validation commands | English |

## Boundaries

Provider acceptance is not a delivery receipt. PDF generation does not create an electronic
signature or a qualified timestamp. Configured confirmation depth is not absolute finality.
External IdP login, live SES/Twilio delivery and production operation are outside the automated
local demonstration. The security and reliability documents describe those limits explicitly.

The default development database is `mcfintech_notificaciones`. Do not reuse the `miscobros`
database: its schema is incompatible with the notification migrations. Transferring existing
data requires an explicit migration plan.

## Rights and third-party notices

The application code is provided for technical evaluation under [LICENSE](LICENSE).
Existing file-level licences, including the registry contract's MIT declaration,
and third-party rights retain their own scope; see
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for the contract, dependencies and
MC FINTECH visual identity.
