# Backend de Notificaciones

API REST y trabajadores de entrega y registro blockchain. Gestiona expedientes,
calendarios de avisos EMAIL/SMS, permisos por organización y exportación de evidencia
en PDF. El registro blockchain conserva su progreso por separado de la aceptación
de cada canal por el proveedor.

| Componente | Tecnología |
| --- | --- |
| API y seguridad | Java 21, Spring Boot 4.0.10, Spring Security JWT |
| Persistencia | PostgreSQL 18, Flyway y Spring JDBC |
| Blockchain | Web3j 5.0.2; adaptador al contrato `NotificationEvidenceRegistry` |
| Entrega | Proveedor `mock`, Amazon SES para EMAIL y Twilio para SMS |
| Verificación | JUnit, Mockito, H2 y la misma suite sobre PostgreSQL |

## Arranque de la demo local

Requisitos: Java 21, Maven 3.9 o posterior y Docker Compose para PostgreSQL. Desde
la raíz del repositorio:

```bash
docker compose -f infra/docker-compose.yml up -d postgres
cd Backend
SPRING_PROFILES_ACTIVE=local \
SECURITY_MODE=demo \
DATABASE_URL=jdbc:postgresql://127.0.0.1:5433/mcfintech_notificaciones \
DATABASE_USERNAME=miscobros \
DATABASE_PASSWORD=miscobros_dev_password \
NOTIFICATION_PROVIDER=mock \
NOTIFICATION_SIMULATION_ENABLED=false \
BLOCKCHAIN_ENABLED=false \
mvn spring-boot:run
```

Esta variante permite recorrer la aplicación sin un nodo blockchain: la creación
queda `PENDING_ONCHAIN` y no genera confirmaciones on-chain. La API escucha en
`http://127.0.0.1:8080`; la salud se consulta en `/actuator/health`. Flyway aplica
las migraciones V1–V7 y comprueba su historial y checksums. Los repositorios de negocio
usan JDBC: sin entidades JPA, `ddl-auto: validate` no comprueba todo ese esquema SQL.
Las pruebas con PostgreSQL ejercitan las consultas reales. Las credenciales anteriores
pertenecen al servicio local de desarrollo definido en Compose.

No hace falta copiar `.env.example` para esta demo. Si ya existe `Backend/.env`,
Spring lo importa al arrancar desde `Backend/`; las variables explícitas del
comando tienen prioridad. Los datos históricos quedan en `legacy-unassigned` y
no se asignan automáticamente a la organización de demo.

### Demo con Hardhat

El recorrido completo está en [DEMO.md](../docs/DEMO.md). Primero sigue el arranque
y despliegue de [Blockchain](../Blockchain/README.md). En el comando anterior
sustituye `SPRING_PROFILES_ACTIVE=local` por `SPRING_PROFILES_ACTIVE=local,hardhat` y
`BLOCKCHAIN_ENABLED=false` por `BLOCKCHAIN_ENABLED=true`.

El perfil Hardhat utiliza RPC `http://127.0.0.1:8545`, cadena `31337` y la cuenta
pública de desarrollo de Hardhat. Su dirección predeterminada de contrato corresponde
al **primer despliegue de una cadena nueva**; si cambia, configura
`BLOCKCHAIN_NOTIFICATION_REGISTRY_ADDRESS` con la dirección mostrada al desplegar.
Estas cuentas no deben recibir fondos ni usarse en redes públicas.

Los perfiles `local` y `test` permiten demo, y `hardhat` puede acompañarlos. La demo
exige escucha en loopback, proveedor `mock`, orígenes CORS locales y, si activa
blockchain, RPC local con cadena `31337`. Rechaza autenticación Bearer y cabeceras
de proxy. Una configuración que incumpla estas condiciones impide el arranque o
rechaza la petición.

## Acceso con JWT y proveedores reales

Fuera de la demo el modo predeterminado es `jwt`. Requiere `OIDC_ISSUER_URI` y
`OIDC_AUDIENCE`, un emisor accesible con sus claves públicas y un access token con
`sub`, `organization_id` y scopes válidos. La API no emite tokens ni contiene un
servidor de login. Los datos de organización proceden del token verificado.

Para consultas se exige `notifications:read`; los POST necesitan también
`notifications:write`. El envío manual está deshabilitado por defecto fuera de
`local`/`test`. La configuración de un proveedor de identidad y sus redirecciones
está en [Seguridad](../docs/SEGURIDAD.md) y [Frontend](../FrontEnd/README.md).

El selector `NOTIFICATION_PROVIDER=aws` utiliza Amazon SES para EMAIL y Twilio para
SMS. Debe ejecutarse en modo JWT y con una configuración independiente de la demo.
Variables y preparación de proveedores: [Configuración de notificaciones AWS y
Twilio](../docs/CONFIGURACION_AWS_NOTIFICACIONES.md). Mantén desactivados los canales
que no estén configurados; los canales deshabilitados quedan `SKIPPED`.

La aceptación del proveedor no acredita entrega ni lectura. Un resultado incierto
queda `DELIVERY_UNKNOWN` y requiere reconciliación, sin reenvío automático.
El [documento de fiabilidad](../docs/FIABILIDAD_NOTIFICACIONES.md) explica las
confirmaciones, reintentos, concurrencia y límites operativos.

## API y comprobaciones

El [manual de backend y datos](../docs/manual/02_BACKEND_Y_DATOS.md) explica las transacciones,
restricciones, calendario, consultas y PDF. La [referencia de recorridos técnicos](../docs/RECORRIDOS_TECNICOS.md)
documenta los flujos, sus resultados esperados y las decisiones que los condicionan.

La [referencia HTTP](../docs/API.md) documenta rutas, permisos, payloads, errores,
idempotencia y estados. La creación exige `Idempotency-Key`; el envío manual
identifica la secuencia explícitamente.

Desde `Backend/`:

```bash
mvn test
mvn verify
```

Desde la raíz, para usar los mismos comandos que CI:

```bash
bash scripts/check.sh backend-h2
bash scripts/check.sh backend-postgres
```

La segunda orden requiere una base PostgreSQL nueva y variables `CI_DATABASE_*`.
La [guía de CI](../docs/CI.md) documenta su creación, los informes JUnit y los
recorridos HTTP con Hardhat y JWT. En la validación publicada pasan 153 pruebas
tanto con H2 como con PostgreSQL 18.7. El recorrido JWT usa un JWKS local de prueba;
no acredita un login completo contra un IdP externo.
