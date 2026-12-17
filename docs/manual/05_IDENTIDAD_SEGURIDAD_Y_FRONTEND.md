# 5. Identidad, seguridad y aplicación web

Este capítulo explica cómo una persona obtiene acceso, cómo la API decide qué puede hacer y cómo
el navegador evita mezclar datos de sesiones distintas. La referencia de rutas está en
[API.md](../API.md); aquí interesa comprender el mecanismo y poder razonar sobre sus límites.

Al terminar deberías poder seguir una petición desde el login hasta una consulta de PostgreSQL,
explicar por qué un JWT firmado no autoriza cualquier operación y diagnosticar un `401`, un `403`
o un `404` sin atribuirlos todos a «un error de autenticación».

## 5.1. El mapa de confianza

Hay tres responsabilidades diferentes:

| Componente | Responsabilidad | Lo que no debe hacer |
| --- | --- | --- |
| Proveedor de identidad, IdP | Autenticar a la persona y emitir tokens con organización y permisos fiables. | Confiar en una organización elegida libremente por quien inicia sesión. |
| Frontend React | Completar el flujo OIDC, presentar la sesión y enviar el access token. | Decidir por sí solo si un expediente pertenece a la persona. |
| API Spring Boot | Validar el access token y aplicar permisos y titularidad de cada recurso. | Tomar `organization_id` de una cabecera o del JSON del cliente. |

El proyecto **no incluye un servidor de identidad** ni un endpoint que reciba una contraseña y
emita tokens. El IdP es una dependencia externa configurable. El servidor JWKS utilizado en las
pruebas locales únicamente publica claves públicas y metadatos de prueba; no implementa login.

La separación permite integrar un IdP compatible sin construir autenticación de contraseñas en
la aplicación. Como contrapartida, hay que configurar emisor, audiencia, cliente y claims de forma
coherente. Una API bien configurada no puede compensar que el IdP asigne una organización ajena.

## 5.2. OAuth 2.0, OIDC y JWT: conceptos que no son sinónimos

**OAuth 2.0** organiza la obtención y el uso de credenciales para acceder a recursos protegidos.
**OpenID Connect, OIDC**, añade una capa de identidad sobre OAuth 2.0. **JWT** es un formato para
representar claims; no es por sí mismo un protocolo de login. El flujo OIDC puede devolver tanto
un ID token, orientado al cliente, como un access token, destinado a la API.

En este frontend se envía `user.access_token` al backend. El `id_token` se utiliza como pista
para solicitar el cierre de sesión al IdP, no como credencial para consultar expedientes.
Aceptar un ID token como si fuera un access token puede confundir quién es su destinatario;
por eso la API valida también su audiencia.

Los JWT firmados de las pruebas tienen tres partes: cabecera, payload y firma, separadas por
puntos. Decodificar las dos primeras con base64url permite leerlas, pero **no verifica la firma**.
Una firma protege integridad y autenticidad respecto de una clave; no oculta el contenido.
Un JWT firmado no es, por ello, un contenedor apropiado para datos personales que deban permanecer
secretos. El proyecto no implementa JWT cifrados ni trata un payload decodificado como identidad.

## 5.3. El login del frontend, paso a paso

Implementación: [`AuthenticationRuntime`](../../FrontEnd/src/auth/runtime.ts) y
[`authenticationConfiguration`](../../FrontEnd/src/auth/config.ts).

1. La aplicación crea un `UserManager` de `oidc-client-ts` con `response_type: "code"`.
2. Al iniciar el acceso, la biblioteca prepara estado de correlación y PKCE. Con `S256`, envía
   el desafío derivado del `code_verifier`; el verificador se conserva para el intercambio.
3. El navegador visita al IdP, donde se autentica la persona.
4. El IdP devuelve un código a `/auth/callback`; el SDK valida el estado del flujo e intercambia
   el código junto con el verificador. Un código interceptado por sí solo no basta para completar
   ese intercambio cuando el servidor aplica PKCE correctamente.
