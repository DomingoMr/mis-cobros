# Notificaciones

**Gestión de comunicaciones, intentos de envío recuperables y registros verificables en EVM.**

[![CI](https://github.com/DomingoMr/verifiable-notifications/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/DomingoMr/verifiable-notifications/actions/workflows/ci.yml)

[English](README.md) · [Español](README.es.md) · [Índice técnico (inglés)](docs/README.md) · [Demo](docs/DEMO.md) · [API](docs/API.md) · [Arquitectura](docs/ARQUITECTURA_APLICACION.md)

Aplicación Java/Spring Boot para gestionar expedientes administrativos, programar avisos por email
y SMS y registrar su ciclo de vida mediante un contrato EVM. Los destinatarios y el contenido de
las comunicaciones permanecen en PostgreSQL; el contrato almacena identificadores opacos,
compromisos criptográficos y marcas de tiempo.

El repositorio se identifica como `verifiable-notifications`; la interfaz conserva el nombre y el logo de MC FINTECH.

El problema técnico principal es coordinar base de datos, proveedor de notificaciones y blockchain
sin interpretar un timeout como envío fallido ni un hash de transacción como confirmación.

## Qué permite hacer

- Crear expedientes con destinatario, comunicación, vencimiento y calendario de avisos.
- Consultar por separado la aceptación del proveedor y la confirmación blockchain.
- Pausar, reanudar, cerrar o cancelar expedientes y descargar un PDF de evidencia.
- Restringir el acceso por permisos JWT y por la organización del token firmado.
- Probar una demo local con envíos mock y un contrato real desplegado en Hardhat.

Es un MVP funcional con verificación automática. La demo reproducible no envía emails/SMS reales
ni necesita RPC de pago, fondos o un proveedor externo de identidad. Un registro blockchain no
acredita por sí solo recepción, lectura ni validez jurídica.

## Decisiones de ingeniería

| Problema | Implementación |
| --- | --- |
| Peticiones HTTP repetidas | Idempotencia por organización: mismo contenido devuelve el mismo expediente; contenido distinto produce `409`. |
| El proveedor puede aceptar antes de un timeout | Intentos persistidos por canal y estado `DELIVERY_UNKNOWN`, sin reenvío automático del resultado incierto. |
| Se puede perder la respuesta RPC | Bytes firmados, hash y nonce guardados antes de difundir; los reintentos reutilizan la misma transacción. |
| Un hash no confirma la ejecución | Comprobación de recibo, bloque canónico y profundidad configurada antes de finalizar. |
| Separación entre organizaciones | Comprobación de titularidad en consultas, PDF y acciones; los IDs ajenos responden `404`. |
| Mantener los datos personales fuera de la cadena | Identificadores opacos y compromisos versionados on-chain; destinatarios y mensajes off-chain. |

Detalle: [arquitectura](docs/ARQUITECTURA_APLICACION.md),
[fiabilidad](docs/FIABILIDAD_NOTIFICACIONES.md) y [seguridad](docs/SEGURIDAD.md).

## Arquitectura

```mermaid
flowchart TB
    UI["Aplicación React"] -->|"HTTP / JWT"| API["API Spring Boot"]
    API <-->|"Expedientes y trabajo pendiente"| DB["PostgreSQL"]
    WORKER["Workers de envío y blockchain"] <-->|"Reclamación y resultados"| DB
    WORKER -->|"Email / SMS"| PROVIDERS["SES / Twilio o mock"]
    WORKER -->|"Transacciones y recibos"| EVM["Registro EVM"]
```

La API y los workers pertenecen a la misma aplicación Java. El navegador utiliza OIDC con
Authorization Code y PKCE en despliegues autenticados; la demo local explícita no necesita
servidor de login. Los estados de proveedor y blockchain se persisten de forma independiente.

| Capa | Tecnologías |
| --- | --- |
| Backend | Java 21, Spring Boot 4, Web3j, Spring Security, JUnit |
| Persistencia | PostgreSQL 18, Flyway V1–V7, Spring JDBC |
| Contrato | Solidity 0.8.24, OpenZeppelin 5, Hardhat, TypeScript |
| Aplicación web | React 19, TypeScript, Vite, TanStack Query, OIDC/PKCE |
| Verificación | GitHub Actions en Ubuntu, H2/PostgreSQL, Vitest, cobertura y recorridos HTTP |

## Probarlo en local

**Requisitos:** Java 21, Maven 3.9+, Node 22 (`.nvmrc`), Python 3, cliente PostgreSQL `psql`
y Docker Compose para la base dedicada. No se necesitan paquetes Python adicionales.

Desde un clon nuevo, ejecutar en la raíz:

```bash
git clone https://github.com/DomingoMr/verifiable-notifications.git notification-evidence
cd notification-evidence
docker compose -f infra/compose.validation.yml up -d --wait postgres
bash scripts/check.sh all
```

Después, ejecutar la integración desechable:

```bash
PGHOST=127.0.0.1 PGPORT=15433 PGUSER=miscobros \
PGPASSWORD=local_validation_password python3 scripts/ci-integration.py
```

La contraseña corresponde exclusivamente al servicio local de Compose. El runner crea bases
nuevas, despliega el contrato en la cadena `31337`, arranca APIs y frontend, comprueba los avisos
y el acceso con JWT firmados y elimina sus procesos, bases y tokens al terminar. El resultado
queda en `.local-validation/ci-integration/summary.json`. En repeticiones, usar otro `--log-dir`.

**Para explorar la interfaz**, seguir la [demo interactiva](docs/DEMO.md), que mantiene la aplicación
arrancada y recorre creación, envío mock, PDF y cierre confirmado.

Puertos y resolución de problemas: [guía de demo](docs/DEMO.md) y [guía de CI](docs/CI.md).
Seleccionar Java 21 mediante `JAVA_HOME` o `PATH`, y Node 22 antes de utilizar npm.

## Comportamiento verificado

[GitHub Actions](https://github.com/DomingoMr/verifiable-notifications/actions/workflows/ci.yml) ejecuta cinco jobs:
backend/H2, backend/PostgreSQL, frontend, contratos e integración.

| Comprobación | Resultado verificado |
| --- | --- |
| Backend | 153 pruebas en H2 y las mismas 153 en PostgreSQL 18 |
| Frontend | 84 pruebas, lint y build de producción |
| Contrato | 19 pruebas; cobertura del 100% en sentencias, ramas, funciones y líneas |
| Integración de avisos | 32 comprobaciones: minado pendiente, recuperación de rechazos y cierre revertido, entre otras |
| Integración JWT | 26 comprobaciones de tokens, permisos, organizaciones y límites de entrada |

Son resultados de la [ejecución de CI verificada](https://github.com/DomingoMr/verifiable-notifications/actions/runs/50137383286),
no métricas de rendimiento ni de uso en producción. Los artefactos incluyen JUnit, cobertura y
diagnósticos. [Alcance y avisos de dependencias](docs/CI.md#validación-y-límites).

## Explorar el código

El [manual técnico](docs/MANUAL_TECNICO.md) sigue la implementación desde el dominio y SQL hasta
la recuperación de envíos, transacciones EVM, identidad y pruebas. Incluye decisiones, costes,
referencias al código, ejemplos resueltos y una [referencia de recorridos técnicos](docs/RECORRIDOS_TECNICOS.md).

| Punto de entrada | Contenido |
| --- | --- |
| [Backend](Backend/README.md) | API, servicios, adaptadores y operaciones blockchain persistidas |
| [Contratos](Blockchain/README.md) | Ciclo de vida, roles, eventos y pruebas |
| [Frontend](FrontEnd/README.md) | Gestión de expedientes, acceso y estados pendientes o de error |
| [Referencia API](docs/API.md) | Rutas, peticiones, permisos y errores |
| [Guía de desarrollo](CONTRIBUTING.md) | Cambios locales, migraciones y validación |

## Límites

La aceptación del proveedor no es un acuse de recepción. El PDF no aporta una firma electrónica
ni un sello de tiempo cualificado. La profundidad de confirmación no garantiza finalidad absoluta.
El login con IdP externo, SES/Twilio reales y la operación en producción quedan fuera de la demo
automática. Los documentos de seguridad y fiabilidad detallan estos límites.

La base de desarrollo es `mcfintech_notificaciones`. No reutilizar la base `miscobros`: su esquema
es incompatible con las migraciones de notificaciones. Trasladar datos existentes requiere un
plan de migración explícito.

## Derechos y avisos de terceros

El código de la aplicación se ofrece para evaluación técnica según [LICENSE](LICENSE).
Las licencias ya declaradas por archivo, incluida la declaración MIT del contrato,
y los derechos de terceros conservan su propio alcance.
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) detalla el contrato, las dependencias
y la identidad visual de MC FINTECH.
