# Guía de estudio y defensa técnica de Notificaciones

[Manual completo](MANUAL_TECNICO.md) · [Demo](DEMO.md) · [API](API.md)

El objetivo es poder explicar y comprobar la implementación, no memorizar un discurso. Las
respuestas sugeridas describen esta versión: hay que adaptarlas a la pregunta y a tu participación
real. Las decisiones incorporadas durante revisiones posteriores se estudian igual que las del
desarrollo inicial; comprenderlas no exige atribuirte un recuerdo histórico que no tienes.

## 1. Método de estudio

Para cada tema, trabajar en este orden:

1. **Predecir.** Escribir qué crees que ocurrirá antes de leer la solución.
2. **Localizar.** Encontrar la clase, condición SQL o prueba responsable.
3. **Explicar.** Contarlo en voz alta sin leer nombres de patrones como sustituto del mecanismo.
4. **Contrastar.** Ejecutar la práctica local cuando corresponda y comparar estados o resultados.
5. **Poner un límite.** Explicar un caso que ese mecanismo todavía no resuelve.

Una ficha de estudio útil tiene seis campos: pregunta, mi primera respuesta, explicación corregida,
archivo relevante, prueba o resultado observable y limitación. Registrar lo que costó entender,
no copiar páginas enteras. Volver a las fichas difíciles en otra sesión sin abrir antes la respuesta.

## 2. Diagnóstico inicial

Contestar sin abrir el código. Marcar cada fila como **pendiente**, **puedo explicarlo** o
**puedo demostrarlo**. No usar la puntuación como una etiqueta de nivel profesional.

| Pregunta | Dónde resolverla |
| --- | --- |
| ¿Qué significa `201` si blockchain sigue pendiente? | [Recorrido](manual/01_VISION_Y_RECORRIDO.md). |
| ¿Qué escrituras se confirman juntas y cuáles no? | [Backend](manual/02_BACKEND_Y_DATOS.md). |
| ¿Qué impide que dos altas concurrentes creen dos expedientes para la misma clave? | Backend, sección de idempotencia. |
| ¿Por qué un timeout de email no se reintenta como un rechazo conocido? | [Entrega](manual/03_ENTREGA_Y_RECUPERACION.md). |
| ¿Cómo recuperas una transacción si se pierde la respuesta RPC? | [Blockchain](manual/04_BLOCKCHAIN_Y_CRIPTOGRAFIA.md). |
| ¿Qué diferencia hay entre nonce, record ID y hash de transacción? | Blockchain. |
| ¿Qué relación hay entre versión del contenido y versión del contrato? | Backend y blockchain. |
| ¿Por qué un JWT firmado puede ser válido criptográficamente y no autorizar la consulta? | [Seguridad](manual/05_IDENTIDAD_SEGURIDAD_Y_FRONTEND.md). |
| ¿Qué protege PKCE y qué responsabilidad sigue teniendo la API? | Seguridad y frontend. |
| ¿Qué prueba PostgreSQL que no demuestra H2? | [Pruebas](manual/06_PRUEBAS_CONFIGURACION_Y_OPERACION.md). |
| ¿Qué significa realmente el 100% de cobertura del contrato? | Pruebas. |
| ¿Qué cambiarías primero y con qué evidencia justificarías el cambio? | [Decisiones](manual/07_DECISIONES_Y_ALTERNATIVAS.md). |

«Puedo demostrarlo» exige señalar un mecanismo concreto y un resultado reproducible. Recordar la
palabra outbox o PKCE no es suficiente; tampoco hace falta recitar todo un método Java de memoria.

## 3. Plan de ocho sesiones

Las sesiones son unidades de trabajo, no una promesa de dominar el proyecto en un número fijo de
horas. Terminar cada una cuando se cumple su criterio de salida; dividirla si hace falta.

### Sesión 1 — Contar el sistema

Leer el [capítulo 1](manual/01_VISION_Y_RECORRIDO.md) y recorrer la [demo](DEMO.md).
Dibujar navegador, API/workers, PostgreSQL, proveedor y contrato. Situar cada estado y dato en
su componente, y explicar el propósito en un minuto.

**Entregable:** un dibujo propio y tres frases que distingan persistencia del expediente,
aceptación del proveedor y confirmación de la transacción. **Criterio:** no utilizar «enviado»
sin precisar a cuál de esas dimensiones te refieres.

### Sesión 2 — Seguir un alta hasta la base

