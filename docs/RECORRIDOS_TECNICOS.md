# Recorridos técnicos de Notificaciones

[Manual completo](MANUAL_TECNICO.md) · [Demo](DEMO.md) · [API](API.md)

Este documento detalla los recorridos de ejecución, las garantías y los escenarios de fallo de la
aplicación. Conecta cada mecanismo con el código que lo implementa, las pruebas disponibles y sus
límites. Describe la versión actual sin atribuir motivaciones históricas que el repositorio no registra.

## 1. Método de análisis

Para analizar un flujo o una incidencia:

1. **Delimitar el escenario.** Identificar estado inicial, entrada y resultado esperado.
2. **Localizar la implementación.** Encontrar la clase, condición SQL o prueba responsable.
3. **Reconstruir el mecanismo.** Describir entradas, escrituras, efectos externos y orden de confirmación.
4. **Contrastar la evidencia.** Ejecutar la comprobación local cuando corresponda y comparar estados o resultados.
5. **Precisar el límite.** Registrar un caso que ese mecanismo todavía no resuelve.

Una ficha de análisis puede registrar escenario, resultado esperado, comportamiento observado,
archivo relevante, prueba o resultado reproducible y limitación. Así se conserva la relación entre
una explicación del diseño y su evidencia concreta.

## 2. Mapa de garantías

La siguiente tabla relaciona las cuestiones principales con sus referencias técnicas.
Un término como outbox o PKCE debe vincularse con el mecanismo concreto que utiliza la aplicación.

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
| ¿Cómo se prioriza una modificación y qué evidencia permite evaluarla? | [Decisiones](manual/07_DECISIONES_Y_ALTERNATIVAS.md). |

## 3. Ocho recorridos de implementación

Cada recorrido sigue una responsabilidad del sistema y define los resultados y condiciones que
deben quedar identificados al analizarla.

### Recorrido 1 — Componentes y estados del sistema

Leer el [capítulo 1](manual/01_VISION_Y_RECORRIDO.md) y recorrer la [demo](DEMO.md).
Dibujar navegador, API/workers, PostgreSQL, proveedor y contrato. Situar cada estado y dato en
su componente, y describir su propósito y sus fronteras.

**Resultado del análisis:** un diagrama y una descripción que distingan persistencia del expediente,
aceptación del proveedor y confirmación de la transacción. **Criterio:** no utilizar «enviado»
sin precisar a cuál de esas dimensiones corresponde.

### Recorrido 2 — Alta y persistencia

Leer el [capítulo 2](manual/02_BACKEND_Y_DATOS.md). Abrir controlador, creación y repositorio.
Anotar qué se inserta, dónde empieza/termina la transacción y qué ocurre si dos solicitudes
compiten por la misma clave. Después dibujar las relaciones entre las tablas.

**Resultado del análisis:** una secuencia de alta y una explicación de la carrera concurrente.
**Criterio:** justificar restricción única, rollback y relectura; distinguir JDBC de la dependencia JPA.

### Recorrido 3 — Entrega incierta y recuperación

Leer el [capítulo 3](manual/03_ENTREGA_Y_RECUPERACION.md). Revisar sus tablas de fallos y los resultados documentados. Seguir un EMAIL aceptado con SMS pendiente, y después un timeout que puede
haber ocurrido tras aceptación. Separar fila de canal, secuencia agregada y evidencia blockchain.

**Resultado del análisis:** tabla de tres escenarios con estado persistido, posible efecto externo y
acción siguiente. **Criterio:** no volver a enviar ciegamente un resultado desconocido ni confundir
«canales terminales» con «todos entregados correctamente».

### Recorrido 4 — Transacciones EVM

Leer en el [capítulo 4](manual/04_BLOCKCHAIN_Y_CRIPTOGRAFIA.md) firma, nonce, difusión y recibos.
Seguir `prepare`, persistencia de bytes, `broadcast` y comprobación del recibo. Explicar qué
ocurriría si el nodo aceptase la transacción pero la respuesta no llegase.

**Resultado del análisis:** una cronología con los puntos de commit y la ventana de fallo. **Criterio:**
justificar por qué se reutilizan bytes/hash y por qué `SUBMITTED` no equivale a `CONFIRMED`.

