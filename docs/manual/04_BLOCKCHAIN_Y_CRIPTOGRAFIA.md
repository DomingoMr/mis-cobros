# 4. Blockchain y criptografía: qué se registra y cómo se confirma

Este capítulo sigue la implementación de `NotificationEvidenceRegistry` y su cliente Java.
Sirve para entender el subsistema y explicar sus decisiones sin atribuirle funciones que no tiene.
Los motivos que se presentan como ventajas o alternativas son razonamientos técnicos sobre el diseño
actual, no una reconstrucción de conversaciones o decisiones históricas.

Al terminar deberías poder dibujar el camino desde un expediente hasta su recibo, explicar
los hashes que aparecen en la interfaz y describir qué sucede cuando se pierde una respuesta RPC.

## 4.1. Mapa del código que debes tener abierto

Los enlaces parten de este capítulo y apuntan a la implementación, no a pseudocódigo.

| Archivo | Qué conviene leer |
| --- | --- |
| [NotificationEvidenceRegistry.sol](../../Blockchain/contracts/NotificationEvidenceRegistry.sol) | Estado, funciones, roles, eventos y condiciones de reversión. |
| [Sha256CaseFileCommitmentService.java](../../Backend/src/main/java/com/miscobros/commitment/application/Sha256CaseFileCommitmentService.java) | Derivación de identificador, serialización, digest, salt y compromiso. |
| [CaseFileCommitmentService.java](../../Backend/src/main/java/com/miscobros/commitment/application/CaseFileCommitmentService.java) | Interfaz y versión del hash idempotente. |
| [Web3jNotificationEvidenceBlockchainClient.java](../../Backend/src/main/java/com/miscobros/blockchain/application/Web3jNotificationEvidenceBlockchainClient.java) | ABI, firma, JSON-RPC y validación de recibos. |
| [BlockchainSubmissionService.java](../../Backend/src/main/java/com/miscobros/blockchain/application/BlockchainSubmissionService.java) | Orden de procesamiento, transacciones de base de datos y recuperación. |
| [BlockchainWorkRepository.java](../../Backend/src/main/java/com/miscobros/blockchain/persistence/BlockchainWorkRepository.java) | Bloqueos, reserva de nonces, persistencia y estados. |
| [CaseFileRepository.java](../../Backend/src/main/java/com/miscobros/casefile/persistence/CaseFileRepository.java) | Intenciones iniciales, versiones y compromiso asociado a cada operación. |
| [BlockchainProperties.java](../../Backend/src/main/java/com/miscobros/blockchain/config/BlockchainProperties.java) | Red, contrato, firmante y límite de gas configurados. |

## 4.2. La blockchain es un registro de operaciones, no el sistema completo

PostgreSQL conserva destinatario, comunicación, calendario e intentos de envío. El contrato
recibe identificadores y compromisos opacos; no conoce la dirección de email ni llama a SES o Twilio.
La aplicación interpreta la aceptación del proveedor y decide cuándo registrar un aviso.

Esto crea dos fronteras de confianza. La cadena puede demostrar que una cuenta autorizada ejecutó
una operación sobre un contrato y qué estado produjo. No puede comprobar que esa cuenta diga la
verdad sobre una comunicación externa que el contrato no ha observado.

Por ejemplo, `registerNotification(recordId)` no recibe un acuse firmado del proveedor. Un operador
autorizado podría llamarlo directamente sin enviar un email. La regla «registrar después de aceptar
algún canal» pertenece al backend. Los roles del contrato restringen quién puede declarar el hecho,
pero no convierten esa declaración en una prueba independiente del proveedor.

Una defensa precisa sería: «Conservo un historial verificable de operaciones declaradas por el
operador y compromisos de datos. Separo ese registro de la aceptación del proveedor y de una recepción
o lectura, que este sistema no demuestra».

### EVM, RPC y Web3j en este proyecto

La EVM ejecuta el bytecode del contrato. Solidity es el lenguaje en el que se escribe ese contrato;
Hardhat lo compila y proporciona una cadena local para desarrollarlo y probarlo.

JSON-RPC es la interfaz HTTP por la que Java consulta el nodo y difunde transacciones. Web3j es
la biblioteca Java que construye esas solicitudes, representa los tipos Ethereum y firma localmente.
No ejecuta el consenso ni sustituye al nodo. El navegador consume la API REST y no necesita una wallet.

El proyecto utiliza Hardhat `31337` en su validación reproducible y tiene configuración para Polygon
Amoy y mainnet. Ejecutar Hardhat demuestra integración EVM local; no demuestra operación en esas redes
públicas ni reproduce su latencia, comisiones, reorganizaciones o política de mempool.

