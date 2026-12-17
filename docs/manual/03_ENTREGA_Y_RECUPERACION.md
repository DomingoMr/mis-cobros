# 3. Entrega de avisos y recuperación de fallos

Este capítulo explica el problema que más condiciona el diseño: un expediente vive en PostgreSQL,
el proveedor acepta solicitudes de email/SMS y una red EVM ejecuta las operaciones del contrato.
Cada sistema puede responder tarde, fallar o completar su operación antes de que el backend reciba
la respuesta. La aplicación conserva estados separados para no confundir esas situaciones.

El objetivo de estudio es poder reconstruir un envío normal, localizar cada escritura en el código
y explicar qué ocurre si el proceso se interrumpe entre dos pasos. No basta con afirmar que se usa
un «outbox»: hay que identificar qué se persiste, cuándo se confirma y qué incertidumbre permanece.

## 3.1. Mapa de lectura del código

| Pieza | Qué leer y qué pregunta resuelve |
| --- | --- |
| [NotificationSimulationService](../../Backend/src/main/java/com/miscobros/casefile/application/NotificationSimulationService.java) | `deliver`, `recoverPendingEvidence` y `enqueueEvidence`: cuándo se reclama un canal, se llama al proveedor y se guarda una intención blockchain. |
| [NotificationWorkRepository](../../Backend/src/main/java/com/miscobros/notification/persistence/NotificationWorkRepository.java) | SQL condicional de reclamación, aceptación, fallo y recuperación. |
| [NotificationSender](../../Backend/src/main/java/com/miscobros/notification/application/NotificationSender.java) | Interfaz que separa la coordinación del adaptador concreto. |
| [ExternalNotificationSender](../../Backend/src/main/java/com/miscobros/notification/application/ExternalNotificationSender.java) | Integración SES/Twilio, identificadores y clasificación de respuestas inciertas. |
| [MockNotificationSender](../../Backend/src/main/java/com/miscobros/notification/application/MockNotificationSender.java) | Sustituto local sin envío real, con identificador determinista por canal/expediente/secuencia. |
| [CaseFileLifecycleService](../../Backend/src/main/java/com/miscobros/casefile/application/CaseFileLifecycleService.java) | Por qué un envío incierto impide cerrar y por qué cerrar puede quedar pendiente. |
| [BlockchainSubmissionService](../../Backend/src/main/java/com/miscobros/blockchain/application/BlockchainSubmissionService.java) | Persistencia de la firma antes de difundir y recuperación por recibo. |
| [BlockchainWorkRepository](../../Backend/src/main/java/com/miscobros/blockchain/persistence/BlockchainWorkRepository.java) | Orden de trabajos, nonces, fechas del próximo intento y estados terminales. |
| [CaseFileResponseMapper](../../Backend/src/main/java/com/miscobros/casefile/application/CaseFileResponseMapper.java) | Cómo se convierten los estados de cada canal en calendario, cronología y contadores de interfaz. |

La referencia breve de operación sigue en [FIABILIDAD_NOTIFICACIONES.md](../FIABILIDAD_NOTIFICACIONES.md).
Las rutas y permisos están en [API.md](../API.md); el recorrido reproducible está en [DEMO.md](../DEMO.md).

## 3.2. Por qué una transacción SQL no resuelve todo

Una transacción de PostgreSQL agrupa cambios de esa base: o se confirman juntos o se revierten.
No puede deshacer un email que SES ya haya aceptado ni una transacción que un nodo haya difundido.
Esos sistemas no participan en el commit local de la aplicación.

Imagina este orden: insertar el estado del aviso, llamar a SES, recibir aceptación y después perder
la conexión con PostgreSQL antes de guardar el resultado. Un rollback SQL no retira el email de SES.
Si se reintenta como si nada hubiera ocurrido, puede enviarse dos veces.

Mantener la transacción SQL abierta durante toda la llamada tampoco crea atomicidad entre sistemas.
Además, prolongaría la retención de conexiones y bloqueos mientras se espera a la red. El diseño
actual utiliza transacciones breves para reclamar trabajo y persistir intenciones, y realiza el
envío al proveedor fuera de ellas.

Hay una excepción que conviene conocer: durante la preparación blockchain se consulta el nonce
pendiente y se prepara la transacción mientras se conserva el bloqueo del relayer en la transacción
de base de datos. No debe defenderse el proyecto diciendo que **ninguna** lectura RPC ocurre dentro
de una transacción. La difusión que produce efectos externos sí ocurre después de persistir la firma.

