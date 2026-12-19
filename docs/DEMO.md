# Demo local: del expediente al registro blockchain

Este recorrido mantiene la aplicación abierta para explorar la interfaz y la API. Utiliza datos
ficticios, proveedor `mock` y una cadena Hardhat nueva. No requiere SES, Twilio, RPC externo,
fondos reales ni servidor de login. Para una ejecución que arranca, comprueba y limpia todo
automáticamente, utilizar el [runner de integración](CI.md#ejecución-local).

## Preparación

Requisitos: Java 21 seleccionado en `JAVA_HOME` o `PATH`, Maven 3.9+, Node 22 —ver `.nvmrc`—
y Docker Compose. Python 3 se utiliza para preparar las peticiones HTTP de ejemplo.

Ejecutar desde la raíz de un clon nuevo. No es necesario copiar las plantillas `.env`:
algunas contienen placeholders para configurar servicios externos y no son una demo ejecutable.

```bash
docker compose -f infra/docker-compose.yml up -d --wait postgres
npm ci --prefix Blockchain
npm ci --prefix FrontEnd
mvn -f Backend/pom.xml package
```

La base de esta demo es `mcfintech_notificaciones`, accesible solo desde este equipo en el puerto
`5433`. No reutilizar la base `miscobros`: su esquema es incompatible con las migraciones de
notificaciones. La integración automática usa otro servicio en `15433`; son recorridos independientes.

| Servicio | Dirección |
| --- | --- |
| Interfaz | `http://127.0.0.1:5173` |
| API | `http://127.0.0.1:8080` |
| RPC Hardhat | `http://127.0.0.1:8545`, chain ID `31337` |
| PostgreSQL de demo | `127.0.0.1:5433` |

## Arrancar los servicios

Abrir cada terminal en la raíz del repositorio, salvo el `cd` indicado.

**Terminal 1 — nodo local**, que debe permanecer arrancado:

```bash
cd Blockchain
npm run node:local -- --hostname 127.0.0.1
```

**Terminal 2 — contrato y backend.** Primero desplegar el contrato:

```bash
npm --prefix Blockchain run deploy:local
```

En un nodo nuevo, el primer despliegue produce `0x5FbDB2315678afecb367f032d93F642f64180aa3`.
Si el script imprime otra dirección, sustituirla en el comando siguiente. El perfil `hardhat`
configura el firmante de desarrollo conocido y el RPC local; no usar ese perfil ni esa clave
en una red pública.

```bash
DATABASE_URL=jdbc:postgresql://127.0.0.1:5433/mcfintech_notificaciones \
DATABASE_USERNAME=miscobros DATABASE_PASSWORD=miscobros_dev_password \
SPRING_PROFILES_ACTIVE=local,hardhat SECURITY_MODE=demo \
SPRING_CONFIG_IMPORT=optional:file:.local-validation/no-demo-env.properties \
NOTIFICATION_PROVIDER=mock NOTIFICATION_SIMULATION_ENABLED=false \
NOTIFICATION_MANUAL_ENABLED=true NOTIFICATION_ENABLED_CHANNELS=EMAIL,SMS \
NOTIFICATION_EMAIL_ENABLED=true NOTIFICATION_SMS_ENABLED=true \
BLOCKCHAIN_NOTIFICATION_REGISTRY_ADDRESS=0x5FbDB2315678afecb367f032d93F642f64180aa3 \
java -Djava.net.preferIPv4Stack=true -jar Backend/target/mcfintech-notificaciones-backend-0.1.0-SNAPSHOT.jar
```

La importación alternativa evita cargar un `.env` preexistente. Se desactiva el envío automático
para controlar cada paso de la demo. La aceptación y la confirmación siguen siendo operaciones
distintas aunque Hardhat mine automáticamente.

**Terminal 3 — interfaz**, que también debe permanecer arrancada:

```bash
VITE_AUTH_MODE=demo VITE_API_BASE_URL=http://127.0.0.1:8080 \
npm --prefix FrontEnd run dev -- --host 127.0.0.1
```

Abrir [la interfaz](http://127.0.0.1:5173). Seleccionar **Abrir demo local** si se muestra el acceso.
La demo acepta únicamente conexiones loopback; abrirla con la IP de red del equipo no está soportado.

## Recorrido por la aplicación

1. Abrir **Nuevo expediente** y rellenar los campos con datos ficticios. Usar una fecha de respuesta
   en los próximos catorce días y aceptar el aviso sobre evidencia.
2. Crear el expediente y comprobar la transacción de creación, el compromiso criptográfico y el
   calendario de avisos. Esperar a `CONFIRMED` antes de enviar un aviso.
3. Enviar el primer aviso mediante el control manual de la demo. El proveedor mock acepta los
   canales habilitados; la operación blockchain registra el aviso una sola vez.
4. Descargar el PDF y contrastar el estado y los hashes con la pantalla del expediente.
5. Pausar y reanudar. Solicitar el cierre y observar su confirmación. Si una operación sigue pendiente,
   la pantalla no debe presentarla como finalizada.

El PDF refleja el estado de la aplicación al generarlo. No es un acuse de recepción, una firma
electrónica ni un sello de tiempo cualificado. No hay un portal de destinatario o seguimiento
de lectura implementado.

## El mismo recorrido por HTTP

Los comandos siguientes se ejecutan en otra terminal desde la raíz del repositorio y solo contra
la demo anterior. La [plantilla](../examples/create-case-file.template.json) contiene datos sintéticos
y una fecha a sustituir; prepararla para la fecha actual:

Esta plantilla está diseñada para la API. Sus valores `TEST-LOCAL` y `+34000000000` no pasan
las reglas españolas de identificación y teléfono del formulario web. La diferencia entre
validación de interfaz y de API está explicada en el [manual de seguridad y frontend](manual/05_IDENTIDAD_SEGURIDAD_Y_FRONTEND.md).

```bash
mkdir -p .local-validation
python3 - <<'PY'
import json
from datetime import date, timedelta
from pathlib import Path
from uuid import uuid4

payload = json.loads(Path("examples/create-case-file.template.json").read_text())
payload["communication"]["responseDeadline"] = (date.today() + timedelta(days=14)).isoformat()
payload["caseFile"]["caseNumber"] = "DEMO-" + uuid4().hex[:8]
Path(".local-validation/demo-case.json").write_text(json.dumps(payload))
Path(".local-validation/demo-idempotency-key.txt").write_text(str(uuid4()))
PY

curl --fail-with-body --silent --show-error \
  -H 'Content-Type: application/json' \
  -H "Idempotency-Key: $(cat .local-validation/demo-idempotency-key.txt)" \
  --data-binary @.local-validation/demo-case.json \
  http://127.0.0.1:8080/api/v1/case-files \
  -o .local-validation/demo-created.json

DEMO_CASE_ID=$(python3 -c 'import json; print(json.load(open(".local-validation/demo-created.json"))["id"])')
curl --fail-with-body --silent --show-error \
  "http://127.0.0.1:8080/api/v1/case-files/$DEMO_CASE_ID"
```

Creación devuelve `201`. Repetir el mismo POST con el mismo archivo y clave devuelve el mismo
expediente, también con `201`; cambiar el contenido manteniendo la clave devuelve `409`.

Tras comprobar `blockchainStatus: CONFIRMED`, registrar el primer aviso y descargar el PDF:

```bash
curl --fail-with-body --silent --show-error -X POST \
  "http://127.0.0.1:8080/api/v1/case-files/$DEMO_CASE_ID/notifications/simulate?sequenceNumber=1"

curl --fail-with-body --silent --show-error \
  "http://127.0.0.1:8080/api/v1/case-files/$DEMO_CASE_ID/pdf" \
  -o .local-validation/demo-evidence.pdf

curl --fail-with-body --silent --show-error -X POST \
  "http://127.0.0.1:8080/api/v1/case-files/$DEMO_CASE_ID/close"
```

El nombre `simulate` es histórico: con proveedores reales podría enviar comunicaciones reales.
Esta demo fuerza `mock`. En el modo JWT el disparador manual está deshabilitado por defecto.
Para rutas, permisos, respuestas y límites, consultar [API.md](API.md).

## Resolver incidencias y terminar

| Síntoma | Comprobación |
| --- | --- |
| Puerto ocupado | Detener la instancia propia o usar la integración desechable cuando los puertos estén libres. No detener servicios ajenos. |
| Java anterior a 21 / Node distinto de 22 | Seleccionar las versiones antes de empaquetar y arrancar. En macOS el Java de Maven y el de `java` pueden diferir. |
| Error Flyway/checksum | Usar una base de notificaciones nueva para la demo; no reutilizar la base incompatible `miscobros`. No editar migraciones aplicadas. |
| Hash pendiente o aviso bloqueado | Revisar nodo, dirección del contrato y transacción de creación; un hash aislado no demuestra confirmación. |
| Hardhat reiniciado | Volver a desplegar y reiniciar la demo con la dirección nueva. Para repetir todo, usar una base nueva junto con la cadena nueva; los registros antiguos pertenecen a la cadena anterior. |
| No aparecen emails/SMS | Es el resultado esperado del proveedor `mock`. |
| Error al repetir el runner automático | Elegir un `--log-dir` nuevo, según [CI.md](CI.md). |

Detener frontend, backend y Hardhat con `Ctrl+C` en sus terminales. Para detener la base sin borrar
sus datos:

```bash
docker compose -f infra/docker-compose.yml stop postgres
```

Las bases y los datos de esta demo manual permanecen guardados. El runner automático crea y retira
sus propios recursos; no elimina esta base ni su volumen.
