# Glosario del proyecto

[Índice del manual](../MANUAL_TECNICO.md)

Este glosario reúne 50 términos utilizados en el código y en el manual. Las definiciones
se refieren a esta aplicación: conocer el término no implica que cualquier variante de
esa tecnología esté implementada. Cada entrada relaciona el concepto con el comportamiento
del expediente y precisa una confusión que conviene evitar.

## Backend y datos

Ampliar en [Backend, dominio y persistencia](02_BACKEND_Y_DATOS.md).

| Término | Significado en este proyecto | Confusión que conviene evitar |
| --- | --- | --- |
| **DTO** | Objeto de entrada o salida de la API, como `CreateCaseFileRequest`, que define qué datos intercambia el cliente. | No es una tabla ni obliga a exponer todos los campos que persiste el backend. |
| **`record` de Java** | Forma de declarar un portador de datos con componentes finales, utilizada para payloads, respuestas y resultados de SQL. | No es una entidad JPA y no garantiza inmutabilidad profunda de cualquier objeto que contenga. |
| **Inyección de dependencias —DI—** | Spring proporciona los colaboradores que un servicio declara en su constructor, como repositorio, calculador de compromisos o proveedor. | No significa que una única instancia se ejecute secuencialmente ni resuelve la concurrencia de peticiones. |
| **JDBC** | API de acceso SQL que el proyecto usa mediante `NamedParameterJdbcTemplate` y parámetros con nombre. | Usar JDBC explícito no elimina la necesidad de transacciones, índices y mapeo de resultados. |
| **JPA** | Especificación ORM cuyo starter está presente en las dependencias, aunque el modelo actual de expedientes no contiene entidades JPA. | No atribuyas a Hibernate la persistencia de relaciones que aquí están implementadas mediante SQL JDBC. |
| **Transacción** | Unidad de cambios de PostgreSQL que confirma o revierte juntas escrituras como expediente, calendario y clave idempotente. | La transacción local no abarca también al proveedor email/SMS y al nodo EVM. |
| **Aislamiento** | Regla que determina qué cambios concurrentes puede observar una transacción de base de datos. | `readOnly=true` no equivale a configurar un snapshot repetible de todas las consultas. |
| **CAS / actualización condicional** | Patrón de cambiar una fila solo si conserva el estado esperado; el claim de un canal lo realiza con un `UPDATE ... WHERE status ...`. | No es necesariamente una instrucción CAS de CPU ni un bloqueo Java que cubra todas las instancias. |
| **Idempotencia** | Repetir organización, clave y contenido devuelve el mismo expediente sin crear otra intención de alta. | No exige una respuesta HTTP idéntica en cada lectura ni una entrega externa «exactamente una vez». |
| **Flyway** | Herramienta que aplica y registra las migraciones V1–V7 del esquema de notificaciones. | Validar su historial no verifica por sí solo todos los comportamientos del SQL ni permite reutilizar el esquema incompatible de la base `miscobros`. |

## Entrega y recuperación

Ampliar en [Entrega de avisos y recuperación de fallos](03_ENTREGA_Y_RECUPERACION.md).

| Término | Significado en este proyecto | Confusión que conviene evitar |
| --- | --- | --- |
| **Outbox / intención persistida** | Registro de trabajo guardado junto con el cambio de negocio para poder externalizar el efecto después del commit. | `outbox_events` no es un broker independiente: la recuperación blockchain efectiva trabaja sobre `blockchain_transactions`. |
| **Intento de proveedor** | Reclamación persistida de un canal con identificador de intento antes de invocar el adaptador de email o SMS. | Una secuencia de aviso puede tener varios canales y no corresponde a una única llamada ni a una única fila. |
| **Aceptado / `SENT`** | Estado que conserva la aceptación del proveedor y su identificador de mensaje, si se obtiene. | No es un acuse de recepción, una lectura del destinatario ni una confirmación blockchain. |
| **`DELIVERY_UNKNOWN`** | Estado para una llamada cuyo resultado no puede conocerse con seguridad, por ejemplo tras un timeout o una interrupción. | No se trata como rechazo conocido ni se reenvía automáticamente para intentar «arreglarlo». |
| **Worker** | Código de la misma aplicación Java que busca y procesa trabajos pendientes o recuperables. | No implica que exista otro microservicio, un proceso aislado o una cola externa. |
| **Backoff** | Espera entre intentos de un trabajo que admite reintento, persistida mediante `next_attempt_at`. | Esperar antes de repetir no vuelve seguro reenviar una operación de resultado incierto al proveedor. |
| **Consistencia eventual** | Los estados persistidos de negocio, proveedor y blockchain pueden converger mediante recuperación en momentos distintos. | No asegura que siempre converjan sin intervención: ciertos fallos definitivos o inciertos necesitan reconciliación. |
| **Exactamente una vez —exactly once—** | Garantía fuerte que exigiría evitar duplicados y pérdidas en el efecto observado entre sistemas. | La aplicación no la promete para email/SMS; combina deduplicación, intentos persistidos y decisiones conservadoras ante incertidumbre. |

