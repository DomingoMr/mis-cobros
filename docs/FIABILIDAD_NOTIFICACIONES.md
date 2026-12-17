# Fiabilidad de notificaciones y registro blockchain

> Este documento conserva la validación del bloque 2. Sus cifras de pruebas y referencias
> de rama son históricas. La validación actual está en [CI.md](CI.md), y los controles
> de autenticación y aislamiento añadidos después están en [SEGURIDAD.md](SEGURIDAD.md).

Validación del bloque 2 · 17 de diciembre de 2026.

Las medidas posteriores de autenticacion, aislamiento y dependencias se documentan en
[SEGURIDAD.md](SEGURIDAD.md); este documento conserva los resultados del bloque 2.

El flujo distingue aceptación por el proveedor, envío de transacciones y confirmación blockchain.
Conserva cada estado para recuperar fallos sin repetir envíos de resultado incierto.

## Registro durable y concurrencia

La creación guarda expediente, calendario, idempotencia e intención blockchain en una transacción.
Si dos peticiones compiten por la misma clave, la perdedora completa su rollback y recupera
el registro ya guardado: mismo contenido devuelve el mismo expediente; contenido distinto produce conflicto.

Las operaciones blockchain tienen una clave única por expediente, acción y secuencia. EMAIL y
SMS pertenecientes al mismo aviso generan una sola operación de registro. El envío manual
identifica la secuencia explícitamente; repetirla no avanza al siguiente aviso programado:

```text
POST /api/v1/case-files/{id}/notifications/simulate?sequenceNumber=1
```

Los cambios utilizan transacciones separadas y reclamaciones condicionales. El envío al proveedor
y la difusión blockchain quedan fuera de esas transacciones. La preparación reserva el nonce
con un bloqueo compartido en la base de datos, incluyendo las consultas RPC necesarias.

## Envío, confirmación y recuperación

| Estado blockchain | Significado |
| --- | --- |
| `PENDING` | Intención guardada, todavía sin transacción firmada |
| `PREPARED` | Bytes firmados, hash y nonce persistidos antes de difundir |
| `SUBMITTED` | Transacción enviada o resultado de envío incierto; pendiente de comprobación |
| `CONFIRMED` | Recibo exitoso, bloque canónico y profundidad de confirmación comprobados |
| `FAILED_RETRYABLE` | Fallo temporal conservado para otro intento |
| `FAILED_FINAL` | Reversión, preparación agotada u otra situación que requiere revisión |

El trabajador consulta el recibo antes de retransmitir. Si se pierde la respuesta RPC, reutiliza
los mismos bytes firmados y hash. Un fallo blockchain no vuelve a enviar los canales aceptados.

La espera blockchain entre intentos alcanza 60 segundos. La preparación sin transacción firmada
se limita a cinco intentos. Un recibo revertido se conserva como fallo definitivo.

El cierre y la cancelación pasan por `CLOSING` y `CANCELLING`. El estado final se aplica tras
confirmación; una reversión devuelve el expediente a `PAUSED`. Un registro previo de notificación
fallido definitivamente bloquea la finalización y deja el expediente suspendido para revisión.

## Aceptación por el proveedor

Cada canal se reclama como `SENDING` antes de llamar al proveedor. La aceptación y su identificador
se guardan como `SENT`; no certifica recepción ni lectura por el destinatario.

Un rechazo 429 conocido puede reintentarse, con espera de diez segundos y un máximo de cinco
intentos. Un timeout o resultado incierto queda en `DELIVERY_UNKNOWN`, sin reenvío automático.
También se recupera así un `SENDING` interrumpido que supera los 300 segundos configurados.
Esta política limita los duplicados sin atribuir a los proveedores una garantía de ejecución única.

## Integridad y datos históricos

Los hashes V2 serializan campos exactos mediante longitudes y bytes UTF-8: separadores, espacios
y saltos de línea no desplazan campos ni desaparecen del contenido protegido.

Las claves antiguas conservan su hash V1. Para repetirlas se comprueba además el contenido exacto
contra el expediente almacenado usando V2: una colisión del formato anterior devuelve conflicto.
No se recalculan commitments históricos.

La migración V6 sobre una copia V5 con dos expedientes y cinco transacciones mantuvo commitments
y claves versión 1. Los antiguos `SENT` pasan a `SUBMITTED`, sin inventar confirmaciones.
Las operaciones históricas sin bytes firmados consultan su recibo y no se vuelven a firmar.

## Comprobaciones realizadas

- Backend: **97/97 pruebas**, once clases; la misma suite pasa en PostgreSQL 18.7 y H2.
- Frontend: **25/25 pruebas**, lint y compilación correctos con Node 22.
- Contrato Solidity sin modificaciones: referencia del bloque 1 de **19/19 pruebas**.
- Recorrido HTTP con PostgreSQL y Hardhat: **32/32 comprobaciones**, con datos ficticios y proveedor mock.

```bash
python3 scripts/smoke-local.py --confirm-mock --exercise-failures
```

El recorrido detiene el minado, bloquea avisos hasta `CONFIRMED`, repite una secuencia sin duplicarla,
recupera un rechazo por saldo cero con el mismo hash y verifica cierre revertido → `PAUSED`.
Consulta recibos y estado del contrato, sin interacción en navegador. Logs en
`.local-validation/logs/`, excluidos de Git.

En el cierre del bloque 2 se trabajaba en `codex/notificaciones-bloque-2`, sin commits
ni publicación. Los cambios se publicaron y validaron después; véase [CI.md](CI.md).

## Operación y alcance

`application.yml` configura timeouts RPC de 3 segundos, trabajador cada 5 segundos, confirmaciones
—una por defecto— y límites de envío. Se necesita un firmante dedicado con una base compartida
para nonces. Comisiones y conflictos de nonce no se resuelven automáticamente; los resultados
inciertos del proveedor requieren revisión manual.

La profundidad configurada no ofrece finalidad absoluta ni supervisión completa de reorganizaciones
posteriores a `CONFIRMED`. El adaptador valida recibo, emisor, destino y bloque, pero confía en la
dirección y ABI del contrato; no valida sus eventos específicos. El smoke sí comprueba su estado.
Esta validación local no acredita operación en producción. La autenticación y el aislamiento
entre organizaciones se implementaron después y se describen en [SEGURIDAD.md](SEGURIDAD.md).
