# 6. Pruebas, configuración y operación

Este capítulo explica cómo construir, configurar y comprobar la aplicación, qué demuestra la
CI y qué trabajo sigue siendo necesario para operarla fuera de la demo. Documenta la preparación
del entorno, las evidencias de funcionamiento y el alcance de cada comprobación.

La referencia de ejecución es [CI.md](../CI.md); el recorrido con la interfaz y las peticiones
HTTP está en [DEMO.md](../DEMO.md). Aquí se explica el motivo de esas instrucciones. Los ejemplos
no requieren proveedores reales ni credenciales externas.

## 6.1. Distinguir lenguaje, framework, biblioteca y herramienta

| Pieza | Papel concreto en este proyecto | Fuente de la versión |
| --- | --- | --- |
| Java 21 | Lenguaje y JVM del backend; ejecuta API, reglas, acceso SQL y workers. | [POM](../../Backend/pom.xml), [`.tool-versions`](../../.tool-versions). |
| Spring Boot 4.0.10 | Configuración y arranque de la aplicación; starters, servidor embebido y gestión de dependencias. | POM, padre `spring-boot-starter-parent`. |
| Spring Framework / MVC | Contenedor de componentes, inyección, transacciones, scheduling y tratamiento de peticiones HTTP. | Dependencias gestionadas por Boot. |
| Tomcat 11.0.30 | Servidor HTTP embebido del backend servlet. | Override explícito en el POM. |
| PostgreSQL 18 | Base persistente del entorno local y de una variante de pruebas. | Archivos Compose y servicios de CI. |
| Flyway | Aplica y registra migraciones SQL V1–V7. | Starter y dependencia PostgreSQL del POM. |
| Web3j 5.0.2 | Biblioteca Java para codificar y firmar operaciones EVM y hablar con el RPC. | POM. |
| AWS SDK 2.25.70 / Twilio 12.1.1 | Adaptadores de entrega EMAIL/SMS, cuando se selecciona proveedor real. | POM. |
| Mockito 5.20.0 | Sustituciones controladas de colaboradores en pruebas Java. | POM. |
| JUnit Jupiter 6.0.3 / H2 2.4.240 | Motor/API de pruebas Java y base en memoria para una variante de la suite. | Dependencias gestionadas por el BOM de Boot 4.0.10. |
| Node 22.24.0 | Runtime de las herramientas frontend y blockchain; no es el runtime del backend Java. | [`.nvmrc`](../../.nvmrc). |
| React 19.2.6 / Vite 7.3.8 | Interfaz por componentes y herramientas de desarrollo/build. | [Lockfile frontend](../../FrontEnd/package-lock.json). |
| TypeScript 5.9.3 | Comprobación estática en frontend y scripts/pruebas blockchain. | Ambos lockfiles. |
| Hardhat 2.30.0 / Solidity 0.8.24 | Entorno de compilación, ejecución EVM local y pruebas del contrato. | [Lockfile](../../Blockchain/package-lock.json) y [configuración](../../Blockchain/hardhat.config.ts). |
| OpenZeppelin Contracts 5.6.1 | Implementaciones utilizadas por los controles de acceso y pausa del contrato. | Lockfile blockchain. |

Las versiones anteriores describen esta revisión, no una recomendación de actualizar a lo último.
`package.json` permite rangos como `^19.2.4`, mientras que el lockfile identifica la versión
resuelta, aquí `19.2.6`. Por eso se usa `npm ci`: instala el árbol del lockfile y comprueba su
consistencia con el manifiesto. Tener un lockfile no fija el sistema operativo ni todos los
servicios externos; la imagen `postgres:18` permite que cambie su versión menor.

**Spring no es sinónimo de Spring Boot.** Spring proporciona mecanismos como inyección de
dependencias y transacciones; Boot facilita ensamblarlos con configuración coherente y arranque
ejecutable. La clase [principal](../../Backend/src/main/java/com/miscobros/McFintechNotificacionesApplication.java)
activa `@SpringBootApplication`, `@ConfigurationPropertiesScan` y `@EnableScheduling`.
Eso explica por qué se descubren servicios/configuraciones y por qué se ejecutan tareas programadas.

La inyección por constructor hace explícitos los colaboradores de cada servicio. En pruebas se
puede suministrar un colaborador controlado sin levantar un proveedor externo. No significa
que cualquier prueba con un mock sea automáticamente una buena prueba: sus aserciones deben
comprobar una regla o un efecto observable, no repetir la implementación.