## Blockchain y criptografía

Ampliar en [Blockchain y criptografía](04_BLOCKCHAIN_Y_CRIPTOGRAFIA.md).

| Término | Significado en este proyecto | Confusión que conviene evitar |
| --- | --- | --- |
| **RPC** | Interfaz con la que Web3j consulta el nodo EVM, obtiene datos de la cuenta y difunde transacciones firmadas. | Un timeout RPC no prueba que el nodo haya rechazado la transacción ni que no pueda minarse. |
| **ABI** | Reglas de codificación que convierten llamadas como `createCaseFile(bytes32,bytes32)` en datos que interpreta el contrato. | La ABI no firma la transacción ni demuestra que la dirección configurada tenga el código esperado. |
| **EVM** | Entorno de ejecución de los contratos Solidity al que se dirige el backend, localmente mediante Hardhat y con configuración para Polygon. | No toda la aplicación se ejecuta en la EVM: PostgreSQL, los proveedores y la API son sistemas externos a ella. |
| **Nonce** | Número de secuencia de transacción de la cuenta firmante, reservado y persistido por el relayer. | No es la secuencia del aviso, el UUID del expediente ni un número que pueda reutilizarse sin coordinación. |
| **Gas** | Unidad de trabajo de ejecución EVM utilizada para limitar y valorar el coste de una transacción. | El límite de gas no equivale al coste exacto pagado ni evita por sí solo que la ejecución revierta. |
| **Hash** | Resultado de una función de resumen; en el proyecto hay hashes de petición, identificadores, compromisos y transacciones con propósitos diferentes. | Que dos valores tengan 32 bytes no los hace intercambiables ni convierte un hash en cifrado. |
| **Digest del payload** | SHA-256 de la serialización del contenido del expediente, utilizado como paso del compromiso V2. | No es el hash de la transacción ni una firma que autentique al remitente. |
| **Salt** | Material aleatorio de 32 bytes que el backend incorpora al cálculo del compromiso y guarda fuera de la cadena. | No es una clave de cifrado, un nonce de transacción ni una garantía de anonimato si se accede a la base. |
| **Compromiso / commitment** | Valor de 32 bytes calculado a partir del identificador, digest y salt, que el operador registra en el contrato. | El contrato no verifica por sí mismo el contenido original ni acredita que ese contenido sea verdadero. |
| **`recordId` / `onchainRecordId`** | Identificador opaco del expediente derivado del UUID con separación de dominio y Keccak-256. | No contiene directamente el UUID en claro, pero tampoco es un secreto ni una identidad legal del destinatario. |
| **Recibo / receipt** | Resultado del nodo sobre una transacción minada, que permite comprobar éxito y pertenencia al bloque esperado. | Obtener un hash al enviar no significa haber obtenido un recibo exitoso o alcanzado la profundidad requerida. |
| **Bloque canónico** | Bloque que el nodo consultado considera parte de la cadena aceptada al comprobar el recibo. | Esa comprobación depende del nodo y del momento; no garantiza que nunca haya una reorganización posterior. |
| **Reorganización / reorg** | Cambio de la cadena aceptada que puede sacar o reubicar una transacción previamente observada. | El estado `CONFIRMED` de esta aplicación no equivale a supervisión completa e indefinida de futuras reorganizaciones. |

## Identidad, permisos y navegador

Ampliar en [Identidad, seguridad y aplicación web](05_IDENTIDAD_SEGURIDAD_Y_FRONTEND.md).

