# Arquitectura de la aplicacion

Fecha: 2026-05-27

Este documento fija la arquitectura recomendada para MisCobros a partir del contrato
`DebtRegistry` existente en `Blockchain/contracts/DebtRegistry.sol`.

## Diagnostico

La arquitectura base es correcta:

- Contratos inteligentes en Polygon para trazabilidad publica y resistente a manipulacion.
- Backend como unica capa que conoce datos privados, reglas de negocio y permisos.
- Base de datos relacional para datos personales, documentos, estados de negocio y auditoria.
- Frontend conectado solo al backend.

La mejora importante es separar claramente las responsabilidades operativas:

- API backend: autenticacion, autorizacion, validacion, casos de uso y lectura de datos.
- Worker blockchain: envio de transacciones, reintentos, control de nonces y confirmaciones.
- Indexador de eventos: reconciliacion entre eventos on-chain y estado off-chain.
- Outbox transaccional: puente fiable entre cambios en PostgreSQL y trabajos asincronos.
- Servicio de pagos: webhooks e idempotencia para suscripciones.
- KMS/Vault: custodia de claves criptograficas y secretos.
- Observabilidad y seguridad: logs estructurados, metricas, trazas, alertas y auditoria.

El contrato actual ya cubre lo esencial: `createDebt`, `updateDebt`, `closeDebt`,
`cancelDebt`, versionado, estados terminales, roles y eventos. No parece necesario cambiarlo
para empezar el MVP, salvo que mas adelante se quiera que usuarios finales firmen operaciones
directamente con smart accounts.

## Arquitectura objetivo

```mermaid
flowchart LR
  U["Usuario"] --> FE["Frontend React"]
  FE --> API["Backend API Spring Boot"]
  API --> DB[("PostgreSQL")]
  API --> OUTBOX[("Outbox")]
  API --> PAY["Stripe Billing"]
  PAY --> API
  OUTBOX --> WORKER["Worker blockchain"]
  WORKER --> RPC["Alchemy/Polygon RPC"]
  WORKER --> CHAIN["DebtRegistry Polygon"]
  CHAIN --> INDEXER["Indexador de eventos"]
  INDEXER --> DB
  API --> KMS["KMS/Vault"]
  WORKER --> KMS
  API --> OBS["Logs/metricas/trazas"]
  WORKER --> OBS
  INDEXER --> OBS
```

## Decision sobre relayer y Alchemy Gas Manager

Alchemy Gas Manager esta orientado a smart wallets y `UserOperation` de account abstraction.
Permite patrocinar gas con politicas, limites, allowlists y webhooks de aprobacion.

Para MisCobros hay dos caminos:

1. MVP recomendado: backend signer o smart account interno con `OPERATOR_ROLE`.
   El usuario no firma en blockchain. El backend valida la accion, crea un registro pendiente,
   y el worker envia la transaccion al contrato. Es mas simple, auditable y encaja con una
   aplicacion comercial donde la plataforma opera el registro.

2. Produccion con Gas Manager si se quiere account abstraction:
   crear una smart account operadora, otorgarle `OPERATOR_ROLE`, configurar una policy de
   Gas Manager con allowlist de sender, contrato y funciones, y usar un webhook del backend
   que apruebe solo operaciones ya autorizadas e idempotentes. No dar `OPERATOR_ROLE` a cada
   usuario final salvo que se rediseñe el modelo de permisos del contrato.

Si no se usan `UserOperation` y smart accounts, Gas Manager no aporta mucho frente a un
relayer interno con Alchemy RPC, control de gas, nonces y alertas.

## Stack recomendado

### Backend

- Java 21 LTS.
- Spring Boot 4.x para proyecto nuevo. Si alguna dependencia critica no esta lista para Boot 4,
  empezar con la ultima rama 3.5.x solo para MVP y planificar migracion antes de produccion.
- Spring Security con OAuth2/OIDC.
- Web3j 5.x, generando wrappers Java desde el ABI del contrato.
- PostgreSQL driver, Spring Data JPA o Spring Data JDBC.
- Flyway para migraciones.
- Bean Validation, MapStruct si aporta claridad en DTOs, Lombok solo si el equipo lo acepta.
- Testcontainers para PostgreSQL y pruebas de integracion.
- Resilience4j para retries/circuit breakers contra RPC y pagos.
- Micrometer, OpenTelemetry y Prometheus/Grafana o equivalente.
- springdoc-openapi para contrato REST.

### Frontend

- React 19.x con TypeScript estricto.
- Vite para SPA de aplicacion interna/comercial.
- TanStack Query para datos remotos, cache e invalidacion.
- React Router o TanStack Router.
- Zod para validacion de formularios y parseo de respuestas si se comparte contrato.
- UI con Radix/shadcn o componentes propios sobrios.
- Vitest, Testing Library y Playwright.

No usaria Next.js como primera opcion para la aplicacion operativa si todo pasa por API y no
hay necesidad de SSR. Si mas adelante hay marketing publico, SEO o documentacion comercial,
puede vivir como proyecto separado o una app Next.js independiente.

### Base de datos

