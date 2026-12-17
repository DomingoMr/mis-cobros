# 7. Decisiones y alternativas

[Índice](../MANUAL_TECNICO.md) · [Guía de estudio](../GUIA_ESTUDIO_ENTREVISTAS.md)

Este capítulo sirve para contestar «¿por qué está hecho así?». Distingue el hecho observable
de la justificación que podemos construir hoy. No presenta como acta histórica una motivación
que el repositorio no registra. Una explicación defendible debe incluir el problema, el mecanismo,
su coste, una alternativa y cuándo cambiarías de criterio.

## D01. Un backend modular en un proceso

**Hecho.** Los paquetes de expediente, notificación, blockchain y seguridad se ejecutan juntos
en Spring Boot. Los workers programados pertenecen al mismo proceso que la API.

**Justificación.** Permite compartir transacciones y desarrollar el flujo completo sin desplegar
varios servicios ni gestionar un broker. Para un MVP, reduce infraestructura y permite comprobar
las reglas junto con los datos que necesitan. La separación por paquetes e interfaces deja puntos
de cambio sin exigir separación de procesos.

**Coste y alternativa.** API y workers comparten recursos y despliegue. Una operación lenta puede
afectar capacidad; varios módulos no equivalen a aislamiento de fallos. Separar workers sería
razonable con evidencia de contención o necesidades de escalado y despliegue independientes.
Exigiría revisar reclamaciones, configuración y coordinación entre instancias, no solo crear
contenedores. Fuente: [aplicación](../../Backend/src/main/java/com/miscobros/McFintechNotificacionesApplication.java)
y [servicio blockchain](../../Backend/src/main/java/com/miscobros/blockchain/application/BlockchainSubmissionService.java).

## D02. Java/Spring y SQL explícito con JDBC

**Hecho.** Spring proporciona MVC, inyección, seguridad, transacciones y scheduling. Las consultas
de negocio utilizan `NamedParameterJdbcTemplate`. El POM conserva el starter de JPA, pero no hay
un modelo de entidades y repositorios JPA implementando estos casos de uso.

**Encaje de Java/Spring.** El flujo necesita HTTP, validación, autorización, transacciones y
tareas programadas. Spring integra esas piezas, y el ecosistema Java incluye Web3j y los SDK
de SES y Twilio empleados aquí. Java aporta tipos y modelos explícitos para esas fronteras;
no hace automáticamente fiable la interacción externa. El coste incluye configuración,
arranque y operación de la JVM, además de aprender el comportamiento de proxies y transacciones.
Otro backend como FastAPI o NestJS podría resolver el dominio: la comparación debe valorar
experiencia del equipo, integraciones y operación, no afirmar que Java es siempre más rápido
o que la arquitectura solo se puede implementar con Spring.

**Justificación.** SQL explícito hace visibles los bloqueos, condiciones de reclamación e índices
que sostienen idempotencia y recuperación. Los parámetros nombrados separan datos de la estructura
SQL. Las transacciones Spring no necesitan que la persistencia se implemente con JPA.

**Coste y alternativa.** Hay que mantener SQL, mapeos y consultas relacionadas. El listado tiene
una consulta de resúmenes más consultas de calendario por expediente: un N+1 de JDBC. Cambiar a
JPA no lo corrige automáticamente. Primero mediría consultas y probaría una carga agrupada de
calendarios. También revisaría si el starter JPA aporta algo o se puede retirar con sus pruebas.
Fuente: [repositorio](../../Backend/src/main/java/com/miscobros/casefile/persistence/CaseFileRepository.java)
y [consultas](../../Backend/src/main/java/com/miscobros/casefile/application/CaseFileQueryService.java).

## D03. PostgreSQL y migraciones versionadas

**Hecho.** El modelo relacional conserva expedientes, versiones, calendario, intentos, auditoría,
idempotencia y operaciones. Flyway aplica V1–V7. Las restricciones únicas y la FK compuesta de
organización/idempotencia participan en las garantías; no todo se resuelve en Java.