5. El runtime obtiene el access token, limpia el callback de la URL y llama al contexto de la API.
6. La aplicación solo muestra los expedientes después de verificar ese contexto y sus permisos.

Una SPA es un **cliente público**: un secreto incluido en el JavaScript descargado no permanece
secreto. PKCE vincula el intercambio al flujo que lo inició; no convierte la SPA en cliente
confidencial ni evita que un script malicioso ejecutado en su mismo origen actúe como ella.

```mermaid
sequenceDiagram
    participant UI as Navegador
    participant IDP as Proveedor OIDC
    participant API as API Java
    UI->>IDP: Autorización con state y desafío PKCE
    IDP-->>UI: Callback con código y state
    UI->>IDP: Código y code_verifier
    IDP-->>UI: Tokens
    UI->>API: GET contexto con access token
    API-->>UI: Organización, scopes y capacidades
```

En este proyecto el SDK gestiona PKCE; no hay una implementación criptográfica casera en React.
La configuración no desactiva PKCE y los tests lo comprueban. `state` correlaciona el callback
con la petición; `returnTo` conserva una ruta de navegación. El código solo acepta rutas del
mismo origen y rechaza valores como `//otro-dominio.example`, evitando convertir el retorno
en una redirección abierta.

## 5.4. La sesión se confirma contra la API

`GET /api/v1/security/context` devuelve:

```json
{
  "subject": "local-demo",
  "organizationId": "demo-local",
  "scopes": ["notifications:read", "notifications:write"],
  "mode": "demo",
  "manualNotificationsEnabled": true
}
```

Este ejemplo corresponde a la demo. En JWT, los valores proceden del principal verificado y de
la configuración real. El endpoint permite descubrir el contexto aun sin scope de lectura;
eso no permite leer expedientes. El frontend exige lectura antes de montar la aplicación.

[`SecurityContextController`](../../Backend/src/main/java/com/miscobros/security/config/SecurityContextController.java)
obtiene la identidad mediante `CurrentIdentity` y transforma autoridades `SCOPE_*` en scopes.
El frontend verifica la estructura de la respuesta y que `mode` coincida con su configuración.
Un frontend OIDC que recibiera accidentalmente una identidad de demo falla cerrado.

Esta comprobación evita dar por hecho que cualquier token emitido por el IdP tiene acceso a
esta API. **No sustituye la autorización de las operaciones posteriores**: cada petición debe
volver a pasar por la seguridad del backend.

## 5.5. Cómo valida el backend un token

[`SecurityConfig`](../../Backend/src/main/java/com/miscobros/security/config/SecurityConfig.java)
configura un OAuth2 Resource Server. `NimbusJwtDecoder.withIssuerLocation(...)` utiliza la
configuración del emisor para obtener sus claves y verificar tokens. La identidad de la API
no procede de una decodificación manual del payload en un controlador.

El validador específico está en
[`SecurityTokenValidators`](../../Backend/src/main/java/com/miscobros/security/SecurityTokenValidators.java):

| Dato | Comprobación del proyecto | Fallo que se intenta evitar |
| --- | --- | --- |
| Firma | La verifica el decoder con las claves del emisor. Los fixtures usan firmas RSA reales. | Fabricar o modificar el token. |
| `iss` | Debe corresponder al emisor configurado. | Aceptar identidades de un emisor diferente. |
| `aud` | Debe contener la audiencia configurada para la API. | Usar aquí un token destinado a otro servicio. |
| `exp` | Obligatorio; se valida temporalmente. | Aceptar indefinidamente una credencial robada o antigua. |
| `nbf` | Si existe, se comprueba; puede omitirse. | Utilizar el token antes del momento permitido. |
| `sub` | String no vacío, hasta 120 caracteres, sin controles ISO. | Identidad inválida o metadatos de auditoría manipulables. |
| `organization_id` | String de hasta 64 caracteres con patrón restringido. | Ausencia de ámbito o identificadores no aptos para el modelo. |
| Organización reservada | No admite `demo-local` ni `legacy-unassigned` en JWT. | Suplantar la demo o acceder a registros en cuarentena. |