- PostgreSQL 18 para proyecto nuevo si el proveedor gestionado lo soporta; PostgreSQL 17 si se
  necesita una version mas asentada en el proveedor.
- UUID como identificador interno de deuda. Para nuevas tablas puede usarse UUID v7 si esta
  disponible y encaja con el stack.
- Migraciones solo con Flyway.
- Indices por `tenant_id`, `status`, `created_at`, `onchain_debt_id`, `tx_hash` y claves de
  idempotencia.
- Backups cifrados, PITR, restauraciones probadas y replica para produccion.

## Modelo de privacidad y compromiso criptografico

Regla principal: no subir datos personales, documentos, DNI/NIE, emails, telefonos, importes
descriptivos, referencias de factura ni UUID en claro a blockchain.

Campos on-chain:

- `debtId`: `bytes32` opaco derivado del UUID interno.
- `commitment`: `bytes32` derivado de los datos canonicos off-chain.
- estado, version, timestamps y operador emitidos por contrato.

Derivacion recomendada:

- `debt_uuid`: UUID privado generado en backend.
- `onchain_debt_id = keccak256("MISCOBROS_DEBT_ID_V1" || uuid_bytes)`.
- `canonical_payload`: representacion canonica de los datos privados de deuda.
- `payload_digest = SHA-256(canonical_payload)`.
- `salt`: 32 bytes aleatorios por version.
- `commitment = HMAC-SHA-256(kms_key, "MISCOBROS_DEBT_COMMITMENT_V1" || onchain_debt_id || payload_digest || salt)`.

Alternativa si se necesita verificacion externa sin acceso a KMS:

- `commitment = SHA-256(domain_separator || canonical_payload || salt)`.
- En ese caso el `salt` debe custodiarse muy bien y solo revelarse cuando proceda demostrar
  una version concreta.

Para produccion prefiero HMAC/KMS por privacidad. El algoritmo debe estar versionado con
`commitment_algorithm`, `schema_version` y `key_id`. Nunca guardar claves maestras en PostgreSQL.

## Modelo de datos inicial

Tablas minimas para MVP:

- `tenants`: organizaciones/clientes.
- `users`: usuarios autenticados, enlazados a proveedor OIDC.
- `tenant_memberships`: rol por tenant.
- `debts`: estado de negocio actual, UUID interno, `onchain_debt_id`, estado, version actual,
  `current_commitment`, fechas y propietario.
- `debt_versions`: snapshot cifrado o campos cifrados por version, salt cifrado o referencia,
  algoritmo, commitment, autor, motivo y tx asociada.
- `blockchain_transactions`: accion, estado, nonce, hash, errores, reintentos, gas, fechas.
- `blockchain_events`: eventos indexados con clave unica `(chain_id, contract_address, tx_hash, log_index)`.
- `audit_log`: auditoria aplicativa append-only.
- `outbox_events`: trabajos pendientes atomicos con la transaccion de base de datos.
- `subscription_accounts`: customer/subscription de Stripe y estado de acceso.
- `payment_events`: eventos de Stripe con idempotencia.

Produccion:

- `privacy_requests`: ejercicio de derechos RGPD/LOPDGDD.
- `retention_policies` y `legal_holds`.
- `api_clients` si se ofrece API a terceros.
- `documents` con referencias a object storage cifrado, no blobs grandes en PostgreSQL salvo necesidad.

## Flujo de creacion de deuda

1. Frontend envia solicitud al backend con datos privados.
2. Backend autentica, autoriza, valida tenant y plan activo.
3. Backend crea UUID, normaliza datos, calcula `onchain_debt_id` y `commitment`.
4. En una unica transaccion PostgreSQL:
   - inserta `debts`;
   - inserta `debt_versions` version 1;
   - inserta `audit_log`;
   - inserta `outbox_events` con accion `CREATE_DEBT`.
5. Worker consume outbox y envia `createDebt(onchain_debt_id, commitment)`.
6. Worker registra `tx_hash` y estado `SENT`.
7. Indexador confirma evento `DebtCreated` y marca la deuda como `ONCHAIN_CONFIRMED`.

El patron para modificar, cerrar o cancelar es igual: primero persistencia off-chain y outbox,
luego blockchain, luego reconciliacion por evento. La UI debe mostrar estados `PENDING_ONCHAIN`,
`SENT`, `CONFIRMED` o `FAILED_RETRYABLE`.

## Seguridad

Controles obligatorios para MVP:

- TLS en todos los entornos.
- OAuth2/OIDC, MFA para administradores.
- RBAC por tenant y accion.
- Validacion estricta de entrada.
- Idempotency keys en endpoints de escritura.
- Rate limiting por usuario/tenant/IP.
- Logs sin PII ni secretos.
- Secrets fuera del repositorio.
- Migraciones reproducibles.
- Backups locales de desarrollo anonimizados o sinteticos.
- Tests de autorizacion negativos.

Controles de produccion:

- KMS/Vault con rotacion de claves.
- Cifrado de datos sensibles a nivel de aplicacion con envelope encryption.
- WAF, proteccion DDoS y politicas CSP.
- Auditoria append-only con retencion definida.
- SIEM o alertas de seguridad.
- SAST, dependency scanning, secret scanning y revision OWASP ASVS.
- Pentest antes de produccion.
- Plan de respuesta a incidentes y notificacion de brechas.

## Proteccion de datos

No es asesoramiento legal, pero la arquitectura debe prepararse para RGPD y LOPDGDD:

- Privacidad desde el diseno y por defecto.
- Minimizar datos: recoger solo lo necesario.
- Separar datos identificativos, datos de deuda, documentos y trazabilidad blockchain.
- Cifrar datos privados en reposo y en transito.
- Definir base juridica y deber de informacion.
- Gestionar derechos de acceso, rectificacion, supresion, oposicion, limitacion y portabilidad.
- Definir plazos de conservacion por tipo de dato.
- Realizar analisis de riesgos y probablemente una EIPD por tratar datos financieros/de deuda
  y usar blockchain como registro inmutable.
- Documentar encargados de tratamiento: proveedor cloud, Alchemy, Stripe, email, observabilidad.

La estrategia ante derecho de supresion es borrar o anonimizar datos off-chain y romper la
capacidad practica de reidentificar el `debtId` on-chain. Por eso el on-chain debe ser opaco
y no contener datos directamente identificables.

## Pagos y suscripciones

Para produccion recomiendo Stripe Billing:

- Checkout o Payment Element para alta.
- Customer Portal para autoservicio.
- Webhooks para `checkout.session.completed`, `invoice.paid`,
  `invoice.payment_failed`, `customer.subscription.updated` y `customer.subscription.deleted`.
- Tabla `payment_events` con idempotencia por `event_id`.
- Acceso a funcionalidades basado en estado interno sincronizado desde webhooks, no solo en
  respuestas inmediatas del frontend.

## Plan por fases

### Fase 0 - Preparacion

- Congelar arquitectura y guias de desarrollo.
- Confirmar si el relayer sera transaccion normal o account abstraction con Gas Manager.
- Definir esquema exacto de commitment y canonicalizacion.
- Definir roles de usuario y tenants.
- Definir matriz de datos personales y plazos de conservacion.

### Fase 1 - MVP

- Scaffold backend Spring Boot.
- Docker Compose con PostgreSQL, backend y frontend.
- Flyway con tablas base.
- Autenticacion local/OIDC simple.
- CRUD de deudas con crear, modificar, cerrar y cancelar.
- Commitment off-chain y envio a Amoy.
- Worker outbox + indexador basico por polling.
- Frontend React para login, listado, detalle, alta, modificacion y cierre.
- Auditoria basica.
- Tests unitarios e integracion.
- Documentacion OpenAPI.

### Fase 2 - Preproduccion

- Separar API, worker e indexador en procesos desplegables.
- Gestion de claves con KMS/Vault.
- Cifrado de datos sensibles a nivel aplicacion.
- Stripe Billing en modo test.
- Observabilidad completa.
- Alertas por fallos de tx, discrepancias de eventos y pagos.
- Hardening OWASP ASVS.
- Migracion de Amoy a Polygon mainnet con checklist.
- Pruebas de carga, reintentos, restauracion de backups y recuperacion ante RPC caido.

### Fase 3 - Produccion

- Multisig para `DEFAULT_ADMIN_ROLE` y `PAUSER_ROLE`.
- Operador limitado para backend/relayer.
- Politicas de rotacion de claves y credenciales.
- Backups PITR y runbooks.
- Pentest y revision legal/DPO.
- Stripe live con webhooks firmados.
- Monitorizacion de gastos de gas y limites.
- Procedimiento de pause/unpause del contrato.
- Plan de respuesta a incidentes.

## Fuentes revisadas

- Polygon PoS RPC endpoints: https://docs.polygon.technology/pos/reference/rpc-endpoints
- Alchemy Gas Manager policy API: https://www.alchemy.com/docs/wallets/api/gas-manager-admin-api/admin-api-endpoints/gas-manager-admin-api-endpoints/create-policy
- Alchemy gas sponsorship: https://www.alchemy.com/docs/wallets/transactions/sponsor-gas
- React versions: https://react.dev/versions
- Spring Boot system requirements: https://docs.spring.io/spring-boot/system-requirements.html
- Web3j docs: https://docs.web3j.io/latest/
- PostgreSQL versioning: https://www.postgresql.org/support/versioning/
- Stripe subscriptions: https://docs.stripe.com/billing/subscriptions/overview
- AEPD seguridad de los tratamientos: https://www.aepd.es/derechos-y-deberes/cumple-tus-deberes/medidas-de-cumplimiento/seguridad-de-los-tratamientos
- AEPD proteccion de datos desde el diseno y por defecto: https://www.aepd.es/preguntas-frecuentes/2-tus-obligaciones-como-responsable-del-tratamiento/9-analisis-de-riesgos/FAQ-0224-que-es-la-proteccion-de-datos-desde-el-diseno-y-por-defecto
- LOPDGDD en BOE: https://boe.es/buscar/act.php?id=BOE-A-2018-16673
