# 1. Visión completa y recorrido de un expediente

[Índice del manual](../MANUAL_TECNICO.md) · [Siguiente: backend y datos](02_BACKEND_Y_DATOS.md)

## 1.1 El problema que resuelve

Una entidad necesita preparar una comunicación para una persona o empresa, fijar un plazo,
organizar avisos y conservar una trazabilidad de las operaciones realizadas. Una lista de emails
enviados no basta para coordinar el estado del expediente, los distintos canales y sus registros.
Tampoco basta un contrato inteligente: no conoce por sí mismo el expediente ni lo que hizo un
proveedor de correo o SMS.

La aplicación reúne esas responsabilidades en un backend Java. PostgreSQL conserva los datos y
el progreso del trabajo; los adaptadores solicitan envíos; un contrato EVM registra compromisos y
operaciones declaradas por el firmante. React permite preparar y consultar los expedientes.

Una explicación breve, sin convertir el proyecto en una promesa jurídica:

> Es una plataforma de gestión de comunicaciones que conserva por separado el estado del
> expediente, la aceptación de los proveedores y la confirmación de los registros blockchain.
> La parte difícil es recuperarse de fallos entre esos sistemas sin repetir ciegamente lo que
> puede haberse completado.

El alcance está en los [endpoints](../API.md) y el
[contrato](../../Blockchain/contracts/NotificationEvidenceRegistry.sol). No hay en este recorrido
un portal de destinatario, acuses de lectura, firma electrónica de documentos, subida de adjuntos,
facturación o un servidor de identidad propio.

## 1.2 Los conceptos del dominio

| Concepto | Qué representa aquí |
| --- | --- |
| Expediente | Unidad de trabajo con número, clasificación, responsable, destinatario y comunicación. |
| Comunicación | Título, contenido, plantilla, prioridad y vencimiento declarados al crear el expediente. |
| Secuencia de aviso | Una posición del calendario; puede tener un intento por EMAIL y otro por SMS. |
| Canal | Medio de entrega. Una aceptación EMAIL no determina el resultado SMS. |
| Operación blockchain | Trabajo persistido para crear, registrar un aviso, cerrar o cancelar en el contrato. |
| Organización | Ámbito de acceso procedente de la identidad verificada, no de un campo elegido por el cliente. |
| Compromiso | Valor calculado sobre el contenido y un salt para registrarlo sin publicar ese contenido. |
| Evidencia PDF | Informe del estado y datos de la aplicación en el momento de solicitarlo. |

Un número de expediente no es el UUID interno, el UUID no es el `recordId` del contrato y
ninguno de esos identificadores es el hash de una transacción. Mantener esos nombres separados
evita mezclar reglas de negocio, persistencia e infraestructura.

## 1.3 Componentes y tecnologías en su lugar

| Componente | Tecnología y función | Lo que no se debe deducir de su presencia |
| --- | --- | --- |
| API y servicios | Java 21 y Spring Boot: HTTP, inyección, validación, transacciones y tareas programadas. | No son microservicios desplegados por separado ni una aplicación WebFlux. |
| Persistencia | PostgreSQL, SQL con `NamedParameterJdbcTemplate` y Flyway. | El starter JPA del POM no convierte los repositorios en entidades o repositorios Hibernate. |
| Integración EVM | Web3j prepara, firma, difunde y consulta transacciones por JSON-RPC. | No opera una wallet en el navegador ni sustituye un nodo blockchain. |
| Registro | Solidity y OpenZeppelin: datos del contrato, roles y pausa global. | No implementa tokens ERC-20/ERC-721 ni un proxy actualizable. |
| Interfaz | React, TypeScript, Router, TanStack Query y `oidc-client-ts`. | Ocultar una acción no sustituye la autorización del backend. |
| Proveedores | Mock, Amazon SES y Twilio detrás de un contrato de aplicación. | Una respuesta aceptada no es confirmación de recepción por la persona. |
| Verificación | JUnit/Mockito, H2/PostgreSQL, Vitest, Hardhat y GitHub Actions. | Tests verdes no demuestran carga de producción ni ausencia de vulnerabilidades. |

