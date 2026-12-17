# Validación local — bloque 1

> Registro histórico del bloque 1. Las versiones, cifras y situaciones pendientes de este
> documento corresponden a ese momento, no al estado actual. Para los comandos y resultados
> vigentes, consulta [CI.md](CI.md), [SEGURIDAD.md](SEGURIDAD.md) y el [README](../README.md).

Este documento conserva los resultados del bloque 1. Los cambios posteriores de estados,
secuencia explícita y recuperación están en [FIABILIDAD_NOTIFICACIONES.md](FIABILIDAD_NOTIFICACIONES.md).

Fecha: 17 de diciembre de 2026.

Rama de origen: `mcfintech-notificaciones`.
Commit de referencia: `7551b18251ca2c2cb2508e8d591f2e10d088a546`.
Rama de trabajo: `codex/notificaciones-bloque-1`.

## Resultado y alcance

Pasan las 48 pruebas existentes: 13 de backend, 19 de contratos y 16 de frontend, sin omisiones.
Las 13 pruebas de backend se ejecutaron primero con H2 y se repitieron correctamente contra
PostgreSQL 18.7 en una base vacía independiente.

También pasan las 18 comprobaciones del recorrido HTTP con el JAR ejecutable del backend,
PostgreSQL 18.7, frontend servido por Vite y contrato desplegado en Hardhat. Ese recorrido ya
había pasado con H2. Se usaron exclusivamente datos ficticios y notificaciones mock; no se
enviaron correos ni SMS reales ni transacciones a redes públicas.

**El bloque 1 queda completado: compilación, pruebas y arranque local con PostgreSQL validados.**
El usuario arrancó el contenedor dedicado mediante Compose desde la Terminal del Mac, ya que el
entorno del agente restringe el acceso al socket Docker. Después se comprobó directamente por
TCP la versión del servidor, las cinco migraciones y los datos persistidos. No se modificaron
bases de datos ajenas a esta validación.

## Entorno comprobado

| Componente | Versión |
| --- | --- |
| Java | OpenJDK 21.0.11 |
| Maven | 3.9.16 |
| Node.js | 22.24.0 |
| npm con Node 22 | 10.9.9 |
| Spring Boot | 4.0.6 |
| H2 usado en pruebas y recorrido HTTP | 2.4.240 |
| PostgreSQL del contenedor de validación | 18.7 (Debian 18.7-1.pgdg13+5) |
| Hardhat | 2.28.6 |
| Solidity | 0.8.24 |
| Vite / Vitest | 7.3.3 / 4.1.7 |

Node 25.8.1 también ejecutaba las pruebas, pero Hardhat advertía de que no estaba soportado.
La referencia reproducible se fijó en Node 22.24.0 mediante `.nvmrc` y `.tool-versions`, y se
repitieron las comprobaciones de ambos proyectos Node con esa versión. No se cambiaron los
lockfiles ni se actualizaron dependencias.

## Pruebas y compilaciones

Ejecutar cada comando desde el directorio indicado, después de seleccionar Java 21 y Node 22.24.0.

| Directorio | Comando | Resultado |
| --- | --- | --- |
| `Backend` | `mvn -B verify` | Compilación, 13 pruebas y JAR ejecutable correctos |
| `Backend` | `mvn test` con configuración PostgreSQL descrita abajo | 13 pruebas superadas sobre PostgreSQL 18.7, sin omisiones |
| `Blockchain` | `npm ci` | Instalación desde lockfile correcta |
| `Blockchain` | `npm run build` | Compilación correcta, 7 archivos Solidity |
| `Blockchain` | `npm run typecheck` | Correcto |
| `Blockchain` | `npm test` | 19 pruebas superadas |
| `Blockchain` | `npm run lint` | Correcto después de corregir formato |
| `Blockchain` | `npm run coverage` | 19 pruebas; 100% en sentencias, ramas, funciones y líneas de `NotificationEvidenceRegistry.sol` |
| `FrontEnd` | `npm ci` | Instalación desde lockfile correcta |
| `FrontEnd` | `npm test` | 16 pruebas superadas en 5 archivos |
| `FrontEnd` | `npm run lint` | Correcto |
| `FrontEnd` | `npm run build` | TypeScript y bundle de Vite correctos después de las correcciones |
| Raíz | `docker compose -f infra/docker-compose.yml config --quiet` | Configuración válida; no comprueba el arranque del contenedor |
| Raíz | `python3 scripts/smoke-local.py --confirm-mock` | 18 comprobaciones superadas con PostgreSQL 18.7 y Hardhat |

Tras ejecutar cobertura se repitió `npm run build` en `Blockchain` para restaurar los artefactos
sin instrumentación antes del despliegue. Por defecto, los tests del backend usan el perfil
`test` y H2. La repetición sobre PostgreSQL sobrescribió explícitamente URL, credenciales,
driver y dialecto. La suite contiene pruebas HTTP con MockMvc, de contexto y unitarias; la
integración con Hardhat se comprueba por separado mediante el script HTTP.

## Bloqueos corregidos