## 4.3. Identificadores y hashes: evita mezclar sus propósitos

Todos pueden parecer cadenas hexadecimales, pero responden a preguntas distintas.

| Valor | Qué identifica o protege | Dónde se usa |
| --- | --- | --- |
| UUID del expediente | El expediente de la aplicación | API y base de datos. |
| `onchainRecordId` | Un identificador derivado del UUID | Clave `bytes32` del contrato. |
| `requestHash` | Contenido de una petición para comparar reintentos | Registro de idempotencia, por organización. |
| `payloadDigest` | Serialización exacta de los datos del expediente | Metadatos de su versión en PostgreSQL. |
| `salt` | Aleatoriedad del compromiso | PostgreSQL, fuera de la cadena. |
| `commitment` | Vinculación entre identificador, digest y salt | PostgreSQL y estado/eventos del contrato. |
| Hash de transacción | Bytes de una transacción firmada concreta | Difusión, consulta de recibos y explorador. |
| Hash de bloque | Un bloque concreto, no solo su altura | Comprobación de canonicidad del recibo. |
| `keyId` | Metadato de configuración guardado con el compromiso | No es una clave ni acredita uso de KMS. |

Una repetición idempotente debe recuperar el expediente existente. No debe crear un UUID nuevo,
otro salt, otro compromiso y después intentar considerar ambos «el mismo envío».

### Cómo se deriva `onchainRecordId`

El servicio concatena los bytes UTF-8 de `MCFINTECH_NOTIFICATIONS_RECORD_ID_V1|` con los 16 bytes
del UUID: primero su `mostSignificantBits`, después `leastSignificantBits`, mediante `ByteBuffer`
en su orden big-endian predeterminado.
Aplica Keccak-256 con `Hash.sha3` de Web3j y representa los 32 bytes como hexadecimal con prefijo `0x`.

La derivación es determinista: mismo UUID, mismo identificador. No contiene salt ni clave secreta.
No debe describirse como un identificador cifrado. Tener un UUID candidato permite calcular su hash
y compararlo; la opacidad reduce exposición directa, pero no constituye anonimato garantizado.

El test de compromiso fija un ejemplo: UUID `9ba4e6d9-08cd-4fee-b39b-43f0a9641a13` produce
`0xd6e6abdd0b55bc65ce79b0621dedce8161639eb2713381b6435b127532ce98d8`.
Es una referencia útil para detectar cambios accidentales en dominio, orden o representación.

### SHA-256 y Keccak-256 no son intercambiables

El código utiliza SHA-256 para digests de payload y compromiso. Usa Keccak-256 para el identificador
on-chain, el hash de transacción y, mediante el codificador ABI, los selectores de función.
El nombre `Hash.sha3` en Web3j es histórico del ecosistema Ethereum: no implica que debas sustituirlo
por `MessageDigest.getInstance("SHA3-256")`. SHA-256, SHA3-256 y Keccak-256 son funciones diferentes.

Aquí importa la interoperabilidad: cambiar una función puede cambiar la clave de acceso al contrato
o el hash esperado por el nodo. En cambio, un compromiso SHA-256 es compatible con un argumento
`bytes32` porque el contrato lo trata como 32 bytes opacos, sin recalcular el algoritmo.

## 4.4. Serialización exacta, V1 y V2

Un hash protege una secuencia de bytes. Antes de hablar de SHA-256 hay que definir qué bytes representan
el contenido. Orden arbitrario de un mapa JSON, espacios normalizados o separadores ambiguos pueden
hacer que el cálculo no represente lo que se pretende proteger.

### El problema de V1 es de codificación

El formato antiguo recortaba extremos, convertía secuencias de espacios en uno y unía campos con `|`.
Dos campos `a|b` y `c` producían el mismo segmento que `a` y `b|c`: `a|b|c`.
Además, `"primera\n  segunda"` y `"primera segunda"` perdían su diferencia al normalizarlos.

Esto no descubre una colisión criptográfica de SHA-256: antes de calcular el hash ya se habían
convertido contenidos diferentes en los mismos bytes. Un algoritmo fuerte no corrige una codificación
ambigua. Los tests reproducen ambos ejemplos, sin necesitar atacar SHA-256.

### El formato V2 preserva estructura y contenido

`canonicalPayloadV2` escribe 22 campos en un orden fijo. Cada cadena lleva primero su longitud en
bytes UTF-8, como entero de cuatro bytes de `DataOutputStream`, seguida de sus bytes exactos.
Un nulo se representa con longitud `-1`, diferente de la cadena vacía de longitud `0`.
Los DTO de creación exigen datos obligatorios, pero el formato conserva esa distinción por diseño.