Los módulos Java están dentro del mismo proceso. El frontend, PostgreSQL, el RPC y los proveedores
son componentes externos a ese proceso. «Worker» significa aquí un servicio programado del
backend, no un contenedor o consumidor de una cola externa dedicado.

## 1.4 Tres estados independientes

La pregunta «¿está enviado?» es ambigua. Antes de contestar, concretar qué dimensión se consulta:

| Dimensión | Ejemplo | Cómo interpretarlo |
| --- | --- | --- |
| Expediente | `ACTIVE`, `PAUSED`, `CLOSING`, `CLOSED` | Lo que la aplicación permite hacer con el expediente. |
| Canal del proveedor | `SENDING`, `SENT`, `DELIVERY_UNKNOWN` | Lo que sabemos del intento de entrega de un canal. |
| Operación blockchain | `PREPARED`, `SUBMITTED`, `CONFIRMED` | Lo que sabemos de la transacción asociada a una operación. |

Es coherente tener un expediente activo, EMAIL aceptado y su registro blockchain pendiente.
También puede existir una operación confirmada para una secuencia con un canal aceptado y otro
fallido definitivamente: el resultado agregado del calendario no tiene por qué ser «completado».
Los capítulos [3](03_ENTREGA_Y_RECUPERACION.md) y [4](04_BLOCKCHAIN_Y_CRIPTOGRAFIA.md) desarrollan
esas combinaciones y sus contadores.

Un matiz del JSON evita una confusión frecuente: `case_files.blockchain_status` y el mirror
de alta en outbox reflejan la operación **CREATE_CASE_FILE**, no un resumen de todas las
transacciones posteriores. Para saber cómo va un aviso o un cierre hay que consultar
`blockchainTransactions` y el estado de ciclo de vida. La creación puede seguir `CONFIRMED`
mientras el expediente está `CLOSING` o una operación posterior ha fallado.

## 1.5 Seguir el alta de un expediente

Usaremos como ejemplo `DEMO-001`, una comunicación ficticia con EMAIL/SMS habilitados y fecha
de respuesta dentro de catorce días. No supone una persona real ni un envío externo.

**Paso 1: identidad y acceso.** El navegador obtiene la sesión del proveedor OIDC en un despliegue
autenticado y envía el access token. La API valida la identidad y los permisos. En la demo local,
una configuración explícita asigna la identidad `demo-local` sin crear un proveedor de login.

**Paso 2: petición.** `POST /api/v1/case-files` recibe los bloques expediente, destinatario, emisor,
comunicación y aceptación del aviso, además de `Idempotency-Key`. El controlador valida el DTO;
el servicio vuelve a comprobar reglas necesarias antes de persistir. La organización procede de
la identidad, no del JSON.

**Paso 3: alta o repetición.** El servicio busca la pareja organización/clave. Si ya existe con
el mismo contenido, recupera el expediente; si difiere, responde conflicto. Si no existe, genera
UUID, hashes, salt y calendario. La restricción única de la base resuelve también la carrera
entre dos peticiones que no encontraron aún la clave.

**Paso 4: transacción de datos.** Se guardan expediente, versión de contenido, filas del calendario,
trabajo blockchain, intención outbox, auditoría e idempotencia. Ese conjunto se confirma o revierte
como una unidad local. Si una petición pierde la carrera por la clave, la relectura ocurre después
del rollback y dentro de otra transacción.

**Paso 5: intento blockchain.** Después del commit, el controlador puede intentar procesar el alta.
El trabajo ya existe aunque el intento se interrumpa. La preparación reserva el nonce y guarda
los bytes firmados; la difusión ocurre después de confirmarlos en base de datos. El worker
programado puede recuperar lo pendiente. La reserva de nonce incluye consultas RPC mientras
mantiene su transacción de preparación: no todo RPC del sistema está fuera de una transacción.

**Paso 6: respuesta.** `201` significa que el expediente quedó persistido. La respuesta refleja el
estado blockchain disponible en ese momento; no promete que se haya minado. Un replay idempotente
también devuelve `201`, con el mismo expediente y su estado actualizado.