Los `record` Java usados como DTO/modelos ofrecen campos finales, constructor y acceso por
componentes. Esa inmutabilidad es superficial: un componente que contenga una colección mutable
no se convierte en inmutable por estar dentro de un `record`. Java 21 tampoco implica que se
hayan activado virtual threads; esta aplicación no configura esa característica.

## 6.2. Construcción: qué ejecuta cada comando

Maven tiene fases de un ciclo de vida. Ejecutar una fase incluye las fases anteriores de ese
ciclo, con los goals que tengan asociados. En este proyecto:

| Comando en `Backend/` | Resultado que se busca |
| --- | --- |
| `mvn test` | Compilar código y pruebas y ejecutar la suite detectada por Surefire. |
| `mvn package` | Lo anterior y producir el JAR; Boot lo reempaqueta como aplicación ejecutable. |
| `mvn verify` | Llegar hasta verificación, pasando por test y package. Es el comando de backend/H2 en CI. |
| `mvn spring-boot:run` | Ejecutar la aplicación mediante el plugin de Boot durante desarrollo. |

No hay un plugin Failsafe configurado para que `verify` arranque por sí solo PostgreSQL, Hardhat
o proveedores. El flujo de integración completo lo orquesta otro proceso. Por tanto, decir
«`mvn verify` prueba todo el sistema» sería incorrecto.

El POM configura el agente Java de Mockito en `argLine` de Surefire. El mock maker inline
necesita instrumentación de bytecode; cargar el agente al arrancar la JVM de pruebas evita
depender de que la biblioteca se adjunte dinámicamente después. La ruta utiliza
`${settings.localRepository}` y la versión declarada, sin fijar el directorio personal de un
desarrollador. No es un agente del backend en producción ni una configuración de observabilidad.

Los manifiestos npm separan compilación, tipos, lint y pruebas. TypeScript detecta determinados
errores estáticos; ESLint/Solhint y Prettier revisan otras reglas. Ninguno demuestra por sí solo
que el flujo de negocio funcione. Un build correcto tampoco acredita que exista un IdP válido
o que el proveedor vaya a aceptar un mensaje.

El contrato se prueba también mediante `coverage:ci`. Esa herramienta instrumenta la ejecución
para medir qué código se recorre. Después el script hace una compilación normal: los artefactos
instrumentados de cobertura no son los que se quieren utilizar para un despliegue ordinario.

## 6.3. Configuración: no hay un único archivo que mande siempre

El punto de partida es [application.yml](../../Backend/src/main/resources/application.yml).
Las propiedades específicas de perfiles lo complementan o sustituyen. Además intervienen
variables de entorno, propiedades Java y argumentos de línea de comandos. En los casos ordinarios
de este proyecto, los argumentos `--propiedad=valor` tienen prioridad sobre propiedades Java,
estas sobre variables de entorno y estas sobre los datos de configuración de archivo. Las
propiedades específicas de pruebas tienen reglas adicionales: no conviene extrapolar una sola
tabla a cualquier contexto de Spring.

Ejemplo real: `${NOTIFICATION_PROVIDER:mock}` consulta la variable si está definida; de lo
contrario utiliza `mock`. No se debe confundir ese nombre auxiliar con el nombre canónico de
la propiedad Spring `miscobros.notifications.delivery.provider`. Un perfil puede sustituir
el valor o la expresión que había en el archivo base.

La importación `optional:file:.env[.properties]` es explícita. Spring interpreta ese archivo
como Java Properties y la ruta depende del directorio desde el que se ha lanzado el proceso.
Arrancar en `Backend/` y arrancar desde la raíz no busca el mismo `.env`. No es una carga
automática de cualquier fichero dotenv ni una lectura de `.env.example`.

Para aislar la demo/CI se redefine `SPRING_CONFIG_IMPORT` —o su propiedad equivalente— hacia
una ubicación opcional inexistente. Así un `.env` habitual no cambia silenciosamente el
proveedor o la base de las pruebas. No se recomienda resolver un conflicto de configuración
imprimiendo todos los secretos o habilitando públicamente endpoints de configuración.

### Perfiles y modos son cosas distintas

Un **perfil** selecciona configuración Spring; `SECURITY_MODE` determina el modo de acceso.
El perfil `hardhat` selecciona la integración local blockchain, no es un sistema de login.