Leer el [capítulo 2](manual/02_BACKEND_Y_DATOS.md). Abrir controlador, creación y repositorio.
Anotar qué se inserta, dónde empieza/termina la transacción y qué ocurre si dos solicitudes
compiten por la misma clave. Después dibujar las relaciones entre las tablas.

**Entregable:** una secuencia de alta y una explicación de la carrera concurrente.
**Criterio:** justificar restricción única, rollback y relectura; distinguir JDBC de la dependencia JPA.

### Sesión 3 — Entrega incierta y recuperación

Leer el [capítulo 3](manual/03_ENTREGA_Y_RECUPERACION.md). Resolver sus tablas de fallos antes de
mirar las soluciones. Seguir un EMAIL aceptado con SMS pendiente, y después un timeout que puede
haber ocurrido tras aceptación. Separar fila de canal, secuencia agregada y evidencia blockchain.

**Entregable:** tabla propia de tres escenarios con estado persistido, posible efecto externo y
acción siguiente. **Criterio:** no volver a enviar ciegamente un resultado desconocido ni confundir
«canales terminales» con «todos entregados correctamente».

### Sesión 4 — Transacciones EVM

Leer en el [capítulo 4](manual/04_BLOCKCHAIN_Y_CRIPTOGRAFIA.md) firma, nonce, difusión y recibos.
Seguir `prepare`, persistencia de bytes, `broadcast` y comprobación del recibo. Explicar qué
ocurriría si el nodo aceptase la transacción pero la respuesta no llegase.

**Entregable:** una cronología con los puntos de commit y la ventana de fallo. **Criterio:**
justificar por qué se reutilizan bytes/hash y por qué `SUBMITTED` no equivale a `CONFIRMED`.

### Sesión 5 — Contrato y compromiso

Leer el resto del capítulo 4 y abrir Solidity y el servicio de compromisos. Escribir para qué
sirven UUID, record ID, request hash, payload digest, salt, commitment y transaction hash.
Seguir el cierre y el registro de avisos hasta sus contadores/versiones.

**Entregable:** una tabla propia de identificadores y una explicación de qué puede comprobar un
tercero. **Criterio:** no describir el compromiso como cifrado, firma del destinatario o prueba de lectura.

### Sesión 6 — Identidad hasta la pantalla

Leer el [capítulo 5](manual/05_IDENTIDAD_SEGURIDAD_Y_FRONTEND.md). Dibujar el flujo del navegador,
IdP y API. Seguir un JWT de otra organización y un usuario con permisos insuficientes. Estudiar
también cierre de sesión, peticiones en vuelo y caché de TanStack Query.

**Entregable:** una explicación de autenticación, permisos y titularidad con ejemplos distintos.
**Criterio:** justificar la comprobación en backend incluso si el botón no se muestra en React.

### Sesión 7 — Qué sabemos por las pruebas

Leer el [capítulo 6](manual/06_PRUEBAS_CONFIGURACION_Y_OPERACION.md). Abrir un test de Java, uno de
React, uno del contrato y un smoke HTTP. Para cada uno escribir qué sustituye, qué componente real
ejecuta, qué fallo detectaría y qué no demuestra.

**Entregable:** una matriz de cuatro tipos de prueba y una incidencia que diagnosticarías primero
en cada capa. **Criterio:** no presentar mock, cobertura o fixture JWKS como operación de producción.

### Sesión 8 — Defender decisiones

Leer el [capítulo 7](manual/07_DECISIONES_Y_ALTERNATIVAS.md). Elegir cuatro decisiones y contestar:
qué problema resuelven, cómo se implementan, qué cuestan y qué requisito haría preferible otra opción.
Realizar el simulacro del apartado 7 de esta guía.

**Entregable:** grabación o notas de una explicación sin apuntes y lista de lagunas concretas.
**Criterio:** poder reconocer una limitación y proponer una mejora comprobable sin inventar métricas.

## 4. Tres formas de presentar el proyecto

### En unos treinta segundos

> Es una aplicación Java/Spring Boot para gestionar comunicaciones y avisos por email y SMS,
> con registro de operaciones en un contrato EVM. PostgreSQL conserva los datos y el trabajo
> pendiente. Lo más importante del diseño es separar el resultado del proveedor de la confirmación
> blockchain y recuperar los fallos sin repetir automáticamente efectos inciertos.

### En dos minutos

Desarrollar la explicación anterior en este orden:

1. Qué prepara y consulta el usuario: expediente, destinatario, plazo, calendario y evidencia.
2. Qué hace cada capa: React, API Java, PostgreSQL, adaptadores y contrato.
3. Un problema concreto: aceptar un envío o una transacción y perder su respuesta.
4. La respuesta implementada: estados persistidos, idempotencia y comprobación posterior.
5. La autorización: organización del JWT y comprobación de cada recurso.
6. La evidencia disponible: tests y demo local; límites de proveedor, login y producción.

### En una explicación técnica de ocho minutos

Utilizar un solo expediente de ejemplo. Dibujar el alta y sus escrituras, introducir después una
respuesta perdida, recorrer la recuperación y terminar con el cierre confirmado. Añadir identidad
y permisos cuando se cruza la API, no como una lista de siglas aparte. Reservar el final para un
límite concreto y una mejora priorizada.

### Describir tu participación

Separar desarrollo inicial, revisiones posteriores y conocimientos que ya puedes demostrar.
Una formulación adaptable a tu experiencia real es:

> Desarrollé la aplicación completa en mi etapa de CTO. En una revisión posterior incorporé
> mejoras de fiabilidad, seguridad y CI con asistencia de IA. Puedo explicar cómo funcionan,
> enseñar las pruebas que las respaldan y señalar los límites que quedan.

No hace falta afirmar «lo diseñé así desde el primer día» para explicar bien la implementación
actual. Si no recuerdas una decisión histórica, distinguir ese recuerdo del razonamiento técnico
que sí puedes comprobar en el repositorio.

## 5. Preguntas de entrevista con respuestas razonadas

Antes de desplegar cada respuesta, escribir una explicación propia y el archivo que consultarías.

### P1. ¿Por qué blockchain en vez de guardar todo en PostgreSQL?

<details>
<summary>Ver respuesta y repregunta</summary>

PostgreSQL resuelve la persistencia operativa. El registro EVM permite contrastar una operación
de un firmante y un compromiso en una cadena compartida sin publicar el contenido completo. Eso
tiene sentido si hay un requisito de comprobación independiente de esa referencia. No sustituye
la verdad del contenido ni un acuse del destinatario, y añade coste, custodia, RPC y finalidad.
Si nadie necesita esa comprobación independiente, evaluaría una solución con auditoría o registros
firmados en vez de añadir blockchain por defecto.

**Repregunta:** ¿quién puede mentir todavía? El operador puede declarar operaciones; el contrato
no comprueba que SES/Twilio entregaron ni que el contenido original sea verdadero. El acceso a
la base y al salt también forma parte de lo que necesitarías para contrastar el compromiso.

</details>

### P2. Dos peticiones simultáneas superan el SELECT de idempotencia. ¿Qué ocurre?

<details>
<summary>Ver respuesta y repregunta</summary>

El SELECT previo no evita la carrera. La restricción única organización/clave la arbitra en la
base. Una petición confirma el alta; la otra revierte la transacción que perdió la inserción y
relee el registro ganador dentro de otra transacción. Mismo contenido devuelve el mismo expediente;
contenido diferente produce conflicto. Releer dentro de la transacción SQL ya abortada no es
una recuperación válida en PostgreSQL.

**Repregunta:** ¿basta un `synchronized` Java? No coordina varias instancias ni ofrece persistencia
frente a reinicios; tampoco sustituye la restricción de la base.

</details>

### P3. SES aceptó el mensaje, pero recibimos un timeout. ¿Reintentas?

<details>
<summary>Ver respuesta y repregunta</summary>

No deduciría que no se envió. La implementación clasifica resultados inciertos como
`DELIVERY_UNKNOWN` y evita el reenvío automático. El intento persistido permite conservar qué
se sabe. Para resolverlo sin duplicar, necesitaría una consulta o mecanismo idempotente fiable
del proveedor, o una reconciliación operativa. Un rechazo conocido y una respuesta ausente son
situaciones distintas.

**Repregunta:** ¿qué aporta desactivar el retry del SDK? Evita intentos ocultos que ocurrirían
fuera de la contabilidad y política de la aplicación.

</details>

### P4. El email se aceptó y el RPC falló. ¿Reenvías el email?

<details>
<summary>Ver respuesta y repregunta</summary>