| Término | Significado en este proyecto | Confusión que conviene evitar |
| --- | --- | --- |
| **JWT** | Formato de token cuyos datos y firma comprueba el backend antes de establecer la identidad de la petición. | Decodificar su JSON no valida la firma ni convierte en fiables los claims recibidos. |
| **Claim** | Dato contenido en el token, como sujeto, organización, emisor, audiencia o caducidad. | Un campo con el mismo nombre enviado en el body o en una cabecera libre no sustituye al claim verificado. |
| **Scope** | Permiso del token, como `notifications:read` o `notifications:write`, usado para autorizar rutas. | Tener un scope no concede acceso a expedientes de otras organizaciones; los POST necesitan ambos scopes. |
| **Issuer / `iss`** | Emisor de identidad que el backend exige que coincida con su configuración de confianza. | No es simplemente cualquier servidor que publique claves o una URL elegida por el cliente. |
| **Audience / `aud`** | Destinatario previsto del access token, que debe incluir la audiencia configurada de la API. | Un token firmado y válido para otra aplicación no es automáticamente válido para esta API. |
| **OAuth 2.0** | Marco de autorización utilizado por el flujo de acceso del navegador para obtener permisos sobre recursos. | No es sinónimo de JWT ni define por sí solo toda la identidad del usuario. |
| **OIDC** | Capa de identidad sobre OAuth 2.0 que integra la SPA mediante Authorization Code y PKCE. | El backend de expedientes no es un proveedor OIDC ni emite sus propios tokens de login. |
| **PKCE** | Vinculación del código de autorización con un verificador generado por el cliente antes de iniciar el redirect. | No convierte la SPA en un cliente con secreto ni impide por sí solo XSS o accesos indebidos del backend. |
| **CORS** | Política con la que el backend permite al navegador leer respuestas desde orígenes concretos. | No autentica peticiones y no sustituye los controles que también necesita un cliente no navegador. |
| **CSRF** | Riesgo de inducir al navegador a enviar acciones autenticadas aprovechando credenciales adjuntadas automáticamente. | No es sinónimo de CORS ni se resuelve simplemente decodificando un JWT; esta API omite cookies y usa Bearer explícito. |
| **IdP** | Proveedor de identidad externo que autentica usuarios y emite tokens con pertenencia a organización y permisos. | El JWKS local de las pruebas no implementa por ello un proveedor completo ni un login de navegador real. |
| **JWKS** | Conjunto de claves públicas que permite verificar firmas JWT emitidas por el emisor configurado. | Contener una clave pública no acredita confianza en cualquier emisor ni sustituye validar audiencia y claims. |
| **Caché** | Datos reutilizados entre consultas, como los expedientes que gestiona TanStack Query en la SPA. | No debe sobrevivir como vista válida de otra identidad u organización tras un cambio de sesión. |
| **`AbortController`** | Mecanismo que usa el cliente para cancelar peticiones pendientes al cambiar la sesión o abandonar un contexto. | Vaciar la caché sin cancelar o invalidar resultados antiguos puede permitir que una respuesta tardía vuelva a introducir datos. |

## Pruebas y verificación

Ampliar en [Pruebas, configuración y operación](06_PRUEBAS_CONFIGURACION_Y_OPERACION.md).

| Término | Significado en este proyecto | Confusión que conviene evitar |
| --- | --- | --- |
| **Fixture** | Datos o entorno controlados de una prueba, como claves RSA efímeras y documentos JWKS locales. | No son credenciales de producción ni demuestran que un proveedor externo haya sido probado. |
| **Mock** | Colaborador simulado que permite controlar respuestas; el proveedor local acepta los avisos sin enviar comunicaciones reales. | No todos los componentes de una prueba son simulados: la integración utiliza PostgreSQL y un contrato Hardhat reales. |
| **Cobertura** | Medida de las partes del código que las pruebas ejecutaron, con métricas de sentencias, ramas, funciones o líneas. | Un 100% en el contrato no prueba todas las propiedades de seguridad ni equivale a cubrir al 100% toda la aplicación. |
| **Smoke check** | Comprobación de un recorrido integrado, como crear, enviar por mock, descargar PDF y cerrar con recibos correctos. | No sustituye a todas las pruebas unitarias, de concurrencia, seguridad o rendimiento. |
| **CI** | Ejecución automática de los comandos de verificación del repositorio en GitHub Actions. | Una ejecución verde demuestra las comprobaciones realizadas para ese commit, no disponibilidad en producción ni ausencia absoluta de defectos. |

## Cómo comprobar que dominas el vocabulario

Escoge un término de cada grupo y enlázalos en una explicación de un minuto. Por ejemplo:
el DTO entra en una transacción, una intención persistida permite recuperar un RPC incierto,
el recibo confirma una operación EVM, el claim de organización limita quién puede consultar
el expediente y la CI comprueba ese comportamiento sobre datos controlados.

Si una explicación necesita expresiones como «garantiza todo», «ya está en blockchain» o
«el token lo dice», vuelve al capítulo enlazado y concreta qué dato, permiso, estado o prueba
respalda exactamente la afirmación.
