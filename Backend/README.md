# MC Fintech Notificaciones Backend

Backend Spring Boot para expedientes, comunicaciones, calendario de avisos, notificaciones SES/Twilio,
PDF de evidencia y envio de transacciones a blockchain.

La API exige JWT por defecto: `OIDC_ISSUER_URI`, `OIDC_AUDIENCE`, claim firmado `organization_id`
y scopes `notifications:read` / `notifications:write`. La demo se selecciona expresamente con el
perfil `local`, queda ligada a loopback y solo permite proveedores mock. Los datos existentes
se migran a una organizacion sin asignar; no se entregan automaticamente a un usuario nuevo.
Configuracion y limites: [SEGURIDAD.md](../docs/SEGURIDAD.md).

## Requisitos

- Java 21 o superior.
- Maven 3.9 o superior.
- PostgreSQL local desde `infra/docker-compose.yml`, expuesto en `localhost:5433` con la base
  `mcfintech_notificaciones`.

## API principal

- `GET /api/v1/case-files`
- `POST /api/v1/case-files`
- `GET /api/v1/case-files/{id}`
- `POST /api/v1/case-files/{id}/pause`
- `POST /api/v1/case-files/{id}/resume`
- `POST /api/v1/case-files/{id}/cancel`
- `POST /api/v1/case-files/{id}/close`
- `POST /api/v1/case-files/{id}/notifications/simulate?sequenceNumber=1`
- `GET /api/v1/case-files/{id}/pdf`

## Comandos

La creacion requiere `Idempotency-Key` (hasta 120 caracteres). El envio manual identifica una
secuencia explicita: repetir la misma secuencia no avanza al siguiente aviso ni reenvia canales
ya aceptados. La creacion blockchain debe estar `CONFIRMED` antes del envio.

```bash
mvn spring-boot:run
mvn test
mvn verify
```

El registro durable, los estados de confirmacion, los reintentos y las pruebas de fallos se
documentan en [Fiabilidad de notificaciones](../docs/FIABILIDAD_NOTIFICACIONES.md).

Si ya tienes un contenedor PostgreSQL de la rama anterior, crea una base separada antes de arrancar:

```bash
docker exec miscobros-postgres createdb -U miscobros mcfintech_notificaciones
```

Para arrancar contra una red Hardhat local, primero levanta el nodo y despliega el contrato desde
`Blockchain/`. Si el nodo Hardhat esta recien arrancado y `NotificationEvidenceRegistry` es el
primer contrato desplegado, el perfil `hardhat` ya trae la configuracion completa:

```text
BLOCKCHAIN_ENABLED=true
BLOCKCHAIN_CHAIN_ID=31337
BLOCKCHAIN_RPC_URL=http://127.0.0.1:8545
BLOCKCHAIN_NOTIFICATION_REGISTRY_ADDRESS=0x5FbDB2315678afecb367f032d93F642f64180aa3
```

Ejemplo:

```bash
SPRING_PROFILES_ACTIVE=local,hardhat mvn spring-boot:run
```

Si despliegas otro contrato antes o cambia la direccion local, sobrescribe
`BLOCKCHAIN_NOTIFICATION_REGISTRY_ADDRESS` desde el IDE o la terminal. El backend mantiene fallback a
`BLOCKCHAIN_DEBT_REGISTRY_ADDRESS` y `DEBT_REGISTRY_ADDRESS` para compatibilidad con entornos
antiguos.

## Perfiles

- `local`: desarrollo contra PostgreSQL local.
- `hardhat`: activa blockchain local contra Hardhat Network.
- `test`: pruebas automatizadas.

## Notificaciones por email y SMS

El backend mantiene los mismos proveedores y secrets del MVP anterior:

- `mock`: modo por defecto. No llama a proveedores externos y guarda identificadores simulados.
- `aws`: envia emails con Amazon SES y SMS con Twilio.

Configuracion minima para activar email con Amazon SES:

```bash
NOTIFICATION_PROVIDER=aws
NOTIFICATION_ENABLED_CHANNELS=EMAIL
NOTIFICATION_EMAIL_ENABLED=true
NOTIFICATION_SMS_ENABLED=false
AWS_REGION=eu-north-1
AWS_ACCESS_KEY_ID=...
AWS_SECRET_ACCESS_KEY=...
AWS_SES_FROM_EMAIL=noreplay@mcnotifica.com
AWS_SES_FROM_NAME="MC Fintech Notificaciones"
AWS_SES_REPLY_TO_EMAIL=
TWILIO_ACCOUNT_SID=
TWILIO_AUTH_TOKEN=
TWILIO_MESSAGING_SERVICE_SID=
TWILIO_FROM_PHONE_NUMBER=
TWILIO_SMS_DEFAULT_COUNTRY_CODE=+34
```

Ejemplo local contra Hardhat usando AWS para notificaciones:

```bash
SPRING_PROFILES_ACTIVE=local,hardhat \
BLOCKCHAIN_ENABLED=true \
NOTIFICATION_PROVIDER=aws \
NOTIFICATION_ENABLED_CHANNELS=EMAIL \
NOTIFICATION_EMAIL_ENABLED=true \
NOTIFICATION_SMS_ENABLED=false \
AWS_REGION=eu-north-1 \
AWS_SES_FROM_EMAIL=noreplay@mcnotifica.com \
mvn spring-boot:run
```

Si el backend se ejecuta en AWS con un IAM Role, puedes omitir `AWS_ACCESS_KEY_ID` y
`AWS_SECRET_ACCESS_KEY`. El SDK usara la cadena de credenciales por defecto para SES.

Para activar SMS con Twilio anade:

```bash
NOTIFICATION_ENABLED_CHANNELS=EMAIL,SMS
NOTIFICATION_SMS_ENABLED=true
TWILIO_ACCOUNT_SID=AC...
TWILIO_AUTH_TOKEN=...
TWILIO_MESSAGING_SERVICE_SID=MG...
# Alternativa si no usas Messaging Service:
# TWILIO_FROM_PHONE_NUMBER=+1...
TWILIO_SMS_DEFAULT_COUNTRY_CODE=+34
```

Los SMS se normalizan a formato E.164. Si el usuario introduce `600000000`, el backend usa
`TWILIO_SMS_DEFAULT_COUNTRY_CODE` y lo envia como `+34600000000`.
`TWILIO_ACCOUNT_SID` es el Account SID de la cuenta y debe empezar por `AC`. Si usas un Messaging
Service, su SID empieza por `MG` y va en `TWILIO_MESSAGING_SERVICE_SID`.

Mientras no este configurado SMS, usa `NOTIFICATION_SMS_ENABLED=false`. El canal SMS quedara marcado
como `SKIPPED` y no bloqueara el registro del aviso ni la transaccion blockchain de notificacion.
Cuando Twilio este listo, cambia a `NOTIFICATION_ENABLED_CHANNELS=EMAIL,SMS` y
`NOTIFICATION_SMS_ENABLED=true`.

Las plantillas incluyen una referencia opaca del aviso, sin numero ni asunto del expediente.
La aceptacion del proveedor no acredita entrega o lectura. Los proveedores reales requieren
modo JWT, con una configuracion de identidad y despliegue independiente de la demo local.

## Variables

Puedes copiar `.env.example` a `.env` si necesitas sobrescribir valores concretos, pero para el
flujo local normal basta con el perfil `local,hardhat`.
Al arrancar desde la carpeta `Backend`, Spring importa automaticamente `Backend/.env`, por lo que no
hace falta exportar manualmente las variables de negocio con `source .env`. Sigue indicando el perfil
de ejecucion en el comando o en la run configuration del IDE, por ejemplo
`SPRING_PROFILES_ACTIVE=local,hardhat mvn spring-boot:run`.