| Posiciones | Orden de los campos |
| --- | --- |
| 1–7 | Número, procedimiento, categoría, asunto, descripción, unidad responsable, persona responsable. |
| 8–12 | Nombre, identificador fiscal, dirección postal, email y teléfono del destinatario. |
| 13–16 | Administración emisora, unidad emisora, email y teléfono del emisor. |
| 17–20 | Título, cuerpo, plantilla y prioridad de la comunicación. |
| 21–22 | Fecha de respuesta ISO y aceptación del aviso como cadena `true`/`false`. |

No se ejecuta `trim` ni normalización de espacios. Una `ñ` puede ocupar más de un byte UTF-8 y un emoji
varios: se escribe la longitud de los bytes, no `String.length()`. El prefijo hace que un `|` dentro
de un campo sea un dato, no el separador del siguiente.

El hash de petición V2 se calcula sobre el dominio `MCFINTECH_NOTIFICATIONS_REQUEST_V2`, un byte nulo
y la serialización anterior. El digest del payload es SHA-256 de la serialización sin ese prefijo.
Por tanto, el hash de petición y el digest no deben compararse como si fueran el mismo valor.

Se mantiene la función V1 para solicitudes históricas. La creación consulta la versión almacenada
y, en las repeticiones antiguas, contrasta también el contenido exacto con V2 antes de aceptar el replay.
Las versiones desconocidas producen error en lugar de reinterpretarse silenciosamente.

## 4.5. Cómo se calcula el compromiso

Para un expediente nuevo, `createCommitment` ejecuta estos pasos:

1. Obtiene 32 bytes aleatorios con `SecureRandom`.
2. Deriva el `onchainRecordId` del UUID.
3. Calcula `payloadDigest = SHA256(canonicalPayloadV2(payload))`.
4. Construye el texto UTF-8 `MCFINTECH_NOTIFICATIONS_COMMITMENT_V2|recordId|payloadDigest|saltHex`.
5. Calcula SHA-256 de ese texto y devuelve todos los metadatos necesarios.

En ese texto, `recordId` y `payloadDigest` incluyen `0x`; `saltHex` no lo incluye. Las cadenas de hashes
y salt son de tamaño y alfabeto definidos, a diferencia de los campos libres del antiguo formato V1.
Modificar una representación forma parte de cambiar el protocolo del compromiso.

El resultado declara algoritmo `SHA-256-SALTED-V2` y esquema `2`. PostgreSQL conserva el digest y el salt
en `case_file_versions`, junto con el compromiso y sus metadatos. `case_files` conserva el compromiso
actual. La cadena recibe el identificador y el compromiso, no el salt ni el contenido original.

### Qué aporta el salt

Sin aleatoriedad, un observador que conociera el esquema podría calcular compromisos candidatos de
mensajes previsibles y compararlos. El salt impide una comparación directa basada únicamente en esos
mensajes cuando el salt no es conocido. Dos cálculos sobre los mismos datos y UUID mantienen digest
e identificador, pero generan salts y compromisos diferentes.

Eso no cifra los datos ni protege una base de datos filtrada que contiene payload y salt.
La aplicación guarda el salt en `bytea`, no lo cifra mediante una integración KMS.
`commitment_key_id` es metadato: no demuestra firma, custodia externa ni cifrado de aplicación.

### Verificar un compromiso exige más que ver su hash

Un verificador necesita el contenido exacto, su esquema de serialización, UUID/identificador, salt
y compromiso esperado en la cadena correcta. Recalcula y compara; no «descifra» el hash.
La API actual no ofrece una operación de verificación criptográfica independiente ni exporta el salt
en su PDF. El PDF muestra datos y referencias de la aplicación, no un paquete autónomo de verificación.

El contrato no sabe si un compromiso corresponde a un documento auténtico, completo o verdadero.
Tampoco demuestra quién escribió el texto: la firma blockchain identifica al operador de la transacción,
no necesariamente al autor de la comunicación.

## 4.6. El contrato: una máquina de estados pequeña

```mermaid
stateDiagram-v2
    [*] --> Active: createCaseFile
    Active --> Active: updateCaseFile
    Active --> Closed: closeCaseFile
    Active --> Cancelled: cancelCaseFile
    Closed --> [*]
    Cancelled --> [*]
```

El valor enum inicial `None` representa que nunca se ha creado un registro. La creación exige
identificador y compromiso no nulos, rechaza duplicados, asigna versión 1 y contador de avisos 0.
Actualización, cierre y cancelación solo aceptan registros activos y compromisos no nulos.
Cerrar o cancelar hace terminal el registro: no se puede reabrir ni sustituir por otra creación.