**Justificación.** El alta debe confirmar o revertir conjuntamente varias escrituras. La base
proporciona una frontera de atomicidad local y arbitra carreras que dos comprobaciones previas
en memoria no pueden resolver. Las migraciones registran cómo evoluciona el esquema.

**Coste y alternativa.** También se heredan semántica de aislamiento, bloqueos y fallos de SQL.
No se deben editar checksums aplicados ni asumir que la base antigua de deudas es una versión
anterior compatible de notificaciones. Una base documental sería posible, pero habría que
replantear y verificar las mismas invariantes. V7 conserva datos antiguos en cuarentena en vez
de inventar su titularidad. Fuentes: [migraciones](../../Backend/src/main/resources/db/migration)
y [capítulo 2](02_BACKEND_Y_DATOS.md).

## D04. Idempotencia por organización y contenido exacto

**Hecho.** El alta exige una clave. La pareja organización/clave es única y se guarda con un hash
de la petición y el expediente. V2 delimita campos por longitud y conserva sus bytes exactos.
El caso histórico V1 incorpora una comparación adicional del contenido almacenado.

**Justificación.** El cliente puede repetir tras perder una respuesta sin saber si hubo commit.
La misma intención debe recuperar el resultado anterior; una intención distinta no puede
secuestrar esa clave. Delimitar por organización evita que una clave global mezcle usuarios de
organizaciones distintas. La comprobación de contenido impide reutilizar la clave para otra cosa.

**Coste y alternativa.** El cliente debe generar y reutilizar correctamente la clave. Los registros
persistidos necesitan una política de retención si crecen; esta implementación no ofrece una
purga completa. Un caché en memoria no sobrevive al reinicio ni arbitra varias instancias. Un UUID
nuevo en cada reintento tampoco soluciona la incertidumbre de la petición original. Fuente:
[creación y replay](../../Backend/src/main/java/com/miscobros/casefile/application/CaseFileCreationService.java).

## D05. Trabajo persistido antes de efectos externos

**Hecho.** El alta guarda una intención inicial en `outbox_events` y un trabajo en
`blockchain_transactions`. El procesamiento efectivo de las operaciones EVM utiliza esta segunda
tabla. Los intentos de canal también se reclaman antes de llamar al proveedor.

**Justificación.** Si el proceso cae después de confirmar el alta, existe información suficiente
para encontrar trabajo pendiente. La tabla activa describe qué intentamos, qué firmamos y qué
hemos podido verificar. El alta no depende de publicar correctamente un mensaje en otra plataforma
dentro de la misma transacción de datos.

**Coste y alternativa.** No es una transacción distribuida ni un bus de eventos implementado.
Hay que definir recuperación, estados, espera y concurrencia. Kafka, SQS u otra cola podrían
separar ejecución y aportar herramientas operativas, pero introducirían otra entrega que habría
que deduplicar. No eliminan por sí mismos la incertidumbre del proveedor externo. Fuente:
[trabajo blockchain](../../Backend/src/main/java/com/miscobros/blockchain/persistence/BlockchainWorkRepository.java)
y [trabajo de canal](../../Backend/src/main/java/com/miscobros/notification/persistence/NotificationWorkRepository.java).

## D06. Conservar un resultado desconocido

**Hecho.** Un rechazo conocido puede ser reintentable. Un timeout de proveedor puede quedar como
`DELIVERY_UNKNOWN`, sin un reenvío automático. El caso interrumpido en `SENDING` también necesita
recuperar su incertidumbre; una respuesta tardía del mismo intento puede aportar información.

**Justificación.** El proveedor pudo aceptar justo antes de perderse la respuesta. Repetir supondría
elegir un posible duplicado sin haberlo reconocido. Conservar el estado desconocido evita convertir
«no lo sé» en «no ocurrió». Por eso desactivar reintentos internos del SDK también importa: un
reintento oculto escaparía a la política de intentos de la aplicación.

