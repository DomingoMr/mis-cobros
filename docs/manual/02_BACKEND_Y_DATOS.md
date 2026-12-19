# 2. Backend, dominio y persistencia

[Índice del manual](../MANUAL_TECNICO.md) · [Referencia HTTP](../API.md) · [Arquitectura resumida](../ARQUITECTURA_APLICACION.md)

## Qué debes comprender al terminar

Debes poder seguir una petición desde el controlador hasta PostgreSQL, identificar qué
escrituras comparten una transacción y explicar qué impide crear dos expedientes cuando
llegan peticiones concurrentes. También debes distinguir las tablas de negocio de los
trabajos blockchain y describir las limitaciones reales del calendario y de las lecturas.

Este capítulo describe el código existente. Las alternativas se presentan como opciones de
diseño razonables, no como decisiones históricas documentadas por el autor original.

## 2.1. Qué arquitectura hay realmente

El backend es una aplicación Spring Boot desplegada como un único proceso Java. La API y
los trabajos programados comparten el mismo código y base de datos. No hay un microservicio
de notificaciones, otro de blockchain ni un broker de mensajes independiente.

El punto de entrada es
[`McFintechNotificacionesApplication`](../../Backend/src/main/java/com/miscobros/McFintechNotificacionesApplication.java):

- `@SpringBootApplication` activa el arranque y descubrimiento de componentes.
- `@ConfigurationPropertiesScan` permite registrar objetos de configuración tipados.
- `@EnableScheduling` habilita los métodos programados de los trabajadores.

Los paquetes separan responsabilidades, pero no crean procesos ni fronteras de red:

| Paquete | Responsabilidad concreta |
| --- | --- |
| `casefile.api` | Rutas HTTP, DTO de entrada/salida y traducción de errores de aplicación. |
| `casefile.application` | Casos de uso, calendario, creación, consulta, transición y PDF. |
| `casefile.domain` | Enumeraciones de estado del expediente y de su registro blockchain. |
| `casefile.persistence` | SQL, lectura de filas y estructuras que representan resultados. |
| `notification` | Adaptadores de entrega e intentos persistidos por canal. |
| `blockchain` | Preparación, difusión, recibos y recuperación de operaciones EVM. |
| `commitment` | Serialización y cálculo de hashes/compromisos. |
| `security` | Identidad, permisos, propiedad y restricciones de la demo. |

La estructura corresponde a un **monolito organizado por funcionalidades y capas**. Llamarlo
«arquitectura hexagonal estricta» exigiría matices: por ejemplo, el servicio de creación
recibe directamente un DTO del paquete API y los servicios usan clases concretas de
persistencia. Hay interfaces útiles para blockchain y proveedores, pero no una separación
total del dominio respecto a Spring o al transporte.

La ventaja práctica de un proceso es que una transacción puede guardar expediente,
calendario e intención de trabajo en la misma base. La contrapartida es compartir recursos
y ciclo de despliegue. Extraer microservicios introduciría coordinación y operación
adicionales; no eliminaría por sí sola el problema de los fallos externos.

## 2.2. Spring e inyección: quién construye los objetos

Spring registra controladores, servicios, componentes y repositorios mediante anotaciones.
Las dependencias se reciben por constructor. Por ejemplo, `CaseFileCreationService` necesita
el calculador de compromisos, el generador de calendario, el repositorio, el mapper y el
gestor de transacciones. El servicio no los crea con `new` dentro de cada petición.

Esto hace visibles las dependencias y permite sustituir colaboradores en pruebas. No
convierte automáticamente el servicio en stateless ni en seguro ante concurrencia: esa
seguridad depende también de no guardar estado de una petición en campos compartidos y de
las restricciones/transacciones de PostgreSQL.

Un singleton de Spring significa una instancia administrada por contexto, no una única
ejecución a la vez. Dos peticiones pueden entrar simultáneamente al mismo servicio. Por eso
un simple `if` Java no resuelve la idempotencia concurrente.

## 2.3. DTO, payload, filas y respuestas: cuatro formas del mismo caso