| Función | Efecto de estado | Versión del contrato |
| --- | --- | --- |
| `createCaseFile` | Crea `Active` con fechas de bloque y compromiso | Asigna 1. |
| `updateCaseFile` | Sustituye compromiso de un registro activo | Incrementa. |
| `closeCaseFile` | Cambia a `Closed` y guarda el compromiso recibido | Incrementa. |
| `cancelCaseFile` | Cambia a `Cancelled` y guarda el compromiso recibido | Incrementa. |
| `registerNotification` | Incrementa contador y guarda timestamp del aviso | No cambia. |
| `getCaseFile` | Devuelve la estructura; desconocido devuelve valores cero | No cambia. |

Los eventos de ciclo de vida incluyen identificador, versión, compromiso y operador.
`NotificationRegistered` incluye identificador, número incremental, timestamp y operador.
Los campos `indexed` permiten seleccionar logs por sus topics; no son registros de email ni una tabla
de organizaciones. Consultar el estado y consultar eventos son operaciones diferentes.

### Tres contadores/versiones que no debes confundir

El calendario tiene `sequenceNumber`: identifica un aviso planificado por la aplicación.
El contrato incrementa `notificationCount` únicamente al ejecutar `registerNotification`.
Esa función no recibe el `sequenceNumber`, por lo que ambos números pueden diferir si hay secuencias
omitidas. La asociación con la secuencia se conserva off-chain en `blockchain_transactions`.

La `version` del contrato aumenta al actualizar, cerrar o cancelar. La aplicación no expone un
endpoint de edición de payload y el cierre/cancelación actual reutiliza `current_commitment`.
No crea en esos pasos un nuevo digest que incorpore acuses o todos los avisos, ni una nueva fila
de contenido en `case_file_versions`. Es posible tener versión 2 on-chain al cerrar y versión 1
del contenido en la base de datos: describen cosas distintas.

La pausa de un expediente es una decisión del backend (`PAUSED`); no es un estado del registro Solidity.
La pausa global del contrato sí bloquea las escrituras mediante `whenNotPaused`, pero no las consultas.

## 4.7. Permisos y custodia del firmante

`DEFAULT_ADMIN_ROLE` administra roles. `OPERATOR_ROLE` permite todas las escrituras sobre expedientes
y avisos. `PAUSER_ROLE` permite pausar/reanudar el contrato. El constructor entrega los tres a `admin`
y rechaza la dirección cero. Se puede delegar operación a otra cuenta con AccessControl.

Esto permite separar administración y operación sin diseñar un sistema de roles propio.
No significa que el despliegue actual ya use multisig o segregación de claves: los scripts no crean
una multisig ni reparten automáticamente los permisos entre varias cuentas.

La organización JWT pertenece al backend. El contrato no recibe `organization_id` ni impone una
separación por organización; un operador con su rol puede actuar sobre cualquier registro activo.
La custodia de la clave operadora es por ello una frontera importante de confianza.

El backend crea `Credentials` desde una clave configurada y firma en memoria. No utiliza una wallet
del destinatario, una extensión del navegador, un HSM, Vault ni un firmante KMS remoto.
El perfil Hardhat trae una cuenta pública de desarrollo y una guarda restringe ese perfil y la clave
conocida a RPC loopback y cadena 31337. No debe confundirse esa medida con custodia de producción.

Una evolución posible sería un firmante externo y una cuenta operadora con permisos mínimos.
Su coste sería implementar y probar ese adaptador, sus errores y su disponibilidad. La configuración
de una variable llamada `keyId` no proporciona esa arquitectura por sí sola.

## 4.8. De una acción Java a los bytes que interpreta la EVM

El adaptador no usa un wrapper Solidity generado para sus escrituras. `registryFunction` construye
un `Function` de Web3j con nombre y argumentos `Bytes32`, y `FunctionEncoder` genera el calldata.

| Acción interna | Función ABI | Argumentos |
| --- | --- | --- |
| `CREATE_CASE_FILE` | `createCaseFile(bytes32,bytes32)` | Record ID y compromiso. |
| `CLOSE_CASE_FILE` | `closeCaseFile(bytes32,bytes32)` | Record ID y compromiso actual. |
| `CANCEL_CASE_FILE` | `cancelCaseFile(bytes32,bytes32)` | Record ID y compromiso actual. |
| `REGISTER_NOTIFICATION` | `registerNotification(bytes32)` | Solo record ID. |

El selector ABI ocupa cuatro bytes; los argumentos estáticos `bytes32`, 32 bytes cada uno.
La llamada de registro contiene por ello 36 bytes de calldata, y las otras tres, 68 bytes.
El test de codificación comprueba la longitud de la primera. El valor de retorno de la función
Solidity no se obtiene del hash de una transacción: este adaptador no decodifica un retorno de escritura.

