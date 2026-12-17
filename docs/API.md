# Referencia HTTP

Esta referencia describe las rutas implementadas por
[`CaseFileController`](../Backend/src/main/java/com/miscobros/casefile/api/CaseFileController.java)
y [`SecurityContextController`](../Backend/src/main/java/com/miscobros/security/config/SecurityContextController.java).
Las respuestas de aplicación son JSON, salvo el PDF. Los errores habituales utilizan
`application/problem+json`. No se incluye un endpoint de login ni un documento OpenAPI
generado en tiempo de ejecución.

## Acceso y organización

La API local de desarrollo utiliza `http://127.0.0.1:8080`. En modo `jwt`, las rutas
protegidas reciben `Authorization: Bearer <access-token>` emitido por el IdP configurado.
Se verifica firma, emisor, audiencia, caducidad, `nbf` cuando existe, `sub` y
`organization_id`; no se aceptan cookies, HTTP Basic ni formularios como autenticación.

La organización se obtiene del claim verificado, no de un campo del JSON ni de una
cabecera elegida por el cliente. Listados e idempotencia se delimitan por organización.
Consultar, descargar o modificar un UUID ajeno devuelve `404`, igual que un UUID
inexistente. Los identificadores reservados `demo-local` y `legacy-unassigned` se
rechazan en tokens JWT.

La demo asigna la identidad local y sus permisos sin tokens, exclusivamente con
perfiles `local`/`test`, escucha en loopback y proveedor `mock`. Rechaza la cabecera
`Authorization` y cabeceras `Forwarded`/`X-Forwarded-*`. Si blockchain está activa,
exige el nodo Hardhat local de cadena `31337`. Condiciones de arranque y configuración:
[Backend](../Backend/README.md) y [Seguridad](SEGURIDAD.md).

## Rutas y permisos

En esta tabla, **lectura** es `notifications:read` y **escritura** es
`notifications:write`. Los POST necesitan **ambos** porque devuelven información del
expediente. Las condiciones de negocio se aplican además de los scopes.

| Método | Ruta | Acceso | Respuesta correcta |
| --- | --- | --- | --- |
| GET | `/actuator/health` | Público | `200`, estado de salud |
| GET | `/api/v1/security/context` | Autenticación válida, incluso sin scopes | `200`, identidad, scopes y capacidades |
| GET | `/api/v1/case-files?limit=100&offset=0` | Lectura | `200`, array de resúmenes propios |
| POST | `/api/v1/case-files` | Lectura y escritura | `201`, expediente creado o repetición idempotente; cabecera `Location` |
| GET | `/api/v1/case-files/{id}` | Lectura y propiedad | `200`, detalle |
| GET | `/api/v1/case-files/{id}/pdf` | Lectura y propiedad | `200`, `application/pdf` como adjunto |
| POST | `/api/v1/case-files/{id}/pause` | Lectura, escritura y propiedad | `200`, detalle actualizado |
| POST | `/api/v1/case-files/{id}/resume` | Lectura, escritura y propiedad | `200`, detalle actualizado |
| POST | `/api/v1/case-files/{id}/close` | Lectura, escritura y propiedad | `200`, detalle con estado actual de cierre |
| POST | `/api/v1/case-files/{id}/cancel` | Lectura, escritura y propiedad | `200`, detalle con estado actual de cancelación |
| POST | `/api/v1/case-files/{id}/notifications/simulate?sequenceNumber=1` | Lectura, escritura, propiedad y envío manual habilitado | `200`, detalle después de intentar esa secuencia |

El listado no devuelve un sobre paginado ni un total: es un array con `limit` entre
1 y 200 —100 por defecto— y `offset` entre 0 y 10000 —0 por defecto—. Los identificadores
de expediente son UUID. En demo, el contexto devuelve:

```json
{
  "subject": "local-demo",
  "organizationId": "demo-local",
  "scopes": ["notifications:read", "notifications:write"],
  "mode": "demo",
  "manualNotificationsEnabled": true
}
```

En modo JWT, los valores dependen de la identidad verificada y de la configuración
manual del backend. El cliente debe consultar el contexto, no asumir estos valores.

## Crear un expediente

`POST /api/v1/case-files` exige `Content-Type: application/json`, la cabecera
`Idempotency-Key` —no vacía, máximo 120 caracteres— y los cinco bloques del
[`CreateCaseFileRequest`](../Backend/src/main/java/com/miscobros/casefile/api/CreateCaseFileRequest.java).
La [plantilla de ejemplo](../examples/create-case-file.template.json) incluye todos
los campos obligatorios con datos ficticios. El campo `responseDeadline` de esa
plantilla debe sustituirse por una fecha válida antes de enviarla.