- `CaseFileDetailPage.tsx`: inicialización explícita de `useRef` para los tipos de React 19.
- Fixtures de `CaseFileDetailPage.test.tsx` y `NewCaseFilePage.test.tsx`: añadido
  `transactionExplorerUrl: null` y tipado del expediente de prueba. Los datos de prueba vuelven
  a cumplir el contrato TypeScript existente.
- Tres archivos de scripts/pruebas de contratos: correcciones de formato Prettier, sin cambios
  en la lógica Solidity.
- README del backend: rutas de simulación y PDF corregidas para coincidir con el controlador.
- README de contratos: enlaces absolutos de una máquina particular sustituidos por relativos.
- README principal: instalación con `npm ci`, proveedor mock explícito y referencia a esta guía.

## Repetir el recorrido HTTP local

Utilizar una base de datos de validación dedicada. El script crea dos expedientes ficticios y
termina uno mediante cierre y otro mediante cancelación; no elimina datos.

### Contrato y frontend

Desde `Blockchain`, después de `npm ci` y `npm run build`:

```bash
npm run node:local -- --hostname 127.0.0.1
```

En otra terminal, desde `Blockchain`:

```bash
npm run deploy:local
```

El despliegue sobre un nodo nuevo devolvió
`0x5FbDB2315678afecb367f032d93F642f64180aa3`, dirección prevista por el perfil `hardhat`.
Si devuelve otra dirección, establecer `BLOCKCHAIN_NOTIFICATION_REGISTRY_ADDRESS` al arrancar
el backend. Utilizar solo cuentas de prueba de Hardhat.

Desde `FrontEnd`, después de `npm ci`:

```bash
npm run dev -- --host 127.0.0.1
```

En este entorno, el primer arranque de Hardhat terminó con `EMFILE` al activar el watcher de
archivos. Se validó el siguiente arranque alternativo, sin modificar Hardhat ni el contrato:

```bash
CHOKIDAR_USEPOLLING=1 npm run node:local -- --hostname 127.0.0.1
```

### Backend con H2: recorrido comprobado

Desde `Backend`:

```bash
SPRING_PROFILES_ACTIVE=test,local,hardhat \
NOTIFICATION_PROVIDER=mock \
NOTIFICATION_SIMULATION_ENABLED=false \
NOTIFICATION_ENABLED_CHANNELS=EMAIL,SMS \
NOTIFICATION_EMAIL_ENABLED=true \
NOTIFICATION_SMS_ENABLED=true \
mvn -Dspring-boot.run.useTestClasspath=true \
  '-Dspring-boot.run.jvmArguments=-Djava.net.preferIPv4Stack=true' \
  spring-boot:run
```

El perfil `test` carga H2 desde el classpath de pruebas; este comando sirve para validación
local y no cambia el JAR ni su dependencia de PostgreSQL. Se aplicaron correctamente las cinco
migraciones Flyway sobre H2. Se desactiva el envío programado para que el script controle el
momento de la notificación.

El argumento IPv4 resolvió un `SocketException: Operation not permitted` de Java al conectar
al RPC local en este entorno. No fue necesario cambiar el cliente Web3j. No se debe incorporar
este ajuste específico del entorno a la configuración de producción sin diagnosticar su red.

### Ejecutar las comprobaciones

Desde la raíz, con Python 3:

```bash
python3 scripts/smoke-local.py --confirm-mock
```

El indicador confirma que la instancia dedicada utiliza `NOTIFICATION_PROVIDER=mock`.
El script solo acepta orígenes HTTP de loopback y exige la cadena Hardhat `31337`.

Se comprobaron los siguientes 18 resultados:

1. Salud del backend.
2. Cadena Hardhat `31337`.
3. HTML del frontend servido por HTTP.
4. Preflight CORS para el frontend.
5. Rechazo de creación sin clave de idempotencia.
6. Creación de expediente.
7. Recibo de creación minado correctamente y commitment almacenado en el contrato.
8. Repetición idempotente con el mismo expediente y hash de transacción.
9. Rechazo de una petición distinta con la misma clave.
10. Consulta de listado y detalle.
11. Notificación con proveedor mock.
12. Recibo de notificación minado y contador actualizado en el contrato.
13. Descarga del PDF con firma `%PDF` y tipo MIME correcto.
14. Pausa del expediente.
15. Reanudación.
16. Cierre, recibo minado y estado `Closed` en el contrato.
17. Cancelación de otro expediente, recibo minado y estado `Cancelled` en el contrato.
18. Rechazo de reanudación después de una cancelación.

La comprobación de minado consulta el RPC de forma independiente de la API. El estado `SENT`
de la aplicación por sí solo no se toma como prueba de confirmación. Se verifican el estado
`0x1` del recibo, el contrato de destino, un evento para el identificador de expediente y el
estado almacenado por el contrato.

El frontend se comprobó por HTTP y CORS; no se realizó una prueba de interacción en navegador.
La descarga de PDF se comprobó como respuesta válida, sin revisar su composición visual ni
su contenido jurídico.

### PostgreSQL 18: validación completada

