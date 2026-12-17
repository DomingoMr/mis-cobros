export function formatBlockchainStatus(status: string) {
  const labels: Record<string, string> = {
    PENDING_ONCHAIN: "Pendiente de envío a blockchain",
    PENDING: "Pendiente de envío a blockchain",
    PREPARED: "Preparada para envío a blockchain",
    SUBMITTED: "Enviada; confirmación pendiente",
    CONFIRMED: "Confirmada en blockchain",
    FAILED_RETRYABLE: "Pendiente de reintento",
    FAILED_FINAL: "Fallo definitivo",
    SENT: "Enviada; confirmación sin verificar",
  };

  return labels[status] ?? status;
}

export function hasPendingBlockchainState(status: string) {
  return ["PENDING_ONCHAIN", "PENDING", "PREPARED", "SUBMITTED", "FAILED_RETRYABLE", "SENT"].includes(status);
}

export function formatNotificationStatus(status: string) {
  const labels: Record<string, string> = {
    PENDING: "Pendiente de envío",
    SENDING: "Envío en curso",
    SENT: "Aceptado por el proveedor",
    SKIPPED: "Envío omitido",
    FAILED_RETRYABLE: "Pendiente de reintento",
    FAILED_FINAL: "Envío fallido",
    PARTIAL: "Envío parcial",
    DELIVERY_UNKNOWN: "Resultado del envío desconocido",
  };

  return labels[status] ?? status;
}