| Configuración | Acceso y dependencias esperados | Matiz que hay que recordar |
| --- | --- | --- |
| Sin perfiles especiales | Modo `jwt` por defecto; base y emisor/audiencia deben configurarse. Blockchain está desactivada por defecto. | No hay un modo demo de respaldo si la configuración JWT falla. |
| `local` | Demo explícita, API en `127.0.0.1`, base de desarrollo y proveedor mock. | Activa el envío programado por defecto; la demo guiada lo desactiva expresamente. |
| `local,hardhat` | Demo anterior más RPC `127.0.0.1:8545`, chain ID `31337` y cuenta de desarrollo. | El contrato debe existir en la cadena actual. Reiniciar Hardhat pierde su estado. |
| `test` | H2 en memoria, modo demo, proveedor mock, manual habilitado y limitador desactivado. | Algunas clases de pruebas sobreescriben este modo para comprobar JWT real con claves de prueba. |

La guarda de demo exige condiciones compatibles con loopback y mock. La configuración de un
perfil no debe presentarse como una forma de abrir el sistema sin autenticación en otra red.
Detalles de acceso en el [capítulo de identidad](05_IDENTIDAD_SEGURIDAD_Y_FRONTEND.md).

**Desactivar el envío programado no detiene toda recuperación.** `NOTIFICATION_SIMULATION_ENABLED=false`
impide que el planificador de entrega llame al proveedor. La recuperación de intentos/evidencia
sigue ejecutándose y no envía mensajes; el worker blockchain tiene su propio interruptor.
Los métodos están en [NotificationSimulationService](../../Backend/src/main/java/com/miscobros/casefile/application/NotificationSimulationService.java)
y [BlockchainSubmissionService](../../Backend/src/main/java/com/miscobros/blockchain/application/BlockchainSubmissionService.java).

### Variables que cambian el comportamiento