### Recorrido 5 — Contrato y compromiso

Leer el resto del capítulo 4 y abrir Solidity y el servicio de compromisos. Escribir para qué
sirven UUID, record ID, request hash, payload digest, salt, commitment y transaction hash.
Seguir el cierre y el registro de avisos hasta sus contadores/versiones.

**Resultado del análisis:** una tabla de identificadores y una explicación de qué puede comprobar un
tercero. **Criterio:** no describir el compromiso como cifrado, firma del destinatario o prueba de lectura.

### Recorrido 6 — Identidad hasta la pantalla

Leer el [capítulo 5](manual/05_IDENTIDAD_SEGURIDAD_Y_FRONTEND.md). Dibujar el flujo del navegador,
IdP y API. Seguir un JWT de otra organización y un usuario con permisos insuficientes. Revisar
también cierre de sesión, peticiones en vuelo y caché de TanStack Query.

**Resultado del análisis:** una explicación de autenticación, permisos y titularidad con ejemplos distintos.
**Criterio:** justificar la comprobación en backend incluso si el botón no se muestra en React.

### Recorrido 7 — Alcance de las pruebas

Leer el [capítulo 6](manual/06_PRUEBAS_CONFIGURACION_Y_OPERACION.md). Abrir un test de Java, uno de
React, uno del contrato y un smoke HTTP. Para cada uno escribir qué sustituye, qué componente real
ejecuta, qué fallo detectaría y qué no demuestra.

**Resultado del análisis:** una matriz de cuatro tipos de prueba y una incidencia que diagnosticarías primero
en cada capa. **Criterio:** no presentar mock, cobertura o fixture JWKS como operación de producción.

### Recorrido 8 — Decisiones y alternativas

Leer el [capítulo 7](manual/07_DECISIONES_Y_ALTERNATIVAS.md). Para cada decisión, registrar el problema
que resuelve, su implementación, su coste y el requisito que haría preferible otra opción.
Contrastar los escenarios de revisión del apartado 7.

**Resultado del análisis:** registro de decisiones, alternativas y cuestiones pendientes.
**Criterio:** poder reconocer una limitación y proponer una mejora comprobable sin inventar métricas.

## 4. Descripción y flujos de referencia

La aplicación Java/Spring Boot gestiona comunicaciones y avisos por email y SMS, con registro de
operaciones en un contrato EVM. PostgreSQL conserva los datos y el trabajo pendiente. El diseño
separa el resultado del proveedor de la confirmación blockchain y recupera los fallos sin repetir
automáticamente efectos inciertos.

El recorrido completo relaciona estas responsabilidades:

1. **Operación del usuario:** expediente, destinatario, plazo, calendario y evidencia.
2. **Capas:** React, API Java, PostgreSQL, adaptadores y contrato.
3. **Fallo parcial:** aceptación de un envío o de una transacción cuya respuesta se pierde.
4. **Recuperación:** estados persistidos, idempotencia y comprobación posterior.
5. **Autorización:** organización del JWT y comprobación de cada recurso.
6. **Evidencia disponible:** tests y demo local; límites de proveedor, login y producción.

Para seguir una ejecución completa, utilizar un expediente de ejemplo: localizar el alta y sus
escrituras, introducir conceptualmente una respuesta perdida, recorrer la recuperación y terminar
con el cierre confirmado. Las comprobaciones de identidad y permisos pertenecen a los pasos que
cruzan la API. Las alternativas de diseño se evalúan respecto de un requisito y un límite concreto.

## 5. Preguntas frecuentes y análisis de casos

Cada caso conecta la condición de partida con el mecanismo implementado y sus límites.

### P1. ¿Por qué blockchain en vez de guardar todo en PostgreSQL?

<details>
<summary>Ver explicación y caso relacionado</summary>

PostgreSQL resuelve la persistencia operativa. El registro EVM permite contrastar una operación
de un firmante y un compromiso en una cadena compartida sin publicar el contenido completo. Eso
tiene sentido si hay un requisito de comprobación independiente de esa referencia. No sustituye
la verdad del contenido ni un acuse del destinatario, y añade coste, custodia, RPC y finalidad.
Si no existe ese requisito de comprobación independiente, una solución con auditoría o registros
firmados es una alternativa que debe evaluarse antes de añadir blockchain.