Puntos de lectura:
[controlador](../../Backend/src/main/java/com/miscobros/casefile/api/CaseFileController.java),
[creación](../../Backend/src/main/java/com/miscobros/casefile/application/CaseFileCreationService.java),
[repositorio](../../Backend/src/main/java/com/miscobros/casefile/persistence/CaseFileRepository.java)
y [procesamiento blockchain](../../Backend/src/main/java/com/miscobros/blockchain/application/BlockchainSubmissionService.java).

## 1.6 Seguir un aviso

Una secuencia puede corresponder a dos filas, una por canal. Antes de llamar al proveedor se
reclama y persiste el intento. Después se guarda su resultado. El trabajo no depende de que una
petición HTTP mantenga abierta una transacción durante todo el envío.

Cuando los canales de una secuencia han terminado y al menos uno fue aceptado, se puede encolar
una operación de registro de aviso. No se repite EMAIL solo porque el RPC haya fallado al registrar
ese aviso. Si la respuesta del proveedor es incierta, se conserva esa incertidumbre en vez de
deducir que hay que enviar otra vez.

El calendario automático usa intervalos de tres días de lunes a viernes; no consulta festivos.
El primer aviso no tiene por qué ser el día del alta. El envío manual de demo puede adelantar una
secuencia: no comprueba su fecha programada de la misma manera que la selección automática.

Fuentes: [programación](../../Backend/src/main/java/com/miscobros/casefile/application/NotificationScheduleGenerator.java),
[entrega](../../Backend/src/main/java/com/miscobros/casefile/application/NotificationSimulationService.java)
y [trabajo por canal](../../Backend/src/main/java/com/miscobros/notification/persistence/NotificationWorkRepository.java).

## 1.7 Seguir el cierre

Con blockchain habilitada, cerrar no consiste únicamente en cambiar un booleano. El backend
comprueba trabajos que puedan impedir finalizar, solicita `CLOSING`, persiste una operación y
solo aplica `CLOSED` al confirmar el recibo correspondiente. Si revierte, conserva la incidencia
y deja el expediente suspendido para revisión. Cancelar sigue su propia acción equivalente.

El contrato incrementa su versión al cerrar o cancelar. Eso no crea una nueva versión de contenido
en PostgreSQL: la implementación utiliza el compromiso actual al encolar la finalización.
Pausar el expediente en la aplicación tampoco equivale a `pause()` del contrato, que es global.

Fuente: [ciclo de vida](../../Backend/src/main/java/com/miscobros/casefile/application/CaseFileLifecycleService.java)
y [contrato](../../Blockchain/contracts/NotificationEvidenceRegistry.sol).

### Tabla de referencia para reconstruir el recorrido

Las filas A siguen un camino sin incidencias. Las filas B muestran una **variante alternativa**
del envío, no pasos que deban intercalarse antes de cerrar A. Sirven para corregir tu dibujo
separando lo que sabe la aplicación de lo que pudo ocurrir fuera.

| Escena | API / aplicación | PostgreSQL | Proveedor | EVM |
| --- | --- | --- | --- | --- |
| A1. Alta confirmada localmente | Existe expediente; HTTP aún puede estar procesando la acción EVM. | Alta, calendario, idempotencia e intención confirmados juntos. | Sin envío. | El commit SQL no acredita aún creación en el contrato. |
| A2. Preparación y difusión | Intenta registrar el alta; puede responder con estado todavía pendiente. | Nonce, hash y bytes firmados guardados antes de difundir. | Sin envío. | Puede estar en mempool o minada; hay que consultar recibo. |
| A3. Alta EVM confirmada | Ya se pueden intentar avisos si el resto de condiciones lo permite. | Trabajo de creación `CONFIRMED`. | Sin envío aún. | Recibo exitoso, bloque y profundidad verificados. |
| A4. Aviso aceptado | El canal tiene un resultado conocido. | Intento reclamado antes de enviar y resultado `SENT` después. | Aceptó; no demuestra lectura. | Su registro de aviso puede seguir pendiente. |
| A5. Aviso registrado | El detalle permite contrastar su operación. | Trabajo `REGISTER_NOTIFICATION` confirmado. | No se vuelve a enviar por confirmar la cadena. | Contador del contrato incrementado. |
| A6. Cierre | Solicita `CLOSING`; al confirmar, pasa a `CLOSED`. | Trabajo de cierre persistido; el contenido no adquiere por ello otra versión en la base. | Sin efecto nuevo de entrega. | `closeCaseFile` confirmado incrementa la versión del contrato. |
| B1. Se pierde la respuesta de proveedor | No puede asegurar que no hubo aceptación. | Conserva intento y resultado incierto según su recuperación. | Pudo aceptar aunque Java no recibiera confirmación. | No hay un recibo que resuelva la aceptación del proveedor. |
| B2. Se intenta cerrar con aceptación incierta | Bloquea finalización para revisar la incertidumbre. | El estado no se convierte ficticiamente en entrega resuelta. | Requiere información fiable adicional. | Confirmar otra transacción no crea un acuse de ese envío. |