El validador temporal explícito incorpora una tolerancia de 30 segundos. Sirve para pequeñas
diferencias de reloj, no para aceptar tokens vencidos durante horas. No hay un mecanismo
de revocación inmediata propio de la aplicación: borrar el token del navegador no invalida
automáticamente una copia que otra persona ya conserve antes de `exp`.

Tras validar, Spring representa los scopes como autoridades `SCOPE_notifications:read` y
`SCOPE_notifications:write`. `CurrentIdentity` extrae organización y sujeto del principal `Jwt`;
un worker sin autenticación registra su actividad como `system`, no inventa un usuario.

## 5.6. Autenticación, permiso y pertenencia son tres comprobaciones

Supongamos que una persona tiene un token válido de organización A y conoce el UUID de un
expediente de B. El token responde quién es y sus permisos generales; no demuestra que ese
expediente le pertenezca.

| Pregunta | Responsable | Resultado habitual cuando falla |
| --- | --- | --- |
| ¿La credencial es aceptable? | Decoder y validadores JWT. | `401`. |
| ¿La identidad tiene los scopes de la operación? | Reglas de `SecurityFilterChain`. | `403`. |
| ¿El expediente pertenece a su organización? | `CaseFileAccess` y consultas delimitadas. | `404`. |
| ¿La acción está permitida en ese estado/capacidad? | Servicios y controlador. | `403` por capacidad o `409` por conflicto de negocio. |

La regla para GET de `/api/v1/**` exige lectura. Los POST exigen **lectura y escritura**: sus
respuestas incluyen información del expediente y un token de escritura aislada no debe poder
leerla indirectamente. Es una elección del contrato actual; una API con comandos sin datos en
la respuesta podría diseñar otra combinación de permisos, sin trasladarla automáticamente a esta.

La salud es pública. `/api/v1/security/context` requiere autenticación pero no lectura. Los
métodos y rutas restantes no quedan abiertos por omisión: la configuración termina en `denyAll`.

La comprobación de titularidad está en
[`CaseFileAccess.requireOwned`](../../Backend/src/main/java/com/miscobros/casefile/application/CaseFileAccess.java).
Se utiliza para detalle, PDF y mutaciones. Listados e idempotencia también llevan organización.
Devolver `404` para un UUID ajeno reduce la revelación de existencia, pero no sustituye la
comprobación: un UUID difícil de adivinar tampoco es una autorización.

## 5.7. Aislamiento por organización y migración V7

La aplicación comparte una base PostgreSQL y delimita registros con `organization_id`.
No hay una base por cliente ni una implementación de Row Level Security de PostgreSQL.
El control reside en servicios, consultas y restricciones del modelo; una consulta nueva que
olvide ese ámbito puede abrir una brecha. Las pruebas deben cubrir también esas rutas nuevas.

[`V7`](../../Backend/src/main/resources/db/migration/V7__organization_access_boundaries.sql)
añade la organización al expediente y cambia la clave primaria de idempotencia por la pareja
`(organization_id, idempotency_key)`. Una FK compuesta relaciona cada registro idempotente con un
expediente de esa misma organización. Dos organizaciones pueden reutilizar la misma clave sin
compartir resultados; la base ayuda a impedir asociaciones incoherentes.

Los expedientes existentes pasan a `legacy-unassigned`. No se asignan al primer usuario que
acceda ni a la demo. La recuperación de su titularidad exige un proceso explícito fuera de esta
migración. Un cambio de organización no es un simple cambio cosmético de columna: afecta a
propiedad e idempotencia y necesita comprobación y trazabilidad.