**Caso relacionado:** ¿quién puede mentir todavía? El operador puede declarar operaciones; el contrato
no comprueba que SES/Twilio entregaron ni que el contenido original sea verdadero. El acceso a
la base y al salt también es necesario para contrastar el compromiso.

</details>

### P2. Dos peticiones simultáneas superan el SELECT de idempotencia. ¿Qué ocurre?

<details>
<summary>Ver explicación y caso relacionado</summary>

El SELECT previo no evita la carrera. La restricción única organización/clave la arbitra en la
base. Una petición confirma el alta; la otra revierte la transacción que perdió la inserción y
relee el registro ganador dentro de otra transacción. Mismo contenido devuelve el mismo expediente;
contenido diferente produce conflicto. Releer dentro de la transacción SQL ya abortada no es
una recuperación válida en PostgreSQL.

**Caso relacionado:** ¿basta un `synchronized` Java? No coordina varias instancias ni ofrece persistencia
frente a reinicios; tampoco sustituye la restricción de la base.

</details>

### P3. SES aceptó el mensaje, pero la aplicación recibe un timeout. ¿Qué ocurre?

<details>
<summary>Ver explicación y caso relacionado</summary>

Un timeout no permite deducir que el mensaje no se envió. La implementación clasifica los
resultados inciertos como `DELIVERY_UNKNOWN` y evita el reenvío automático. El intento persistido
conserva qué se sabe. Resolverlo sin duplicar requiere una consulta o mecanismo idempotente fiable
del proveedor, o una reconciliación operativa. Un rechazo conocido y una respuesta ausente son
situaciones distintas.

**Caso relacionado:** ¿qué aporta desactivar el retry del SDK? Evita intentos ocultos que ocurrirían
fuera de la contabilidad y política de la aplicación.

</details>

### P4. El email se aceptó y el RPC falló. ¿Reenvías el email?

<details>
<summary>Ver explicación y caso relacionado</summary>

No. El resultado del canal y el trabajo blockchain están persistidos por separado. El objetivo
es recuperar el registro EVM, consultando o retransmitiendo la operación guardada, sin reiniciar
el efecto externo que ya se conoce como aceptado. La secuencia y su clave de operación limitan
los registros duplicados dentro de este flujo.

**Caso relacionado:** ¿estar en `SENT` prueba entrega? No; describe aceptación por el proveedor.

</details>

### P5. ¿Por qué guardar los bytes firmados si ya guardas el hash?

<details>
<summary>Ver explicación y caso relacionado</summary>

El hash sirve para consultar la transacción, pero no permite reconstruir por sí solo sus bytes
firmados. Persistirlos permite difundir exactamente la misma transacción si se perdió una respuesta.
También se guardan nonce y configuración. Firmar de nuevo con otro nonce no sería el mismo intento.

**Caso relacionado:** ¿puedes olvidar las comisiones para siempre? No. El cliente actual no implementa
un gestor completo de reemplazos o fee bumping; una transacción atascada puede requerir revisión.

</details>

### P6. Si dos instancias Java reservan nonces, ¿quién las coordina?

<details>
<summary>Ver explicación y caso relacionado</summary>

La coordinación implementada utiliza la base compartida: bloqueo del relayer, comparación del
nonce pendiente del nodo y el máximo reservado, e índice único cadena/firmante/nonce. No es un
contador aislado por proceso. La sección de preparación consulta RPC manteniendo la transacción
y por tanto tiene un coste de bloqueo.

**Caso relacionado:** ¿qué pasa si otra aplicación usa la misma clave fuera de esta base? Queda fuera
de esa coordinación. Por eso un firmante dedicado es una condición operativa relevante.

</details>

### P7. ¿Dónde está la frontera entre autenticación y autorización?

<details>
<summary>Ver explicación y caso relacionado</summary>

Validar JWT establece una identidad y claims confiables según emisor, firma, audiencia y tiempo.
Después hay que comprobar permisos para la acción y pertenencia del expediente a la organización.
Un token firmado con el scope de lectura no autoriza a leer un expediente ajeno. React adapta
la interfaz, pero no sustituye la comprobación en API.

