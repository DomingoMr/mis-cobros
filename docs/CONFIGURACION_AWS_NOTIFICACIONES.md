# Integración opcional con Amazon SES y Twilio

La aplicación incluye un adaptador para EMAIL con Amazon SES y SMS con Twilio. Ambos se
seleccionan mediante `NOTIFICATION_PROVIDER=aws`, por compatibilidad con el nombre de la
configuración original; ese valor también activa Twilio para el canal SMS.

La demo y la CI utilizan exclusivamente `mock`. Las pruebas del adaptador simulan los SDK:
**la validación publicada no incluye envíos reales a SES/Twilio**. Esta guía describe la
configuración que admite el código, no un despliegue de producción certificado.

## Separación de entornos

| Entorno | Configuración |
| --- | --- |
| Demo reproducible | `SECURITY_MODE=demo`, proveedor `mock`, loopback y, si se habilita blockchain, Hardhat 31337. |
| Integración externa | `SECURITY_MODE=jwt`, emisor y audiencia propios, proveedor `aws` y canales seleccionados expresamente. |

El modo demo rechaza proveedores externos. Copiar `Backend/.env.example` no prepara una
integración externa: ese archivo selecciona la demo. Deben sustituirse sus valores de seguridad
y perfiles por los del entorno JWT, como se explica en [SEGURIDAD.md](SEGURIDAD.md). No usar
el servidor JWKS de las pruebas como proveedor de identidad de la aplicación.

## EMAIL: Amazon SES