| Forma | Clase | Para qué sirve |
| --- | --- | --- |
| Entrada HTTP | [`CreateCaseFileRequest`](../../Backend/src/main/java/com/miscobros/casefile/api/CreateCaseFileRequest.java) | Contrato JSON agrupado y validación de campos. |
| Datos de aplicación | [`CaseFilePayload`](../../Backend/src/main/java/com/miscobros/casefile/application/CaseFilePayload.java) | Valores aplanados usados para persistencia, calendario y hashes. |
| Resultado de SQL | [`CaseFileRecord`](../../Backend/src/main/java/com/miscobros/casefile/persistence/CaseFileRecord.java), [`CaseFileDetailRecord`](../../Backend/src/main/java/com/miscobros/casefile/persistence/CaseFileDetailRecord.java) | Datos extraídos de consultas concretas. |
| Salida HTTP | [`CreateCaseFileResponse`](../../Backend/src/main/java/com/miscobros/casefile/api/CreateCaseFileResponse.java), [`CaseFileDetailResponse`](../../Backend/src/main/java/com/miscobros/casefile/api/CaseFileDetailResponse.java) | Solo la información que se quiere exponer al cliente. |

Los `record` Java agrupan datos con componentes finales, constructor y métodos de acceso.
No son entidades JPA por llamarse `Record`. Tampoco hacen inmutable en profundidad cualquier
objeto mutable que contengan; aquí se utilizan principalmente como portadores de valores.

El JSON de alta tiene `caseFile`, `recipient`, `sender`, `communication` y
`evidenceNoticeAccepted`. El mapper
[`CaseFileApplicationMapper`](../../Backend/src/main/java/com/miscobros/casefile/application/CaseFileApplicationMapper.java)
copia esos campos a un `CaseFilePayload`; no decide autorización, no genera el calendario
y no llama al nodo blockchain.

La separación permite cambiar el formato de respuesta sin exponer todo lo almacenado. Por
ejemplo, el backend necesita los bytes firmados para recuperar una transacción, pero el DTO
de transacción enviado al navegador no incluye esos bytes ni la clave del relayer.

### Validación en más de un nivel

`@Valid` activa la validación del cuerpo y de los bloques anidados. `@NotBlank`, `@Size`,
`@Email`, `@NotNull` y `@AssertTrue` establecen restricciones sintácticas y de tamaño. El aviso
de evidencia debe ser aceptado. La fecha no puede superar el horizonte de 366 días.

El servicio vuelve a comprobar la fecha porque también puede ser invocado sin pasar por HTTP.
La base añade garantías estructurales como `NOT NULL`, claves únicas y el `CHECK` que exige
la aceptación del aviso. Son defensas complementarias: validar un DTO no sustituye una
restricción de base y una restricción de base no produce por sí sola un buen contrato HTTP.

En el contrato de entrada, `priority` tiene validaciones de texto y longitud, no un enum Java ni
una restricción SQL que admita exclusivamente tres prioridades. Los valores habituales de
la interfaz no deben confundirse con una regla exhaustiva del backend.

## 2.4. La persistencia usa JDBC, aunque el POM incluya JPA

El [`pom.xml`](../../Backend/pom.xml) contiene el starter de JPA y configuración de Hibernate.
Sin embargo, la persistencia de esta aplicación usa `NamedParameterJdbcTemplate` y SQL
explícito. No hay clases `@Entity`, repositorios `JpaRepository` ni relaciones ORM del modelo
de expedientes. La dependencia de Hibernate en el POM no implica que las entidades y sus
asociaciones del dominio se persistan mediante un ORM.

En [`CaseFileRepository`](../../Backend/src/main/java/com/miscobros/casefile/persistence/CaseFileRepository.java):

```sql
select idempotency_key, request_hash, case_file_id, request_hash_version
from idempotency_records
where organization_id = :organizationId and idempotency_key = :key
```

Los nombres `:organizationId` y `:key` son parámetros enlazados, no valores concatenados en
la sentencia. Spring se encarga de la mecánica JDBC y traduce errores SQL a su jerarquía de
excepciones. El código mantiene la responsabilidad sobre la consulta y el mapeo de cada fila.

JDBC hace explícitos `FOR UPDATE`, actualizaciones condicionales y consultas de trabajos.
A cambio, exige mantener SQL y mappers manuales. Usar JPA sería una alternativa para ciertos
modelos, pero no eliminaría la necesidad de pensar en transacciones, índices y concurrencia.
El starter/configuración JPA presentes sin entidades son una oportunidad de simplificación,
no una característica de persistencia que deba anunciarse como implementada.

La opción `spring.jpa.hibernate.ddl-auto: validate` tampoco sustituye aquí las pruebas del
esquema JDBC: Hibernate no dispone de entidades mapeadas contra las que contrastar todas
estas tablas y columnas. Flyway comprueba su historial y checksums; las pruebas PostgreSQL
que ejecutan el SQL real aportan otra garantía distinta. No son tres formas equivalentes
de validar todo el modelo.

