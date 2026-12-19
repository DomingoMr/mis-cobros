# Notificaciones documentation

[Project overview (English)](../README.md) · [Resumen del proyecto (español)](../README.es.md)

Notificaciones coordinates administrative case files, email/SMS delivery attempts and EVM records.
This index identifies the guides by topic and language. The English project overview includes
local verification commands; the detailed application documentation is in Spanish.
The repository identifier is `verifiable-notifications`, and the interface retains the MC FINTECH branding.

## Start with the task

| Task | Entry point | Language |
| --- | --- | --- |
| Understand the components and engineering decisions | [Project overview](../README.md#engineering-decisions) and [architecture summary](../README.md#architecture) | English |
| Run disposable local verification | [Local setup](../README.md#try-it-locally) | English |
| Keep the local application running and explore a case file | [Interactive demo](DEMO.md) | Spanish |
| Follow HTTP routes, payloads and permissions | [API reference](API.md) | Spanish |
| Read the Solidity registry and its scope | [Contract guide](../Blockchain/README.md) | English |
| Change application code or migrations | [Development guide](../CONTRIBUTING.md) | English |

The local demo uses mock delivery and a Hardhat contract. Its result does not establish live
provider delivery, production operation or legal validity. Existing verification figures and
their scope are linked from the project overview and CI guide; this index adds no new execution results.

## Application and operational references

| Guide | What it covers | Language |
| --- | --- | --- |
| [Application architecture](ARQUITECTURA_APLICACION.md) | Component boundaries, data ownership, idempotency, persistent work and confirmation flow | Spanish |
| [Delivery reliability](FIABILIDAD_NOTIFICACIONES.md) | Channel attempts, uncertain provider outcomes, recovery and independent blockchain state | Spanish |
| [Security and organization isolation](SEGURIDAD.md) | JWT validation, permissions, resource ownership, OIDC/PKCE and the explicit local demo mode | Spanish |
| [API](API.md) | Route contract, request/response data, scopes and error responses | Spanish |
| [Continuous integration](CI.md) | Component checks, PostgreSQL isolation, integration runners, artifacts and verification limits | Spanish |
| [Optional SES and Twilio integration](CONFIGURACION_AWS_NOTIFICACIONES.md) | Provider configuration and the boundary between local mocks and external sending | Spanish |
| [Backend](../Backend/README.md) | Java service setup, persistence, delivery adapters and registry integration | Spanish |
| [Frontend](../FrontEnd/README.md) | React setup, authentication modes and case-management screens | Spanish |
| [Registry architecture](../Blockchain/docs/ARCHITECTURE.md) | Contract state, commitments, roles and lifecycle operations | Spanish |
| [Registry deployment](../Blockchain/docs/DEPLOYMENT.md) | Local and external deployment configuration, checks and conditions | Spanish |
| [Local validation record](VALIDACION_LOCAL.md) | Historical local verification snapshot and its limits; use the demo and CI guides for current setup | Spanish |

## Detailed implementation handbook

The [technical handbook](MANUAL_TECNICO.md) links the implementation, tests, worked examples and
trade-offs. Its existing Spanish filenames are retained so source references remain stable.

| Chapter | Focus | Language |
| --- | --- | --- |
| [1. System and case-file lifecycle](manual/01_VISION_Y_RECORRIDO.md) | Domain concepts, components and an end-to-end case | Spanish |
| [2. Backend and persistence](manual/02_BACKEND_Y_DATOS.md) | Spring, JDBC, transactions, scheduling rules and migrations | Spanish |
| [3. Delivery and recovery](manual/03_ENTREGA_Y_RECUPERACION.md) | Persisted attempts, partial failures and recovery boundaries | Spanish |
| [4. EVM records and confirmation](manual/04_BLOCKCHAIN_Y_CRIPTOGRAFIA.md) | Commitments, signed transaction preparation, nonces and receipt checks | Spanish |
| [5. Identity and web application](manual/05_IDENTIDAD_SEGURIDAD_Y_FRONTEND.md) | OIDC/PKCE, JWT, organization permissions and browser state | Spanish |
| [6. Tests, configuration and operation](manual/06_PRUEBAS_CONFIGURACION_Y_OPERACION.md) | Test boundaries, configuration resolution and diagnostics | Spanish |
| [7. Decisions and alternatives](manual/07_DECISIONES_Y_ALTERNATIVAS.md) | Implemented choices, costs, alternatives and recognized limits | Spanish |
| [Technical walkthroughs](RECORRIDOS_TECNICOS.md) | Execution scenarios, failure cases and local checks across layers | Spanish |
| [Project glossary](manual/GLOSARIO.md) | Terms as used in this implementation and the limits of each guarantee | Spanish |

## Rights and third-party components

[LICENSE](../LICENSE) defines the technical-evaluation permission.
[Third-party notices](../THIRD_PARTY_NOTICES.md) distinguish the existing contract licence,
dependencies and the MC FINTECH visual identity. A guide's language or filename does not change those terms.