### Consistencia inmediata y convergencia posterior

La base puede mostrar `SENT` para un canal y `SUBMITTED` para su operación blockchain. Eso no es
necesariamente una corrupción: son dos hechos con tiempos distintos. La aplicación guarda el estado
intermedio y el worker consulta posteriormente el resultado de la cadena.

La convergencia depende de que sigan disponibles base, worker, proveedor/RPC y condiciones necesarias
como gas y permisos. No existe una promesa de que toda operación termine automáticamente en éxito.
Un resultado incierto de proveedor o una reversión final requiere revisión.

## 3.3. Un expediente, una secuencia y varios canales

Un **expediente** contiene el calendario. Una **secuencia de aviso** identifica un momento del
calendario, por ejemplo el aviso número 1. Para esa secuencia puede haber una fila EMAIL y otra SMS
en `case_file_notification_schedule`.

La unidad de aceptación por el proveedor es el **canal**, no todo el expediente. EMAIL puede estar
aceptado mientras SMS espera un reintento. La unidad de evidencia blockchain del aviso es la
**secuencia**: ambos canales no deben generar dos operaciones `REGISTER_NOTIFICATION`.

| Identificador | Función |
| --- | --- |
| `case_file_id` | Relaciona el aviso con el expediente. |
| `sequence_number` | Identifica la secuencia del calendario dentro del expediente. |
| `id` de la fila de calendario | Distingue la fila de cada canal y aparece como referencia opaca del mensaje. |
| `attempt_id` | UUID de la reclamación actual; evita que un resultado actualice un intento diferente. |
| `provider_message_id` | Identificador que devuelve SES/Twilio/mock al aceptar la solicitud. |
| `notification_sequence_number` de blockchain | Relaciona una operación de evidencia con la secuencia de aplicación. |

No hay un registro inmutable separado de todas las respuestas de cada intento: la fila conserva
contador, identificador del intento actual y resultado relevante. No debe describirse como un
historial completo de cada POST efectuado al proveedor.

El contador on-chain crece al ejecutar `registerNotification`. La secuencia de aplicación ayuda a
deduplicar en la base; el contrato no recibe esa secuencia ni verifica destinatario o aceptación.
Por eso el número del aviso on-chain no debe confundirse sin más con el número del calendario:
pueden existir secuencias omitidas que nunca generen evidencia.

## 3.4. Quién inicia el trabajo

### Envío automático

`runDueNotificationSimulation` está anotado con `@Scheduled`, pero solo llama a
`processDueNotifications` si `miscobros.notifications.simulation.enabled` está activado.
El nombre `simulation` es histórico: con el adaptador externo seleccionado se producen solicitudes
reales a SES/Twilio. No es una garantía de que el método simule el envío.

La consulta `dueBatches` selecciona secuencias con canales `PENDING` o `FAILED_RETRYABLE`, fecha de
próximo intento alcanzada, fecha programada no posterior al día actual y expediente `ACTIVE`.
Si blockchain está habilitada, exige que la creación del expediente esté `CONFIRMED`.
Selecciona como máximo **50 secuencias por consulta**, no 50 emails individuales.

El YAML contiene `simulation.batch-size`, pero esta consulta utiliza un `limit 50` literal.
Ese parámetro no cambia actualmente el tamaño real del lote. La misma precisión importa al explicar
que el worker tiene una frecuencia configurada, pero una frecuencia no equivale a capacidad garantizada.

### Disparador manual

La ruta `/notifications/simulate?sequenceNumber=1` solicita exactamente esa secuencia, sin avanzar
automáticamente a la siguiente al repetir el POST. Exige permiso manual, expediente activo,
secuencia existente y, con blockchain habilitada, creación confirmada.

El disparador manual no aplica la comprobación de fecha programada de `dueBatches`: permite adelantar
una secuencia de demo. Sí respeta los estados reclamables, el máximo de intentos y `next_attempt_at`.
No debe exponerse como una acción de usuario disponible por defecto en el despliegue JWT.

## 3.5. El camino normal de un canal

`deliver` comprueba primero que no existe una transacción ambiente. Después recorre las filas de
la secuencia; el código actual las ordena por nombre de canal. Para cada fila:

1. Genera un `attempt_id` nuevo.
2. Abre una transacción `REQUIRES_NEW`, bloquea la fila del expediente y vuelve a comprobar su estado.
3. Ejecuta un `UPDATE` condicional de la fila del canal. Solo puede reclamar `PENDING` o
   `FAILED_RETRYABLE`, con backoff cumplido e intentos por debajo del máximo.
4. Si reclama una fila, deja `SENDING`, incrementa `attempts`, guarda `delivery_started_at` y confirma
   la transacción antes de llamar al proveedor.
5. Si el canal está deshabilitado, lo marca `SKIPPED` con proveedor `DISABLED`, sin llamada externa.
6. Si está habilitado, invoca `NotificationSender.send` fuera de la transacción de reclamación.
7. Una aceptación con identificador no vacío actualiza el canal a `SENT`, con proveedor, identificador
   y `sent_at`. Un rechazo o una incertidumbre siguen las reglas de la sección siguiente.

`REQUIRES_NEW` significa una transacción independiente de otra que pudiera existir. Aquí no se usa
para esconder el problema de una transacción externa: `deliver` la rechaza explícitamente.
Se utiliza `TransactionTemplate`, de modo que el alcance de cada transacción queda visible en el
flujo, sin depender de una llamada interna a un método anotado con `@Transactional`.

### El `UPDATE` condicional como frontera de concurrencia

La idea central de `claim` es esta, simplificada pero con los predicados esenciales:

```sql
update case_file_notification_schedule
set status = 'SENDING', attempt_id = :attempt,
    attempts = attempts + 1, delivery_started_at = now(), updated_at = now()
where id = :id
  and status in ('PENDING', 'FAILED_RETRYABLE')
  and next_attempt_at <= now()
  and attempts < :max;
```

El método considera obtenida la reclamación solo si se actualiza **una** fila. Dos procesos pueden
haber leído la misma fila antes; la decisión final no depende de aquella lectura, sino de la
escritura condicional en la base. El bloqueo del expediente coordina también esa decisión con el
ciclo de vida. No se utiliza un `synchronized` de Java como garantía entre procesos.

Después de confirmar la reclamación se libera el bloqueo antes de la llamada externa. Un segundo
ejecutor no puede reclamar el canal `SENDING`. Puede, en cambio, procesar otro canal de la misma
secuencia. Esa concurrencia está contemplada por los tests y por la comprobación final del lote.

## 3.6. Clasificar un resultado sin inventar certeza

[`NotificationSendException.Outcome`](../../Backend/src/main/java/com/miscobros/notification/application/NotificationSendException.java)
contiene tres categorías. La clasificación determina si una nueva llamada al proveedor es admisible:

| Observación del adaptador | Clasificación | Resultado persistido |
| --- | --- | --- |
| Aceptación con identificador válido | Resultado aceptado | `SENT`. No prueba recepción ni lectura. |
| Respuesta HTTP `429` conocida | `RETRYABLE_REJECTION` | `FAILED_RETRYABLE` si quedan intentos; `FAILED_FINAL` si se agotan. |
| HTTP `4xx`, salvo `408` y el `429` anterior | `PERMANENT_REJECTION` | `FAILED_FINAL`. |
| Timeout, error de transporte o HTTP `408`/`5xx` | `UNKNOWN` | `DELIVERY_UNKNOWN`. |
| Respuesta sin identificador del proveedor | `UNKNOWN` | `DELIVERY_UNKNOWN`. |
| Error local de configuración detectado antes del envío | `PERMANENT_REJECTION` | `FAILED_FINAL`. |
| Respuesta Twilio `FAILED`, `UNDELIVERED`, `CANCELED` o con código de error | `PERMANENT_REJECTION` | `FAILED_FINAL`, sin reenvío automático. |

Esta es la política implementada, no una afirmación de que cualquier respuesta `5xx` significa que
se ha aceptado el mensaje: significa que el backend **no puede demostrar que no se aceptó**.
La clasificación conservadora evita convertir esa falta de información en un segundo envío.

El identificador de aceptación también tiene límites. Por ejemplo, Twilio puede devolver un SID
con estado en cola; el adaptador lo registra sin afirmar que el operador móvil o la persona hayan
recibido el SMS. El proyecto no implementa callbacks de entrega, conciliación con estados remotos
ni seguimiento de lectura.

### Backoff y máximo de intentos