**Coste y alternativa.** Hay casos que requieren intervención o reconciliación; no hay una solución
automática completa para cada proveedor. Una API externa con clave idempotente y consulta fiable
de estado permitiría otra estrategia, tras verificar sus condiciones reales. «Exactly once» no
es una garantía que se pueda atribuir a los emails por tener una tabla outbox. Fuente:
[adaptador](../../Backend/src/main/java/com/miscobros/notification/application/ExternalNotificationSender.java)
y [recuperación](03_ENTREGA_Y_RECUPERACION.md).

## D07. Persistir la transacción firmada, no solo la intención

**Hecho.** Se reservan nonce y metadatos y se guardan bytes firmados y hash antes de difundir.
La recuperación consulta el recibo y reutiliza esos mismos bytes. Un bloqueo en PostgreSQL y un
índice por cadena/firmante/nonce coordinan reservas de esta aplicación.

**Justificación.** Si la respuesta RPC desaparece, volver a firmar una operación nueva podría
producir otro hash u otro efecto. Los bytes persistidos identifican exactamente qué se quiso
difundir. Un recibo permite contrastar esa operación aunque se perdiera la respuesta original.

**Coste y alternativa.** Se conserva material sensible y hay una sección serializada de reserva.
El RPC de nonce/preparación ocurre dentro de esa transacción, lo que puede prolongar el bloqueo.
Una wallet usada por otro sistema queda fuera de esta coordinación. No hay un gestor completo
de reemplazo de comisiones ni cancelación de transacciones. Separar un firmante dedicado puede
ayudar, pero exige diseñar su propia idempotencia y disponibilidad. Fuente:
[preparación y difusión](../../Backend/src/main/java/com/miscobros/blockchain/application/BlockchainSubmissionService.java)
y [cliente EVM](../../Backend/src/main/java/com/miscobros/blockchain/application/Web3jNotificationEvidenceBlockchainClient.java).

## D08. Confirmar antes de finalizar

**Hecho.** `SUBMITTED` y `CONFIRMED` son distintos. Cierre y cancelación tienen estados intermedios
y solo se finalizan tras comprobar un recibo exitoso en bloque canónico con la profundidad configurada.

**Justificación.** Que un nodo conozca un hash no asegura que la EVM ejecutara la operación.
Presentar el cierre antes de verificarlo ocultaría reversiones y pendientes al usuario. Una reversión
del cierre conserva la incidencia y devuelve el expediente a `PAUSED` para revisión.

**Coste y alternativa.** El estado puede permanecer intermedio y necesita consulta/reconciliación.
La profundidad predeterminada de una confirmación no proporciona finalidad absoluta. Una política
de finalización más fuerte necesitaría adaptarse a la red y supervisar reorganizaciones posteriores,
que la implementación actual no resuelve exhaustivamente. Fuente:
[recibos](../../Backend/src/main/java/com/miscobros/blockchain/application/Web3jNotificationEvidenceBlockchainClient.java)
y [ciclo de vida](../../Backend/src/main/java/com/miscobros/casefile/application/CaseFileLifecycleService.java).

## D09. Compromisos con salt y datos privados fuera de la cadena

**Hecho.** Los expedientes nuevos usan un digest del contenido exacto y un salt aleatorio para
calcular el compromiso. El contrato recibe un record ID y un compromiso de 32 bytes. Salt y
contenido permanecen en la base. El hash de petición idempotente es otra operación diferente.

**Justificación.** El compromiso permite conservar una referencia criptográfica sin publicar el
contenido. El salt dificulta probar directamente contenidos previsibles contra un hash público.
La serialización versionada evita ambigüedades en los límites entre campos.

**Coste y alternativa.** Hay que conservar material y algoritmo para verificar después. Un hash
con salt no cifra la base ni demuestra que el contenido era verdadero. `keyId` no implica KMS
integrado. Si no hace falta una comprobación independiente en una cadena compartida, podrían
evaluarse registro firmado, auditoría y otros mecanismos con menor coste operativo. Primero
aclararía quién necesita verificar qué y contra qué amenaza. Fuente:
[compromisos](../../Backend/src/main/java/com/miscobros/commitment/application/Sha256CaseFileCommitmentService.java).

## D10. Un contrato pequeño y directamente desplegado

