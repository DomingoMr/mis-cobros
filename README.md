# MC Fintech Notificaciones

MVP para trazabilidad y evidencia digital de comunicaciones administrativas. La plataforma
centraliza expedientes, destinatarios, comunicaciones, vencimientos y avisos automaticos, y registra
huellas verificables en blockchain sin publicar datos personales ni contenido sensible on-chain.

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
- Node.js 20.19 o superior.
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
npm install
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
SPRING_PROFILES_ACTIVE=local,hardhat mvn spring-boot:run
```

Notificaciones externas:

Por defecto el backend usa `NOTIFICATION_PROVIDER=mock`, que simula el envio de emails y SMS. Para
enviar notificaciones reales, configura Amazon SES para email y Twilio para SMS, y arranca el
backend con `NOTIFICATION_PROVIDER=aws`. Los nombres de variables y secrets se mantienen para no
romper despliegues existentes.

Frontend:

```bash
cd FrontEnd
npm install
npm run dev
```
