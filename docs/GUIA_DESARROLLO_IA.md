# Guia de desarrollo para IA

Esta guia debe usarse como instruccion base para futuras tareas de implementacion de MisCobros.
La IA debe leerla antes de modificar backend, frontend, base de datos o integracion blockchain.

## Principios no negociables

- No escribir datos personales en blockchain.
- No escribir datos personales, secretos, salts, nonces o payloads privados en logs.
- No exponer UUID internos en el contrato. Usar `bytes32 onchain_debt_id`.
- Toda escritura de negocio debe ser idempotente.
- Toda escritura que implique blockchain debe usar outbox transaccional.
- La base de datos es la fuente de verdad de negocio; blockchain es prueba publica de version y trazabilidad.
- El estado on-chain se considera confirmado solo tras indexar el evento esperado.
- Cada migracion de datos debe ir en Flyway y tener test asociado cuando afecte logica.
- Las claves criptograficas viven en KMS/Vault o interfaz equivalente, nunca en codigo ni en PostgreSQL en claro.
- Los tests deben incluir casos negativos de autorizacion.

## Estructura objetivo del repositorio

```text
MisCobros/
  Blockchain/
    contracts/
    scripts/
    test/
  Backend/
    pom.xml
    src/main/java/com/miscobros/
    src/main/resources/db/migration/
    src/test/java/com/miscobros/
  FrontEnd/
    package.json
    src/
  docs/
    ARQUITECTURA_APLICACION.md
    GUIA_DESARROLLO_IA.md
  infra/
    docker-compose.yml
```

## Backend: modulos recomendados

Paquete base: `com.miscobros`.

- `identity`: usuarios, tenants, memberships, roles y permisos.
- `debt`: agregado principal de deuda, versiones, validaciones y casos de uso.
- `commitment`: canonicalizacion, digest, HMAC/hash, versiones de algoritmo.
- `blockchain`: wrappers Web3j, envio de transacciones, lectura de contrato.
- `relayer`: nonces, gas, retries y estados de transaccion.
- `indexer`: lectura de eventos `DebtCreated`, `DebtUpdated`, `DebtClosed`, `DebtCancelled`.
- `outbox`: publicacion y consumo de trabajos asincronos.
- `audit`: auditoria aplicativa.
- `billing`: Stripe customers, subscriptions, webhooks y entitlements.
- `security`: configuracion Spring Security, RBAC, rate limits.
- `privacy`: solicitudes RGPD, retencion y borrado/anonimizacion.
- `observability`: correlation ids, metricas y trazas.

## Frontend: modulos recomendados

```text
src/
  app/
  api/
  auth/
  debts/
  billing/
  components/
  routes/
  styles/
  test/
```

Reglas:

- El frontend nunca calcula commitments definitivos.
- El frontend nunca llama directamente al contrato.
- Usar TanStack Query para toda llamada HTTP.
- Los formularios deben validar cliente y servidor.
- Las pantallas de deuda deben mostrar estado blockchain cuando sea relevante:
  `PENDING_ONCHAIN`, `SENT`, `CONFIRMED`, `FAILED_RETRYABLE`.
- No renderizar texto tecnico interno al usuario final salvo que sea una pantalla de administracion.

## Convenciones de API

Formato base:

```http
POST /api/v1/debts
GET /api/v1/debts
GET /api/v1/debts/{debtId}
PUT /api/v1/debts/{debtId}
POST /api/v1/debts/{debtId}/close
POST /api/v1/debts/{debtId}/cancel
GET /api/v1/debts/{debtId}/timeline
```

Escrituras:

- Requieren `Idempotency-Key`.
- Devuelven estado de negocio y estado blockchain.
- No devuelven salts, nonces ni material criptografico.
- No aceptan `onchain_debt_id` desde frontend.

Errores:

- Usar `application/problem+json`.
- No incluir stack traces ni detalles privados.
- Incluir `correlationId`.

## Flujo de implementacion de una historia de deuda

Para cada nueva funcionalidad:

1. Leer `DebtRegistry.sol`, `ARQUITECTURA_APLICACION.md` y esta guia.
2. Definir caso de uso y transiciones de estado.
3. Crear o ajustar migracion Flyway.
4. Implementar entidad/modelo de dominio.
5. Implementar servicio de aplicacion con transaccion.
6. Insertar evento outbox en la misma transaccion.
7. Implementar endpoint REST y DTOs.
8. Implementar worker si hay accion blockchain.
9. Implementar indexacion/reconciliacion si aparece un nuevo evento.
10. Implementar tests unitarios e integracion.
11. Implementar pantalla/componente frontend.
12. Ejecutar lint, tests y build.

## Commitment y versionado

La IA no debe inventar variantes criptograficas por historia. Usar una interfaz estable:

```java
public interface DebtCommitmentService {
    CommitmentResult createCommitment(UUID debtId, DebtPayload payload);
    CommitmentResult updateCommitment(UUID debtId, DebtPayload payload, long nextVersion);
}
```

`CommitmentResult` debe incluir:

- `Bytes32 onchainDebtId`
- `Bytes32 commitment`
- `String algorithm`
- `String keyId`
- `byte[] encryptedSalt` o referencia a secreto
- `int schemaVersion`

La canonicalizacion debe ser determinista:

- mismos campos;
- mismo orden;
- fechas en UTC;
- importes en unidades menores o decimal normalizado;
- sin campos vacios ambiguos;
- sin depender del orden accidental de serializacion de Jackson.

## Outbox y blockchain

Estados sugeridos para `blockchain_transactions`:

- `PENDING`
- `SENT`
- `MINED`
- `CONFIRMED`
- `FAILED_RETRYABLE`
- `FAILED_FINAL`
- `REPLACED`

Reglas:

- El worker puede reintentar acciones `PENDING` o `FAILED_RETRYABLE`.
- El envio debe ser idempotente por `debt_id`, `version` y `action`.
- Si el RPC devuelve error ambiguo, consultar por nonce/tx antes de reenviar.
- Guardar `chain_id`, `contract_address`, `tx_hash`, `nonce`, `from_address`, `gas_used`.
- El indexador debe deduplicar eventos por `(chain_id, contract_address, tx_hash, log_index)`.

## Seguridad y privacidad en cada PR

Checklist obligatorio:

- No hay PII en logs.
- No hay secretos en codigo, fixtures ni `.env.example`.
- Las consultas filtran por `tenant_id`.
- Los endpoints tienen test de acceso autorizado y denegado.
- Las escrituras usan idempotencia.
- Las migraciones no pierden datos.
- Las respuestas HTTP no exponen campos internos sensibles.
- Las excepciones se traducen a errores controlados.
- Los eventos de auditoria quedan registrados.

## Pagos

Las suscripciones se implementan con Stripe Billing.

Reglas:

- El frontend inicia checkout o portal, pero no activa acceso por si mismo.
- El backend escucha webhooks firmados.
- Cada webhook se guarda por `stripe_event_id` antes de procesar.
- El acceso se decide por estado interno sincronizado: `ACTIVE`, `TRIALING`, `PAST_DUE`,
  `CANCELED`, `UNPAID`.
- Las funcionalidades premium consultan entitlements del backend.

## Definicion de hecho para MVP

Una historia esta terminada si:

- Tiene migraciones y rollback operativo documentado cuando aplique.
- Tiene tests unitarios de dominio.
- Tiene test de integracion con PostgreSQL si toca persistencia.
- Tiene test de autorizacion si expone endpoint.
- Tiene test o simulacion de idempotencia si escribe datos.
- Si toca blockchain, registra outbox, tx y evento indexado.
- El frontend maneja loading, error, empty state y exito.
- El build de backend y frontend pasa.

## Comandos esperados

Backend, cuando exista:

```bash
cd Backend
./mvnw test
./mvnw verify
```

Frontend, cuando exista:

```bash
cd FrontEnd
npm test
npm run lint
npm run build
```

Blockchain actual:

```bash
cd Blockchain
npm test
npm run lint
npm run build
```

## Variables de entorno esperadas

Backend:

```text
SPRING_PROFILES_ACTIVE
DATABASE_URL
DATABASE_USERNAME
DATABASE_PASSWORD
OIDC_ISSUER_URI
OIDC_CLIENT_ID
POLYGON_CHAIN_ID
POLYGON_RPC_URL
DEBT_REGISTRY_ADDRESS
RELAYER_FROM_ADDRESS
KMS_KEY_ID
STRIPE_SECRET_KEY
STRIPE_WEBHOOK_SECRET
```

Frontend:

```text
VITE_API_BASE_URL
VITE_OIDC_AUTHORITY
VITE_OIDC_CLIENT_ID
```

No incluir claves privadas de relayer en variables planas para produccion. Usar KMS/Vault o
servicio de firma.

## Orden recomendado de implementacion

1. Scaffold backend con healthcheck, Flyway y PostgreSQL.
2. Scaffold frontend con layout operativo, auth mock/OIDC y cliente API.
3. Modelo de tenants, usuarios y RBAC.
4. Modelo de deudas y versiones sin blockchain.
5. Commitment service.
6. Outbox.
7. Web3j wrapper e integracion con Amoy.
8. Worker blockchain.
9. Indexador de eventos.
10. Timeline de deuda.
11. Auditoria y privacidad basica.
12. Stripe test mode.
13. Hardening preproduccion.