No. El resultado del canal y el trabajo blockchain están persistidos por separado. El objetivo
es recuperar el registro EVM, consultando o retransmitiendo la operación guardada, sin reiniciar
el efecto externo que ya se conoce como aceptado. La secuencia y su clave de operación limitan
los registros duplicados dentro de este flujo.

**Repregunta:** ¿estar en `SENT` prueba entrega? No; describe aceptación por el proveedor.

</details>

### P5. ¿Por qué guardar los bytes firmados si ya guardas el hash?

<details>
<summary>Ver respuesta y repregunta</summary>

El hash sirve para consultar la transacción, pero no permite reconstruir por sí solo sus bytes
firmados. Persistirlos permite difundir exactamente la misma transacción si se perdió una respuesta.
También se guardan nonce y configuración. Firmar de nuevo con otro nonce no sería el mismo intento.

**Repregunta:** ¿puedes olvidar las comisiones para siempre? No. El cliente actual no implementa
un gestor completo de reemplazos o fee bumping; una transacción atascada puede requerir revisión.

</details>

### P6. Si dos instancias Java reservan nonces, ¿quién las coordina?

<details>
<summary>Ver respuesta y repregunta</summary>

La coordinación implementada utiliza la base compartida: bloqueo del relayer, comparación del
nonce pendiente del nodo y el máximo reservado, e índice único cadena/firmante/nonce. No es un
contador aislado por proceso. La sección de preparación consulta RPC manteniendo la transacción
y por tanto tiene un coste de bloqueo.

**Repregunta:** ¿qué pasa si otra aplicación usa la misma clave fuera de esta base? Queda fuera
de esa coordinación. Por eso un firmante dedicado es una condición operativa relevante.

</details>

### P7. ¿Dónde está la frontera entre autenticación y autorización?

<details>
<summary>Ver respuesta y repregunta</summary>

Validar JWT establece una identidad y claims confiables según emisor, firma, audiencia y tiempo.
Después hay que comprobar permisos para la acción y pertenencia del expediente a la organización.
Un token firmado con el scope de lectura no autoriza a leer un expediente ajeno. React adapta
la interfaz, pero no sustituye la comprobación en API.

**Repregunta:** ¿por qué POST necesita lectura además de escritura? Porque las mutaciones
devuelven el detalle del expediente; autorizar solo escritura permitiría recuperar datos mediante
esas respuestas.

</details>

### P8. ¿PKCE permite validar el token solo en el frontend?

<details>
<summary>Ver respuesta y repregunta</summary>

No. PKCE vincula el intercambio del código de autorización con el cliente que conserva el
verificador, especialmente útil para un cliente público sin secreto. No decide qué expedientes
puede consultar el token ni reemplaza firma, audiencia, caducidad y organización en la API.

**Repregunta:** ¿un JWT está cifrado? No por ser JWT. En este flujo el contenido del token
firmado se puede decodificar; la firma y la confidencialidad son propiedades distintas.

</details>

### P9. ¿Un aviso registrado on-chain siempre aparece como completado en la interfaz?

<details>
<summary>Ver respuesta y repregunta</summary>

No. El registro puede generarse cuando todos los canales son terminales y al menos uno fue
aceptado. El mapper trata un canal `FAILED_FINAL` como fallo agregado y no lo cuenta como una
notificación completada. EMAIL aceptado con SMS fallido definitivamente es un contraejemplo.
Hay que consultar las reglas del mapper y el trabajo por canal, no deducirlo del contador EVM.

**Repregunta:** ¿la secuencia del calendario es el contador del contrato? No necesariamente:
el contrato cuenta avisos registrados, no recibe el número de la secuencia del calendario.

</details>

### P10. ¿El cierre publica el hash de un documento nuevo y actualiza todas las versiones?

<details>
<summary>Ver respuesta y repregunta</summary>

No en esta implementación. La operación utiliza el compromiso actual al encolar el cierre.
El contrato incrementa su versión, mientras el historial de contenido de la base no crea una
nueva versión por ese cierre. No hay un flujo de subida y firma de adjuntos que autorice a
describirlo como hash de un documento nuevo de cierre.

**Repregunta:** ¿por qué importa? Porque afirmar que dos contadores son la misma versión
llevaría a explicar un historial que el código no mantiene.

</details>

### P11. ¿Qué pruebas faltan aunque el contrato tenga cobertura del 100%?

<details>
<summary>Ver respuesta y repregunta</summary>