El código usa `SesV2Client.sendEmail`, con un remitente, un destinatario y contenido de texto.
Antes de probar el envío, prepara una identidad de remitente en la región elegida y los permisos
SES de la identidad de ejecución. Las restricciones del sandbox se aplican por región; consulta
la documentación oficial de [identidades](https://docs.aws.amazon.com/ses/latest/dg/verify-addresses-and-domains.html)
y [acceso y límites de envío](https://docs.aws.amazon.com/ses/latest/dg/request-production-access.html).

| Variable | Uso |
| --- | --- |
| `AWS_REGION` | Región del cliente SES y de la identidad de envío. |
| `AWS_SES_FROM_EMAIL` | Dirección de remitente verificada para esa configuración. |
| `AWS_SES_FROM_NAME` | Nombre que acompaña al remitente; no es una credencial. |
| `AWS_SES_REPLY_TO_EMAIL` | Buzón de respuesta opcional. |
| `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` | Credenciales estáticas opcionales del adaptador actual. No incluirlas en Git. |

Si ambas credenciales estáticas están presentes, el código usa `StaticCredentialsProvider`.
Si están vacías, utiliza `DefaultCredentialsProvider`, que permite resolver credenciales desde
el entorno AWS compatible, por ejemplo un rol de ejecución. No basta con escribir el nombre
de un rol en una variable de esta aplicación: debe estar aprovisionado en el despliegue.
La [cadena de credenciales del SDK Java](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/credentials-chain.html)
describe los mecanismos disponibles. No se ha validado aquí un despliegue AWS concreto.

Ejemplo de opciones de la aplicación para EMAIL, sin secretos ni envío automático:

```properties
SECURITY_MODE=jwt
OIDC_ISSUER_URI=https://identity.example.invalid/issuer
OIDC_AUDIENCE=notifications-api
NOTIFICATION_PROVIDER=aws
NOTIFICATION_ENABLED_CHANNELS=EMAIL
NOTIFICATION_EMAIL_ENABLED=true
NOTIFICATION_SMS_ENABLED=false
NOTIFICATION_MANUAL_ENABLED=false
NOTIFICATION_SIMULATION_ENABLED=false
BLOCKCHAIN_ENABLED=false
AWS_REGION=eu-west-1
AWS_SES_FROM_EMAIL=notifications@example.invalid
AWS_SES_FROM_NAME=MC Fintech Notificaciones
```

Los dominios `.invalid` son marcadores que deben sustituirse por servicios propios. El ejemplo
no es una configuración lista para arrancar: además necesita base de datos, un emisor JWT real,
identidad SES y credenciales de ejecución. Mantiene desactivados los disparadores de envío
hasta que se decida realizar una prueba controlada.

## SMS: Twilio

El adaptador admite un Messaging Service o un número de origen. Comprueba en la
[guía oficial de SMS](https://www.twilio.com/docs/messaging/quickstart) los requisitos actuales
de tu cuenta y los destinatarios permitidos antes de realizar una prueba.

| Variable | Uso |
| --- | --- |
| `TWILIO_ACCOUNT_SID` | Account SID; el adaptador exige prefijo `AC`. |
| `TWILIO_AUTH_TOKEN` | Credencial de la cuenta; no incluirla en Git ni en capturas. |
| `TWILIO_MESSAGING_SERVICE_SID` | Messaging Service con prefijo `MG`; tiene prioridad si está configurado. |
| `TWILIO_FROM_PHONE_NUMBER` | Alternativa al Messaging Service: número de origen en formato E.164. |
| `TWILIO_SMS_DEFAULT_COUNTRY_CODE` | Prefijo para normalizar números nacionales; `+34` por defecto. |

Para incluir SMS, configura las credenciales por el canal de secretos del entorno y cambia:

```properties
NOTIFICATION_ENABLED_CHANNELS=EMAIL,SMS
NOTIFICATION_SMS_ENABLED=true
```

Un canal solo se envía si está incluido en `NOTIFICATION_ENABLED_CHANNELS` y su indicador
`NOTIFICATION_EMAIL_ENABLED` o `NOTIFICATION_SMS_ENABLED` está activo. Cuando el despachador
procesa una fila de un canal deshabilitado, la marca `SKIPPED` sin llamar al proveedor.

## Disparo y comprobación de una prueba controlada

Configurar las credenciales no activa por sí solo el envío. El disparador programado se habilita
con `NOTIFICATION_SIMULATION_ENABLED=true`; pese al nombre histórico, utiliza el proveedor
configurado y puede efectuar envíos reales cuando este es `aws`.

El disparador manual exige `NOTIFICATION_MANUAL_ENABLED=true`, un expediente activo y, si se
usa blockchain, su creación confirmada. La API JWT exige los scopes `notifications:read` y
`notifications:write`; una petición válida identifica la secuencia explícitamente:

```http
POST /api/v1/case-files/{id}/notifications/simulate?sequenceNumber=1
Authorization: Bearer <access-token-del-emisor-propio>
```

La ruta conserva `simulate` por compatibilidad; **no significa que el proveedor sea simulado**.
El valor de `NOTIFICATION_PROVIDER` determina si se llama a un servicio externo. El detalle
de permisos, peticiones y respuestas está en [API.md](API.md).

En una prueba decidida expresamente, utiliza un expediente y destinatarios de prueba propios.
Después, comprueba el detalle de la API y la fila correspondiente en
`case_file_notification_schedule`: `status`, `provider`, `provider_message_id`, `sent_at` y
`attempts`. Los valores de proveedor esperados son `AWS_SES` para EMAIL y `TWILIO` para SMS.
Contrasta el identificador con el registro del proveedor; el estado `SENT` de esta aplicación
significa aceptación por el proveedor, no entrega ni lectura.

Un resultado incierto queda en `DELIVERY_UNKNOWN` y requiere reconciliación antes de otro
intento. Los SDK no hacen reintentos de transporte automáticos; el despachador controla los
rechazos reintentables. La evidencia blockchain se procesa por separado y su confirmación
tampoco demuestra entrega al destinatario. Véase [FIABILIDAD_NOTIFICACIONES.md](FIABILIDAD_NOTIFICACIONES.md).

## Alcance de privacidad y operación

Los mensajes actuales solo incluyen una referencia opaca del aviso e instrucciones para
consultar el canal de la unidad emisora. No incluyen el expediente, su asunto, NIF, documentos
ni el contenido completo. No hay un portal de destinatario ni un enlace de descarga firmado
implementados por esta integración.

La aplicación no incorpora webhooks de rebotes, quejas o confirmación de entrega de estos
proveedores. Su conciliación, la custodia de credenciales y la configuración del proveedor
forman parte de la preparación del despliegue; no deben presentarse como funcionalidades ya
probadas por el recorrido local. Los controles de acceso y límites existentes se detallan en
[SEGURIDAD.md](SEGURIDAD.md).
