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

Backend:

```bash
cd Backend
mvn spring-boot:run
```

Frontend:

```bash
cd FrontEnd
npm install
npm run dev
```