El contrato tiene `updateCaseFile`, pero el adaptador no admite esa acción ni la API ofrece edición.
Esta distinción es importante: disponer de una función Solidity no equivale a disponer de un caso
de uso completo con autorización, persistencia y UI.

### Composición y firma de la transacción

`prepare` valida chain ID, comprueba que la dirección de registro contiene código y verifica que
la clave configurada deriva la dirección emisora esperada. Después consulta `eth_gasPrice` y crea
una transacción con nonce, gas price, gas limit configurado, dirección del contrato, valor nativo cero
y calldata. Firma con `TransactionEncoder.signMessage(transaction, chainId, credentials)`.

Esta es una transacción legacy protegida con EIP-155, no una transacción tipo EIP-1559.
EIP-155 añade protección de replay entre cadenas con identificadores distintos; no sustituye la
idempotencia de negocio. EIP-1559 es otro mecanismo, relacionado con el formato y las comisiones.

El backend no realiza `eth_estimateGas`, ajuste de `maxFeePerGas`/`maxPriorityFeePerGas` ni reemplazos
automáticos por aumento de comisión. El límite predeterminado es 250000 unidades de gas.
El valor transferido es cero, pero una operación en una red pública sigue necesitando pagar gas.
Enviar valor cero no significa transacción gratuita.

La comprobación `eth_getCode != 0x` detecta una dirección sin contrato. No compara el bytecode con
un artefacto esperado ni valida que se trate de la versión pretendida del registro.
Un despliegue real debe resolver esa confianza de configuración por otros medios.

## 4.9. Persistir antes de difundir: el recorrido de una operación

La operación durable se identifica por una clave única de acción, expediente y, cuando existe,
secuencia. Esa clave de negocio no es el nonce Ethereum. El nonce ordena transacciones de una cuenta;
la clave de operación evita encolar varias veces el mismo registro del negocio.

```mermaid
sequenceDiagram
    participant S as Servicio Java
    participant D as PostgreSQL
    participant N as Nodo EVM
    S->>D: Bloquear expediente y reservar nonce
    S->>N: Consultas RPC y preparación local
    S->>D: Guardar bytes y hash y confirmar la transacción DB
    S->>N: Consultar recibo del hash
    S->>D: Guardar SUBMITTED y confirmar la transacción DB
    S->>N: Difundir los mismos bytes
    S->>N: Consultar recibo
    S->>D: Guardar resultado confirmado o revertido
```

El diagrama resume el camino sin recibo inicial; si ya existe un recibo válido, el servicio completa
la operación antes de volver a difundir. No hay un commit distribuido entre PostgreSQL y la EVM.
Se conserva trabajo suficiente para reconciliar una interrupción entre ambas.

### Preparación y asignación del nonce

La preparación abre una transacción nueva con `TransactionTemplate` y bloquea la fila del expediente.
Si ya hay hash, reutiliza lo preparado. Si no, obtiene el bloqueo de la fila `blockchain-relayer`
en `application_locks`, mediante `SELECT ... FOR UPDATE`, y calcula:

```text
nonce = max(nonce pending informado por el nodo, mayor nonce reservado en DB + 1)
```

Consultar `pending` incluye el punto de vista del nodo sobre transacciones pendientes.
Consultar solo `latest` podría ignorar transacciones aún no incluidas. La reserva en DB cubre además
dos workers que reciben del RPC el mismo nonce pendiente antes de difundir sus operaciones.
La restricción única por cadena, emisor y nonce añade una barrera de integridad.

El bloqueo es de base de datos, no `synchronized` en una JVM. Puede coordinar procesos que compartan
esa base y respeten ese protocolo; no coordina otras aplicaciones que usen la cuenta por fuera.
Para esa garantía se necesita un firmante dedicado o una coordinación externa coherente.

Hay un coste: las lecturas RPC de nonce, cadena, código y gas se hacen mientras se mantienen los
bloqueos de preparación. La difusión sí ocurre después del commit. No es correcto afirmar que todo
el I/O de red está fuera de transacciones. Un RPC lento puede alargar los bloqueos y serializar
preparaciones; el bloqueo global tampoco está dividido por firmante/red.

El adaptador configura timeouts positivos de conexión/lectura/escritura y un timeout total por llamada.
Esos límites acotan peticiones, pero una preparación realiza varias peticiones: no equivalen a un
único plazo máximo de tres segundos para preparar todo.

### Qué queda guardado antes de enviar

`prepared` persiste bytes firmados, hash calculado localmente, nonce, chain ID, contrato y emisor.
La transacción puede estar en `PREPARED` aunque nunca se haya contactado `eth_sendRawTransaction`.
El hash ya puede existir porque se deriva de los bytes firmados, no porque el nodo lo haya minado.