Un rechazo transitorio conocido establece `next_attempt_at` aproximadamente diez segundos después
del fallo. El máximo predeterminado es cinco reclamaciones por canal. No es una espera exponencial
del proveedor: es una espera fija de diez segundos en `NotificationWorkRepository.failed`.

La fecha marca el primer momento elegible, no una promesa de envío a los diez segundos. El scheduler
de envío tiene por defecto un intervalo de sesenta segundos y procesa trabajo de forma síncrona.
Si está deshabilitado, el simple paso del tiempo tampoco ejecuta el reintento: se necesita otro
disparo manual o el procesamiento automático habilitado.

La reclamación incrementa el contador antes de la llamada; un canal deshabilitado también pasa por
esa reclamación antes de terminar `SKIPPED`. No se debe interpretar el contador como número exacto
de solicitudes aceptadas ni como un contador global del expediente.

## 3.7. Por qué se desactivan los reintentos internos de los SDK

El coordinador necesita saber cuántas solicitudes ha decidido emitir y qué incertidumbre deja cada
una. Si el SDK reintentase un POST después de perder la respuesta de una aceptación, podría producir
un duplicado antes de que el coordinador tuviera ocasión de guardar `DELIVERY_UNKNOWN`.

[`AwsNotificationClientConfig`](../../Backend/src/main/java/com/miscobros/notification/config/AwsNotificationClientConfig.java)
construye SES con `RetryPolicy.none()`. El adaptador Twilio utiliza `SingleAttemptTwilioHttpClient`:
limita el bucle `reliableRequest` y desactiva además los reintentos automáticos del transporte Apache.

La decisión no significa «no hay reintentos». Hay reintentos explícitos de rechazos conocidos,
gobernados por el estado durable del canal. Se evita una segunda capa invisible que repita una
solicitud potencialmente aceptada. Los tests del adaptador comprueban que un rechazo Twilio produce
un único POST HTTP y que el cliente SES configura cero reintentos.

Tampoco significa que un HTTP 429 permita ignorar las políticas específicas de cada proveedor en
un producto futuro. La política actual es simple; podrían incorporarse `Retry-After`, jitter,
presupuestos de reintento y clasificación más específica, siempre con pruebas que conserven la
distinción entre rechazo conocido y aceptación incierta.

## 3.8. La ventana difícil: aceptado fuera, no guardado dentro

La actualización `accepted` está deliberadamente fuera del `catch` que clasifica la llamada externa.
Si SES devuelve aceptación y después PostgreSQL falla al guardarla, esa excepción no se convierte
en «proveedor rechazó». La fila queda `SENDING`; la recuperación la trata como incierta.

```mermaid
sequenceDiagram
    participant W as Worker
    participant DB as PostgreSQL
    participant P as Proveedor
    W->>DB: Reclamar canal como SENDING
    DB-->>W: Commit de la reclamación
    W->>P: Solicitar envío
    P-->>W: Aceptación cuya respuesta se pierde
    W->>DB: Guardar DELIVERY_UNKNOWN si puede
    Note over W,DB: Si el proceso cae, recuperar SENDING vencido
```

La recuperación de `SENDING` vencido se ejecuta por defecto cada cinco segundos y considera un
timeout configurado de 300 segundos. El constructor impone un mínimo de 120 segundos aunque se
configure menos. No es una medición de que el proveedor haya tardado exactamente ese tiempo:
es un umbral de recuperación de reclamaciones abiertas.

El resultado es `DELIVERY_UNKNOWN`, nunca una nueva fila `PENDING` lista para reenviar. Una respuesta
tardía de la **misma** llamada puede completar `UNKNOWN` a `SENT`, porque `accepted` admite ambos
estados y exige el mismo `attempt_id`. No se genera un intento nuevo para conseguirlo.

La revisión del resultado incierto necesita información externa fiable y una política operativa.
El proyecto no contiene una API de conciliación automática con SES/Twilio ni un botón que resuelva
ese estado de forma segura. Cambiarlo a `PENDING` mediante SQL no es un procedimiento de recuperación:
elimina precisamente la protección contra un envío duplicado.

## 3.9. Cuándo se crea la evidencia de un aviso

Al terminar el recorrido de canales, `deliver` abre otra transacción, bloquea el expediente y llama
a `enqueueEvidence`. Para crear una operación hacen falta tres condiciones:

1. Blockchain está habilitada.
2. Todas las filas de esa secuencia tienen estado final de canal: `SENT`, `SKIPPED` o `FAILED_FINAL`.
3. Al menos una de esas filas está `SENT`.

La comprobación de operación existente, el bloqueo y la clave única evitan crear dos intenciones
`REGISTER_NOTIFICATION` para la misma secuencia. La clave lógica incorpora acción, expediente y
secuencia. El código guarda también un evento de auditoría `NOTIFICATION_ACCEPTED_BY_PROVIDER`.

Existe una segunda ruta de recuperación: `completedBatches` busca secuencias ya terminadas con
algún `SENT` y sin operación de registro. `recoverPendingEvidence` vuelve a encolarlas. Así se cubre
una caída después de guardar la aceptación y antes de guardar la intención blockchain.
Esta recuperación funciona incluso cuando el envío automático está deshabilitado y no envía mensajes.

| EMAIL | SMS | ¿Se encola evidencia? | Calendario agregado / cronología |
| --- | --- | --- | --- |
| `SENT` | `SENT` | Una operación | `SENT` / `COMPLETED` |
| `SENT` | `SKIPPED` | Una operación | `SENT` / `COMPLETED` |
| `SENT` | `FAILED_RETRYABLE` | Todavía no | `PARTIAL` / `PENDING` |
| `SENT` | `DELIVERY_UNKNOWN` | Todavía no | `DELIVERY_UNKNOWN` / `UNKNOWN` |
| `SENT` | `FAILED_FINAL` | Una operación, conservando el fallo | `FAILED_FINAL` / `FAILED` |
| `SKIPPED` | `SKIPPED` | Ninguna: ningún proveedor aceptó | `SKIPPED` / `PENDING` |

El caso `SENT` más `FAILED_FINAL` es importante: no se pierde la evidencia del canal aceptado, pero
la interfaz no presenta la secuencia como completada correctamente. `completedNotifications` no
la cuenta; `pendingNotifications` tampoco, porque sus canales ya son finales. Hay que leer también
el estado de fallo, no deducir éxito de que el contador de pendientes sea cero.

## 3.10. Recuperación blockchain sin volver a enviar mensajes

Una aceptación del proveedor y su registro EVM son operaciones distintas. Si la segunda falla,
se recupera la operación blockchain; no se vuelve a ejecutar `sender.send` sobre canales `SENT`.

El flujo de blockchain, resumido para relacionarlo con la entrega, es:

1. Persistir la intención de operación y su compromiso.
2. Bajo bloqueo, reservar nonce y persistir bytes firmados, hash y configuración: `PREPARED`.
3. Consultar si el recibo ya existe. Si ya está confirmado, guardar el resultado sin volver a difundir.
4. Guardar `SUBMITTED` antes de la llamada de difusión, porque su respuesta también puede perderse.
5. Difundir los mismos bytes firmados y volver a consultar el recibo.
6. Si aún no hay recibo válido, conservar el trabajo para consultas o retransmisiones posteriores.

Reutilizar los bytes conserva el hash y el nonce. No se prepara una nueva transacción con otro
nonce para «probar otra vez» una operación cuyo resultado es incierto. Eso podría ejecutar dos
operaciones distintas. La retransmisión de la misma transacción tampoco equivale a confirmar su éxito.

El worker programado toma hasta veinte trabajos por consulta y se activa por defecto cada cinco
segundos. Los fallos blockchain calculan una espera creciente limitada a sesenta segundos; es una
política distinta del backoff fijo de canal. Los fallos sin firma pueden agotar la preparación;
una operación con hash persistido se conserva para reconciliación de recibo/retransmisión.

Hay un matiz al leer `next_attempt_at`: lo aplica `dueIds` para el worker programado, mientras que
`processCaseFile` obtiene las operaciones pendientes del expediente sin ese filtro temporal.
Por tanto, una ruta síncrona del expediente puede provocar una comprobación antes del próximo
ciclo programado. La fecha no es un límite absoluto de todas las consultas RPC del sistema.

Una operación histórica con hash pero sin bytes firmados solo consulta su recibo. No se vuelve a
firmar con información incompleta. Si cambian cadena, contrato o emisor respecto a la firma guardada,
el código detiene su procesamiento normal para revisión. No existe sustitución automática de
transacciones por mayor gas ni reparación general de huecos de nonce.