Sigue [DEMO.md](DEMO.md) para arrancar una instancia dedicada con proveedor `mock`,
envío automático desactivado y generar `.local-validation/demo-case.json` con fecha
relativa al día de ejecución. Después, desde la raíz y en la misma terminal:

```bash
api_demo_key="demo-$(python3 -c 'import uuid; print(uuid.uuid4())')"
curl --fail-with-body --silent --show-error \
  -D .local-validation/demo-response-headers.txt \
  -H 'Content-Type: application/json' \
  -H "Idempotency-Key: $api_demo_key" \
  --data-binary @.local-validation/demo-case.json \
  http://127.0.0.1:8080/api/v1/case-files \
  -o .local-validation/demo-created.json

api_demo_id="$(python3 -c 'import json; print(json.load(open(".local-validation/demo-created.json"))["id"])')"
cat .local-validation/demo-created.json
```

La respuesta incluye `id`, `status`, `blockchainStatus`, `onchainRecordId`,
`commitment`, `transactionHash`, `transactionExplorerUrl`, los datos de resumen y
`notificationSchedule`. El hash o el enlace de transacción pueden no estar disponibles
todavía; `201` confirma la creación persistida, no una confirmación blockchain ni un
envío al destinatario. Con blockchain desactivada, la creación queda
`PENDING_ONCHAIN`: no constituye evidencia on-chain.

### Idempotencia

Repite el mismo `curl` con el mismo archivo y `api_demo_key`: devuelve `201` y el
mismo `id`, sin crear otro expediente ni otra intención blockchain. La respuesta
refleja el estado actual y puede haber cambiado desde la primera petición. Usar la
misma clave con contenido diferente devuelve `409`. La misma clave en otra
organización es independiente. Para un expediente nuevo utiliza una clave nueva.

## Consultar, descargar y operar

Conserva las variables del ejemplo en la misma terminal:

```bash
curl --fail-with-body --silent --show-error \
  'http://127.0.0.1:8080/api/v1/case-files?limit=20&offset=0'

curl --fail-with-body --silent --show-error \
  "http://127.0.0.1:8080/api/v1/case-files/$api_demo_id"

curl --fail-with-body --silent --show-error \
  "http://127.0.0.1:8080/api/v1/case-files/$api_demo_id/pdf" \
  -o .local-validation/evidencia-demo.pdf

curl --fail-with-body --silent --show-error -X POST \
  "http://127.0.0.1:8080/api/v1/case-files/$api_demo_id/notifications/simulate?sequenceNumber=1"

curl --fail-with-body --silent --show-error -X POST \
  "http://127.0.0.1:8080/api/v1/case-files/$api_demo_id/pause"

curl --fail-with-body --silent --show-error -X POST \
  "http://127.0.0.1:8080/api/v1/case-files/$api_demo_id/resume"
```

El envío manual solo acepta una secuencia positiva que exista en el calendario y
un expediente `ACTIVE`. Con blockchain habilitada, su creación debe estar
`CONFIRMED`; de lo contrario devuelve `409`. Repetir una secuencia no avanza a la
siguiente ni vuelve a enviar canales ya aceptados. La capacidad manual está
deshabilitada por defecto en modo JWT y su ausencia produce `403`, aun con scopes.

El detalle incluye destinatario, emisor, comunicación, calendario y
`blockchainTransactions`; cada transacción expone acción, estado, hash, cadena,
dirección de contrato, intentos y secuencia relacionada. No se devuelven claves
privadas ni bytes de transacciones firmadas. El calendario agrupa EMAIL y SMS por
secuencia, con `status` y `timelineStatus` separados.

Las respuestas de la API, incluido el PDF, llevan `Cache-Control: no-store`. El PDF
es un resumen de datos y estados del sistema; su descarga no acredita por sí sola
entrega, lectura o validez jurídica de una notificación.

## Estados y finalización

| Dimensión | Estados y lectura |
| --- | --- |
| Expediente | `ACTIVE`, `PAUSED`, `CLOSING`, `CANCELLING`, `CLOSED`, `CANCELLED` |
| Registro blockchain del expediente | `PENDING_ONCHAIN`, `PREPARED`, `SUBMITTED`, `CONFIRMED`, `FAILED_RETRYABLE`, `FAILED_FINAL` |
| Operación blockchain | `PENDING`, `PREPARED`, `SUBMITTED`, `CONFIRMED`, `FAILED_RETRYABLE`, `FAILED_FINAL` |
| Entrega por canal | `PENDING`, `SENDING`, `SENT`, `SKIPPED`, `FAILED_RETRYABLE`, `FAILED_FINAL`, `DELIVERY_UNKNOWN` |
| Calendario agregado | Puede mostrar los estados de entrega o `PARTIAL` cuando los canales difieren |
| Cronología del calendario | `PENDING`, `PROCESSING`, `COMPLETED`, `FAILED`, `UNKNOWN` |