El servicio consulta primero el recibo. Si está pendiente, guarda `SUBMITTED` en otra transacción y
después llama al RPC de difusión. Ese estado representa intención de envío/respuesta incierta,
no una prueba de aceptación por el nodo. Un corte justo después del commit puede dejar `SUBMITTED`
sin que todavía se haya difundido nada; el siguiente intento consulta y retransmite los mismos bytes.

El cliente vuelve a calcular el hash de los bytes antes de difundir. Rechaza una discrepancia o un
hash inesperado devuelto por el RPC. `already known` es compatible con reintento, pero no confirma nada.
`nonce too low` tampoco demuestra que la transacción pretendida se ejecutara: exige reconciliación.

### Estados, errores e historia

| Estado | Qué sabes realmente |
| --- | --- |
| `PENDING` | Existe la intención, sin bytes firmados. |
| `PREPARED` | Hay transacción firmada y guardada; todavía puede no haberse difundido. |
| `SUBMITTED` | Se ha pasado al flujo de difusión/comprobación; su resultado puede ser incierto. |
| `CONFIRMED` | El adaptador verificó un recibo exitoso con sus condiciones configuradas. |
| `FAILED_RETRYABLE` | Fallo temporal previo a disponer de hash, pendiente de recuperación. |
| `FAILED_FINAL` | Se requiere revisión; no se vuelve a procesar automáticamente. |

Los fallos con bytes preparados conservan su hash y pueden mantener `PREPARED` o `SUBMITTED`.
La preparación sin hash tiene un límite de intentos; las esperas por error crecen hasta 60 segundos.
La retransmisión de transacciones firmadas no tiene ese mismo límite de cinco preparaciones.
Una transacción pendiente con comisión insuficiente puede continuar atascada: no existe fee bump.

La migración V6 convierte registros históricos con hash a estado enviado pendiente de comprobación.
No inventa una confirmación ni vuelve a firmar un registro antiguo sin bytes. Si no puede recuperar
una operación histórica de forma segura, exige reconciliación. Tampoco se firma nuevo trabajo para
otro contrato si quedan transacciones firmadas no resueltas del firmante configurado.

Una reserva de nonce no garantiza progreso. Un hueco, otra aplicación usando la cuenta o una
transacción con comisión insuficiente puede bloquear transacciones posteriores. Reparar nonces,
cancelar o reemplazar transacciones y decidir qué se conserva en auditoría son trabajo operativo
pendiente, no funciones automáticas del MVP.

## 4.10. Qué comprueba exactamente un recibo

`receipt` exige hash con formato de 32 bytes y consulta el RPC de la cadena configurada.
Un recibo inexistente devuelve `PENDING`. Si aparece uno, verifica el hash, destino y emisor;
necesita número y hash de bloque. Consulta el bloque canónico de esa altura y compara su hash.
Después comprueba la profundidad:

```text
confirmaciones observadas = altura de cabeza - altura del recibo + 1
```

Un recibo en bloque 100 con cabeza 100 tiene una confirmación; con cabeza 102, tres.
Si se requieren tres, no se acepta con cabeza 101. Tanto éxitos como reversiones esperan la
profundidad configurada antes de producir un resultado definitivo del adaptador.

Con esas condiciones cumplidas, `status = 0x1` devuelve `CONFIRMED`; `0x0` devuelve `REVERTED`.
El repositorio convierte una reversión en `FAILED_FINAL`, conserva el bloque y suspende en `PAUSED`
un cierre/cancelación fallido. Un `200` HTTP o una transacción minada no sustituyen la comprobación
del resultado de ejecución: una transacción revertida también puede estar incluida y consumir gas.

Si el recibo apunta a un hash que ya no es el canónico, permanece pendiente. Una vez que el trabajo
se marca `CONFIRMED`, el worker lo considera terminado y no vuelve a vigilar reorganizaciones futuras.
La profundidad predeterminada es una confirmación; no hay una política de finalidad específica
de Polygon ni consulta automática de bloques `safe` o `finalized`.

El adaptador no decodifica ni valida los eventos específicos del registro. Un recibo exitoso al
destino configurado se acepta según esas comprobaciones. Los recorridos HTTP de prueba verifican
además eventos/estado del contrato; esa comprobación adicional del test no debe atribuirse al worker.
El nodo RPC y la dirección/ABI configuradas siguen siendo fronteras de confianza.

## 4.11. Despliegue directo y verificación