## 1.8 Un mapa para leer sin perderse

| Si necesitas entender… | Abrir primero | Después comprobar |
| --- | --- | --- |
| Qué acepta la API | `CreateCaseFileRequest`, `CaseFileController` | [API](../API.md) y pruebas de controlador. |
| Qué se confirma conjuntamente | `CaseFileCreationService` | `CaseFileRepository` y migraciones. |
| Qué significa «procesado» | `CaseFileResponseMapper` | Estados por canal y pruebas de fiabilidad. |
| Qué se firma y confirma | `BlockchainSubmissionService` | `Web3jNotificationEvidenceBlockchainClient` y pruebas RPC. |
| Quién puede consultar | `SecurityConfig`, `CaseFileAccess` | Pruebas de organización y seguridad. |
| Qué muestra el navegador | `App`, `auth/runtime`, cliente HTTP | Pruebas frontend y contexto de seguridad. |
| Qué contiene el PDF | `CaseFilePdfService` | Datos del detalle y pruebas PDF. |

Las rutas completas se encuentran en cada capítulo. No memorizar solo el nombre de una clase:
debes poder describir sus entradas, sus escrituras y qué sucede si falla.

## 1.9 Cinco preguntas para comprobar el mapa

**¿Por qué una respuesta HTTP correcta no implica una transacción confirmada?** Porque el alta
de datos y el procesamiento EVM son operaciones diferentes. La primera puede terminar antes de
que el nodo acepte o mine la segunda. La API expone el estado de cada una.

**¿Por qué no se introduce el destinatario en el contrato?** Porque el registro puede operar con
un identificador y compromiso. La aplicación conserva el contenido necesario para gestionar el
expediente sin publicarlo permanentemente en la cadena. Esto reduce exposición; no garantiza
anonimato frente a correlación o acceso a la base.

**¿Un PDF con un hash garantiza que se notificó correctamente a la persona?** No. Refleja la
información registrada por el sistema. La aceptación del proveedor, la firma del operador y la
lectura por el destinatario son hechos diferentes.

**¿Por qué puede ser útil una base de datos si ya existe blockchain?** Porque expedientes,
organizaciones, calendarios, consultas e intentos recuperables necesitan persistencia operativa.
El contrato no almacena todo ese modelo ni ejecuta los envíos.

**¿Qué distingue un resultado incierto de un fallo conocido?** En el incierto no puedes asegurar
que el efecto externo no ocurrió. Reintentar de la misma manera ambos casos puede duplicar ese
efecto. La política depende de qué se haya persistido y qué puede comprobar cada integración.

## 1.10 Ejercicio de reconstrucción

Sin consultar el capítulo, dibujar tres columnas: PostgreSQL, proveedor y blockchain. Colocar en
ellas: UUID, email, salt, `SENT`, nonce reservado, compromiso, recibo y contador de avisos. Después
marcar qué datos viajan entre sistemas y cuáles permanecen privados.

**Solución esperada:** PostgreSQL conserva todos los datos operativos y privados citados, además
de los resultados de integración. El proveedor recibe el destino y el mensaje; devuelve su
identificador/resultado. La cadena recibe el record ID, compromiso y transacciones del operador,
y conserva sus propios estados y contador. Un email, salt o UUID en claro no forma parte del
payload del contrato. El nonce y el recibo pertenecen a la integración EVM; la base conserva
su reserva y los metadatos necesarios para recuperar y comprobar el trabajo.

[Continuar con backend y datos](02_BACKEND_Y_DATOS.md).