`SENT` significa aceptación por el proveedor, no recepción ni lectura. Un resultado
incierto se conserva como `DELIVERY_UNKNOWN` y no se reenvía automáticamente.
`CONFIRMED` exige recibo exitoso, bloque canónico y profundidad configurada; no
representa finalidad absoluta frente a reorganizaciones posteriores.

`pause` cambia `ACTIVE` a `PAUSED`; `resume` permite volver a `ACTIVE`. Con blockchain
habilitada, `close` y `cancel` dejan primero `CLOSING` o `CANCELLING`; solo finalizan
tras confirmar su operación. Una respuesta `200` puede seguir mostrando el estado
intermedio: consulta el detalle hasta conocer el resultado. Una reversión suspende
el expediente en `PAUSED` para revisión.

Un envío en curso, una aceptación incierta o un registro previo de aviso fallido
definitivamente bloquea el cierre/cancelación con `409`. Sin blockchain, el estado
final se aplica en la base de datos. Repetir una acción ya aplicada no crea una
nueva transición; otras transiciones incompatibles responden `409`.

## Validación, errores y CORS

| Código | Casos principales |
| --- | --- |
| `400` | JSON o UUID inválido, campos fuera de límites, clave idempotente vacía o demasiado larga, parámetros inválidos, secuencia inexistente |
| `401` | Falta autenticación JWT, token inválido o Bearer enviado a la demo |
| `403` | Scopes insuficientes, envío manual deshabilitado, origen CORS no permitido o acceso de demo no local/con cabeceras de proxy |
| `404` | Expediente inexistente o perteneciente a otra organización |
| `409` | Conflicto de idempotencia, transición incompatible, creación on-chain no confirmada o trabajo pendiente de reconciliación |
| `413` | Cuerpo POST superior a 128 KiB, también con transferencia chunked |
| `429` | Presupuesto de peticiones agotado; incluye `Retry-After: 60` |
| `502` | Excepción de envío blockchain de ciclo de vida manejada por el controlador; no todos los fallos asíncronos se convierten en HTTP 502 |

Los errores de validación y JSON malformado no repiten los datos personales
rechazados. `evidenceNoticeAccepted` debe ser `true`. `responseDeadline` usa fecha
ISO `YYYY-MM-DD` y no puede superar los próximos 366 días; las fechas pasadas se
admiten y generan un aviso con fecha de creación. El calendario tiene un máximo de
100 secuencias y usa intervalos de tres días de lunes a viernes, sin calendario de
festivos. Los tamaños máximos de cada campo están declarados en el DTO enlazado.

El formulario web aplica reglas adicionales para DNI/NIE/CIF, teléfono español y fechas no
pasadas. No deben atribuirse automáticamente al DTO de la API. La plantilla HTTP usa datos
sintéticos válidos para la API, no para el formulario. Esta diferencia de contrato se explica
en el [manual](manual/05_IDENTIDAD_SEGURIDAD_Y_FRONTEND.md).

El presupuesto por organización es 240 peticiones y 60 POST por minuto, configurables.
Se mantiene en memoria de un proceso; no es un limitador distribuido. CORS permite
por defecto `http://localhost:5173` y `http://127.0.0.1:5173`, métodos GET/POST/OPTIONS
y cabeceras `Authorization`, `Content-Type`, `Idempotency-Key`. Expone `Location` y
`Content-Disposition` y no permite credenciales de navegador. Cambia los orígenes
por valores exactos al configurar otro entorno.

## Verificación reproducible

La [CI publicada](CI.md) ejecuta 153 pruebas backend con H2 y las mismas 153 con
PostgreSQL 18.7. Las pruebas de
[`OrganizationAccessTests`](../Backend/src/test/java/com/miscobros/casefile/OrganizationAccessTests.java)
y [`SecurityConfigTests`](../Backend/src/test/java/com/miscobros/security/config/SecurityConfigTests.java)
comprueban scopes, separación de organizaciones, cookies, JWT y límites; las de
[`NotificationReliabilityTests`](../Backend/src/test/java/com/miscobros/casefile/NotificationReliabilityTests.java)
verifican recuperación, concurrencia y estados de entrega/confirmación.

Sobre una pila desechable y sin proveedores reales, el runner
[`scripts/ci-integration.py`](../scripts/ci-integration.py) ejecuta 32 comprobaciones
de entrega con PostgreSQL/Hardhat y 26 de JWT mediante HTTP. Utiliza firmas reales
y un JWKS local de prueba; no representa un login OIDC de navegador contra un IdP
externo. Requisitos y comandos: [CI](CI.md).