**Caso relacionado:** ¿por qué POST necesita lectura además de escritura? Porque las mutaciones
devuelven el detalle del expediente; autorizar solo escritura permitiría recuperar datos mediante
esas respuestas.

</details>

### P8. ¿PKCE permite validar el token solo en el frontend?

<details>
<summary>Ver explicación y caso relacionado</summary>

No. PKCE vincula el intercambio del código de autorización con el cliente que conserva el
verificador, especialmente útil para un cliente público sin secreto. No decide qué expedientes
puede consultar el token ni reemplaza firma, audiencia, caducidad y organización en la API.

**Caso relacionado:** ¿un JWT está cifrado? No por ser JWT. En este flujo el contenido del token
firmado se puede decodificar; la firma y la confidencialidad son propiedades distintas.

</details>

### P9. ¿Un aviso registrado on-chain siempre aparece como completado en la interfaz?

<details>
<summary>Ver explicación y caso relacionado</summary>

No. El registro puede generarse cuando todos los canales son terminales y al menos uno fue
aceptado. El mapper trata un canal `FAILED_FINAL` como fallo agregado y no lo cuenta como una
notificación completada. EMAIL aceptado con SMS fallido definitivamente es un contraejemplo.
Hay que consultar las reglas del mapper y el trabajo por canal, no deducirlo del contador EVM.

**Caso relacionado:** ¿la secuencia del calendario es el contador del contrato? No necesariamente:
el contrato cuenta avisos registrados, no recibe el número de la secuencia del calendario.

</details>

### P10. ¿El cierre publica el hash de un documento nuevo y actualiza todas las versiones?

<details>
<summary>Ver explicación y caso relacionado</summary>

No en esta implementación. La operación utiliza el compromiso actual al encolar el cierre.
El contrato incrementa su versión, mientras el historial de contenido de la base no crea una
nueva versión por ese cierre. No hay un flujo de subida y firma de adjuntos que autorice a
describirlo como hash de un documento nuevo de cierre.

**Caso relacionado:** ¿por qué importa? Porque afirmar que dos contadores son la misma versión
llevaría a explicar un historial que el código no mantiene.

</details>

### P11. ¿Qué pruebas faltan aunque el contrato tenga cobertura del 100%?

<details>
<summary>Ver explicación y caso relacionado</summary>

La cobertura informa de ejecución de sentencias y ramas instrumentadas, no de corrección universal.
No mide por sí sola cargas reales, comportamiento de proveedores, login contra el IdP, custodia,
reorganizaciones futuras o seguridad del conjunto. Las pruebas unitarias, PostgreSQL, contrato
y HTTP aportan evidencias distintas y sus sustituciones deben declararse.

**Caso relacionado:** ¿las dos ejecuciones backend suman 306 escenarios distintos? No. Son las mismas
153 pruebas ejecutadas con H2 y PostgreSQL para contrastar dos configuraciones de persistencia.

</details>

### P12. ¿Cómo se priorizan las mejoras?

<details>
<summary>Ver explicación y caso relacionado</summary>

La prioridad depende del requisito o fallo observado. Para reducir la latencia del listado, el
análisis requiere medir el N+1 y comparar una carga agrupada con el mismo conjunto de datos y
prueba de pertenencia. La operación con proveedores reales exige reconciliación de resultados
desconocidos y observabilidad. Para el contrato, la prioridad depende de custodia, red y
finalidad requerida.
Una lista de tecnologías nuevas no sustituye esa decisión.

**Caso relacionado:** ¿cómo se comprueba la mejora? Mediante una prueba de aceptación y una
comparación medida; un porcentaje de rendimiento requiere resultados observados.

</details>

## 6. Casos prácticos de validación local

Las comprobaciones utilizan exclusivamente la demo, mocks y Hardhat. El capítulo de cada área incluye
más casos y resultados esperados. Para evitar efectos reales, no intercambiar una instancia externa
por la local ni reutilizar una base de producción.

