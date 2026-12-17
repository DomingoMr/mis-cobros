# Despliegue del registro de notificaciones

El recorrido validado utiliza Hardhat en loopback y proveedores de entrega mock.
También existen scripts de despliegue y verificación para Polygon Amoy y mainnet.
Esos scripts requieren configuración propia y no constituyen una validación de
operación en una red pública.

## Requisitos y comprobaciones

Desde la raíz del repositorio, selecciona Node 22 con la versión de `.nvmrc`. En el
directorio `Blockchain/`:

```bash
npm ci
npm run build
npm run typecheck
npm run lint
npm run coverage:ci
npm run build
```

La última compilación restaura los artefactos normales después de instrumentar la
cobertura. También se puede ejecutar el conjunto desde la raíz con
`bash scripts/check.sh blockchain`. La CI genera JUnit y cobertura; sus comandos y
resultados están en [CI.md](../../docs/CI.md).

## Demo local con Hardhat

La demo no necesita crear `Blockchain/.env` ni utilizar una clave de una red real.
La plantilla `.env.example` contiene placeholders que se deben sustituir o retirar
antes de cargarla: en particular, `DEPLOYER_PRIVATE_KEY` y `LOCAL_ADMIN_ADDRESS`
no son valores utilizables tal como aparecen en ella.

En una terminal, desde `Blockchain/`:

```bash
npm run node:local -- --hostname 127.0.0.1
```

En otra terminal, desde el mismo directorio:

```bash
npm run deploy:local
```

La red local tiene chain ID `31337` y el RPC predeterminado es
`http://127.0.0.1:8545`. `deploy:local` utiliza la primera cuenta Hardhat como `admin`
y operador; no utiliza `ADMIN_ADDRESS`. Solo establece `LOCAL_ADMIN_ADDRESS` si
quieres deliberadamente otra cuenta local. El backend necesitará un firmante con
`OPERATOR_ROLE`.

El script imprime las variables `BLOCKCHAIN_*` que deben configurar el backend,
incluida la dirección recién desplegada. La clave indicada debe ser la clave privada
de desarrollo de la cuenta Hardhat elegida, conocida públicamente y mostrada por el nodo; nunca una clave
con fondos reales. Para conectar toda la aplicación, consulta el
[README principal](../../README.md) y el [README backend](../../Backend/README.md).

Hardhat conserva la cadena en memoria. Tras reiniciar el nodo hay que volver a
desplegar y comprobar la dirección del contrato y el estado de la base de datos.
Una base que conserva hashes y nonces de la cadena anterior no es una demo nueva:
utiliza una base local desechable nueva para repetir la validación. El script
`python3 scripts/ci-integration.py`, ejecutado desde la raíz con los requisitos de
[CI.md](../../docs/CI.md), crea y retira sus propias bases y servicios.

La guarda de desarrollo del backend restringe la clave Hardhat conocida y el perfil
`hardhat` a RPC loopback y chain ID `31337`. Esta protección no convierte las cuentas
de desarrollo en credenciales apropiadas para otros entornos.

## Configuración de Polygon

Configura las variables en el entorno de la terminal o en un `.env` local ignorado
por Git. Completa únicamente los valores que correspondan a tu despliegue:

| Variable                  | Uso                                                                                    |
| ------------------------- | -------------------------------------------------------------------------------------- |
| `DEPLOYER_PRIVATE_KEY`    | Clave del firmante que paga el despliegue; no utilizar claves Hardhat.                 |
| `ADMIN_ADDRESS`           | Cuenta que recibe los tres roles del constructor. Si se omite, los recibe el deployer. |
| `POLYGON_AMOY_RPC_URL`    | RPC para la red `polygonAmoy`, chain ID `80002`.                                       |
| `POLYGON_MAINNET_RPC_URL` | RPC para la red `polygonMainnet`, chain ID `137`.                                      |
| `POLYGONSCAN_API_KEY`     | Credencial del explorador para verificar el contrato.                                  |
| `VERIFY`                  | Con valor `true`, solicita verificación al terminar el despliegue.                     |

Selecciona conscientemente la cuenta de administración. Los scripts externos no
detienen el despliegue para pedir confirmación ni exigen que `ADMIN_ADDRESS` esté
definida; si falta, utilizan la cuenta deployer. El constructor rechaza la dirección
cero. La administración puede residir en una multisig, pero su creación y custodia
no forman parte de este repositorio.

### Amoy

Desde `Blockchain/`:

```bash
npm run deploy:amoy
```

Para desplegar y solicitar verificación en el mismo proceso:

```bash
VERIFY=true npm run deploy:amoy
```

### Mainnet

El comando que utiliza `polygonMainnet` es:

```bash
npm run deploy:mainnet
```

Un despliegue en mainnet requiere decisiones de custodia, permisos, gas,
confirmaciones, protección de datos, monitorización y respuesta a incidentes, además
de revisión del contrato y del conjunto de la aplicación. La cobertura de pruebas
no sustituye esas decisiones ni una auditoría independiente. Este documento no
afirma que el proyecto esté preparado para producción por ejecutar el comando.

## Verificación y roles

Para verificar un contrato ya desplegado, configura su dirección en
`NOTIFICATION_EVIDENCE_REGISTRY_ADDRESS` —o su alias
`BLOCKCHAIN_NOTIFICATION_REGISTRY_ADDRESS`— y el `ADMIN_ADDRESS` exacto utilizado
como argumento del constructor. Después ejecuta, según la red:

```bash
npm run verify:amoy
```

```bash
npm run verify:mainnet
```

El nombre `NOTIFICATION_REGISTRY_ADDRESS` no es leído por el script de verificación.
La verificación del código en el explorador y la confirmación de una transacción
son comprobaciones diferentes.

El constructor concede `DEFAULT_ADMIN_ROLE`, `OPERATOR_ROLE` y `PAUSER_ROLE` a
`admin`. Si el backend utiliza otra cuenta, la administración debe otorgarle
`OPERATOR_ROLE`. Los scripts no asignan ni revocan automáticamente roles a cuentas
adicionales. Una vez desplegado, el backend necesita RPC, chain ID, dirección de
contrato y credenciales de su propio firmante coherentes con esa red.

## Análisis adicional y límites

`npm run slither` es un comando disponible para una instalación externa de Slither.
El workflow actual no lo ejecuta y no se presenta como una comprobación superada.
Los avisos de dependencias y los límites de seguridad están descritos en
[SEGURIDAD.md](../../docs/SEGURIDAD.md); el funcionamiento del relayer y sus límites
de recuperación, en [FIABILIDAD_NOTIFICACIONES.md](../../docs/FIABILIDAD_NOTIFICACIONES.md).