## 2.5. Modelo relacional y restricciones

La fuente de verdad del esquema son las
[migraciones Flyway](../../Backend/src/main/resources/db/migration), no un diagrama generado
de entidades. El siguiente diagrama representa un subconjunto de claves foráneas reales:

```mermaid
erDiagram
    case_files ||--o{ case_file_versions : versions
    case_files ||--o{ case_file_notification_schedule : channels
    case_files ||--o{ blockchain_transactions : operations
    case_files ||--o{ idempotency_records : scoped_keys
```

`blockchain_transactions.notification_schedule_id` también puede referenciar una fila del
calendario; no se muestra para mantener legible el diagrama. Las flechas no representan
llamadas de red ni garantizan que la aplicación exponga edición de todos esos datos.

| Tabla | Contenido y garantías relevantes |
| --- | --- |
| `case_files` | Datos del expediente/remitente/destinatario/comunicación, organización, estados, compromiso actual y `onchain_record_id` único. |
| `case_file_versions` | Digest, salt y metadatos de compromiso. FK al expediente y unicidad `(case_file_id, version)`. El alta inserta versión 1. |
| `case_file_notification_schedule` | Una fila por expediente, secuencia y canal. Unicidad `(case_file_id, sequence_number, channel)` y secuencia positiva. Incluye intentos y resultado del proveedor. |
| `blockchain_transactions` | Una fila de trabajo por operación; estado, cadena, contrato, emisor, hash, bytes firmados, nonce, próximo intento y recibo. |
| `idempotency_records` | Clave primaria `(organization_id, idempotency_key)`, hash/versionado de solicitud y referencia al expediente de la misma organización. |
| `outbox_events` | Evento del alta e información de seguimiento. `aggregate_id` es una referencia lógica, no una FK declarada. |
| `audit_log` | Acción, actor, agregado, detalles y fecha. `aggregate_id` tampoco tiene FK declarada. |
| `application_locks` | Fila `blockchain-relayer` usada como punto de bloqueo para reservar nonces. No es una tabla de usuarios. |
| `app_schema_version` | Marca de baseline propia creada en V1; no sustituye al historial que administra Flyway. |

V7 define además la unicidad `(id, organization_id)` en `case_files` y una FK compuesta desde
idempotencia. Evita asociar una clave de la organización A con un expediente de B. No hay una
tabla de organizaciones ni un sistema de alta de usuarios en estas migraciones: la identidad
de organización llega del token validado.

### No confundir las dos clases de «versión»

`case_file_versions.version` y `current_version` pertenecen al modelo de compromisos del
expediente. `request_hash_version` identifica cómo se calcula el hash de idempotencia.
`commitment_schema_version` identifica el esquema del compromiso. Una migración Flyway V7
es otra dimensión: modifica la estructura de la base, no la versión de un expediente.

La API actual no permite editar el contenido de un expediente. Existe infraestructura de
versiones y el contrato admite actualizaciones, pero no debe deducirse un historial completo
de ediciones del usuario ni una API `PUT/PATCH` que no está implementada.

Tampoco debe asumirse que `current_version` de la base sigue todas las versiones on-chain:
el alta inserta la versión 1 y el flujo de cierre/cancelación no inserta otra fila de
`case_file_versions` ni actualiza ese contador. El contrato sí incrementa su versión en esas
operaciones. Hay que distinguir el esquema preparado para versiones del historial que la
aplicación efectivamente mantiene.

### Restricciones del trabajo blockchain

V6 incorpora una `operation_key` única, la unicidad de `(chain_id, from_address, tx_nonce)`
y checks para que unos bytes firmados tengan hash y nonce asociados, y el nonce no sea negativo.
La clave de operación se construye con acción, ID y, cuando existe, secuencia. Así dos canales
del mismo aviso no necesitan dos registros blockchain de la misma operación lógica.

`outbox_events` no es una cola Kafka ni un consumidor independiente. La recuperación efectiva
de blockchain consulta `blockchain_transactions`; el evento de alta se conserva y refleja
su avance. Es importante reconocer esta convivencia en vez de atribuir al proyecto un bus
de eventos genérico que no existe.

## 2.6. Alta: qué ocurre antes y después del commit