La cobertura informa de ejecución de sentencias y ramas instrumentadas, no de corrección universal.
No mide por sí sola cargas reales, comportamiento de proveedores, login contra el IdP, custodia,
reorganizaciones futuras o seguridad del conjunto. Las pruebas unitarias, PostgreSQL, contrato
y HTTP aportan evidencias distintas y sus sustituciones deben declararse.

**Repregunta:** ¿las dos ejecuciones backend suman 306 escenarios distintos? No. Son las mismas
153 pruebas ejecutadas con H2 y PostgreSQL para contrastar dos configuraciones de persistencia.

</details>

### P12. Si solo puedes mejorar una cosa, ¿qué harías?

<details>
<summary>Ver respuesta y repregunta</summary>

Primero concretaría el requisito o fallo observado. Para latencia de listado, mediría el N+1
y compararía una carga agrupada con el mismo conjunto de datos y prueba de pertenencia. Para
operación con proveedores reales, priorizaría reconciliación de resultados desconocidos y su
observabilidad. Para el contrato, la prioridad dependería de custodia, red y finalidad requerida.
Una lista de tecnologías nuevas no sustituye esa decisión.

**Repregunta:** ¿cómo sabrías que mejoró? Definir una prueba de aceptación y una comparación
medida; no inventar un porcentaje de rendimiento que no se ha observado.

</details>

## 6. Prácticas para demostrar comprensión

Las prácticas utilizan exclusivamente la demo, mocks y Hardhat. El capítulo de cada área incluye
más ejercicios y soluciones. Para evitar efectos reales, no intercambiar una instancia externa
por la local ni reutilizar una base de producción.

| Práctica | Qué hacer | Qué debes poder demostrar |
| --- | --- | --- |
| Alta y replay | Seguir los comandos de [DEMO.md](DEMO.md), repetir clave y cuerpo; después cambiar el cuerpo manteniendo la clave. | Mismo ID en replay y conflicto con contenido distinto. Identificar dónde se comparan hashes. |
| Pérdida de respuesta y recibos | Leer primero los casos de `smoke-local.py` y el flujo de `ci-integration.py`; ejecutar el runner dedicado según [CI.md](CI.md). | Distinguir hash persistido, envío, recibo y recuperación con el mismo hash. Explicar los cambios temporales del minado. |
| Pertenencia y scopes | Seguir las pruebas del capítulo de seguridad y el smoke JWT dentro del runner. | Un usuario de otra organización no recupera el expediente; el scope no sustituye titularidad. |
| Cambiar una regla en un experimento | En una rama local desechable, elegir una regla del calendario y predecir qué pruebas tendrían que cambiar antes de editar. | Explicar regla, casos límite y prueba de aceptación; no entregar un cambio accidental al proyecto. |

No hay que modificar bytes firmados o nonces a mano en una base compartida para aprender el flujo.
El runner ya construye fallos controlados y limpia sus recursos. Comprender su escenario y
predecir su salida aporta más que ejecutar comandos sin saber qué estado alteran.

## 7. Simulacro de entrevista técnica

Propuesta de unos veinticinco minutos, ampliable. Quien pregunta debe elegir repreguntas según
las respuestas, no seguir un guion rígido.

| Tramo | Pregunta principal | Repregunta que comprueba profundidad |
| --- | --- | --- |
| Presentación | ¿Qué resuelve el proyecto y qué desarrollaste? | ¿Qué parte revisaste después y qué puedes demostrar hoy? |
| Datos | Recorre un alta concurrente con la misma clave. | ¿Por qué releer después del rollback? |
| Entrega | El proveedor aceptó, pero el proceso cayó. | ¿Qué estado puede recuperarse y qué no se puede deducir? |
| Blockchain | El RPC no respondió y luego aparece un recibo. | ¿Qué bytes/hash/nonce se conservaron? |
| Seguridad | Un JWT válido intenta descargar un PDF ajeno. | ¿Qué autorización falta y qué respuesta se devuelve? |
| Límites | ¿Qué garantiza el commitment y qué no? | ¿Qué puede declarar el operador sin que el contrato lo compruebe? |
| Evolución | Tienes que operar más carga con proveedores reales. | ¿Qué medirías y qué cambiarías primero, con qué coste? |

Evaluar cada respuesta con estos criterios:

- **Mecanismo:** explica una secuencia o condición concreta, no solo el nombre del patrón.
- **Evidencia:** sabe dónde está implementado o qué prueba permite contrastarlo.
- **Caso límite:** detecta una carrera, fallo parcial o supuesto necesario.
- **Criterio:** propone una alternativa y cuándo compensa su coste.
- **Honestidad:** distingue demo, pruebas, producción y participación real.