La clave privada del operador blockchain es otra frontera. El aislamiento de organizaciones
no equivale a cuentas o permisos por organización dentro del contrato; la API hace cumplir esa
separación y el contrato acepta operaciones de su operador autorizado.

## 5.8. Demo explícita: otro modo de acceso, no un fallback

El modo predeterminado del backend es `jwt`. Sin emisor o audiencia válidos, el arranque falla.
No se cambia a demo al producirse un error. En frontend, una configuración OIDC incompleta
produce estado inválido, tampoco un login local automático.

La demo existe para poder probar el proyecto sin aprovisionar un IdP. Sus condiciones se validan
al arrancar y, en parte, en cada petición:

- Perfil `local` o `test`; puede acompañarlo `hardhat`, pero no perfiles ajenos a ese conjunto.
- Bind explícito del servidor a loopback y estrategia de cabeceras reenviadas `none`.
- Orígenes CORS loopback y proveedor de notificaciones `mock`.
- Si blockchain está habilitada, RPC loopback de cadena `31337`.
- Peticiones `/api/v1/` con peer loopback, sin `Forwarded` ni `X-Forwarded-*`.
- Si hay cabecera `Authorization`, se rechaza; no se mezcla demo con identidad Bearer.

[`LocalDemoAuthenticationFilter`](../../Backend/src/main/java/com/miscobros/security/config/LocalDemoAuthenticationFilter.java)
crea `RequestIdentity.localDemo()` y sus dos autoridades. No emite un token universal ni almacena
una contraseña compartida. También existe una guarda independiente que impide usar el perfil
Hardhat o la clave privada de desarrollo conocida públicamente enviada con el proyecto contra
redes externas.

Loopback limita exposición de red, pero no convierte el equipo local en un entorno hostil seguro.
Un proceso con acceso al mismo equipo puede llamar a la demo. Un túnel o proxy mal configurado
podría desvirtuar la intención del aislamiento; publicar la demo como acceso de producción no es
un caso soportado. El filtrado de cabeceras no elimina la necesidad de configurar bien la red.

## 5.9. CORS, cookies, CSRF y HTTPS

**CORS** es una política del navegador sobre peticiones entre orígenes, no una credencial de
usuario. La configuración admite por defecto `http://localhost:5173` y
`http://127.0.0.1:5173`; son orígenes distintos aunque ambos sean locales.
Permite GET/POST/OPTIONS y cabeceras `Authorization`, `Content-Type`, `Idempotency-Key`.
Expone `Location` y `Content-Disposition`, no credenciales de navegador.

Un preflight OPTIONS permitido no necesita token; la petición protegida posterior sí. `curl`
no adquiere permisos por pertenecer a un origen CORS: sigue necesitando su Bearer en modo JWT.
El bloqueo de orígenes inesperados no reemplaza scopes ni titularidad.

**CSRF** aprovecha credenciales que el navegador envía automáticamente a un destino. Aquí no se
aceptan sesión por cookie, formularios ni HTTP Basic; la API requiere Bearer explícito y el
cliente hace `credentials: "omit"`. Por esa decisión se desactiva CSRF en la API stateless.
«Stateless» por sí solo no sería justificación: cambiar a autenticación con cookies exigiría
revisar el diseño de CSRF, CORS y sesiones. Tampoco se elimina el problema de XSS.

Las URL configurables del emisor y los orígenes se validan para exigir HTTPS fuera de loopback,
sin credenciales incrustadas. Esto no configura automáticamente certificados o un proxy TLS
para servir la API. TLS, cabeceras del despliegue y custodia de secretos siguen siendo parte
de la preparación del entorno real, no una propiedad que aporta el formato JWT.

## 5.10. Dónde se guardan los tokens y qué ocurre al salir

El runtime usa dos almacenes diferentes:

| Dato | Almacenamiento del frontend | Razón y coste |
| --- | --- | --- |
| Usuario/tokens del SDK | `InMemoryWebStorage`. | No persisten en localStorage/sessionStorage; una recarga puede requerir autenticación de nuevo. |
| Access token de peticiones | Variable del módulo HTTP y del runtime. | Se entrega explícitamente a las llamadas; no es una cookie automática. |
| Estado temporal del redirect PKCE | `sessionStorage` con prefijo `mcfintech.pkce.`. | Debe sobrevivir a la navegación de ida y vuelta al IdP. No es el almacén de usuario/tokens. |

Mantener el token en memoria reduce su persistencia tras cerrar/recargar, pero no evita que un
XSS activo acceda a memoria o haga peticiones en la sesión. No es una afirmación de inmunidad
frente a robo de tokens. Una alternativa sería un BFF con cookies protegidas, que introduciría
otra arquitectura y requeriría su propio diseño de CSRF y sesión.

La renovación silenciosa está deshabilitada (`automaticSilentRenew: false`); no hay un ciclo
propio de refresh token que debas afirmar que existe. Un evento de expiración del SDK cierra el
acceso local. El logout borra primero el token y la vista antes de esperar al IdP; si falla el
cierre remoto, la aplicación comunica que el cierre global no está confirmado.

## 5.11. El fallo menos visible: respuestas de una sesión anterior

Ocultar el nombre del usuario al hacer logout no basta. Una petición puede estar en vuelo y
terminar después de iniciar otra identidad. Si su respuesta se guarda en la misma caché, podría
mostrarse información de A en la pantalla de B sin que B haya solicitado directamente esos datos.

El proyecto combina varias medidas:

1. `setApiAccessToken` incrementa `sessionGeneration` y aborta los `AbortController` pendientes.
2. Cada respuesta se vincula a la generación que la solicitó. También se comprueba esa generación
   después de leer JSON o Blob: no basta con validar solo la recepción de las cabeceras.
3. `AuthenticationRuntime.operation` descarta verificaciones de identidad que llegan tarde.
4. La aplicación React se monta con clave `revision:organizationId`. Al desmontarla cancela
   consultas y limpia su `QueryClient`.
5. La nueva identidad obtiene su propio contexto antes de mostrar expedientes.

La cancelación ayuda a ahorrar trabajo y evitar resultados no deseados; la comprobación de
generación cubre respuestas que aun así terminan. Abortar una petición del navegador no garantiza
que el servidor haya cancelado una escritura que ya estaba procesando.

## 5.12. El cliente HTTP como punto común de protección

[`apiFetch`, `readJson` y `readBlob`](../../FrontEnd/src/api/http.ts) centralizan las peticiones.
Se valida un único origen de API; fuera de loopback se exige HTTPS. Se rechazan rutas externas,
`//`, barras inversas o URL que cambien de origen. Se elimina una cabecera Authorization añadida
por quien llama y se inserta únicamente el token actual del módulo.

Las opciones son `credentials: "omit"`, `redirect: "error"`, `cache: "no-store"` y
`referrerPolicy: "no-referrer"`. Rechazar redirects evita seguir automáticamente un destino
diferente con una petición autenticada; no es necesario permitirlos para estas rutas de API.

Un `401` limpia el token y solicita acceso. Un `403` conserva la credencial válida, pero retira
la vista protegida e informa de falta de permiso. De ese modo no se resuelve una prohibición
entrando silenciosamente con otra identidad. Los mensajes de autenticación no muestran el
cuerpo interno enviado por el servidor; los errores 5xx o no JSON utilizan mensajes de respaldo.

Los GET pueden reintentarse con límite; las mutaciones de TanStack Query tienen `retry: false`.
El cliente de creación genera una clave idempotente por invocación. Una repetición manual que
cree una clave nueva no se deduplica como la misma petición: la garantía del servidor requiere
reutilizar la misma clave y payload cuando realmente se reintenta una operación incierta.

## 5.13. Interfaz útil y autoridad real