Lee juntos el
[`controlador`](../../Backend/src/main/java/com/miscobros/casefile/api/CaseFileController.java)
y el
[`servicio de creación`](../../Backend/src/main/java/com/miscobros/casefile/application/CaseFileCreationService.java).
El controlador no está anotado como una única gran transacción HTTP.

1. Seguridad valida acceso e identidad. Spring deserializa y valida el DTO.
2. El servicio comprueba la clave —no vacía y hasta 120 caracteres—, transforma el payload,
   valida la fecha y exige una identidad de organización.
3. Abre un `TransactionTemplate` con propagación `REQUIRES_NEW`.
4. Busca la clave dentro de la organización. Si existe, valida el contenido y devuelve replay.
5. Si es nueva, calcula hash, UUID, compromiso y calendario; no llama a SES/Twilio ni difunde
   una transacción blockchain dentro de este callback de creación.
6. Inserta expediente, versión 1, filas EMAIL/SMS, intención blockchain, evento outbox,
   auditoría y clave idempotente. Todas esas escrituras comparten la transacción.
7. El callback termina y Spring completa el commit. Solo entonces vuelve al controlador.
8. Si era un alta nueva, el controlador pide procesar la creación blockchain. Después relee
   el registro para devolver el estado disponible en ese momento.
9. Responde `201` con `Location`, tanto para un alta como para su repetición idempotente.

```mermaid
sequenceDiagram
    participant HTTP as Controlador
    participant S as Servicio de creación
    participant DB as PostgreSQL
    participant B as Servicio blockchain
    HTTP->>S: Payload, clave e identidad
    S->>DB: Transacción: expediente y trabajo pendiente
    DB-->>S: Commit
    S-->>HTTP: Resultado y created
    opt Alta nueva
      HTTP->>B: Procesar creación persistida
    end
    HTTP->>DB: Releer respuesta actual
    HTTP-->>HTTP: HTTP 201
```

Si una inserción del callback falla, se revierten sus escrituras: no debe quedar un expediente
huérfano sin su calendario o clave. Si el fallo ocurre después del commit al contactar con
el nodo, la intención permanece y puede recuperarla el trabajador. La transacción local no
abarca PostgreSQL, el RPC y el proveedor como una operación atómica distribuida.

La preparación de nonces tiene su propio límite transaccional y puede consultar RPC bajo un
bloqueo de base. Por tanto, la frase precisa es «el alta y su intención se confirman antes de
difundir», no «ninguna llamada RPC ocurre nunca dentro de una transacción».

### Por qué `REQUIRES_NEW` y por qué tiene coste

El `TransactionTemplate` delimita de forma explícita los bloques que deben confirmar o revertir.
`REQUIRES_NEW` usa una transacción física independiente; si hubiera una exterior, se suspende.
Eso permite salir del intento fallido antes de hacer la lectura de recuperación. También
acopla el servicio a Spring y puede necesitar otra conexión cuando se anida en una transacción
exterior. No conviene convertirlo en una regla universal para todo método de la aplicación.

El servicio de ciclo de vida incluso rechaza ser invocado dentro de una transacción ya activa.
Evita que alguien envuelva por accidente toda la transición y el procesamiento externo en una
transacción más grande. El tamaño del pool y la duración de bloqueos siguen importando.

## 2.7. Idempotencia: consistencia bajo peticiones concurrentes

Idempotencia significa que repetir la misma operación lógica no crea otro efecto de negocio.
No significa que todas sus respuestas HTTP sean byte a byte idénticas: el estado blockchain
puede haber avanzado cuando se recupera el expediente existente.

Ejemplo: dos POST con clave `demo-42`, organización A y el mismo contenido deben devolver
el mismo UUID. Otra organización puede usar `demo-42` para su propio expediente. Cambiar el
contenido manteniendo organización y clave produce `409`.

El flujo «consultar y, si no existe, insertar» tiene una carrera: dos peticiones pueden leer
ausencia antes de que cualquiera inserte. La garantía final es la clave primaria compuesta
en PostgreSQL, no la primera consulta ni un bloqueo Java que solo cubriría un proceso.

| Momento | Petición A | Petición B |
| --- | --- | --- |
| Lectura | No encuentra la clave | Tampoco la encuentra |
| Escritura | Inserta su expediente y clave | Intenta insertar su propio conjunto |
| Resolución | Confirma | La restricción única provoca `DuplicateKeyException` |
| Recuperación | Devuelve su expediente | Tras rollback, abre otra transacción y lee el expediente ganador |

