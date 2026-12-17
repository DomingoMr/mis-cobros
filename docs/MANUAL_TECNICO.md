# Manual técnico de Notificaciones

Este manual permite entender, mantener y explicar la aplicación. La primera lectura construye
el mapa del sistema; los capítulos posteriores siguen las peticiones, las escrituras y las
recuperaciones hasta las clases y pruebas que las implementan. La
[guía de estudio y defensa técnica](GUIA_ESTUDIO_ENTREVISTAS.md) convierte esa lectura en ejercicios,
explicaciones orales y simulacros de entrevista.

## Qué encontrarás

Cada capítulo conecta **problema → mecanismo → código → resultado observable → límites**.
Las preguntas y ejercicios no añaden funciones a la aplicación: sirven para comprobar que puedes
razonar sobre su comportamiento, incluidos los resultados inesperados.

| Capítulo | Pregunta que responde |
| --- | --- |
| [1. Visión completa y recorrido de un expediente](manual/01_VISION_Y_RECORRIDO.md) | ¿Qué construimos, qué sucede en cada etapa y dónde se encuentra? |
| [2. Backend, dominio y datos](manual/02_BACKEND_Y_DATOS.md) | ¿Cómo trabajan Spring, JDBC, las transacciones, el calendario y las migraciones? |
| [3. Entrega y recuperación de fallos](manual/03_ENTREGA_Y_RECUPERACION.md) | ¿Qué ocurre si un proveedor tarda, acepta y se pierde la respuesta, o cae el proceso? |
| [4. Blockchain y criptografía](manual/04_BLOCKCHAIN_Y_CRIPTOGRAFIA.md) | ¿Qué se firma, qué se publica, cómo se reserva el nonce y qué confirma realmente un recibo? |
| [5. Identidad, seguridad y frontend](manual/05_IDENTIDAD_SEGURIDAD_Y_FRONTEND.md) | ¿Cómo se conectan PKCE, JWT, organización, permisos, caché y acceso a expedientes? |
| [6. Pruebas, configuración y operación](manual/06_PRUEBAS_CONFIGURACION_Y_OPERACION.md) | ¿Cómo se arranca, comprueba, diagnostica y prepara una evolución del sistema? |
| [7. Decisiones y alternativas](manual/07_DECISIONES_Y_ALTERNATIVAS.md) | ¿Cómo justificar la implementación sin esconder sus costes ni inventar decisiones históricas? |
| [Guía de estudio y entrevista](GUIA_ESTUDIO_ENTREVISTAS.md) | ¿Cómo pasar de reconocer los términos a demostrar comprensión sin consultar apuntes? |
| [Glosario](manual/GLOSARIO.md) | ¿Qué significa cada término en esta implementación y con qué no debe confundirse? |

## Dos rutas de lectura

**Para incorporarte al proyecto:** capítulo 1, [demo](DEMO.md), [API](API.md) y después los capítulos
2–6 según el área que vayas a modificar. Antes de cambiar reintentos o estados, leer completos
los capítulos 3 y 4. Las transiciones de la aplicación, el proveedor y el contrato son distintas.

**Para estudiarlo y defenderlo:** seguir el orden 1–7 y las sesiones de la guía de estudio.
Antes de mirar una solución, predecir el estado que quedará en PostgreSQL, en el proveedor y en
la cadena. Después localizar el código que confirma o corrige esa predicción.

Los documentos anteriores siguen siendo referencias rápidas: [arquitectura](ARQUITECTURA_APLICACION.md),
[API](API.md), [seguridad](SEGURIDAD.md), [fiabilidad](FIABILIDAD_NOTIFICACIONES.md),
[proveedores](CONFIGURACION_AWS_NOTIFICACIONES.md) y [CI](CI.md). Este manual desarrolla los
conceptos y decisiones que esas referencias resumen.

## Cómo interpretar las explicaciones

- **Implementado:** comportamiento visible en clases, SQL, configuración o pruebas enlazadas.
- **Justificación razonada:** beneficio y coste que podemos explicar hoy a partir de ese código.
  No es una reconstrucción de conversaciones ni una afirmación de por qué se eligió originalmente.
- **Alternativa:** otra solución que podría evaluarse; no una capacidad ya disponible.
- **Limitación:** frontera real de la implementación o de la evidencia de pruebas.

Un patrón no demuestra por sí solo sus garantías. Por ejemplo, guardar una intención antes de
enviar ayuda a recuperar trabajo, pero no transforma email/SMS en un servicio de entrega
exactamente una vez. Del mismo modo, verificar un recibo no acredita lectura por el destinatario.

## Referencia y alcance

El código revisado parte del commit `6053a8b`, integrado en `main` tras los bloques de fiabilidad,
seguridad, CI y documentación. Esta ampliación documental no cambia las reglas del runtime.
Las referencias apuntan a rutas del repositorio para que puedas inspeccionar su implementación.
Si cambian servicios, SQL o configuración, hay que revisar también las explicaciones afectadas.

La evidencia de pruebas publicada está detallada en [CI.md](CI.md): 153 pruebas backend sobre H2
y las mismas 153 sobre PostgreSQL, 84 frontend, 19 de contrato, 32 comprobaciones de entrega
y 26 de JWT por HTTP. Son ejecuciones verificadas, no cifras de carga, usuarios o producción.
Los capítulos explican qué cubre cada tipo de prueba y qué queda fuera.

Las prácticas de envío, minado y recuperación se realizan con datos ficticios, proveedor mock
y Hardhat local. Las lecturas de código y las consultas de diagnóstico no requieren credenciales
de proveedores reales. La configuración de un IdP, los envíos externos y la operación pública
son asuntos distintos de la demo reproducible.

## Qué deberías poder hacer al terminar

1. Explicar el propósito del proyecto y dibujar sus componentes sin abrir el README.
2. Seguir un alta desde el DTO hasta sus escrituras, su transacción y su recibo.
3. Distinguir idempotencia HTTP, deduplicación de operaciones y recuperación de una difusión incierta.
4. Predecir fallos parciales y justificar cuándo reintentar y cuándo conservar un resultado desconocido.
5. Explicar qué verifica JWT, de dónde procede la organización y por qué los botones no autorizan.
6. Diferenciar payload, digest, salt, compromiso, record ID, nonce y hash de transacción.
7. Identificar límites concretos y proponer mejoras con su coste y una prueba de aceptación.
8. Describir tu contribución real y las revisiones posteriores sin atribuir pruebas o garantías inexistentes.