## 3.11. Pausar, cerrar y cancelar con trabajo en curso

Pausar cambia el estado del expediente y evita nuevas reclamaciones. No puede retirar una llamada
al proveedor ya iniciada: su respuesta puede llegar y guardarse después de la pausa. El trabajo
de evidencia pendiente también puede continuar; pausar un expediente no pausa globalmente el contrato.

Al cerrar o cancelar se bloquea el expediente y se comprueba su situación:

- Un canal `SENDING` o `DELIVERY_UNKNOWN` impide la finalización con un conflicto. No se oculta
  el resultado incierto marcando el expediente como terminado.
- Una evidencia de aviso `FAILED_FINAL` también bloquea una nueva finalización.
- Si la creación blockchain no está confirmada, no se puede finalizar en cadena.
- Se encolan los avisos ya terminados que necesiten evidencia y después la operación de cierre/cancelación.
- Con blockchain habilitada, el expediente pasa a `CLOSING` o `CANCELLING`.
- El procesamiento de esa operación espera las evidencias previas de notificación. Solo un recibo
  confirmado aplica `CLOSED` o `CANCELLED`; una reversión deja el expediente `PAUSED` para revisión.

No se exige haber enviado todas las secuencias futuras del calendario. Cerrar detiene el ciclo
de nuevos avisos; las filas futuras pueden permanecer pendientes sin que eso signifique un nuevo
envío programado para un expediente cerrado. Lo que impide finalizar es el trabajo en curso o
incierto y las evidencias necesarias que ya se han generado, no cada fecha futura por alcanzar.

Sin blockchain activa, el estado terminal se aplica en la base. Repetir una solicitud de cierre ya
solicitado o terminado no crea una nueva operación. Otras transiciones incompatibles responden con
conflicto, como reanudar un expediente cerrado.

## 3.12. Ventanas de fallo y resultado observable

| Punto de interrupción | Qué puede estar guardado | Comportamiento esperado |
| --- | --- | --- |
| Antes de reclamar | `PENDING` | Otro ejecutor podrá reclamar cuando sea elegible. |
| Después de reclamar, antes de llamar | `SENDING` | Al vencer el umbral pasa a `DELIVERY_UNKNOWN`: la base no sabe hasta dónde llegó el proceso. |
| Proveedor rechaza con `429` conocido | Intento y `FAILED_RETRYABLE` | Esperar elegibilidad; reintentar solo ese canal si quedan intentos. |
| Proveedor acepta, pero se pierde su respuesta | `SENDING` o `DELIVERY_UNKNOWN` | No reenviar automáticamente. |
| Aceptación recibida, falla su escritura SQL | `SENDING` | Recuperar como incierto; no clasificar como rechazo del proveedor. |
| `SENT` guardado, cae antes de encolar evidencia | Canales finales, sin operación EVM | `completedBatches` permite crear posteriormente una sola intención. |
| Firma guardada, cae antes de difundir | `PREPARED`, bytes y hash | Consultar recibo y reutilizar exactamente los bytes. |
| Difusión aceptada, se pierde respuesta RPC | `SUBMITTED`, bytes y hash | Buscar recibo; no volver a enviar emails/SMS. |
| Transacción sigue sin minar | `SUBMITTED` | Conservar pendiente; no llamar `CONFIRMED` al hash. |
| Cierre confirmado en cadena, falla guardado SQL | Estado local todavía intermedio | Una consulta posterior del recibo permite volver a guardar la confirmación. |
| Cierre revierte | Evidencia y recibo de fallo | Operación `FAILED_FINAL`, expediente `PAUSED`. |

## 3.13. Garantías, límites y alternativas

Los tests demuestran reclamación concurrente de canales, deduplicación de la intención de evidencia,
persistencia antes de difundir, recuperación con los mismos bytes y conservación de resultados
inciertos. No demuestran que un proveedor externo entregue exactamente una vez, que el sistema
soporte cualquier volumen o que todos los workers estén libres de cualquier bloqueo posible.

El trabajo vive en PostgreSQL y el procesamiento ocurre en la aplicación Spring. No hay Kafka,
SQS, un motor de sagas ni una cola externa. Varias ejecuciones pueden coordinarse mediante la misma
base y sus bloqueos; eso no equivale a una validación de despliegue distribuido a gran escala.