La excepción se captura fuera de `transactions.execute(...)`. Es un detalle esencial:
intentar la consulta de recuperación dentro del mismo intento SQL fallido no es una forma
válida de continuar el flujo normal en PostgreSQL. El rollback tiene que ocurrir antes.
Si no aparece un registro idempotente ganador, la excepción original se propaga: no se
ocultan como replay todas las violaciones de unicidad posibles.

Para solicitudes V1 se mantiene el hash histórico y se comprueba además el contenido exacto
almacenado con el algoritmo V2. Esto evita aceptar colisiones del formato antiguo sin
reescribir compromisos o claves previas. Los casos de delimitadores y espacios tienen pruebas.

Pruebas que debes saber localizar:
[`CaseFileCreationServiceTests`](../../Backend/src/test/java/com/miscobros/casefile/application/CaseFileCreationServiceTests.java),
en particular las peticiones concurrentes iguales/distintas y los replays V1.

## 2.8. Calendario: reglas concretas y casos que sorprenden

La lógica está en
[`NotificationScheduleGenerator`](../../Backend/src/main/java/com/miscobros/casefile/application/NotificationScheduleGenerator.java)
y [`SchedulePolicy`](../../Backend/src/main/java/com/miscobros/casefile/application/SchedulePolicy.java).
«Días hábiles» significa exclusivamente lunes a viernes; no consulta festivos nacionales,
autonómicos, locales ni vacaciones. Usa `LocalDate`, no una hora programada por aviso.

- El primer aviso ordinario se calcula sumando tres días de lunes a viernes a la creación.
- Los siguientes repiten ese intervalo mientras no superen el vencimiento.
- Si el primer intervalo ya supera el vencimiento, crea un aviso en el vencimiento.
- Si el vencimiento es hoy o pasado, crea un único aviso hoy.
- La fecha no puede estar a más de 366 días y la generación tiene un tope de 100 secuencias.
- Cada secuencia genera dos filas persistidas, EMAIL y SMS. Que un canal esté deshabilitado
  no evita esa fila: posteriormente se clasifica como `SKIPPED`.

Ejemplo fijo para razonar, independiente del reloj actual: creación el viernes 9 de enero
de 2026 y vencimiento el viernes 16. Lunes 12, martes 13 y miércoles 14 son los tres días;
el primer aviso queda el 14. El siguiente caería el lunes 19 y ya no entra. El algoritmo
no añade otro aviso el 16 por el mero hecho de ser el vencimiento.

Si ese viernes 9 el vencimiento fuera el sábado 10, el primer intervalo no cabría y el
fallback situaría el único aviso el sábado 10. Esto muestra por qué no es correcto prometer
«todas las fechas caen siempre en días hábiles». El filtro L–V está en la suma de intervalos.

La creación toma `LocalDate.now()` de Java y las consultas de vencidos usan `current_date`
en la base. Un despliegue debe alinear sus zonas de tiempo. Inyectar un `Clock`, distinguir
fecha de negocio de instante UTC y añadir un calendario de festivos serían mejoras posibles,
no capacidades ya implementadas. Las pruebas actuales fijan fechas en los casos del generador
o usan el reloj del proceso para límites relativos.

Consulta [`SchedulePolicyTests`](../../Backend/src/test/java/com/miscobros/casefile/application/SchedulePolicyTests.java)
para el horizonte inclusivo, vencimiento pasado y fecha ausente.

## 2.9. Consultas, mapeo y costes que conviene reconocer

La lista filtra `organization_id`, ordena por `created_at desc, id desc` y utiliza
`LIMIT/OFFSET`. La API permite 1–200 resultados y offset 0–10000. No devuelve total ni un
sobre de paginación. El segundo criterio proporciona desempate cuando coinciden fechas.

Después de obtener N resúmenes, `CaseFileQueryService` consulta el calendario de cada uno:
hay una consulta inicial más N consultas de calendario. Es un **N+1 explícito con JDBC**,
no un problema de lazy loading de Hibernate. Para 100 resultados son hasta 101 consultas
en esa operación. El detalle hace consultas separadas para expediente, calendario y transacciones.

Una mejora sería cargar calendarios por lote para los IDs de la página y agruparlos en memoria,
o calcular los contadores con una agregación SQL. No hay que afirmar que esos cambios ya estén.
Para offsets grandes también puede evaluarse paginación por cursor usando fecha e ID.