El frontend muestra botones y rutas según `canWrite` y `manualNotificationsEnabled`. Esto evita
acciones inútiles y permite una experiencia de solo lectura; no protege por sí solo la API.
Una persona puede construir HTTP sin utilizar React, de modo que el backend aplica las mismas
restricciones siempre.

La validación de formulario usa Zod y comprueba, entre otros campos, DNI/NIE/CIF, teléfono español
de nueve dígitos y fecha no pasada. El DTO Java tiene sus propias restricciones: `taxId` y teléfono
no vacíos con límites de tamaño; admite fecha pasada y limita el horizonte futuro. **No son
contratos idénticos.** La plantilla HTTP con `TEST-LOCAL` es sintética y válida para la API, pero
no debe copiarse al formulario esperando superar la validación española.

La diferencia no permite saltarse autenticación, pero muestra una mejora pendiente de coherencia
de reglas: si el requisito de dominio exigiera validar identificación fiscal en todas las vías,
debería añadirse al backend y al contrato de API, no confiar solo en Zod. Cambiarlo exigiría revisar
compatibilidad y pruebas, en vez de afirmar que ya existe.

Para enlaces de explorador, [`safeExternalUrl`](../../FrontEnd/src/api/safeExternalUrl.ts) permite
HTTPS o HTTP loopback y rechaza credenciales y esquemas ejecutables. Esto evita renderizar una
URL `javascript:` como un enlace válido. No es una lista de dominios de confianza ni una revisión
del contenido del sitio enlazado.

## 5.14. Límites de entrada y privacidad

[`ApiRequestLimitsFilter`](../../Backend/src/main/java/com/miscobros/security/config/ApiRequestLimitsFilter.java)
se aplica después de Spring Security a `/api/`, excepto OPTIONS. Añade `Cache-Control: no-store`
y cuenta presupuestos por organización antes de llegar al controlador:

- 240 peticiones por minuto y organización, con un sublímite de 60 POST; configurables.
- Ventana fija calculada con `clock.millis() / 60000`, no ventana deslizante.
- Un mapa sincronizado local, limitado a 1024 organizaciones activas de la ventana.
- `429` y `Retry-After: 60` cuando se agota el presupuesto.
- POST de hasta 128 KiB reales: se lee como máximo un byte adicional para detectar exceso,
  incluso sin `Content-Length` o con transferencia chunked.

Una ventana fija admite concentración cerca de sus bordes. Varias réplicas tendrían presupuestos
independientes y reiniciar el proceso borra el mapa. No hay Redis, límite distribuido, cuota por
IP ni una garantía anti-DDoS. Leer cuerpos de tamaño acotado también consume recursos; el límite
de aplicación debe acompañarse de configuración del servidor y de la infraestructura.

Los errores de validación y JSON malformado no repiten los datos rechazados. El PDF requiere la
misma titularidad que el detalle y también se entrega sin caché HTTP. Eso no impide que una persona
autorizada guarde el PDF descargado, ni equivale a cifrarlo en disco.

Los datos personales, salts y metadatos siguen en PostgreSQL. `kms-key-id` es metadato del esquema
de compromiso, no una integración con KMS ni cifrado de columnas. Que los mensajes al proveedor
usen referencias opacas y que el contrato no publique PII reduce exposición; no elimina la
necesidad de proteger la base, copias, credenciales y accesos operativos.

## 5.15. Evidencia: qué está probado y qué falta probar