| Caso | Procedimiento | Resultado o garantía que comprobar |
| --- | --- | --- |
| Alta y replay | Seguir los comandos de [DEMO.md](DEMO.md), repetir clave y cuerpo; después cambiar el cuerpo manteniendo la clave. | Mismo ID en replay y conflicto con contenido distinto. Identificar dónde se comparan hashes. |
| Pérdida de respuesta y recibos | Leer primero los casos de `smoke-local.py` y el flujo de `ci-integration.py`; ejecutar el runner dedicado según [CI.md](CI.md). | Distinguir hash persistido, envío, recibo y recuperación con el mismo hash. Explicar los cambios temporales del minado. |
| Pertenencia y scopes | Seguir las pruebas del capítulo de seguridad y el smoke JWT dentro del runner. | Un usuario de otra organización no recupera el expediente; el scope no sustituye titularidad. |
| Cambiar una regla en un experimento | En una rama local desechable, elegir una regla del calendario y predecir qué pruebas tendrían que cambiar antes de editar. | Explicar regla, casos límite y prueba de aceptación; no entregar un cambio accidental al proyecto. |

No hay que modificar bytes firmados o nonces a mano en una base compartida para analizar el flujo.
El runner ya construye fallos controlados y limpia sus recursos. El escenario del runner documenta las condiciones iniciales, la salida esperada y los estados
que modifica cada comprobación.

## 7. Escenarios de revisión técnica

Los siguientes escenarios relacionan un flujo principal con la condición que requiere mayor atención.

| Área | Escenario principal | Condición que comprobar |
| --- | --- | --- |
| Sistema | Identificar el problema que resuelve y sus componentes. | Distinguir implementación actual, alcance de las pruebas y comportamiento observado. |
| Datos | Recorrer un alta concurrente con la misma clave. | La relectura sucede después del rollback. |
| Entrega | El proveedor aceptó, pero el proceso cayó. | Identificar el estado recuperable y lo que no se puede deducir. |
| Blockchain | El RPC no respondió y luego aparece un recibo. | Identificar los bytes, hash y nonce conservados. |
| Seguridad | Un JWT válido intenta descargar un PDF ajeno. | Localizar la autorización que falta y la respuesta correspondiente. |
| Límites | Revisar las garantías del commitment. | Distinguir una declaración del operador de una comprobación realizada por el contrato. |
| Evolución | Evaluar más carga con proveedores reales. | Definir medición, cambio mínimo, coste y criterio de aceptación. |

Cada análisis debe precisar:

- **Mecanismo:** secuencia o condición concreta que produce el resultado.
- **Evidencia:** implementación o prueba que permite contrastarlo.
- **Caso límite:** carrera, fallo parcial o supuesto necesario.
- **Alternativa:** otro mecanismo y la condición que justificaría su coste.
- **Alcance:** diferencia entre demo, pruebas y operación real.

Si una conclusión no está respaldada, localizar código y pruebas, reconstruir la secuencia y
registrar el supuesto pendiente antes de modificar el comportamiento.

## 8. Referencia rápida de garantías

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

## 9. Evaluación de cambios

Para evaluar una mejora, registrar:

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

Cada cambio debe distinguir un requisito nuevo, una limitación reconocida y un fallo demostrado.

## 10. Lista de comprobación técnica

- [ ] El alcance documentado distingue persistencia, aceptación del proveedor y confirmación EVM.
- [ ] El alta, envío y finalización identifican commits y estados intermedios.
- [ ] Los escenarios incluyen la carrera de idempotencia y la pérdida de respuesta externa.
- [ ] Las condiciones SQL y las pruebas relevantes están localizadas.
- [ ] Identificadores, hashes, salt, nonce y contadores se distinguen por su función.
- [ ] El flujo de acceso incluye autenticación, permisos, organización y limpieza de sesión del navegador.
- [ ] Las comprobaciones locales identifican el resultado esperado y los estados que modifican.
- [ ] Las decisiones relacionan beneficio, coste y alternativa.
- [ ] Se precisan los comportamientos que no se han medido o probado contra servicios reales.
- [ ] La explicación de la versión actual se distingue de las motivaciones históricas no registradas.

Las condiciones pendientes deben vincularse con un escenario, implementación o prueba que permita
resolverlas. Esta lista sirve para revisar documentación y cambios antes de incorporarlos al sistema.