| Grupo | Variables principales | Efecto o precaución |
| --- | --- | --- |
| Persistencia | `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | Seleccionar la base de notificaciones; el esquema de la base `miscobros` es incompatible. |
| Acceso | `SECURITY_MODE`, `OIDC_ISSUER_URI`, `OIDC_AUDIENCE`, `CORS_ALLOWED_ORIGINS` | Identidad, audiencia esperada y orígenes exactos del navegador. |
| Canales | `NOTIFICATION_PROVIDER`, `NOTIFICATION_ENABLED_CHANNELS`, `NOTIFICATION_EMAIL_ENABLED`, `NOTIFICATION_SMS_ENABLED` | `aws` selecciona SES y Twilio; solo `mock` simula la entrega. |
| Disparadores | `NOTIFICATION_MANUAL_ENABLED`, `NOTIFICATION_SIMULATION_ENABLED` | Control manual y ejecución de nuevos envíos programados, independientes entre sí. |
| Blockchain | `BLOCKCHAIN_ENABLED`, `BLOCKCHAIN_CHAIN_ID`, `BLOCKCHAIN_RPC_URL`, `BLOCKCHAIN_NOTIFICATION_REGISTRY_ADDRESS` | Activación y selección de red/contrato; una dirección válida no garantiza código desplegado. |
| Firmante | `BLOCKCHAIN_RELAYER_FROM_ADDRESS`, `BLOCKCHAIN_RELAYER_PRIVATE_KEY`, `BLOCKCHAIN_GAS_LIMIT` | Deben corresponder a la red y a una cuenta autorizada; no se entregan al navegador. |
| Confirmación | `BLOCKCHAIN_CONFIRMATIONS`, `BLOCKCHAIN_WORKER_ENABLED`, `BLOCKCHAIN_WORKER_DELAY_MS` | Profundidad, recuperación y periodicidad del worker. |
| Pruebas PostgreSQL | `CI_DATABASE_URL`, `CI_DATABASE_USERNAME`, `CI_DATABASE_PASSWORD` | Solo el comando de la suite PostgreSQL; no son las variables de arranque normal. |
| Runner | `PGHOST`, `PGPORT`, `PGUSER`, `PGPASSWORD` | Conexión del cliente `psql` que crea/retira bases de integración. |

Hay parámetros presentes en YAML que no gobiernan todas las consultas. Por ejemplo,
`miscobros.notifications.simulation.batch-size: 50` no se inyecta como un límite configurable
de los lotes actuales: las consultas relevantes utilizan límites fijados en código. Antes de
proponer tuning hay que seguir el valor hasta su consumidor, no limitarse a verlo en un YAML.

`KMS_KEY_ID` y las propiedades Stripe heredadas tampoco acreditan integraciones KMS o facturación
implementadas. El salt y los datos sensibles de aplicación no tienen cifrado propio por el hecho
de existir una propiedad con nombre KMS.

En frontend, `VITE_*` se incorpora al código público del navegador; no debe contener secretos.
Vite tiene su propia selección de archivos de entorno: para cambiar la demo durante desarrollo
se usa `.env.development.local`, que supera la selección pública de `.env.development`.
La configuración existente del proceso puede sobreescribirla. El build de producción usa OIDC
por defecto y necesita valores de su entorno de compilación. Véase [Frontend](../../FrontEnd/README.md).

Hardhat usa la biblioteca `dotenv` en su configuración. Sus archivos `.env` son otro mecanismo,
independiente de Spring y Vite. Copiar literalmente `Blockchain/.env.example` no prepara una
demo: contiene direcciones y claves placeholder no válidas para ejecutar los scripts.

## 6.4. Bases, puertos y migraciones

| Recorrido | PostgreSQL visto desde el host | Base inicial |
| --- | --- | --- |
| Demo manual, [Compose de desarrollo](../../infra/docker-compose.yml) | `127.0.0.1:5433` | `mcfintech_notificaciones` |
| Runner local, [Compose de validación](../../infra/compose.validation.yml) | `127.0.0.1:15433` | `notificaciones_validation`; el runner crea otras dos bases nuevas. |
| Job de pruebas PostgreSQL en GitHub | `127.0.0.1:5432` | `notificaciones_ci_tests` del contenedor efímero. |
| Job de integración en GitHub | `127.0.0.1:5432` | `postgres` como base de administración; dos bases de nombre único por ejecución. |

La base inicial del servicio de validación no es donde el runner guarda sus expedientes: crea
dos bases con sufijo aleatorio, una para demo y otra para JWT. La cuenta debe poder crearlas.
Las contraseñas declaradas por estos Compose/servicios son de desarrollo desechable y no deben
convertirse en credenciales de un despliegue externo.

Otros puertos del runner: API demo `8080`, frontend `5173`, Hardhat `8545`, API JWT `18080`
y fixture JWKS `18081`. Vite preview utiliza `4173`; CORS y redirects deben corresponder al
origen real si se usa ese build con autenticación. `localhost` y `127.0.0.1` son orígenes
distintos para el navegador, aunque ambos apunten a loopback.

Los volúmenes PostgreSQL 18 se montan en `/var/lib/postgresql`. La imagen ubica los datos de
esa versión bajo `/var/lib/postgresql/18/docker`; las imágenes anteriores tenían otra disposición.
Cambiar solamente el tag de un contenedor con datos no hace una migración de versión mayor.
Además, los scripts del entrypoint inicializan un directorio de datos vacío: modificar después
`POSTGRES_DB` no convierte un volumen existente en una base nueva.

Flyway aplica las migraciones versionadas y mantiene su historial/checksum. Cambiar una
migración aplicada puede impedir el arranque: una evolución nueva necesita otra migración.
Las migraciones V1–V5 inicializan el esquema de notificaciones; no convierten el esquema
incompatible de la base `miscobros`. Para trasladar sus datos hace falta un plan de migración explícito.

La V6 incorpora recuperación durable y la V7 delimita organizaciones, dejando históricos en
`legacy-unassigned` sin atribuirlos automáticamente a un usuario.

El POM incluye JPA y `ddl-auto: validate`, pero el núcleo de repositorios utiliza JDBC y no
define entidades `@Entity`. No se debe afirmar que Hibernate verifica cada columna o consulta
del dominio: las migraciones y las pruebas sobre la base real son las evidencias pertinentes.
El [capítulo de datos](02_BACKEND_Y_DATOS.md) recorre las tablas y sus restricciones.

## 6.5. Qué tipo de prueba responde a cada riesgo

Una prueba unitaria limita sus colaboradores para comprobar una regla pequeña. Una prueba de
integración comprueba cómo cooperan componentes reales. «End-to-end» exige indicar qué extremos
están incluidos: en este proyecto hay un recorrido HTTP con base y EVM reales locales, pero no
un flujo de usuario con IdP externo, proveedor comercial y destinatario final.

| Nivel y ejemplo | Componentes reales | Qué sustituye o excluye |
| --- | --- | --- |
| [SchedulePolicyTests](../../Backend/src/test/java/com/miscobros/casefile/application/SchedulePolicyTests.java) y pruebas de commitment | Regla Java/cálculo determinista. | No necesita RPC, proveedor ni servidor HTTP. |
| [CaseFileControllerTests](../../Backend/src/test/java/com/miscobros/casefile/CaseFileControllerTests.java) | Contexto Spring, controladores/filtros y SQL sobre H2 o PostgreSQL de pruebas. | MockMvc no abre un socket HTTP para el cliente; blockchain puede estar desactivada. |
| [NotificationReliabilityTests](../../Backend/src/test/java/com/miscobros/casefile/NotificationReliabilityTests.java) y [BlockchainOutboxTests](../../Backend/src/test/java/com/miscobros/blockchain/application/BlockchainOutboxTests.java) | Repositorios, transacciones y servicios del flujo. | `@MockitoBean` controla proveedor o cliente blockchain para producir fallos precisos. |
| [Web3jNotificationEvidenceBlockchainClientTests](../../Backend/src/test/java/com/miscobros/blockchain/application/Web3jNotificationEvidenceBlockchainClientTests.java) | Adaptador Web3j y peticiones a un servidor HTTP local de prueba. | Las respuestas RPC se construyen; no existe un consenso EVM en ese servidor. |
| [OrganizationAccessTests](../../Backend/src/test/java/com/miscobros/casefile/OrganizationAccessTests.java) | JWT firmados, decoder/filtros y límites SQL por organización. | Claves y decoder de prueba, sin un IdP externo. |
| Vitest/Testing Library, por ejemplo [App.test.tsx](../../FrontEnd/src/app/App.test.tsx) | Componentes, interacciones y estados en jsdom. | API o SDK OIDC controlados; jsdom no es un navegador completo. |
| [Pruebas del contrato](../../Blockchain/test/NotificationEvidenceRegistry.ts) | Ejecución Solidity en la EVM local de Hardhat. | No prueba el cliente Java ni la finalidad o condiciones operativas de Polygon. |
| [smoke-local.py](../../scripts/smoke-local.py) | HTTP, JAR, PostgreSQL, contrato local y recibos. | Notificaciones mock y datos sintéticos; no lectura del destinatario. |
| [smoke-security.py](../../scripts/smoke-security.py) | HTTP y validación de JWT firmados con descubrimiento/JWKS local. | No login OIDC/PKCE en navegador contra un IdP externo. |

H2 con `MODE=PostgreSQL` acelera la suite sin depender de un servidor, pero no reproduce todos
los detalles SQL, tipos, bloqueos y comportamiento del motor PostgreSQL. Repetir la misma suite
en PostgreSQL aporta una comprobación complementaria. No equivale a una prueba de carga ni a
demostrar que cualquier concurrencia de producción está resuelta.

El POM declara Testcontainers, pero las clases actuales no crean un `PostgreSQLContainer` ni
gestionan el servicio con esa biblioteca. El PostgreSQL de estas ejecuciones lo proporciona
el entorno: Compose en local o un servicio del job en GitHub. Una dependencia declarada no
es evidencia de uso.

### Resultados que sí se pueden citar

La evidencia histórica está en [CI.md](../CI.md) y en la
[CI de `main` verificada](https://github.com/DomingoMr/verifiable-notifications/actions/runs/50147047743).
Los resultados de referencia son **153 pruebas backend**, ejecutadas una vez con H2 y otra
con PostgreSQL, **84 frontend**, **19 del contrato**, **32 comprobaciones HTTP de entrega**
y **26 de JWT**. No son 306 pruebas backend diferentes. Una comprobación smoke puede incluir
varias peticiones y aserciones: no es una unidad de cobertura equivalente a un test JUnit.

Estos números describen esa revisión. Si se añaden o retiran pruebas hay que actualizar la
evidencia; tampoco expresan usuarios, transacciones de producción, rendimiento o disponibilidad.

La cobertura del contrato del 100% en sentencias, ramas, funciones y líneas significa que la
instrumentación observó ejecución de esas partes. No demuestra que se hayan probado todos los
valores, secuencias posibles, incentivos, ataques o escenarios económicos. No hay un porcentaje
de cobertura Java o frontend publicado que permita extender ese 100% a toda la plataforma.

`npm audit --audit-level=high` hace fallar el control de dependencias ante avisos altos/críticos.
La referencia documentada tenía cero avisos en frontend y 45 en herramientas de contratos,
18 moderados y 27 bajos; no cero vulnerabilidades globales. Son hallazgos de aquella ejecución,
no un informe permanentemente actualizado. No se hizo SCA exhaustivo del backend ni pentest
formal. Slither tiene un comando disponible, pero no se ejecuta en el workflow vigente.

## 6.6. Cómo convierte la CI estos comandos en evidencia

El [workflow](../../.github/workflows/ci.yml) responde a push, pull request y lanzamiento manual.
Tiene cuatro jobs de componentes independientes; el quinto depende del éxito de los cuatro.

| Job | Comando compartido | Artefacto relevante |
| --- | --- | --- |
| Backend/H2 | `bash scripts/check.sh backend-h2` | XML Surefire y JAR que reutilizará integración. |
| Backend/PostgreSQL | `bash scripts/check.sh backend-postgres` | XML de la misma suite sobre base nueva. |
| Frontend | `bash scripts/check.sh frontend` | JUnit y build `dist`. |
| Contrato | `bash scripts/check.sh blockchain` | JUnit y cobertura, seguidos de compilación normal. |
| Integración | `python3 scripts/ci-integration.py` | Logs redactados y resumen JSON con resultado y limpieza. |

Compartir [check.sh](../../scripts/check.sh) reduce diferencias entre «lo que ejecuté yo» y «lo
que ejecuta GitHub». `all` incluye H2, frontend y contrato; no arranca automáticamente PostgreSQL
ni el runner. Para la suite PostgreSQL se exige una URL loopback y un nombre `notificaciones_ci_*`;
se necesita una base nueva porque algunas pruebas conservan claves de idempotencia fijas.

Las Actions están fijadas a commits completos y reciben permisos de lectura, sin conservar
credenciales Git. El workflow tiene límites de tiempo y cancela ejecuciones anteriores del mismo
grupo. Eso reduce exposición y desperdicio, pero no convierte las herramientas externas en
infalibles. GitHub necesita Internet para resolver dependencias cuando no están en caché.

Los informes se conservan siete días; el JAR de intercambio, uno. Los caches de Maven/npm
aceleran la descarga y no sustituyen los lockfiles ni los resultados de tests. Solo se suben
rutas permitidas de informes, build y diagnósticos; no todo `.local-validation/` ni sus tokens.

### Qué prepara y retira el runner

[ci-integration.py](../../scripts/ci-integration.py) comprueba Java, Node, herramientas, PostgreSQL
18 y puertos libres. Crea dos bases de nombre único y una cadena nueva, despliega el contrato,
arranca frontend y API demo y ejecuta el recorrido de entrega. Después levanta un JWKS efímero
y una segunda API JWT, con otra base y blockchain desactivada, y comprueba los 26 casos de acceso.

El entorno de los procesos parte de una lista permitida, fuerza mock y loopback y evita cargar
el `.env` normal del backend. Los tokens del fixture quedan en un directorio privado, fuera
de los artefactos. Las claves de Hardhat son públicas de desarrollo, no secretos útiles en redes
reales; sus valores y los JWT se redactan de los diagnósticos antes de subirlos.

La limpieza detiene únicamente los grupos de procesos creados por esa ejecución, retira las
bases que consiguió crear y elimina el directorio privado. También se intenta ante errores y
SIGTERM/SIGINT. Un error de limpieza hace fallar la ejecución. SIGKILL o la pérdida del host no
permiten prometer que se ejecute `finally`; en GitHub el contenedor/runner efímero proporciona
otro límite de vida. No es un mecanismo general de limpieza de recursos cloud de producción.

## 6.7. Diagnóstico y operación: observar el estado antes de actuar

El servidor expone salud de Actuator; `health,info` figuran en la lista de exposición, aunque la
política HTTP solo deja público `health`. Un estado `UP` es una señal de arranque/conectividad
del contexto, no la comprobación de extremo a extremo de cada proveedor o de cada expediente.
No hay una sonda personalizada que garantice entrega comercial o éxito de un contrato.

Hay logs de arranque, validación de proveedores y advertencias cuando una operación blockchain
se conserva tras un fallo. El perfil local eleva el log de `com.miscobros` a DEBUG. La base guarda
estados e historial operativo y el runner crea diagnósticos por componente. No existe aquí una
plataforma desplegada de dashboards, alertas, trazas distribuidas o un servicio independiente de
monitorización. El paquete llamado `observability` contiene configuración Jackson, no esas funciones.

| Síntoma | Investigación útil | Acción que puede empeorarlo |
| --- | --- | --- |
| Falla el arranque JWT | Revisar modo, issuer, audiencia y accesibilidad de descubrimiento/JWKS. | Abrir demo a una red externa como sustituto del login. |
| No aparecen emails | Comprobar provider, canales y si el disparador automático está habilitado. | Cambiar a `aws` durante una prueba sin controlar sus efectos. |
| `DELIVERY_UNKNOWN` | Revisar aceptación/identificador e historial del proveedor antes de reconciliar. | Reintentar como si se supiera que nunca fue aceptado. |
| `SUBMITTED` persiste | Examinar recibo/hash, cadena, gas, saldo, nonce y nodo; mantener los bytes guardados. | Firmar arbitrariamente otra transacción para el mismo trabajo. |
| Conflicto Flyway | Comprobar base y migración aplicada; separar el esquema del MVP anterior. | Editar checksums o borrar datos para ocultar el problema. |
| Hardhat se ha reiniciado | Reconocer que la cadena anterior desapareció; para repetir toda la demo usar cadena y base nuevas coherentes. | Interpretar los registros persistidos de la cadena anterior como confirmaciones de la nueva. |
| Runner rechaza un puerto o log-dir | Usar puertos libres y un destino de diagnóstico nuevo. | Matar procesos ajenos o sobrescribir evidencia anterior sin identificarla. |

Antes de hablar de producción hay trabajo adicional: TLS/orígenes, IdP real, custodia del firmante,
permisos del contrato, revisión de dependencias, backups y restauración probada, monitorización,
reconciliación de proveedores y una política de confirmaciones adecuada a la red. Estas son tareas
pendientes de despliegue y evolución, no capacidades implementadas que se puedan dar por hechas.

Escalar a varias instancias tampoco consiste solo en duplicar el contenedor: el rate limit actual
es local a cada proceso, el calendario y los workers requieren evaluar coordinación, y el firmante
comparte reserva de nonces a través de la base. No se han publicado pruebas de carga ni un tamaño
de infraestructura con el que prometer transacciones por segundo o un SLA.

## 6.8. Alcance de la validación y la operación

### 1. Uso complementario de H2 y PostgreSQL

H2 permite feedback rápido sin un servidor externo y su modo PostgreSQL facilita reutilizar
parte del SQL. No es un sustituto exacto: la misma suite se ejecuta sobre PostgreSQL
18 y las pruebas HTTP trabajan con una base real. La complementariedad es útil; una divergencia
entre motores exige investigar la consulta, tipos y transacciones, no dar prioridad ciega al test rápido.

### 2. Alcance de la cobertura del contrato

La cifra corresponde al contrato de esa revisión y a las dimensiones instrumentadas, no a toda
la aplicación. Demuestra ejecución de código bajo las pruebas, no exhaustividad de estados ni
seguridad. Se complementa con pruebas de permisos, transacciones pendientes y revertidas,
idempotencia, fallos de proveedor y validación de recibos. No equivale a una auditoría de seguridad.

### 3. Validación de identidad y proveedores externos

El frontend implementa OIDC/PKCE, pero sus pruebas controlan el SDK y no completan un login con
un IdP externo. El recorrido HTTP valida JWT firmados mediante un JWKS efímero real. La entrega
de la demo es mock: prueba la coordinación y los estados de la aplicación, sin validar la aceptación
por Twilio/SES ni la recepción por una persona. Son alcances de validación diferentes.

### 4. Aislamiento del runner de integración

El runner limita las variables de entorno heredadas, fuerza el proveedor mock y usa la red local.
Arranca el backend en un directorio privado y evita su `.env` habitual. Genera sus tokens, usa las
cuentas públicas de Hardhat y crea bases nuevas. Publica una lista limitada de diagnósticos redactados. Esa es
la implementación comprobable; estas medidas no garantizan la ausencia absoluta de fallos
de aislamiento.

### 5. Salud técnica e indicadores operativos

Un resultado correcto de `health` no acredita el funcionamiento de negocio completo. El endpoint
permite verificar salud del contexto y de los componentes incluidos, pero no acredita un aviso
recibido, un nonce sin conflictos ni un contrato autorizado. La evaluación operativa requiere
observar backlog y antigüedad de trabajos, errores, latencias, resultados inciertos y capacidad
de recuperación. Estos indicadores son una propuesta de evolución: no hay dashboards ni alertas de producción implementados.

## 6.9. Tres casos prácticos con solución

El análisis de los casos siguientes no modifica datos ni configura proveedores. Ejecutar pruebas solo en
los entornos dedicados de [CI.md](../CI.md), con mock; no utilizar bases o RPC de trabajo reales.

### A. Identificar qué se ejecuta realmente

El POM, [check.sh](../../scripts/check.sh) y el workflow permiten comprobar, sin arrancar procesos:
¿`mvn verify` crea PostgreSQL? ¿La suite PG utiliza Testcontainers? ¿`all` ejecuta la integración?
¿Puede comenzar integración si frontend ha fallado?

**Solución:** no; el contenedor PostgreSQL lo proporciona el servicio de CI/entorno, no un
`PostgreSQLContainer` creado por los tests actuales. `all` incluye H2/frontend/contrato y deja
PG e integración separados. El `needs` del quinto job requiere éxito de los cuatro componentes.
Cada resultado puede contrastarse con el comando o campo correspondiente de esos archivos.

### B. Diagnosticar dos configuraciones que parecen equivalentes

Una persona copia el `.env.example` de blockchain y arranca `local,hardhat`; otra utiliza la
demo guiada sin copiarlo. ¿Por qué la primera puede fallar antes de probar una función del contrato?
¿Por qué `NOTIFICATION_SIMULATION_ENABLED=false` no significa «no hay workers»?

**Solución:** la plantilla contiene placeholders de direcciones/claves que no son valores
ejecutables; Hardhat los carga con dotenv. La demo utiliza valores locales coherentes. El
interruptor de simulación desactiva nuevos envíos programados, pero la recuperación de evidencia
y el worker blockchain se controlan por separado. No resolver el error activando un proveedor real.

### C. Elegir evidencia para un fallo concreto

La recuperación de una respuesta RPC perdida y el aislamiento de un PDF ajeno requieren pruebas
distintas. El siguiente recorrido identifica la evidencia disponible y sus límites.

**Solución:** [BlockchainOutboxTests](../../Backend/src/test/java/com/miscobros/blockchain/application/BlockchainOutboxTests.java)
comprueba reutilización del trabajo/hash con cliente controlado; el smoke Hardhat aporta recibos
y ejecución EVM local, sin cubrir una caída real de Polygon. [OrganizationAccessTests](../../Backend/src/test/java/com/miscobros/casefile/OrganizationAccessTests.java)
y [smoke-security.py](../../scripts/smoke-security.py) comprueban separación por organización,
incluido PDF, con JWT firmados. No prueban el aprovisionamiento correcto de pertenencias en un IdP
externo. Estas comprobaciones se ejecutan mediante el runner dedicado descrito en la guía de CI.

## Referencias para ampliar

El comportamiento particular lo definen los archivos enlazados, no la versión más reciente de
una biblioteca. Estas fuentes primarias amplían los conceptos generales:

- [Spring Boot 4.0: configuración externa](https://docs.spring.io/spring-boot/4.0/reference/features/external-config.html).
- [Maven: ciclo de vida de construcción](https://maven.apache.org/guides/introduction/introduction-to-the-lifecycle.html).
- [Mockito: instrumentación explícita Java 21+](https://github.com/mockito/mockito/blob/main/mockito-core/src/main/java/org/mockito/Mockito.java).
- [Imagen oficial PostgreSQL: inicialización y PGDATA](https://github.com/docker-library/docs/blob/master/postgres/README.md).

Para ampliar el análisis, consultar los flujos de [datos](02_BACKEND_Y_DATOS.md),
[entrega](03_ENTREGA_Y_RECUPERACION.md), [blockchain](04_BLOCKCHAIN_Y_CRIPTOGRAFIA.md)
y [seguridad/frontend](05_IDENTIDAD_SEGURIDAD_Y_FRONTEND.md) y relaciona cada garantía con su prueba.