`@Transactional(readOnly = true)` delimita las consultas y expresa intención de lectura.
No se configura un aislamiento superior para obtener una fotografía única de todas ellas.
En PostgreSQL el valor habitual `READ COMMITTED` permite que dos sentencias vean commits
distintos. Un contador puede reflejar un momento ligeramente posterior al resumen; una
respuesta no es por ello una lectura atómica del estado completo de todos los sistemas.

Las consultas por UUID del repositorio no filtran todas por organización. La protección HTTP
se realiza previamente con `CaseFileAccess.requireOwned`, mientras el listado sí incorpora
el filtro SQL. Los workers necesitan consultas internas sin identidad HTTP. Al crear nuevas
rutas debe mantenerse esa comprobación: la base no tiene una política RLS por organización.

### Por qué los contadores no son una suma simple de filas

`CaseFileResponseMapper` agrupa EMAIL/SMS por secuencia y fecha para presentar un aviso.
Una secuencia puede tener canales con resultados distintos. El mapper prioriza resultado
incierto, envío en curso y fallo final antes de calcular estados agregados o `PARTIAL`.

Una secuencia completa exige al menos un `SENT`, ningún `FAILED_FINAL` y todos los canales
en estado final. `SENT + SKIPPED` puede contar como completada; `SENT + FAILED_FINAL` no.
El registro blockchain de evidencia sigue otra condición: puede existir si al menos un canal
fue aceptado y los demás terminaron. No deduzcas un contador de entrega a partir del número
de transacciones on-chain.

## 2.10. Ciclo de vida y bloqueos

[`CaseFileLifecycleService`](../../Backend/src/main/java/com/miscobros/casefile/application/CaseFileLifecycleService.java)
lee el estado con `SELECT ... FOR UPDATE`, dentro de una transacción. Ese bloqueo serializa
transiciones competidoras sobre la misma fila. No bloquea todas las filas de expedientes ni
mantiene la base bloqueada durante todo el HTTP por el simple hecho de usar `FOR UPDATE`.

| Acción | Estado de partida admitido | Resultado solicitado |
| --- | --- | --- |
| `pause` | `ACTIVE` | `PAUSED` |
| `resume` | `PAUSED` | `ACTIVE` |
| `close` | `ACTIVE` o `PAUSED` | `CLOSING` con blockchain; `CLOSED` sin ella |
| `cancel` | `ACTIVE` o `PAUSED` | `CANCELLING` con blockchain; `CANCELLED` sin ella |

Repetir un destino ya alcanzado, o su solicitud terminal ya pendiente, no crea otra operación.
Una transición incompatible produce `409`. No puede reanudarse un expediente cerrado/cancelado.

Para cerrar/cancelar se comprueba que no haya `SENDING` o `DELIVERY_UNKNOWN`. Con blockchain
habilitada se exige el alta confirmada y ausencia de evidencia de avisos fallida definitivamente.
Se encola la evidencia terminada que falte y la operación terminal; se guarda el estado
intermedio y auditoría. El procesamiento blockchain ocurre después de confirmar esa intención.

Cerrar no significa «se ha guardado `CLOSED` y luego veremos si llega a la cadena». El trabajador
finaliza tras confirmar el recibo. Una reversión o un fallo previo que impida finalizar puede
dejar el expediente en `PAUSED` para revisión. Sin blockchain, el estado final es solo local.
La pausa del expediente tampoco equivale a ejecutar `pause()` del contrato.

Pruebas de referencia:
[`CaseFileLifecycleServiceTests`](../../Backend/src/test/java/com/miscobros/casefile/application/CaseFileLifecycleServiceTests.java)
y [`NotificationReliabilityTests`](../../Backend/src/test/java/com/miscobros/casefile/NotificationReliabilityTests.java).

## 2.11. PDF: cómo se genera y qué representa

[`CaseFilePdfService`](../../Backend/src/main/java/com/miscobros/casefile/application/CaseFilePdfService.java)
consulta el detalle y construye un PDF en memoria. Incluye datos del expediente, destinatario,
emisor, comunicación, calendario y transacciones. El controlador lo devuelve como adjunto;
la autorización por organización se comprueba antes de generarlo.

No utiliza PDFBox ni iText. El escritor interno produce PDF 1.4 con objetos de catálogo,
páginas, fuente Helvetica, streams de texto, offsets y tabla `xref`. La maquetación distribuye
líneas y abre otra página cuando no queda altura. Escapa barras invertidas y paréntesis para
que el texto no rompa las cadenas de las instrucciones PDF.

