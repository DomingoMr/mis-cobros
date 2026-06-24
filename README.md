# MisCobros

Aplicacion comercial para registrar compromisos de deuda con trazabilidad en Polygon y datos
privados off-chain.

## Estructura

- `Blockchain/`: contratos inteligentes Hardhat ya existentes.
- `Backend/`: API, workers e integraciones Spring Boot.
- `FrontEnd/`: aplicacion React/Vite.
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

PostgreSQL queda expuesto en `localhost:5433` para no interferir con instalaciones locales
que ya usen el puerto `5432`.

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

Si el nodo Hardhat esta recien arrancado y este es el primer despliegue, el backend ya conoce la
direccion local deterministica del contrato mediante el perfil `hardhat`.

Backend:

```bash
cd Backend
SPRING_PROFILES_ACTIVE=local,hardhat mvn spring-boot:run
```

Notificaciones externas:

Por defecto el backend usa `NOTIFICATION_PROVIDER=mock`, que simula el envio de emails y SMS.
Para enviar notificaciones reales, configura Amazon SES para email y Twilio para SMS, y arranca el backend con
`NOTIFICATION_PROVIDER=aws`. Los detalles estan en `Backend/README.md`.

Frontend:

```bash
cd FrontEnd
npm install
npm run dev
```