Hardhat compila Solidity 0.8.24 con optimización de 200 ejecuciones y `evmVersion: paris`.
Los scripts usan `getContractFactory`, despliegan el registro y esperan su despliegue.
No hay proxy Transparent, UUPS ni Diamond en este proyecto. La experiencia con esos patrones en
otros proyectos no cambia la arquitectura de este contrato.

Un contrato directo reduce complejidad de administración y almacenamiento delegado. A cambio,
corregir su lógica puede requerir otro contrato y una transición planificada de referencias/datos.
No debe venderse como una decisión históricamente motivada por una auditoría que no se ha realizado.

En local, `LOCAL_ADMIN_ADDRESS` selecciona administración o, si falta, se usa el deployer.
Amoy/mainnet usan `ADMIN_ADDRESS` o el deployer. El constructor concede sus roles a esa administración;
si el backend firma con otra cuenta, hay que otorgarle `OPERATOR_ROLE`.

`VERIFY=true` solicita verificación de código tras esperar seis bloques. El script de verificación
separado recibe dirección del contrato y argumento `admin` del constructor. Publicar/verificar código
en un explorador no audita la seguridad, no asigna roles adicionales ni prueba entrega de emails.

Las instrucciones operativas y variables exactas están en
[despliegue](../../Blockchain/docs/DEPLOYMENT.md) y [demo](../DEMO.md).
En los ejercicios de este capítulo no se despliega en redes públicas ni se utilizan fondos reales.

## 4.12. Preguntas de entrevista con respuestas razonadas

### 1. «¿Qué aporta blockchain frente a una tabla de auditoría?»

Un registro en una red compartida hace contrastables operaciones y compromisos sin depender solo
de la base de datos de la aplicación, bajo las hipótesis de esa red. No elimina la confianza en el
operador que declara un envío ni la necesidad de preservar la información off-chain.
Si el requisito solo fuera auditoría interna, una base de datos con controles, backups y registros
firmados podría ser suficiente. El coste adicional de blockchain debe justificarse por la necesidad
de contraste externo, no por llamarla inmutable.

### 2. «¿Por qué guardar la transacción firmada antes de enviarla?»

Porque una difusión puede ejecutarse aunque se pierda su respuesta. Si solo guardara el hash recibido
después del RPC, un corte podría dejar una transacción existente sin referencia durable. Aquí ya
conozco bytes, nonce y hash antes de difundir. Puedo consultar el recibo y retransmitir lo mismo.
Eso limita duplicación de la operación; no resuelve por sí solo gas, nonces ajenos ni reorganizaciones.

### 3. «¿Un nonce pendiente del nodo basta para dos workers?»

No: ambos pueden leer el mismo valor antes de que cualquiera difunda. El proyecto añade una reserva
en PostgreSQL bajo bloqueo y una restricción única. Calcula el máximo entre el pending del nodo y el
siguiente reservado. La garantía depende de compartir la base y de que nadie use la cuenta al margen;
el precio es serialización y lecturas RPC bajo bloqueo durante la preparación.

### 4. «¿El salt es una clave de cifrado? ¿Y `keyId` demuestra KMS?»

No. El salt añade aleatoriedad al cálculo de un compromiso; el hash no permite descifrar el documento.
El salt y los datos permanecen en la base. `keyId` se guarda como metadato y no se consulta KMS.
Una verificación necesita los datos exactos y el salt, y el sistema actual no exporta un paquete
independiente para ello. Custodia externa y cifrado de aplicación serían mejoras separadas.

### 5. «¿Qué error habéis corregido al pasar de V1 a V2?»

El formato V1 podía producir los mismos bytes para campos distintos separados por `|`, además de
eliminar diferencias de espacios. V2 escribe longitudes UTF-8 y preserva contenido exacto.
No se ha roto SHA-256: se ha eliminado ambigüedad previa al hash. Se conserva el formato antiguo
para reconocer reintentos históricos y se contrasta su payload con V2 antes de aceptarlos.

### 6. «¿CONFIRMED significa final e irreversible?»

Significa que se comprobó recibo exitoso, destino/emisor, bloque canónico y profundidad configurada.
No es una garantía de finalidad absoluta. El worker deja de revisar ese trabajo después de confirmarlo.
Para otra red o un entorno con requisitos más fuertes definiría una política de finalidad,
monitorización y recuperación específica; no bastaría con subir un número sin analizar la red.

## 4.13. Ejercicios de estudio con solución

Usa únicamente el código o la demo dedicada con mock y Hardhat. No modifiques bases de trabajo
ni claves de producción. Los comandos de pruebas se ejecutan desde la raíz y seleccionan casos
ya existentes; no requieren un nodo externo.

### Ejercicio A — Diferenciar hash de petición, digest y compromiso