La simplificación tiene costes: normaliza a ASCII, elimina diacríticos y sustituye caracteres
no representables. Por tanto, pierde acentos y Unicode; tampoco conserva exactamente el
formato original del contenido. Una palabra más larga que el límite de ajuste no se divide
automáticamente. Una biblioteca PDF con fuentes Unicode y maquetación más completa sería
una alternativa si el informe necesitara fidelidad tipográfica, accesibilidad o más formatos.

El beneficio del escritor actual es evitar otra dependencia para un informe de texto simple;
el coste es mantener y comprobar un formato de documento por cuenta propia. Las pruebas
actuales verifican etiquetas y separación de estados, no una certificación completa del formato.
Consulta [`CaseFilePdfServiceTests`](../../Backend/src/test/java/com/miscobros/casefile/application/CaseFilePdfServiceTests.java).

El resultado es un informe del estado leído de las tablas. No carga documentos externos,
no incorpora firma electrónica, no demuestra lectura del destinatario y no transforma su
normalización de texto en el payload protegido por el compromiso. Mostrar un hash y un estado
no convierte el PDF en una prueba criptográfica autónoma ni en un acuse de recepción.

## 2.12. Migraciones: cambiar estructura sin inventar historial

| Migración | Cambio principal |
| --- | --- |
| V1 | Baseline y marca `app_schema_version`. |
| V2 | Expedientes, versiones, transacciones blockchain, outbox, auditoría e idempotencia. |
| V3 | Calendario por secuencia/canal y sus restricciones. |
| V4 | Asociación de operación blockchain con calendario y secuencia. |
| V5 | Metadatos de aceptación del proveedor. |
| V6 | Intentos durables, operación única, bytes/nonce/recibo y compatibilidad histórica. |
| V7 | Organización, cuarentena histórica e idempotencia delimitada por organización. |

V6 convierte antiguos `SENT` blockchain en `SUBMITTED` cuando hay hash: no fabrica un recibo
confirmado. Operaciones históricas que no se pueden reconstruir de forma segura quedan para
reconciliación. V7 asigna `legacy-unassigned` a los expedientes existentes y reconstruye la
clave primaria/FK de idempotencia manteniendo sus referencias. No atribuye automáticamente
datos antiguos a la primera organización que accede.

Flyway valida el historial de migraciones aplicado. Cambiar una migración ya utilizada puede
romper sus checksums. Una nueva modificación de esquema debe añadirse después de V7 y probarse
con datos representativos; restaurar una copia de seguridad no es lo mismo que tener un
script automático de rollback para toda migración.

El desarrollo utiliza la base `mcfintech_notificaciones`. La base `miscobros` tiene un esquema
incompatible: sus datos necesitan un plan de migración explícito. Los escenarios V5/V6/V7 aquí
descritos pertenecen al esquema de notificaciones y no cubren la conversión de esa otra base.

## 2.13. Preguntas frecuentes y análisis de casos

### 1. ¿Por qué no basta con buscar primero la clave idempotente?

Porque dos peticiones pueden consultar antes de que ninguna escriba. La restricción única
compuesta decide el ganador. La perdedora revierte todas sus inserciones y, desde otra
transacción, compara el payload con el registro confirmado. Si difiere, responde conflicto.
Una comprobación local o un `synchronized` no cubrirían varias instancias de la aplicación.

### 2. ¿Por qué usar SQL si aparece JPA en el stack?

La implementación efectiva usa JDBC con SQL parametrizado. Esto permite ver claramente las
restricciones, actualizaciones condicionales y bloqueos. El starter JPA sigue presente, pero
no justifica hablar de entidades ORM o lazy loading. Podría simplificarse esa dependencia;
un cambio de herramienta no sustituiría las garantías de concurrencia diseñadas en la base.

### 3. ¿Qué significa que la creación sea transaccional?

Que sus escrituras de negocio e intención de trabajo se confirman o revierten juntas en
PostgreSQL. No hace atómica la interacción posterior con email/SMS o blockchain. Por eso
se conservan estados e intenciones recuperables antes de externalizar los efectos.

### 4. ¿Qué problema de rendimiento ves en el listado?

La consulta de resumen va seguida de una consulta de calendario por expediente. Es N+1 y
puede crecer con el tamaño de página. Propondría medir y cargar los calendarios de la página
por lote, o agregar contadores en SQL. No cambiaría a JPA suponiendo que desaparecerá el coste.