Se ha preparado `infra/compose.validation.yml` con un proyecto Compose, volumen y base de datos
independientes de la instalación habitual. Publica PostgreSQL 18 únicamente en el loopback
`127.0.0.1:15433`; la base se llama `notificaciones_validation`. La configuración pasa
`docker compose -f infra/compose.validation.yml config --quiet`. El usuario ejecutó el arranque
desde su Terminal; la conexión autenticada por TCP confirmó PostgreSQL 18.7 y una base vacía.

En una Terminal del Mac con Docker Desktop arrancado, ejecutar desde la raíz:

```bash
docker compose -f infra/compose.validation.yml up -d --wait postgres
docker compose -f infra/compose.validation.yml ps
```

Con Hardhat desplegado y Vite arrancado como se explica arriba, se ejecutó el JAR generado por
`mvn verify`, con perfiles `local,hardhat` y sin classpath de pruebas ni H2. Comando equivalente
desde la raíz, con Java 21 seleccionado:

```bash
SPRING_PROFILES_ACTIVE=local,hardhat \
DATABASE_URL=jdbc:postgresql://127.0.0.1:15433/notificaciones_validation \
DATABASE_USERNAME=miscobros \
DATABASE_PASSWORD=local_validation_password \
NOTIFICATION_PROVIDER=mock \
NOTIFICATION_SIMULATION_ENABLED=false \
NOTIFICATION_ENABLED_CHANNELS=EMAIL,SMS \
NOTIFICATION_EMAIL_ENABLED=true \
NOTIFICATION_SMS_ENABLED=true \
SERVER_ADDRESS=127.0.0.1 \
java -Djava.net.preferIPv4Stack=true \
  -jar Backend/target/mcfintech-notificaciones-backend-0.1.0-SNAPSHOT.jar
```

Resultado comprobado:

- Salud de aplicación en `UP`, conectada a PostgreSQL 18.7.
- Cinco migraciones Flyway de v1 a v5, todas con `success=true`.
- Las 18 comprobaciones de `python3 scripts/smoke-local.py --confirm-mock` superadas.
- Dos expedientes persistidos: uno `CLOSED` y otro `CANCELLED`.
- Cinco transacciones en base de datos: dos creaciones, una notificación, un cierre y una
  cancelación. Los recibos y estados del contrato se comprobaron mediante el RPC de Hardhat.
- Un envío EMAIL y otro SMS registrados con proveedor `MOCK`, sin envíos externos.

El log de arranque confirma la URL JDBC de PostgreSQL. La consulta SQL posterior comprueba
directamente las migraciones, los expedientes, las transacciones y los canales de notificación;
no se deduce la persistencia únicamente de la respuesta HTTP.

Para la suite de backend se creó además `notificaciones_validation_tests`, vacía y separada de
la base del recorrido HTTP. Las 13 pruebas pasaron con conexión `org.postgresql.jdbc.PgConnection`
y otras cinco migraciones correctas. Para repetir esa suite desde cero, utilizar una base vacía
distinta; las claves de idempotencia de los tests son fijas y la suite conserva sus datos.

Desde `Backend`, con Java 21 seleccionado y una base de pruebas vacía creada previamente:

```bash
JAVA_TOOL_OPTIONS=-Djava.net.preferIPv4Stack=true \
mvn \
  -Dspring.datasource.url=jdbc:postgresql://127.0.0.1:15433/notificaciones_validation_tests \
  -Dspring.datasource.username=miscobros \
  -Dspring.datasource.password=local_validation_password \
  -Dspring.datasource.driver-class-name=org.postgresql.Driver \
  -Dspring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect \
  test
```

Se mantiene el agente Mockito configurado en el POM. Estos parámetros sobrescriben la conexión
H2 del perfil `test`, sin cambiar los archivos de configuración de la aplicación.

Al terminar, detener únicamente esta instancia de validación:

```bash
docker compose -f infra/compose.validation.yml stop postgres
```

## Observaciones para los siguientes bloques

- `npm audit` informó 76 avisos en el árbol de dependencias de contratos y 24 en el de frontend,
  con 2 críticos en cada árbol. Es un resultado sobre dependencias de desarrollo y ejecución
  combinadas; falta evaluar exposición, versiones corregidas y compatibilidad. No se ejecutó
  `npm audit fix` ni se cambiaron lockfiles automáticamente.
- El backend muestra avisos de `JSONObject` duplicado, compatibilidad de Flyway con H2 2.4 y
  dialecto H2 explícito. No impidieron las pruebas ni el arranque.
- Vitest muestra un aviso de jsdom sobre navegación al probar la descarga PDF. La prueba pasa;
  no equivale a haber comprobado una descarga en navegador.
- El smoke valida el camino correcto con minado inmediato de Hardhat. No demuestra reintentos,
  recuperación de fallos, concurrencia, confirmaciones en redes públicas ni autenticación.
  Estos puntos pertenecen a los siguientes bloques de profesionalización.

Los logs de esta ejecución se conservaron localmente en `.local-validation/logs/`, excluidos de
Git. Al cerrar el bloque 1 los cambios permanecían en la rama de trabajo sin publicar;
posteriormente se integraron y validaron en GitHub, como se documenta en [CI.md](CI.md).
