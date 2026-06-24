# Configuracion SES y Twilio para notificaciones

Esta guia describe como preparar Amazon SES para emails transaccionales y Twilio para SMS.

## 1. Crear cuenta y region

1. Crea una cuenta en AWS.
2. Activa MFA en el usuario root.
3. Crea un usuario IAM o, preferiblemente en produccion, un rol IAM para la aplicacion.
4. Elige una region para SES, por ejemplo `eu-west-1`.

La identidad SES se verifica por region. Si cambias de region, tendras que verificar el dominio de
nuevo.

## 2. Verificar dominio en Amazon SES

1. Entra en Amazon SES.
2. Ve a `Configuration > Identities`.
3. Crea una identidad de tipo `Domain`.
4. Introduce el dominio de notificaciones, por ejemplo `mcnotifica.com`.
5. Activa DKIM.
6. Copia los registros DNS que muestra AWS.
7. Anade esos registros en tu proveedor DNS.
8. Espera a que SES muestre la identidad como `Verified`.

Una vez verificado el dominio, SES permite enviar desde direcciones del dominio, como
`noreplay@mcnotifica.com`.

Recomendacion:

- Usar `noreplay@mcnotifica.com` como remitente.
- Configurar `Reply-To` solo si existe un buzon operativo para respuestas.
- Mantener el correo corporativo normal en Google Workspace, Microsoft 365 u otro proveedor si ya
  existe. SES solo se usa como motor de envio transaccional.

## 3. Configurar autenticacion del dominio

Configura como minimo:

- DKIM: registros CNAME proporcionados por SES.
- SPF: autorizar a SES en el dominio o subdominio de envio.
- DMARC: politica inicial conservadora, por ejemplo `p=none`, y endurecer despues.

Si usas `MAIL FROM` personalizado, crea un subdominio como `mail.mcnotifica.com` y configura los
registros MX/TXT que indique SES.

## 4. Sacar SES del sandbox

Las cuentas nuevas de SES empiezan en sandbox. En sandbox solo puedes enviar a destinatarios
verificados y hay limites bajos.

Para produccion:

1. En Amazon SES, abre `Account dashboard`.
2. Pulsa `Request production access`.
3. Selecciona tipo de correo `Transactional`.
4. Indica la web del proyecto.
5. Explica que se enviaran avisos transaccionales vinculados a reclamaciones creadas por usuarios
   registrados.
6. Confirma que tienes proceso para gestionar rebotes y quejas.

Hasta que AWS apruebe la salida del sandbox, no podras enviar a cualquier destinatario real.

## 5. Preparar permisos IAM

Permisos minimos para que la aplicacion envie emails con SES:

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": [
        "ses:SendEmail",
        "ses:SendRawEmail"
      ],
      "Resource": "*"
    }
  ]
}
```

En produccion, limita los recursos y condiciones tanto como sea posible. Los permisos SMS ya no van
por AWS; se configuran en Twilio.

## 6. Configurar SMS en Twilio

1. Crea o entra en tu cuenta de Twilio.
2. Copia `Account SID` y `Auth Token`.
3. Compra o selecciona un numero Twilio con capacidad SMS.
4. Copia ese numero en formato E.164, por ejemplo `+15017122661`.
5. Si estas en una cuenta trial, verifica tambien el numero destinatario de pruebas.

Los SMS se cobran por segmento. Evita textos largos, enlaces extensos y caracteres que puedan forzar
codificacion Unicode cuando no sean necesarios.

## 7. Variables del backend

```bash
NOTIFICATION_PROVIDER=aws
NOTIFICATION_ENABLED_CHANNELS=EMAIL
NOTIFICATION_EMAIL_ENABLED=true
NOTIFICATION_SMS_ENABLED=false
AWS_REGION=eu-north-1
AWS_ACCESS_KEY_ID=...
AWS_SECRET_ACCESS_KEY=...
AWS_SES_FROM_EMAIL=noreplay@mcnotifica.com
AWS_SES_FROM_NAME=MisCobros
AWS_SES_REPLY_TO_EMAIL=
TWILIO_ACCOUNT_SID=
TWILIO_AUTH_TOKEN=
TWILIO_MESSAGING_SERVICE_SID=
TWILIO_FROM_PHONE_NUMBER=
TWILIO_SMS_DEFAULT_COUNTRY_CODE=+34
```

En AWS, sustituye claves estaticas por IAM Role siempre que sea posible.

Para activar SMS con Twilio:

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

`TWILIO_ACCOUNT_SID` debe ser el Account SID de Twilio y empezar por `AC`. El SID que empieza por
`MG` es el Messaging Service SID y debe configurarse en `TWILIO_MESSAGING_SERVICE_SID`.

Mientras Twilio no este configurado, deja `NOTIFICATION_SMS_ENABLED=false`. El backend marcara SMS
como `SKIPPED` y no intentara llamar a Twilio aunque exista una fila SMS pendiente.

## 8. Prueba de extremo a extremo

1. Arranca la base de datos.
2. Arranca Hardhat y despliega el contrato si quieres registrar tambien en blockchain.
3. Arranca backend con `NOTIFICATION_PROVIDER=aws`.
4. Crea una reclamacion.
5. Fuerza un aviso desde la pantalla de detalle.
6. Comprueba en base de datos que `debt_notification_schedule` tenga para email:
   - `status = SENT`
   - `provider = AWS_SES`
   - `provider_message_id` informado
   - `sent_at` informado
   - la fila SMS en `SKIPPED` si estas probando con `NOTIFICATION_SMS_ENABLED=false`
7. Si SMS esta activo, comprueba que la fila SMS tenga `provider = TWILIO`.
8. Comprueba en SES/Twilio las metricas de envio.
9. Comprueba en la pantalla de detalle que aparece la transaccion blockchain de notificacion si
   `BLOCKCHAIN_ENABLED=true`.

## 9. Seguridad y proteccion de datos

- No enviar datos sensibles de deuda en SMS.
- No enviar importes, NIF/CIF, IBAN ni motivo detallado en texto plano.
- Usar el email/SMS como aviso de comunicacion pendiente.
- Para consulta detallada, usar portal seguro con autenticacion o enlace temporal firmado.
- Guardar rebotes, quejas y fallos de entrega para auditoria.
- Tener contrato/DPA con AWS y Twilio, y documentar el tratamiento en el registro RGPD.
