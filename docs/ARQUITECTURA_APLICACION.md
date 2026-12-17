# Arquitectura de la aplicación

La aplicación gestiona expedientes, programa avisos por email y SMS y registra su
trazabilidad mediante `NotificationEvidenceRegistry`. PostgreSQL conserva los datos
del expediente y el estado operativo; el contrato conserva identificadores opacos,
compromisos criptográficos y marcas temporales de sus propias transacciones.

Este documento describe el código implementado. El recorrido reproducible utiliza
proveedores mock y una cadena Hardhat nueva. La configuración de redes Polygon y
proveedores reales está disponible, pero no forma parte de esa validación.

## Componentes y responsabilidades

```mermaid
flowchart TB
  FE["Frontend React"] --> API["API Spring Boot"]
  API --> DB[("PostgreSQL")]
  API --> DELIVERY["Servicio de notificaciones"]
  API --> RELAYER["Servicio blockchain"]
  DELIVERY --> DB
  RELAYER --> DB
  DELIVERY --> PROVIDERS["Mock o SES y Twilio"]
  RELAYER --> RPC["RPC de Hardhat o Polygon"]
  RPC --> REGISTRY["NotificationEvidenceRegistry"]
```

La API y los servicios programados se ejecutan en el mismo proceso Spring Boot.
Los envíos al proveedor y la difusión blockchain se realizan fuera de las
transacciones de base de datos. El frontend consume la API; el firmante blockchain
permanece en el backend y no requiere una wallet del usuario.

La reserva de nonce es un matiz importante: la preparación consulta el RPC mientras mantiene
el bloqueo transaccional del relayer. La difusión sí ocurre tras persistir los bytes. El
[manual técnico](MANUAL_TECNICO.md) desarrolla estas fronteras y sus costes con ejemplos.

| Capa | Implementación | Responsabilidad |
| --- | --- | --- |
| Frontend | React 19, TypeScript, Vite, TanStack Query, `oidc-client-ts` | Alta, listado y detalle de expedientes, calendario, PDF, permisos de interfaz y acceso OIDC con PKCE. |
| Backend | Java 21, Spring Boot 4, Spring MVC y Spring Security | Validación, autorización, idempotencia, reglas del expediente y coordinación de envíos. |
| Persistencia | PostgreSQL 18, Flyway V1–V7, JDBC y transacciones Spring | Datos privados, historial, auditoría y trabajos recuperables. |
| Blockchain | Web3j, Solidity 0.8.24, OpenZeppelin AccessControl y Pausable | Firma, difusión y comprobación de recibos; registro de compromisos y notificaciones. |
| Entrega | Implementaciones mock, Amazon SES y Twilio | Aceptación de solicitudes de email y SMS, con estado separado del registro blockchain. |

## Límites de los datos

| Ubicación | Información conservada |
| --- | --- |
| PostgreSQL | Datos del remitente y destinatario, contenido del expediente y comunicación, organización, calendario, intentos de envío, identificadores del proveedor y auditoría. |
| PostgreSQL, versiones y trabajos | Digest, salt y metadatos del compromiso; nonce, bytes firmados, hash, recibo y estado de cada operación blockchain. |
| Contrato | `recordId`, compromiso de 32 bytes, estado, versión, contador de avisos y timestamps de bloque. |
| Proveedor de entrega | Destino del email o SMS y mensaje construido por el adaptador. Las plantillas utilizan una referencia opaca y omiten asunto y número de expediente. |

Los datos personales, documentos y salts no se envían al contrato. La dirección del
operador, los timestamps y la actividad del registro siguen siendo observables en
la cadena. El uso de hashes no garantiza por sí solo anonimato.

El salt y los datos privados se almacenan en la base de datos. La configuración
`kms-key-id` se guarda como metadato: el cálculo actual no invoca KMS ni implementa
cifrado de aplicación. La protección del almacenamiento y de las credenciales se
debe resolver en el entorno de despliegue.

## Creación e idempotencia

1. La API autentica al usuario, comprueba los scopes y obtiene la organización del
   claim firmado `organization_id`.
2. Valida el contenido y el calendario. La creación exige `Idempotency-Key`.
3. En una transacción guarda expediente, versión, calendario, auditoría, registro de
   idempotencia e intención blockchain.
4. Después del commit intenta procesar la operación inicial. El servicio programado
   recupera los trabajos pendientes si ese intento no termina.
5. La API devuelve el expediente y su estado blockchain actual. La respuesta HTTP
   de creación no implica que la transacción esté confirmada.

La clave de idempotencia está delimitada por organización. Una repetición con el
mismo contenido devuelve el expediente existente; un contenido distinto produce
conflicto. Las escrituras concurrentes se resuelven mediante la restricción única y
una lectura posterior al rollback de la petición perdedora.

Los hashes de solicitud V2 serializan los campos exactos con longitudes UTF-8. Para
repeticiones históricas V1 se conserva el hash anterior y se contrasta además el
contenido original con V2. No se recalculan los compromisos históricos.

## Entrega y registro blockchain

El sistema mantiene dos resultados independientes:

| Entrega al proveedor | Significado |
| --- | --- |
| `PENDING` / `FAILED_RETRYABLE` | Pendiente o rechazo conocido que admite otro intento. |
| `SENDING` | Intento reclamado y guardado antes de llamar al proveedor. |
| `SENT` | El proveedor ha aceptado la solicitud y se ha guardado su identificador. |
| `DELIVERY_UNKNOWN` | No se puede determinar la aceptación; no se reenvía automáticamente. |
| `FAILED_FINAL` / `SKIPPED` | Fallo definitivo o canal deshabilitado. |

Un timeout, una interrupción durante el envío o un fallo de persistencia después de
la aceptación pueden terminar en `DELIVERY_UNKNOWN`. Los rechazos transitorios
conocidos tienen reintentos limitados. Esta política reduce duplicados sin atribuir
a email o SMS una garantía de ejecución única.

Cuando todos los canales de una secuencia terminan y al menos uno queda en `SENT`,
se encola una sola operación `REGISTER_NOTIFICATION` para esa secuencia. Si
blockchain está habilitada, no se envían avisos antes de confirmar el alta del
expediente en el contrato.

| Estado blockchain | Significado |
| --- | --- |
| `PENDING` | Intención persistida, sin transacción firmada. |
| `PREPARED` | Bytes firmados, hash y nonce guardados antes de difundir. |
| `SUBMITTED` | Difundida o con respuesta incierta; pendiente de recibo. |
| `CONFIRMED` | Recibo exitoso, bloque canónico y profundidad configurada comprobados. |
| `FAILED_RETRYABLE` | Fallo temporal pendiente de recuperación. |
| `FAILED_FINAL` | Reversión u otra situación que requiere revisión. |

La reserva de nonce utiliza un bloqueo compartido en PostgreSQL y un índice único
por cadena, firmante y nonce. El trabajador consulta el recibo antes de retransmitir
y reutiliza los mismos bytes firmados y hash. Un fallo blockchain no vuelve a
enviar un canal ya aceptado por el proveedor.

El procesamiento se apoya en `blockchain_transactions`, que conserva el trabajo
durable de cada acción. `outbox_events` conserva la intención inicial de creación y
se sincroniza con su progreso. No se necesita un broker externo para este recorrido.

## Cierre y pausa

La pausa de un expediente es una decisión de la aplicación que bloquea nuevos
avisos. Es distinta de `pause()` del contrato, que bloquea sus escrituras globales.

Con blockchain habilitada, el cierre y la cancelación pasan por `CLOSING` y
`CANCELLING`. Solo alcanzan `CLOSED` o `CANCELLED` tras confirmar la operación
correspondiente. Una reversión deja el expediente en `PAUSED` para revisión. Los
envíos inciertos y las evidencias previas fallidas bloquean la finalización.

## Autenticación y aislamiento

El modo predeterminado es JWT. El backend valida firma, emisor, audiencia,
caducidad, identidad y organización. Los GET de la API requieren
`notifications:read`; los POST requieren además `notifications:write`. Las
consultas y mutaciones por identificador verifican propiedad y responden 404 para
expedientes ajenos. El navegador no elige la organización mediante el cuerpo ni
una cabecera de la petición.

La demo se activa explícitamente con perfiles locales, escucha en loopback,
proveedor mock y, si usa blockchain, cadena Hardhat 31337. El frontend dispone de
un modo demo local y de un modo OIDC con PKCE. El fixture JWKS usado en integración
solo sirve para probar la API; no sustituye un proveedor de login.

## Migraciones y comprobación

Flyway aplica siete migraciones versionadas. V6 añade recuperación durable de envío
y blockchain; V7 delimita propiedad e idempotencia por organización. Los registros
históricos pasan a `legacy-unassigned` y necesitan una asignación verificada antes
de quedar accesibles a una organización.

La CI ejecuta pruebas Java con H2 y PostgreSQL 18, pruebas frontend, cobertura de
contratos y los recorridos HTTP de entrega y JWT. Comandos, resultados y ejecución
verificada en GitHub: [CI.md](CI.md).

## Alcance de la evidencia y decisiones pendientes

Un evento del contrato acredita que un operador autorizado registró una operación
en un bloque. `SENT` expresa aceptación por el proveedor; el timestamp on-chain
corresponde al registro blockchain. Ninguno demuestra por sí solo recepción,
lectura, identidad del destinatario ni validez jurídica de la notificación.

La profundidad de confirmación es configurable y vale una por defecto. El adaptador
comprueba recibo, emisor, destino, bloque canónico y profundidad; no valida eventos
específicos ni vigila reorganizaciones posteriores a `CONFIRMED`. No incorpora
sustitución automática de transacciones ni escalado de gas. La reconciliación de
aceptaciones inciertas del proveedor requiere revisión.

El recorrido demostrado no incluye un IdP externo, login OIDC completo en navegador,
envío real, operación en mainnet, pentest ni análisis exhaustivo de dependencias
Java. Para el detalle de controles y límites, consultar
[SEGURIDAD.md](SEGURIDAD.md) y
[FIABILIDAD_NOTIFICACIONES.md](FIABILIDAD_NOTIFICACIONES.md).