Antes de ejecutar, predice qué valores cambian al crear dos compromisos para el mismo UUID y payload.
Después lee y ejecuta el test de ese escenario:

```bash
mvn -f Backend/pom.xml -Dtest=Sha256CaseFileCommitmentServiceTests test
```

**Solución:** el record ID y digest son iguales. Los salts y compromisos difieren. El hash idempotente
V2 para ese payload se mantiene igual, pero no es el digest porque incorpora otro dominio.
El test también demuestra que espacios y separadores distinguen contenido en V2. Explica por qué
un replay HTTP debe recuperar el resultado anterior en vez de calcular un compromiso nuevo.

### Ejercicio B — Recuperar un envío RPC de resultado incierto

Dibuja qué queda en DB si el proceso cae justo después de guardar `SUBMITTED` y antes de difundir.
Compara con caer después de difundir pero antes de leer el recibo. Localiza las pruebas de broadcasts
concurrentes, recibo fallido y bytes preparados:

```bash
mvn -f Backend/pom.xml -Dtest=BlockchainOutboxTests,Web3jNotificationEvidenceBlockchainClientTests test
```

**Solución:** en ambos cortes existen bytes firmados, hash y nonce. El estado no prueba si el nodo recibió
la transacción. Al recuperar, se consulta el recibo; si no está disponible, se retransmiten los mismos
bytes. Una respuesta `already known` no crea una confirmación. Un `nonce too low` no autoriza a inventar
éxito ni a firmar otra transacción con nonce siguiente. El camino de reconciliación conserva el hash.

### Ejercicio C — Cuestionar la garantía del contrato

Sin tocar el código, explica si un operador podría registrar un aviso sin llamar al proveedor,
qué sucedería al cerrar dos veces y si `pause` de la aplicación ejecuta `pause()` del contrato.
Comprueba el cuerpo de funciones y sus pruebas:

```bash
npm --prefix Blockchain test
```

**Solución:** un operador Solidity puede registrar un aviso activo sin prueba del proveedor, porque esa
precondición se impone off-chain. El segundo cierre del contrato revierte al no estar activo; la API
puede contestar idempotentemente sin crear una segunda operación. La pausa de expediente es local
a la aplicación; `pause()` es una pausa global separada, restringida a `PAUSER_ROLE`.

## 4.14. Pruebas que respaldan este capítulo

- [Compromisos](../../Backend/src/test/java/com/miscobros/commitment/application/Sha256CaseFileCommitmentServiceTests.java): formato V1/V2, contenido exacto, fixture de record ID y salts independientes.
- [Cliente Web3j](../../Backend/src/test/java/com/miscobros/blockchain/application/Web3jNotificationEvidenceBlockchainClientTests.java): firma sin difusión, ABI, pending nonce, configuración, recibos canónicos/revertidos, profundidad, respuesta incierta y hash esperado.
- [Outbox blockchain](../../Backend/src/test/java/com/miscobros/blockchain/application/BlockchainOutboxTests.java): workers simultáneos, nonces diferentes, transacciones ajenas, histórico, deriva de configuración y no regresión de estados confirmados.
- [Contrato](../../Blockchain/test/NotificationEvidenceRegistry.ts): estados, roles, eventos, ceros, duplicados y pausa.
- [Recorrido HTTP](../../scripts/smoke-local.py): consulta estado y eventos con Hardhat, incluyendo minado detenido, recuperación del rechazo y cierre revertido.

La cobertura publicada del contrato no equivale a una auditoría de seguridad ni cubre toda la
infraestructura de una red pública. El alcance real de CI está en [CI.md](../CI.md).

## 4.15. Referencias primarias para ampliar

La fuente de verdad del comportamiento de la aplicación son los archivos enlazados. Para entender
los estándares subyacentes se contrastaron estas referencias oficiales; no implican que el proyecto
implemente todas las funciones que describen:

- [ABI de Solidity 0.8.24](https://docs.soliditylang.org/en/v0.8.24/abi-spec.html): selector y codificación de argumentos.
- [EIP-155](https://eips.ethereum.org/EIPS/eip-155): protección de replay mediante chain ID.
- [EIP-1559](https://eips.ethereum.org/EIPS/eip-1559): otro formato de transacción/comisiones, no implementado por este adaptador.
- [eth_getTransactionCount](https://ethereum.github.io/execution-apis/api/methods/eth_getTransactionCount/): significado de la consulta de nonce y los tags de bloque.
- [eth_getTransactionReceipt](https://ethereum.github.io/execution-apis/api/methods/eth_getTransactionReceipt/): campos del recibo y resultado ausente.
- [AccessControl de OpenZeppelin 5](https://docs.openzeppelin.com/contracts/5.x/access-control): administración y delegación de roles.
