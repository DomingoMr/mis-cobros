# MC Fintech Notificaciones

MVP para trazabilidad y evidencia digital de comunicaciones administrativas. La plataforma
centraliza expedientes, destinatarios, comunicaciones, vencimientos y avisos automaticos, y registra
huellas verificables en blockchain sin publicar datos personales ni contenido sensible on-chain.

La API utiliza JWT con permisos y aislamiento por organizacion. El frontend integra OIDC con
Authorization Code y PKCE; la demo local es un modo explicito con proveedores simulados.
Configuracion, migracion de datos y limites: [docs/SEGURIDAD.md](docs/SEGURIDAD.md).

## Alcance del MVP

- Crear expedientes notificables con clasificacion documental, unidad responsable, destinatario,
  plantilla, prioridad y fecha limite de respuesta.
- Generar un calendario de avisos cada 3 dias habiles hasta el vencimiento.
- Enviar avisos por email y SMS usando los mismos proveedores y secretos ya existentes: Amazon SES
  y Twilio.
- Registrar en blockchain la creacion, cierre/cancelacion y cada aviso enviado mediante
  `NotificationEvidenceRegistry`.
- Descargar un PDF de evidencia con expediente, calendario, transacciones y compromiso
  criptografico.

## Reutilizacion del MVP anterior

- Reusable sin cambios de proveedor: envio SES/Twilio, configuracion de canales, secrets,
  normalizacion de SMS y modo `mock`.
- Reusable adaptado: idempotencia, generacion de calendarios, compromiso criptografico, outbox de
  transacciones blockchain, PDF de evidencia, API Spring y shell React/Vite.
- Retirado del dominio: importes, IBAN, deudor/acreedor, concepto economico de deuda y rutas
  `/debts`.

## Estructura

- `Blockchain/`: contrato Hardhat `NotificationEvidenceRegistry`.
- `Backend/`: API, workers, persistencia, notificaciones y relayer blockchain Spring Boot.
- `FrontEnd/`: aplicacion React/Vite de expedientes y comunicaciones.
- `infra/`: servicios locales de desarrollo, empezando por PostgreSQL.
- `docs/`: arquitectura y guia de desarrollo para IA.

## Primer arranque local

Requisitos recomendados:

- Java 21 o superior.
- Maven 3.9 o superior.
- Node.js 22.24.0 (version fijada en `.nvmrc` y `.tool-versions`).
- Docker Desktop o compatible.

Base de datos:

```bash
docker compose -f infra/docker-compose.yml up -d postgres
```

PostgreSQL queda expuesto en `localhost:5433` para no interferir con instalaciones locales que ya
usen el puerto `5432`. La base local por defecto es `mcfintech_notificaciones`; si vienes de la
rama del MVP de deudas y conservas la base `miscobros`, crea esta base nueva para evitar conflictos
de checksums Flyway.

Blockchain local con Hardhat:

```bash
cd Blockchain
npm ci
npm run node:local
```

En otra terminal:

```bash
cd Blockchain
npm run deploy:local
```

Backend:

```bash
cd Backend
SPRING_PROFILES_ACTIVE=local,hardhat NOTIFICATION_PROVIDER=mock mvn spring-boot:run
```

Notificaciones externas:

Por defecto el backend usa `NOTIFICATION_PROVIDER=mock`, que simula el envio de emails y SMS. Para
enviar notificaciones reales, configura Amazon SES para email y Twilio para SMS, y arranca el
backend con `NOTIFICATION_PROVIDER=aws`. Los nombres de variables y secrets se mantienen para no
romper despliegues existentes.

Frontend:

```bash
cd FrontEnd
npm ci
npm run dev
```

## Validacion local

Los comandos de pruebas, los resultados y los limites de la validacion estan en
[docs/VALIDACION_LOCAL.md](docs/VALIDACION_LOCAL.md). El recorrido HTTP con datos ficticios se
puede repetir con `python3 scripts/smoke-local.py --confirm-mock` sobre una instancia local
dedicada con el proveedor de notificaciones `mock` y Hardhat en la cadena `31337`.

El flujo de confirmaciones, reintentos y deduplicacion esta descrito en
[docs/FIABILIDAD_NOTIFICACIONES.md](docs/FIABILIDAD_NOTIFICACIONES.md). Para comprobar tambien
minado pendiente, recuperacion de un rechazo del nodo y transacciones revertidas sobre un nodo
Hardhat de validacion, usar `python3 scripts/smoke-local.py --confirm-mock --exercise-failures`.

## Integración continua

El [workflow de CI](.github/workflows/ci.yml) ejecuta las pruebas del backend con H2 y
PostgreSQL 18, lint y pruebas del frontend, cobertura de contratos y recorridos HTTP
con Hardhat y JWT. Los mismos comandos se pueden ejecutar localmente con
`bash scripts/check.sh all` y `python3 scripts/ci-integration.py`.
Requisitos, aislamiento, informes y límites: [docs/CI.md](docs/CI.md).
