# Frontend de Notificaciones

Aplicación React 19 con TypeScript, Vite 7 y TanStack Query. Permite crear
expedientes notificables, consultar su calendario y operaciones blockchain,
ejecutar acciones autorizadas y descargar el PDF de evidencia. La autenticación
OIDC usa Authorization Code con PKCE mediante `oidc-client-ts`.

## Demo local

Requisitos: Node.js **22.24.0**, fijado en [`.nvmrc`](../.nvmrc), npm y el
[backend local](../Backend/README.md) escuchando en el puerto `8080`.
Desde la raíz del repositorio:

```bash
cd FrontEnd
npm ci
VITE_AUTH_MODE=demo \
VITE_API_BASE_URL=http://127.0.0.1:8080 \
npm run dev -- --host 127.0.0.1
```

Abre `http://127.0.0.1:5173`. El modo demo solo admite navegador y API en loopback;
el backend debe usar `SECURITY_MODE=demo` y proveedor `mock`. El archivo público
`.env.development` también selecciona demo al ejecutar `npm run dev`, pero el
comando anterior deja ambos valores explícitos. El puerto es fijo: Vite falla si
`5173` ya está ocupado. El recorrido con blockchain está en [DEMO.md](../docs/DEMO.md).

| Ruta | Pantalla |
| --- | --- |
| `/` | Bandeja, contadores y acceso a expedientes |
| `/expedientes/nuevo` | Formulario de expediente, destinatario, emisor y comunicación |
| `/expedientes/:caseFileId` | Detalle, calendario, PDF, acciones y transacciones blockchain |

## Integración con un proveedor OIDC

Las compilaciones de producción usan `oidc` por defecto. Necesitan un proveedor
configurado; el repositorio no incluye uno. Para probar OIDC durante el desarrollo,
establece los valores en **`.env.development.local`**, que tiene prioridad sobre
la selección de demo de `.env.development`:

```dotenv
VITE_AUTH_MODE=oidc
VITE_API_BASE_URL=http://127.0.0.1:8080
VITE_OIDC_AUTHORITY=http://127.0.0.1:8081/realms/miscobros
VITE_OIDC_CLIENT_ID=miscobros-frontend
VITE_OIDC_SCOPE="openid profile notifications:read notifications:write"
```

Los valores de emisor y cliente son un ejemplo de configuración, no un servicio
de identidad disponible en el proyecto. El backend debe usar modo `jwt`, el mismo
emisor en `OIDC_ISSUER_URI` y la audiencia real de la API en `OIDC_AUDIENCE`.
`VITE_OIDC_RESOURCE` permite indicar un resource indicator cuando lo requiere el IdP.

Registra un cliente público con PKCE y estas URL para el origen local anterior:

| Uso | URL |
| --- | --- |
| Callback de acceso | `http://127.0.0.1:5173/auth/callback` |
| Retorno de cierre de sesión | `http://127.0.0.1:5173/auth/logout` |
| Origen permitido | `http://127.0.0.1:5173` |

El IdP debe emitir el access token con audiencia de la API, scopes y claim firmado
`organization_id`. La organización la asigna el emisor tras verificar la pertenencia
del usuario. El frontend consulta `/api/v1/security/context` antes de mostrar los
expedientes y adapta los controles a los permisos devueltos; el backend sigue
comprobando cada acceso.

Para despliegues utiliza los orígenes HTTPS correspondientes y configura también
CORS en el backend. Todas las variables `VITE_*` se incorporan al código público
del navegador: solo deben contener configuración pública. Reinicia Vite tras cambiar
los archivos de entorno y vuelve a compilar cuando cambien los valores de un build.

## Sesión y permisos

Los tokens permanecen en memoria; `sessionStorage` guarda únicamente el estado
transitorio del redirect PKCE. No hay renovación silenciosa automática. Recargar
la página puede requerir iniciar sesión de nuevo con el IdP.

Al cerrar sesión o cambiar de identidad se abortan peticiones y se vacía la caché
de expedientes. Un `401` limpia el token y solicita acceso; un `403` retira la vista
protegida y presenta acceso restringido. Las peticiones omiten cookies, rechazan
redirecciones de la API y evitan caché HTTP. Los botones de envío manual solo aparecen
cuando el contexto del backend lo permite.

## Pruebas y compilación

Desde `FrontEnd/`:

```bash
npm run lint
npm test
npm run test:ci
npm run build
```

`test:ci` genera `reports/junit.xml`; `build` comprueba TypeScript y genera `dist/`.
`npm run preview` sirve ese build en el puerto `4173`; no es un servidor de producción.
Configura un origen OIDC y CORS que coincida con el puerto utilizado si pruebas el
build con autenticación.

Desde la raíz, `bash scripts/check.sh frontend` ejecuta la instalación desde lockfile,
lint, JUnit, build y auditoría npm. La validación publicada completa **84 pruebas**;
el detalle y los informes están en [CI](../docs/CI.md).

Las pruebas frontend simulan el SDK OIDC; no incluyen el login completo de navegador
contra un IdP externo. El recorrido HTTP JWT del backend usa firmas reales y un JWKS
local de prueba. Configuración y límites: [Seguridad](../docs/SEGURIDAD.md).