**Hecho.** El registro tiene roles de administración, operación y pausa. Guarda estado, compromiso,
versión y contador. No es un contrato de token ni utiliza Transparent Proxy o Diamond Pattern.

**Justificación.** El dominio requiere registrar operaciones, no emitir un activo. Limitar la
interfaz reduce la lógica que debe ejecutar y revisar el contrato. El control de operador mantiene
las escrituras en el firmante de la aplicación, sin pedir una wallet a cada usuario.

**Coste y alternativa.** El operador es una parte de confianza; el contrato no confirma que envió
un email ni que calculó honestamente el compromiso. Un despliegue directo no puede actualizar
su lógica mediante un proxy. Migrar un registro requiere decisiones sobre historia y reconciliación.
Un proxy ofrecería otras posibilidades a cambio de gobernanza, almacenamiento e inicialización
más complejos. Fuente: [contrato](../../Blockchain/contracts/NotificationEvidenceRegistry.sol).

## D11. JWT y organización verificada; autorización también en la API

**Hecho.** Se comprueban firma, emisor, audiencia, tiempo e identidad. El claim de organización
determina acceso e idempotencia. Los POST requieren lectura y escritura porque sus respuestas
contienen el detalle del expediente. Un ID ajeno responde `404`.

**Justificación.** Ni una cabecera libre ni un botón oculto acreditan pertenencia. El scope es
un permiso de acción y la titularidad es una comprobación sobre el recurso: hacen falta ambas.
Reutilizar un IdP evita implementar aquí contraseña, login y emisión de tokens.

**Coste y alternativa.** La pertenencia y los claims dependen de la configuración del emisor.
No se han implementado todos los problemas de revocación, roles de negocio o aislamiento físico.
El navegador usa memoria para el token y PKCE para el flujo del cliente público; esto limita
persistencia, no elimina el riesgo de XSS. Una sesión de servidor/BFF sería otra arquitectura,
con sus propias reglas de cookies, CSRF y operación. Fuente:
[seguridad](../../Backend/src/main/java/com/miscobros/security/config/SecurityConfig.java)
y [cliente de sesión](../../FrontEnd/src/auth/runtime.ts).

## D12. Demo explícita y pruebas en varias fronteras

**Hecho.** La demo exige loopback, proveedor mock y cadena local si activa blockchain. La CI
separa H2, PostgreSQL, frontend, contrato y dos recorridos HTTP. Estos últimos usan contrato y
firmas JWT reales dentro de una infraestructura desechable local.

**Justificación.** Una demo fácil de explorar no debe confundirse con un modo anónimo válido en
un despliegue público. H2 permite comprobaciones rápidas y PostgreSQL prueba la base real; el
contrato aislado y HTTP aportan evidencia en fronteras distintas. Ninguna de ellas cubre todas
las propiedades de las demás.

**Coste y alternativa.** Mock no prueba la operación del proveedor real; el fixture JWKS no prueba
el login completo contra un IdP. Cobertura de ramas no demuestra rendimiento, seguridad completa
o calidad del protocolo de negocio. Ampliaría pruebas según riesgos observados: concurrencia entre
instancias, carga, proveedores, navegador con IdP y reorganizaciones, no por aumentar un porcentaje.
Fuentes: [workflow](../../.github/workflows/ci.yml), [runner](../../scripts/ci-integration.py)
y [capítulo de pruebas](06_PRUEBAS_CONFIGURACION_Y_OPERACION.md).

## Cómo utilizar estas decisiones en una conversación

Responder primero al caso concreto, no al nombre de un patrón. Si te preguntan por qué no
utilizaste Kafka, empieza por qué trabajo necesitas conservar y quién lo recupera. Si te preguntan
por qué blockchain, empieza por qué dato externo se puede contrastar y quién confía en el operador.

Una respuesta incompleta enumera tecnologías. Una respuesta útil conecta una ventana de fallo
con una decisión, una prueba y un coste. Una respuesta madura también identifica el requisito
que haría preferible otra alternativa.

[Practicar con la guía de estudio y entrevistas](../GUIA_ESTUDIO_ENTREVISTAS.md).
