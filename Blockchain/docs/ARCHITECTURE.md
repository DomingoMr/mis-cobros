# Arquitectura del registro de notificaciones

[`NotificationEvidenceRegistry.sol`](../contracts/NotificationEvidenceRegistry.sol)
registra compromisos de expedientes y operaciones declaradas por un operador. Se
implementa con Solidity 0.8.24 y los controles `AccessControl` y `Pausable` de
OpenZeppelin. El despliegue actual es un contrato directo, sin proxy de actualización.

La relación con la aplicación está descrita en
[Arquitectura de la aplicación](../../docs/ARQUITECTURA_APLICACION.md).

## Información almacenada

Cada expediente se identifica mediante `bytes32 recordId`. Su estado on-chain es:

```solidity
struct CaseFile {
  bytes32 commitment;
  RecordStatus status;
  uint64 version;
  uint64 notificationCount;
  uint64 createdAt;
  uint64 updatedAt;
}
```

El contrato conserva además un timestamp por `recordId` y número incremental de
notificación. Los eventos incorporan el identificador, la dirección del operador y
los metadatos de la operación. No recibe el mensaje, su destinatario, el
identificador del proveedor ni un recibo de entrega.

## Compromiso calculado por el backend

La implementación exacta está en
[`Sha256CaseFileCommitmentService`](../../Backend/src/main/java/com/miscobros/commitment/application/Sha256CaseFileCommitmentService.java).
Para los expedientes nuevos utiliza `SHA-256-SALTED-V2`, esquema 2:

1. Deriva `recordId` con Keccak-256 del dominio
   `MCFINTECH_NOTIFICATIONS_RECORD_ID_V1`, el separador `|` y los 16 bytes del UUID.
2. Serializa el contenido del expediente y la comunicación en orden fijo: cada
   cadena lleva su longitud en bytes UTF-8; los valores no se recortan ni normalizan.
3. Calcula el SHA-256 de esa serialización como `payloadDigest`.
4. Genera un salt aleatorio de 32 bytes con `SecureRandom`.
5. Calcula el compromiso con SHA-256 sobre la representación textual UTF-8:

```text
MCFINTECH_NOTIFICATIONS_COMMITMENT_V2|recordId|payloadDigest|saltHex
```

`recordId` y `payloadDigest` incluyen su prefijo hexadecimal `0x`; `saltHex` no lo
incluye. La documentación resume el esquema; el código y sus pruebas definen su
serialización exacta.

El salt, digest, algoritmo y versión permanecen en PostgreSQL. `keyId` es metadato:
el esquema actual no utiliza HMAC, no consulta KMS y no añade una firma documental.
El contrato acepta compromisos opacos de un operador autorizado y no puede
comprobar cómo se calcularon.

La clave de idempotencia y su hash de solicitud son mecanismos distintos del
compromiso publicado. La compatibilidad con solicitudes históricas V1 no cambia
los compromisos ya registrados.

## Ciclo de vida

```mermaid
stateDiagram-v2
  direction TB
  [*] --> Active: createCaseFile
  Active --> Active: updateCaseFile
  Active --> Closed: closeCaseFile
  Active --> Cancelled: cancelCaseFile
  Closed --> [*]
  Cancelled --> [*]
```

La creación asigna versión 1. Actualizar, cerrar o cancelar incrementa la versión y
emite el evento correspondiente con `recordId`, compromiso, versión y operador.
Los registros cerrados o cancelados son terminales. `recordId` y los compromisos no
pueden ser cero; un identificador ya creado no puede volver a crearse.

`registerNotification(recordId)` exige un expediente activo, incrementa
`notificationCount`, actualiza `updatedAt` y guarda `block.timestamp` para la nueva
secuencia. Emite `NotificationRegistered`. No incrementa la versión del compromiso.

El contrato incluye `updateCaseFile`, pero la API de la aplicación no expone una
operación de edición del contenido del expediente. La pausa de un expediente en
la aplicación tampoco es un estado del contrato.

## Roles y pausa

| Rol                  | Operaciones                                                     |
| -------------------- | --------------------------------------------------------------- |
| `DEFAULT_ADMIN_ROLE` | Administración de roles mediante AccessControl.                 |
| `OPERATOR_ROLE`      | Crear, actualizar, cerrar, cancelar y registrar notificaciones. |
| `PAUSER_ROLE`        | Ejecutar `pause()` y `unpause()`.                               |

El constructor rechaza la dirección cero y concede los tres roles a `admin`. El
despliegue no concede automáticamente roles a un segundo firmante backend si su
dirección difiere de `admin`: la administración debe otorgarlos expresamente.

La pausa del contrato bloquea todas sus escrituras de expedientes y notificaciones.
Las consultas y la administración de roles siguen disponibles. Separar las claves
de administración, operación y pausa es una decisión de despliegue; no está
automatizada por los scripts.

## Envío y confirmación desde la aplicación

El backend guarda intención, nonce, hash y bytes firmados antes de difundir. Un
trabajo persistido tiene clave única por expediente, acción y secuencia. Al recuperar
un fallo reutiliza los mismos bytes y consulta el recibo antes de retransmitir.

La aceptación por email/SMS y la confirmación blockchain tienen estados separados.
La aplicación solo registra una notificación cuando los canales de esa secuencia
han terminado y al menos uno ha sido aceptado. El contrato no impone esa regla:
confía en las operaciones enviadas por quienes tienen `OPERATOR_ROLE`.

La marca `CONFIRMED` depende de un recibo exitoso en un bloque canónico y de la
profundidad configurada. La configuración predeterminada exige una confirmación;
no ofrece finalidad absoluta ni supervisión completa de reorganizaciones futuras.

## Privacidad y alcance de la evidencia

No se publican UUID en claro, nombres, identificadores fiscales, teléfonos, emails,
contenido documental ni salt. Los compromisos con salt reducen la exposición del
contenido, pero la actividad, los identificadores y las direcciones on-chain siguen
siendo observables. Acceder a la base de datos puede permitir relacionar esos
identificadores con personas.

Un registro acredita la operación del firmante en blockchain. No demuestra por sí
solo la veracidad del contenido, la recepción o lectura del aviso, la identidad de
quien lo recibió ni una validez jurídica automática. El timestamp representa el
bloque del registro, no una confirmación del proveedor de entrega.

El contrato y los recorridos HTTP se han probado con Hardhat. La existencia de
scripts para Polygon Amoy y mainnet no acredita un despliegue operativo ni una
auditoría independiente. Resultados y límites de la validación:
[CI](../../docs/CI.md) y [seguridad](../../docs/SEGURIDAD.md).