### 5. ¿El calendario respeta los días hábiles legales de una administración?

No. Solo excluye sábados y domingos al sumar intervalos; no conoce festivos y puede utilizar
un vencimiento de fin de semana en el fallback. Para un calendario administrativo real haría
falta definir jurisdicción, festivos, zona horaria y reglas de cómputo, y añadir pruebas para
esas reglas. La implementación actual es un calendario operativo simplificado.

## 2.14. Ejercicios de comprensión

Los casos relacionan condiciones iniciales con los resultados esperados. Las consultas propuestas
son de lectura y deben usarse exclusivamente en la demo con datos ficticios, no en una base de clientes.

### Ejercicio A — reconstruir una creación persistida

Después de crear un expediente en la [demo](../DEMO.md), localiza su organización, versión,
secuencias/canales, operación de alta y clave de replay. Estas consultas no exponen el salt
ni el contenido personal del expediente:

```sql
BEGIN READ ONLY;
SELECT id, organization_id, status, blockchain_status, current_version
FROM case_files ORDER BY created_at DESC LIMIT 5;
SELECT case_file_id, version, commitment_schema_version
FROM case_file_versions ORDER BY created_at DESC LIMIT 5;
SELECT case_file_id, sequence_number, channel, status
FROM case_file_notification_schedule ORDER BY created_at DESC LIMIT 20;
SELECT case_file_id, action, status, operation_key
FROM blockchain_transactions ORDER BY created_at DESC LIMIT 10;
SELECT organization_id, idempotency_key, case_file_id, request_hash_version
FROM idempotency_records ORDER BY created_at DESC LIMIT 5;
ROLLBACK;
```

**Solución esperada:** la misma creación debe relacionarse por UUID en las tablas. La versión
inicial es 1, hay dos filas por secuencia y una operación `CREATE_CASE_FILE`. Si repites el
POST con la misma clave y payload, no aparece otro expediente ni otro calendario. `ROLLBACK`
solo cierra esta transacción de lectura: no borra el expediente creado previamente por HTTP.

### Ejercicio B — predecir fechas sin ejecutar servicios

Creación: viernes 9 de enero de 2026. Calcula el calendario para vencimientos los días 9, 10,
16 y 20. Explica qué ocurriría con un vencimiento situado 367 días después de la creación.

**Solución:** día 9: un aviso el 9; día 10: un aviso el 10; día 16: un aviso el 14; día 20:
avisos el 14 y el 19. El horizonte de 367 días se rechaza antes de crear filas. El día 10
demuestra que el fallback no transforma automáticamente un vencimiento de fin de semana.

### Ejercicio C — recorrer la carrera de idempotencia en una prueba existente

Lee `concurrentDifferentRequestsReturnAConflictWithoutCommittingAnExtraCaseFile` en
[`CaseFileCreationServiceTests`](../../Backend/src/test/java/com/miscobros/casefile/application/CaseFileCreationServiceTests.java).
Antes de ejecutar nada, marca dónde terminan el intento perdedor y la lectura de recuperación.
Predice cuántos expedientes deben quedar y por qué la excepción no puede capturarse dentro
del callback para seguir consultando normalmente en él.

**Solución:** queda un expediente y la perdedora obtiene conflicto al comparar contenido.
La restricción única falla dentro del intento SQL; el catch exterior se ejecuta después del
rollback y el segundo `transactions.execute` abre el contexto válido para leer al ganador.
La prueba usa el perfil de test; ejecutarla requiere las mismas condiciones que las otras
pruebas backend, sin proveedores reales. No pruebes la carrera alterando una base compartida.

## Fuentes para profundizar

El código y las pruebas enlazados son la referencia del comportamiento de este proyecto.
Para los conceptos generales se han consultado fuentes oficiales:

- [Spring: acceso JDBC y parámetros con nombre](https://docs.spring.io/spring-framework/reference/data-access/jdbc/core.html).
- [Spring: gestión programática con TransactionTemplate](https://docs.spring.io/spring-framework/reference/7.0/data-access/transaction/programmatic.html).
- [Spring: propagación transaccional](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/tx-propagation.html).
- [PostgreSQL 18: aislamiento de transacciones](https://www.postgresql.org/docs/18/transaction-iso.html).

Esas referencias explican la herramienta; no demuestran que estén implementadas alternativas
como RLS, microservicios, un ORM de entidades o aislamiento `REPEATABLE READ` en esta aplicación.
