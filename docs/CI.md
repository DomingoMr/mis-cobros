# Integración continua

El workflow [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) comprueba el
backend, el frontend, los contratos y dos recorridos HTTP de integración. Se ejecuta
en cada push, pull request o lanzamiento manual. GitHub solo descubre workflows en
la raíz del repositorio; se ha retirado el archivo que estaba dentro de `Blockchain/`.

## Comprobaciones

| Job | Comando principal | Qué comprueba |
| --- | --- | --- |
| Backend / H2 | `bash scripts/check.sh backend-h2` | Pruebas Java y empaquetado del JAR con Maven `verify`. |
| Backend / PostgreSQL 18 | `bash scripts/check.sh backend-postgres` | La misma suite sobre una base de datos PostgreSQL nueva, con Flyway y validación del esquema. |
| Frontend | `bash scripts/check.sh frontend` | Instalación desde lockfile, lint, Vitest con JUnit, build y auditoría npm. |
| Contratos | `bash scripts/check.sh blockchain` | Instalación desde lockfile, compilación, TypeScript, Solhint, formato, pruebas con cobertura y auditoría npm. |
| Integración | `python3 scripts/ci-integration.py` | PostgreSQL, Hardhat 31337, API demo, frontend HTTP y una segunda API con JWT firmados. |

Los cuatro primeros jobs son independientes. Integración solo se ejecuta si todos
terminan correctamente y reutiliza el JAR que ha superado las pruebas de H2. La
compilación normal de contratos se restaura después de instrumentar la cobertura.

## Ejecución local

Requisitos: Java 21, Maven, Node 22 —versión en `.nvmrc`—, Python 3 y, para las pruebas
PostgreSQL y de integración, un servidor PostgreSQL 18 local con cliente `psql`.
No se necesitan paquetes Python adicionales. Selecciona Java 21 con `JAVA_HOME` si
el comando `java` de tu equipo apunta a una versión anterior.

Desde la raíz del repositorio:

```bash
bash scripts/check.sh all
```

`all` ejecuta backend/H2, frontend y contratos. PostgreSQL e integración se ejecutan
por separado porque necesitan un servicio de base de datos disponible. Los comandos
de frontend y contratos incluyen `npm ci`; la integración presupone esas dependencias
instaladas y el JAR empaquetado.

Para la suite PostgreSQL, crea **una base nueva por ejecución** con nombre
`notificaciones_ci_*` y configura `CI_DATABASE_URL`, `CI_DATABASE_USERNAME` y
`CI_DATABASE_PASSWORD` antes de invocar `backend-postgres`. El script rechaza URL
externas, credenciales dentro de la URL y nombres ajenos a ese prefijo. La suite
utiliza claves de idempotencia fijas: no se debe reutilizar una base con datos de
otra ejecución. Este comando no elimina la base; su creación y retirada corresponden
al entorno de pruebas. GitHub la obtiene del servicio efímero del job.

Para repetir la integración con el servicio local dedicado de
[`infra/compose.validation.yml`](../infra/compose.validation.yml):

```bash
export PGHOST=127.0.0.1
export PGPORT=15433
export PGUSER=miscobros
export PGPASSWORD=local_validation_password
python3 scripts/ci-integration.py
```

Esta contraseña pertenece exclusivamente al servicio local de validación. En GitHub
se usa otra contraseña desechable del servicio del job. El usuario PostgreSQL de
integración debe poder crear bases de datos. El script crea dos bases de nombre único
y las elimina al terminar; no utiliza las bases existentes de la aplicación.

La integración necesita libres los puertos `8080`, `5173`, `8545`, `18080` y `18081`.
Se detiene si alguno está ocupado. Los diagnósticos quedan en
`.local-validation/ci-integration/`, excluidos de Git. Si ese directorio ya contiene
una ejecución, usa un destino nuevo, por ejemplo:

```bash
python3 scripts/ci-integration.py --log-dir .local-validation/ci-integration-02
```

Para entornos con un repositorio Maven o proxy propio, `check.sh` admite
`CI_MAVEN_REPO`, `CI_MAVEN_SETTINGS` y `CI_MAVEN_OFFLINE=1`. En macOS puede ser necesario
`JAVA_TOOL_OPTIONS=-Djava.net.preferIPv4Stack=true`; el workflow ya lo establece.

## Aislamiento y diagnósticos

