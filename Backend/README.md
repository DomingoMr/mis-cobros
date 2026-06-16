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

Para arrancar contra una red Hardhat local, primero levanta el nodo y despliega el contrato desde
`Blockchain/`. Si el nodo Hardhat esta recien arrancado y `DebtRegistry` es el primer contrato
desplegado, el perfil `hardhat` ya trae la configuracion completa:

```text
BLOCKCHAIN_ENABLED=true
BLOCKCHAIN_CHAIN_ID=31337
BLOCKCHAIN_RPC_URL=http://127.0.0.1:8545
BLOCKCHAIN_DEBT_REGISTRY_ADDRESS=0x5FbDB2315678afecb367f032d93F642f64180aa3
```

Ejemplo:

```bash
SPRING_PROFILES_ACTIVE=local,hardhat mvn spring-boot:run
```

Si despliegas otro contrato antes o cambias la direccion local, sobrescribe solo
`BLOCKCHAIN_DEBT_REGISTRY_ADDRESS` desde el IDE o la terminal.

## Perfiles

- `local`: desarrollo contra PostgreSQL local.
- `hardhat`: activa blockchain local contra Hardhat Network.
- `test`: pruebas automatizadas.

## Variables

Puedes copiar `.env.example` a `.env` si necesitas sobrescribir valores concretos, pero para el
flujo local normal basta con el perfil `local,hardhat`.