Una cola externa podría desacoplar ritmos o aportar distribución del trabajo. Seguiría haciendo
falta deduplicar y decidir qué hacer tras una aceptación incierta: consumir el mismo mensaje dos
veces no vuelve idempotente por sí solo el POST a un proveedor. Un motor de sagas ayudaría a modelar
procesos largos, pero «compensar» un email ya enviado no es deshacerlo.

Son mejoras razonables para otro alcance: conciliación con estados del proveedor, callbacks
verificados, observabilidad de colas y antigüedad de trabajo, timeouts operativos de todos los
adaptadores, jitter y control de carga. El repositorio actual no implementa ese conjunto.
La justificación defendible de la solución actual es hacer explícita la incertidumbre con un
número manejable de componentes; no afirmar que otras tecnologías fueran innecesarias para siempre.

## 3.14. Preguntas de entrevista con respuestas razonadas

### 1. «¿Por qué no englobaste base, SES y blockchain en un solo `@Transactional`?»

Porque la transacción local no controla el efecto de SES ni el consenso de la red. Si el email se
acepta y PostgreSQL revierte después, el email no desaparece. El proyecto confirma una reclamación
antes del I/O, persiste resultados por separado y recupera las ventanas intermedias. Eso reduce
duplicados y evita mantener el bloqueo durante la llamada al proveedor; no crea atomicidad global.

### 2. «¿Tu solución garantiza exactamente una entrega?»

No. Evita reclamar dos veces el mismo canal elegible y no reenvía automáticamente resultados
inciertos. Un timeout deja `DELIVERY_UNKNOWN` porque no demuestra rechazo. Para prometer más harían
falta garantías y mecanismos del proveedor, además de conciliación de resultados. La aceptación
de un identificador tampoco demuestra entrega al destinatario.

### 3. «¿Cómo evitas que dos instancias envíen el mismo SMS?»

La decisión pasa por un `UPDATE` condicional en PostgreSQL y una reclamación con `attempt_id`.
Solo quien cambia una fila elegible a `SENDING` puede llamar al proveedor para ese intento. La
otra ejecución no puede reclamarla de nuevo. El bloqueo del expediente coordina además la
reclamación con los cambios de ciclo de vida. La prueba concurrente usa dos ejecuciones reales
del servicio y comprueba una llamada por canal.

### 4. «EMAIL está aceptado y SMS devuelve `429`: ¿reenvías todo?»

No. EMAIL permanece `SENT`; SMS queda `FAILED_RETRYABLE`, con fecha de próximo intento. Solo SMS
puede reclamarse de nuevo tras el backoff y antes de agotar cinco intentos. La secuencia aún no
genera evidencia mientras un canal siga sin terminar. Una vez terminados, se crea una sola operación
de registro si hubo al menos un canal aceptado.

### 5. «Si el SMS falla definitivamente, ¿se pierde el email aceptado?»

No. Se conserva el identificador de EMAIL y puede registrarse una evidencia de esa secuencia porque
todos los canales han terminado y hay un `SENT`. La secuencia agregada sigue mostrando fallo y no
incrementa el contador de completadas. Preservar evidencia parcial no equivale a declarar éxito total.

### 6. «¿Por qué no vuelves a firmar cuando no sabes si el nodo recibió la transacción?»

Porque una firma nueva con otro nonce produciría otra transacción que podría ejecutar de nuevo la
operación. El backend guarda bytes, hash y nonce antes de difundir, consulta el recibo y retransmite
los mismos bytes cuando procede. Un recibo pendiente conserva incertidumbre; no es una confirmación.
El reintento de blockchain no llama otra vez al proveedor sobre canales ya `SENT`.

### 7. «¿Puedo cerrar mientras llega una respuesta del proveedor?»

Si el canal está `SENDING` o `DELIVERY_UNKNOWN`, el cierre devuelve conflicto. Si no hay ese bloqueo
y solo queda evidencia on-chain pendiente, el cierre puede persistirse como `CLOSING` y esperar
su confirmación. Una pausa no cancela una llamada ya iniciada. Son tres comportamientos diferentes
que conviene ilustrar con una secuencia temporal, no resumir como «todo está bloqueado».

## 3.15. Ejercicios de estudio y soluciones

### Ejercicio 1 — interpretar una secuencia sin mirar el contador

En una base de demo dedicada, consulta únicamente metadatos de estado:

```sql
select case_file_id, sequence_number, channel, status, attempts,
       attempt_id, next_attempt_at, provider, provider_message_id
from case_file_notification_schedule
order by case_file_id, sequence_number, channel;
```

Para el caso de papel `EMAIL=SENT` y `SMS=FAILED_FINAL`, predice: estado del calendario, contador de
completadas, contador de pendientes y posibilidad de generar evidencia. Después localiza las
funciones `statusFor`, `completedNotifications` y `pendingNotifications` del mapper.

<details>
<summary>Solución</summary>

El calendario muestra `FAILED_FINAL`; las completadas y las pendientes de esa secuencia son cero.
Ambos canales son finales, y al menos uno fue aceptado, por lo que puede existir una operación de
evidencia. La consulta no debe mostrar información personal del destinatario; no hace falta leer
emails, teléfonos o contenido para entender la coordinación.

</details>

### Ejercicio 2 — comprobar el criterio de reintento

Sin activar proveedores externos, lee y, si ya tienes el entorno de pruebas preparado, ejecuta desde
`Backend/` las dos pruebas que distinguen rechazo conocido e incertidumbre:

```bash
mvn -Dtest=NotificationReliabilityTests#aRateLimitedSmsRetriesOnlyThatChannelAfterBackoff test
mvn -Dtest=NotificationReliabilityTests#unknownProviderAcceptanceIsNotAutomaticallyRetriedAndBlocksClosing test
```

Antes de mirar las aserciones, explica cuántas veces debe llamarse a cada canal y qué impediría
cerrar el expediente. Los tests emplean dobles de proveedor y blockchain; no hacen envíos reales.

<details>
<summary>Solución</summary>

Con `429`, EMAIL se acepta una vez y SMS se llama dos veces cuando el test adelanta su fecha de
elegibilidad. Repetir inmediatamente no salta el backoff. Con el timeout, EMAIL no se vuelve a
enviar; puede haber un SMS aceptado, pero la incertidumbre impide completar la evidencia del lote
y cerrar. No se debe resolver el ejercicio cambiando el estado de una base real mediante SQL.

</details>

### Ejercicio 3 — localizar el punto exacto de una caída

Dibuja en papel dos trabajadores que leen el mismo aviso. El primero confirma `SENDING`, llama
al proveedor y cae después de que este acepte; el segundo intenta reclamar y, después, se ejecuta
la recuperación por timeout. Indica qué hechos puede conocer cada uno y qué dato falta.

<details>
<summary>Solución</summary>

El segundo trabajador no puede reclamar `SENDING`; la reclamación condicional actualiza cero filas.
Después del umbral, la recuperación deja `DELIVERY_UNKNOWN`. Falta una aceptación fiable guardada
en la base, no necesariamente el envío externo. Una respuesta tardía con el mismo `attempt_id`
puede guardarse; una nueva llamada a ciegas arriesga duplicidad. La decisión exige conciliación,
no reinterpretar la ausencia de respuesta como rechazo.

</details>

## 3.16. Evidencia que conviene poder enseñar

[`NotificationReliabilityTests`](../../Backend/src/test/java/com/miscobros/casefile/NotificationReliabilityTests.java)
prueba aceptación parcial, backoff por canal, incertidumbre, reclamación concurrente y cierre
pendiente. [`BlockchainOutboxTests`](../../Backend/src/test/java/com/miscobros/blockchain/application/BlockchainOutboxTests.java)
prueba firma única ante concurrencia, nonces distintos, transacciones ambiente rechazadas,
configuración alterada y recibos fallidos/tardíos.

[`ExternalNotificationSenderTests`](../../Backend/src/test/java/com/miscobros/notification/application/ExternalNotificationSenderTests.java)
comprueba identificadores, privacidad del mensaje, clasificación de errores y un solo POST de Twilio.
[`AwsNotificationClientConfigTests`](../../Backend/src/test/java/com/miscobros/notification/config/AwsNotificationClientConfigTests.java)
comprueba que SES no reintenta internamente. La
[migración V6](../../Backend/src/main/resources/db/migration/V6__durable_delivery_and_blockchain_work.sql)
introduce columnas, restricciones e índices que hacen persistente esta coordinación.

Estas fuentes son el respaldo del capítulo. Una respuesta sólida de entrevista conecta el escenario
con un método, una condición SQL y una prueba concreta, y después expresa la limitación que permanece.