La integración fuerza el proveedor `mock`, desactiva el envío automático y configura
exclusivamente RPC y servicios de identidad en loopback. El backend se ejecuta desde
un directorio temporal privado, con un entorno controlado y sin cargar el `.env`
habitual. No se necesitan credenciales SES, Twilio, Polygon ni un proveedor de login
externo. Hardhat utiliza sus cuentas públicas de desarrollo en una cadena nueva.

Las pruebas de entrega incluyen transacciones pendientes, repeticiones idempotentes,
recuperación del rechazo del nodo y un cierre revertido. Las pruebas JWT verifican
firmas y claims reales, permisos, separación entre organizaciones, acceso a PDF,
límites de entrada y respuestas sin datos personales rechazados. El fixture JWKS no
es un proveedor de login: el inicio de sesión OIDC del navegador no se prueba de
extremo a extremo en este workflow.

El script detiene únicamente los grupos de procesos que ha creado y retira sus dos
bases y su directorio privado, también ante errores o señales SIGTERM/SIGINT. Los JWT se
generan en ese directorio privado, fuera de los artefactos, y se eliminan al terminar.
Los logs se redactan para retirar JWT y claves de desarrollo antes de su publicación.
Un fallo de pruebas o de limpieza hace fallar el job.

Las Actions oficiales se fijan a commits completos. El workflow solo tiene permiso
de lectura del repositorio, no conserva credenciales Git y tiene tiempos máximos y
cancelación de ejecuciones anteriores de la misma rama. Los artefactos se limitan a
JUnit, cobertura, build y logs/resumen de integración; nunca se sube todo el directorio
de validación. Los informes se conservan siete días y el JAR de intercambio un día.

## Validación y límites

Validación local del 17 de diciembre de 2026:

- Backend: **153 pruebas** correctas con H2 y otras **153 con PostgreSQL 18.7**.
- Frontend: **84 pruebas**, lint y build correctos; informe JUnit generado.
- Contratos: **19 pruebas**, lint y TypeScript correctos; cobertura del contrato del
  **100%** en sentencias, ramas, funciones y líneas; informe JUnit generado.
- Integración automática: **32 comprobaciones de entrega** y **26 de seguridad JWT**
  correctas sobre bases nuevas, con limpieza confirmada; recorrido completo en 52 segundos.
- Interrupción deliberada con servicios iniciados: salida no exitosa y limpieza
  correcta de procesos, bases y tokens. Puerto ocupado: ejecución rechazada sin
  detener el servicio existente. El fixture JWT también devuelve error y retira sus
  tokens si no puede abrir su puerto.
- Auditoría npm: frontend sin avisos; herramientas de contratos con **27 bajos y
  18 moderados**, sin altos ni críticos. El umbral de CI es `--audit-level=high`.
- Sintaxis de workflow validada con `actionlint 1.7.12`; sintaxis Bash/Python y
  espacios del diff comprobados.

Evidencia local excluida de Git: `.local-validation/ci-integration-run2/summary.json`,
`.local-validation/ci-integration-interrupted/summary.json` y
`.local-validation/logs/ci-runner-failure-checks.json`. Los resultados de cada componente
están en `.local-validation/logs/ci-check-*.log`.

La [primera ejecución en GitHub](https://github.com/DomingoMr/verifiable-notifications/actions/runs/50137383286)
del commit `59c2759` terminó correctamente en Ubuntu 24.04, con los cinco jobs en verde.
Los artefactos descargados confirman 153 pruebas con H2, 153 con PostgreSQL, 84 de
frontend y 19 de contratos, todas sin fallos, errores ni omisiones. La integración
completó 32 comprobaciones de entrega y 26 de JWT en 77 segundos, con limpieza
confirmada de sus recursos. Esa validación se realizó en la rama de trabajo
`codex/notificaciones-bloque-4`. El estado vigente se consulta en
[GitHub Actions](https://github.com/DomingoMr/verifiable-notifications/actions/workflows/ci.yml).

No se ha incorporado Slither a este pipeline ni un análisis exhaustivo de dependencias
Java. La cobertura de contratos no equivale a una auditoría de seguridad. Las
limitaciones de proveedores, finalidad y despliegue están en
[`FIABILIDAD_NOTIFICACIONES.md`](FIABILIDAD_NOTIFICACIONES.md) y
[`SEGURIDAD.md`](SEGURIDAD.md).