Si falla el mecanismo, volver al capítulo y dibujarlo. Si falla la evidencia, abrir código y
pruebas. Si falla el caso límite, resolver otro escenario antes de repetir el mismo discurso.

## 8. Repaso breve antes de una entrevista

| Recordatorio | Afirmación precisa |
| --- | --- |
| Persistencia | JDBC explícito; dependencia JPA presente, sin modelo de entidades del dominio. |
| Atomicidad | Alta local transaccional; proveedor y difusión blockchain no comparten un commit distribuido. |
| Idempotencia | Organización + clave + contenido; restricción SQL y relectura tras rollback. |
| Outbox | Intención inicial y tabla activa de operaciones; no un bus Kafka implementado. |
| Entrega | `SENT` es aceptado; `DELIVERY_UNKNOWN` conserva incertidumbre sin reenvío automático. |
| EVM | Bytes/hash/nonce antes de broadcast; recibo exitoso y confirmaciones antes de finalizar. |
| Comisiones | Transacción legacy con chain ID; no un gestor completo EIP-1559/fee bump. |
| Contadores | Secuencia de calendario, contador EVM y versión de contenido no son el mismo dato. |
| Estado de alta | `blockchainStatus` del expediente refleja su creación; avisos y cierre se consultan en sus operaciones propias. |
| Privacidad | PII y salt fuera de cadena; no cifrado de aplicación/KMS integrado por tener un `keyId`. |
| Identidad | Emisor, firma, audiencia, tiempo e identidad; después scopes y titularidad del recurso. |
| Frontend | PKCE y caché/sesión; el backend sigue siendo la autoridad de acceso. |
| PDF | Informe del estado; no firma electrónica, acuse ni prueba autónoma de recepción. |
| Pruebas | H2/PG, frontend, contrato y HTTP comprueban fronteras distintas; no son carga de producción. |

## 9. Dejar una mejora bien planteada

Para defender criterio de ingeniería, elegir una mejora real y completar esta ficha:

> Problema observado → evidencia actual → propuesta mínima → coste/alternativa → riesgo de
> regresión → prueba de aceptación → medida posterior, si aplica.

Ejemplos de candidatos documentados:

- El listado consulta calendarios por expediente: medir y agrupar consultas preservando pertenencia.
- El lote automático está fijado en consultas aunque exista una propiedad de tamaño: alinear contrato
  de configuración, límites efectivos y pruebas antes de presentarlo como ajustable.
- Zod y DTO Java validan identificación, teléfono y fechas de forma diferente: acordar el contrato
  y añadir pruebas compartidas de casos válidos/invalidos.
- El PDF normaliza texto a ASCII: decidir requisitos Unicode y evaluar una biblioteca con pruebas
  de caracteres, paginación y límites de datos.
- La operación real requiere reconciliar entregas inciertas, cuidar claves, TLS y observar pendientes:
  definir esas condiciones antes de llamarlo listo para producción.

No es necesario resolver todas estas mejoras para explicar el proyecto. Sí es necesario saber
separar un requisito nuevo, una limitación reconocida y un fallo demostrado.

## 10. Criterio personal de preparación

- [ ] Puedo presentar el proyecto sin leer el README y sin prometer efectos que no demuestra.
- [ ] Puedo dibujar el alta, un envío y una finalización, incluidos los commits y estados intermedios.
- [ ] Sé explicar una carrera de idempotencia y una pérdida de respuesta externa.
- [ ] Puedo localizar las condiciones SQL y las pruebas relevantes en el repositorio.
- [ ] Distingo identificadores, hashes, salt, nonce y contadores sin intercambiarlos.
- [ ] Puedo recorrer autenticación, permisos, organización y limpieza de sesión del navegador.
- [ ] He hecho al menos una práctica entendiendo por adelantado el resultado esperado.
- [ ] Puedo justificar cuatro decisiones con su coste y explicar una alternativa razonable.
- [ ] Sé señalar lo que no hemos medido ni probado contra servicios reales.
- [ ] Puedo explicar mi participación y el endurecimiento posterior con precisión.

Si un punto queda pendiente, volver al escenario concreto que lo revela. La preparación termina
cuando puedes razonar y comprobar, no cuando has leído todas las páginas una vez.