| Pruebas que debes saber localizar | Qué puedes comprobar en ellas |
| --- | --- |
| [SecurityConfigTests](../../Backend/src/test/java/com/miscobros/security/config/SecurityConfigTests.java) | Firma, issuer/audience, exp/nbf, scopes, organizaciones reservadas, demo restrictiva y CORS. |
| [OrganizationAccessTests](../../Backend/src/test/java/com/miscobros/casefile/OrganizationAccessTests.java) | Un token de A no puede listar, consultar, modificar ni descargar el PDF de B; cabeceras no suplantan identidad. |
| [ApiRequestLimitsFilterTests](../../Backend/src/test/java/com/miscobros/security/config/ApiRequestLimitsFilterTests.java) | Tamaño real sin Content-Length, conservación del body válido y presupuestos con reloj controlado. |
| [runtime.test.ts](../../FrontEnd/src/auth/runtime.test.ts) | Callback, almacenes, falta de configuración, logout, expiración y respuestas de identidad tardías. |
| [http.test.ts](../../FrontEnd/src/api/http.test.ts) | Origen, token actual, cookies/redirects, cancelación y JSON/PDF de sesiones anteriores. |
| [safeExternalUrl.test.ts](../../FrontEnd/src/api/safeExternalUrl.test.ts) | Protocolos permitidos y rechazo de enlaces peligrosos o hosts que aparentan ser locales. |

Los recorridos HTTP JWT usan tokens firmados y un JWKS local. Los tests del frontend simulan el
SDK OIDC: **no se ha completado un login de navegador contra un IdP externo** como parte de esa
validación. No hay un pentest formal ni una demostración de aislamiento distribuido bajo carga.
La [CI](../CI.md) explica el alcance y conserva la diferencia entre prueba y garantía operativa.

## 5.16. Seis preguntas de entrevista con respuesta razonada

### 1. «Ya he decodificado el JWT y veo org-a. ¿Por qué no puedo confiar en eso?»

Porque decodificar es leer, no verificar quién emitió el contenido. Primero debo validar firma,
issuer, audiencia y vigencia; después extraer la organización del principal validado. Incluso
entonces comprobaré la pertenencia del expediente y los scopes. En el proyecto esos pasos están
separados entre el decoder, los validadores, `CurrentIdentity` y `CaseFileAccess`.

### 2. «¿Por qué un token de escritura sin lectura recibe 403?»

Porque los POST devuelven el detalle del expediente. Permitir escritura aislada abriría una vía
indirecta de lectura. La regla es una propiedad de estas respuestas, no una ley universal de REST.
Podría rediseñar comandos que no devuelvan datos, pero tendría que revisar el cliente y las reglas,
no limitarme a quitar un scope de Spring Security.

### 3. «¿Mantener el token en memoria hace segura la SPA frente a XSS?»

No. Evita persistirlo como usuario/token en almacenamiento web, pero un script malicioso activo
puede operar dentro de la sesión. Hay que proteger dependencias, contenido renderizado, orígenes
y despliegue. Una opción distinta es un BFF; su coste es añadir un componente servidor y rediseñar
cookies, CSRF y sesión. La elección actual tiene un coste visible: las recargas pueden requerir login.

### 4. «¿Por qué no basta con limpiar la caché al cerrar sesión?»

Porque una respuesta pendiente puede llegar después de la limpieza y repoblarla. Por eso se
abortan peticiones, se verifican generaciones incluso después de leer cuerpos y se desmonta el
QueryClient de la identidad anterior. Hay pruebas tanto de respuestas HTTP tardías como de JSON
que termina de parsearse después del logout. El aborto del cliente no garantiza rollback servidor.

### 5. «Si tengo cinco réplicas, ¿sigue habiendo una cuota de 240 peticiones por organización?»

No como cuota global: cada proceso tiene su mapa. Para exigir un presupuesto compartido necesitaría
un mecanismo coordinado, por ejemplo un gateway o contador distribuido, con política de fallo y
medidas frente a picos. Tampoco debo vender una cuota de aplicación como protección completa contra
DDoS. Aquí se eligió una protección local acotada y comprobable, no se implementó esa infraestructura.

### 6. «¿Por qué devolver 404 a alguien autenticado cuyo expediente pertenece a otra organización?»

Para no revelar por la respuesta si existe un UUID ajeno. Primero se validan token y scopes; después
la comprobación de titularidad se presenta como no encontrado. La propiedad importante es que
todas las rutas de ID, incluido PDF y mutaciones, apliquen ese límite. La opacidad del UUID solo
reduce adivinación, no reemplaza autorización ni constituye anonimato.

