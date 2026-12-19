# Development guide

Use Java 21, Maven 3.9+ and the Node 22 version in `.nvmrc`. The repository is a single
application with a Java backend, an EVM contract and a React frontend. Technical references
and the interactive demo are currently written in Spanish.

The [technical handbook](docs/MANUAL_TECNICO.md) explains the implementation, failure windows and
trade-offs. Its [technical walkthrough guide](docs/RECORRIDOS_TECNICOS.md) includes worked examples
and failure scenarios.

## Find the relevant layer

| Directory | Responsibility |
| --- | --- |
| `Backend/src/main/java/com/miscobros/casefile` | Case file API, application rules, scheduling and persistence |
| `Backend/src/main/java/com/miscobros/notification` | Provider adapters, channel attempts and delivery recovery |
| `Backend/src/main/java/com/miscobros/blockchain` | Signed work, nonces, broadcasting and receipt confirmation |
| `Backend/src/main/java/com/miscobros/security` | JWT validation, organization identity and local demo restrictions |
| `Blockchain/contracts` | Registry contract; Solidity tests are in `Blockchain/test` |
| `FrontEnd/src` | Authentication, API requests and case management screens |

Follow the [demo](docs/DEMO.md) for a running local application or the [CI guide](docs/CI.md)
for disposable verification. Use synthetic data and mock delivery in development.

## Make a change

Read the relevant application service and regression tests before changing behavior. For API
changes, update [API.md](docs/API.md) and the typed frontend client together. Keep the two root
README versions aligned when setup commands or verified results change.

Add new Flyway migrations after V7 instead of editing migrations that have already been applied
to notification databases. Use the `mcfintech_notificaciones` database for development. The
`miscobros` database has an incompatible schema and requires an explicit migration plan before
its data can be used by this application.

Preserve the distinction between provider acceptance, transaction submission and confirmation.
Changes to retries need to consider lost responses and process interruption, not just explicit
errors. Do not retry an uncertain provider result as if it were a known rejection. The
[reliability document](docs/FIABILIDAD_NOTIFICACIONES.md) describes the current policy.

Use the signed token's organization for authorization and idempotency. Client-supplied
organization headers or body fields do not establish ownership. See [security](docs/SEGURIDAD.md).

## Verify the affected behavior

```bash
bash scripts/check.sh backend-h2
bash scripts/check.sh frontend
bash scripts/check.sh blockchain
```

Run the relevant component checks for the change. Persistence changes also need a fresh
PostgreSQL test database; provider/blockchain orchestration changes need the disposable
integration checks. Commands and database requirements are in [CI.md](docs/CI.md).
For documentation changes, check local links and run any new executable examples.

Keep generated builds, coverage reports, `.env`, private keys and validation output outside Git.
The known Hardhat development accounts are only for the loopback test chain. A new static-analysis
tool or coverage percentage should only be described as verified after its actual execution.

## Submit for review

Describe the affected behavior, the change and its validation. Include any schema or configuration
impact and link the relevant CI run. Pull requests target `main`; the same workflow also runs
after a merge. Do not use a successful local demo as evidence of external provider delivery or
production readiness.
