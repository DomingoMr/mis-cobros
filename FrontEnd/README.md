# MC Fintech Notificaciones FrontEnd

Aplicacion React/Vite para crear expedientes notificables, consultar evidencias y operar el flujo
demo de avisos.

## Pantallas principales

- `/`: bandeja de expedientes, metricas operativas y accesos a detalle.
- `/expedientes/nuevo`: formulario de expediente, destinatario, unidad emisora, comunicacion,
  vencimiento y consentimiento de evidencia.
- `/expedientes/:caseFileId`: detalle, calendario de avisos, acciones de ciclo de vida, PDF y
  transacciones blockchain.

El logo de marca se referencia como `public/logo.png`.

## Requisitos

- Node.js 22.24.0 (fijado en `.nvmrc` en la raiz del repositorio).
- npm 10 o superior.

## Comandos

```bash
npm install
npm run dev
npm test
npm run lint
npm run build
```