## 5.17. Tres ejercicios de estudio con solución

### Ejercicio A — diagnostica respuestas sin ejecutar ataques

Para un token de organización A, clasifica estos casos: firma modificada; audiencia de otra API;
solo lectura al pausar; lectura válida al descargar el PDF de B; ambos scopes al disparar un aviso
manual cuando la capacidad está deshabilitada. Hazlo sobre papel y luego localiza un test de cada caso.

<details>
<summary>Solución y criterio de comprobación</summary>

Firma modificada y audiencia errónea: `401`. Falta de escritura al pausar: `403`. PDF de B: `404`
si la identidad tiene lectura válida. Capacidad manual deshabilitada: `403` aunque existan ambos
scopes. Los casos están en `SecurityConfigTests` y `OrganizationAccessTests`. Si faltan antes los
scopes, se detiene en ese límite y no debe asumirse que llegará a la comprobación de pertenencia.

</details>

### Ejercicio B — reproduce una carrera leyendo el test

En `http.test.ts`, busca el caso de JSON que termina después del logout. Dibuja: petición A,
respuesta con cabeceras, cierre de sesión, final de `response.json()`. Explica qué sucedería si
solo se llamase `AbortController.abort()` y se eliminase la comprobación posterior de generación.
No hace falta modificar código ni utilizar cuentas reales.

<details>
<summary>Solución y criterio de comprobación</summary>

Una operación ya avanzada podría completar la lectura y entregar datos de A cuando la sesión
ha cambiado. `readJson` comprueba la generación después de `response.json()` y lanza `AbortError`
si ya no corresponde. `readBlob` aplica la misma política al PDF. La nueva sesión no debería aceptar
esas respuestas. El test no demuestra que el servidor cancele trabajo ya recibido.

</details>

### Ejercicio C — prepara una revisión del contrato de validación

Compara `caseFileFormSchema.ts` con `CreateCaseFileRequest.java`. Anota tres restricciones de UX
que no coincidan exactamente y decide dónde debería estar una regla obligatoria para todos los
clientes. Explica por qué los datos HTTP sintéticos de la demo no pasan necesariamente el formulario.

<details>
<summary>Solución y criterio de comprobación</summary>

El formulario valida identificación fiscal española, teléfono local de nueve dígitos y fecha no
pasada. El backend exige campos no vacíos/acotados y admite fecha pasada; además limita el futuro
a 366 días. `TEST-LOCAL` no es un DNI/NIE/CIF válido para Zod. Una regla obligatoria de dominio debe
aplicarse en el backend y documentarse/probarse en su API. La validación de UX puede anticiparla,
pero ningún frontend controla todas las peticiones posibles. Esta es una diferencia a explicar
y una mejora potencial, no una funcionalidad que ya esté implementada.

</details>

## 5.18. Lecturas primarias para ampliar

El código y los tests enlazados definen el comportamiento de esta aplicación. Estas referencias
explican los mecanismos generales; no implican que todas sus opciones estén implementadas aquí:

- [RFC 7519: JSON Web Token](https://www.rfc-editor.org/rfc/rfc7519.html).
- [OpenID Connect Core 1.0](https://openid.net/specs/openid-connect-core-1_0.html).
- [RFC 7636: PKCE](https://www.rfc-editor.org/rfc/rfc7636.html).
- [Spring Security: Resource Server JWT](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html).
- [Spring Security: CSRF](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html).
- [oidc-client-ts: UserManager y configuración](https://authts.github.io/oidc-client-ts/).

Para configurar una instancia, seguir [Frontend](../../FrontEnd/README.md),
[Backend](../../Backend/README.md) y [Seguridad](../SEGURIDAD.md). Para explorar el comportamiento
con datos ficticios y proveedor mock, utilizar [DEMO.md](../DEMO.md).
