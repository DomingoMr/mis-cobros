# Seguridad y aislamiento entre organizaciones

> Los controles descritos siguen formando parte de la aplicación. La evidencia de este
> documento corresponde al bloque 3; la ejecución posterior en GitHub y los comandos de
> validación actuales se encuentran en [CI.md](CI.md).

Validación del bloque 3 · 17 de diciembre de 2026.

Este documento describe los controles implementados y las pruebas locales completadas en ese
bloque. Se trabajó en `codex/notificaciones-bloque-3`; los cambios se publicaron posteriormente
en GitHub y superaron los cinco jobs descritos en [CI.md](CI.md).

## Autenticación y autorización

El backend usa JWT por defecto y falla de forma cerrada si faltan `OIDC_ISSUER_URI` u
`OIDC_AUDIENCE`. Es un resource server Bearer sin sesión: cookies, HTTP Basic y formularios
no autentican. Verifica firma mediante las claves del emisor, `iss`, `aud`, caducidad `exp`,
`nbf` cuando existe, `sub` válido y `organization_id`. La tolerancia temporal es de 30 segundos.
Rechaza los identificadores reservados `demo-local` y `legacy-unassigned` en JWT.

Las consultas GET de la API requieren `notifications:read`; las operaciones POST requieren
ambos scopes, `notifications:read` y `notifications:write`, porque devuelven datos del expediente.
`/api/v1/security/context` exige autenticación y devuelve la identidad
verificada; el endpoint de salud permanece público. CORS utiliza orígenes exactos, sin
credenciales de navegador. Emisor y orígenes requieren HTTPS, salvo HTTP en loopback.

La demo se selecciona explícitamente con `SECURITY_MODE=demo`. Solo arranca con perfiles
`local` o `test`, opcionalmente `hardhat`, escucha explícita en loopback, entrega `mock` y sin
confianza en cabeceras de proxy. Si blockchain está habilitada, exige RPC local y cadena
Hardhat `31337`. Cada petición a `/api/v1/` rechaza `Authorization`, `Forwarded` y
`X-Forwarded-*`, además de conexiones que no provengan de loopback. El backend no expone
un endpoint emisor de tokens.

## Integración OIDC del frontend

El frontend incorpora Authorization Code con PKCE mediante `oidc-client-ts`. Los tokens quedan
en memoria; únicamente el estado transitorio del redirect PKCE utiliza `sessionStorage`.
Antes de mostrar expedientes consulta el contexto del backend. Las peticiones autenticadas
usan un único origen de API, omiten cookies, rechazan redirects y evitan caché HTTP.

Al cerrar sesión o cambiar la identidad se abortan peticiones pendientes y se vacía la caché
de consultas. Un 401 elimina el token y solicita acceso de nuevo; un 403 desmonta la vista
protegida y presenta acceso restringido. Los permisos de la interfaz acompañan los controles
obligatorios del backend.

`npm run dev` selecciona la demo mediante el archivo público `.env.development`, únicamente
en loopback. Las compilaciones de producción usan OIDC por defecto y requieren configurar el IdP.

Para integrar un proveedor se deben configurar:

| Componente | Configuración |
| --- | --- |
| Backend | `OIDC_ISSUER_URI`, `OIDC_AUDIENCE` |
| Frontend | `VITE_AUTH_MODE=oidc`, `VITE_OIDC_AUTHORITY`, `VITE_OIDC_CLIENT_ID` |
| Cliente público del IdP | Redirect `/auth/callback` y retorno de logout `/auth/logout` sobre el origen autorizado |
| Access token | `sub`, audiencia de la API, scopes y claim firmado `organization_id` |

El IdP debe asignar la organización después de verificar la pertenencia del usuario. No se
acepta una organización elegida por el navegador. Las variables `VITE_*` son públicas: no
deben contener secretos, claves privadas ni tokens.

No hay un IdP externo real configurado ni se ha probado su login completo en navegador.
Las pruebas frontend simulan el SDK. El recorrido HTTP JWT sí emplea firmas reales y un
JWKS local de prueba; esa fixture no es un proveedor de login.

## Propiedad, migración y límites

Todos los accesos por identificador, incluidos PDF y cambios de estado, comprueban la
organización. Un expediente ajeno responde 404, igual que uno inexistente. Los listados
filtran por organización: `limit` predeterminado 100, máximo 200, y `offset` entre 0 y 10000.
La idempotencia se delimita por organización y la auditoría registra el actor autenticado;
los trabajadores sin usuario se identifican como `system`.

V7 pone los registros históricos en cuarentena bajo `legacy-unassigned`, sin autoasignarlos.
Sobre una copia PostgreSQL del estado V6 se preservaron diez expedientes, diez registros
de idempotencia, hashes y commitments; las siete migraciones finalizaron con éxito y la API
de demo no pudo listar esos datos. Una asignación posterior requiere verificar titularidad.

Los POST admiten como máximo 128 KiB de cuerpo, contando bytes leídos incluso con transferencia
chunked. Los calendarios se limitan a 366 días y 100 lotes. El presupuesto predeterminado por
organización es 240 peticiones y 60 escrituras por minuto; responde 429 con `Retry-After`.
Se conserva en memoria de un solo proceso: no incorpora Redis ni ofrece una garantía contra DDoS.

## Privacidad, secretos y dependencias

Las plantillas EMAIL/SMS usan una referencia opaca del aviso y omiten asunto y número de
expediente. Los errores de validación y JSON malformado devuelven mensajes genéricos sin
repetir valores personales ni entregarlos al registro automático de excepciones. Los
`toString()` sensibles redactan claves, URL configuradas y transacciones firmadas. Una guarda
impide usar el perfil Hardhat o su clave privada de desarrollo conocida públicamente en redes externas.

Se revisó el historial Git completo: diez commits y 290 blobs únicos, con un binario omitido.
No se detectaron credenciales reales; el hallazgo corresponde a la clave conocida de Hardhat.
Los `.env` ignorados no se leyeron. Informe: `.local-validation/logs/security-git-history-audit.json`.

Spring Boot quedó en 4.0.10 y Tomcat en 11.0.30. `npm audit` informa cero avisos en frontend
y 45 en herramientas de contratos: 18 moderados y 27 bajos, sin altos ni críticos. Los overrides
temporales `mocha → serialize-javascript 7.1.5` y `solc → tmp 0.2.7` cruzan rangos upstream;
se probaron sus APIs consumidoras y deben seguirse y retirarse cuando upstream los admita.
Detalle: `.local-validation/logs/dependency-summary.md`. No se realizó SCA exhaustivo del backend.

## Evidencia y alcance pendiente

Pasaron 153/153 pruebas backend en PostgreSQL 18.7 y H2; 84/84 frontend, lint y build;
19/19 contratos en ejecución normal y paralela, con cobertura del contrato del 100%;
32/32 comprobaciones demo con PostgreSQL/Hardhat y 26/26 JWT por HTTP. Los logs locales
están excluidos de Git.

No se realizó pentest formal. Quedan a cargo del despliegue el aprovisionamiento del IdP,
TLS y la configuración de producción. La reconciliación de aceptaciones inciertas de los
proveedores y las limitaciones de finalidad blockchain siguen descritas en
[FIABILIDAD_NOTIFICACIONES.md](FIABILIDAD_NOTIFICACIONES.md).

Referencias de diseño: [Spring Security Resource Server JWT](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html)
y [OWASP API1: autorización por objeto](https://api-security.owasp.org/editions/2023/en/0xa1-broken-object-level-authorization/).
