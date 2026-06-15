# MisCobros Backend

Backend Spring Boot para API, persistencia, integraciones blockchain, workers e indexacion.

Este scaffold no implementa funcionalidad de negocio todavia. Solo deja preparado el entorno
base siguiendo `docs/ARQUITECTURA_APLICACION.md` y `docs/GUIA_DESARROLLO_IA.md`.

## Requisitos

- Java 21 o superior.
- Maven 3.9 o superior.
- PostgreSQL local desde `infra/docker-compose.yml`, expuesto en `localhost:5433`.

## Comandos

```bash
mvn spring-boot:run
mvn test
mvn verify
```

## Perfiles

- `local`: desarrollo contra PostgreSQL local.
- `test`: pruebas automatizadas.

## Variables

Copiar `.env.example` a `.env` o configurar el entorno desde el IDE.
