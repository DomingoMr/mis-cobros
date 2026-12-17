import { ApiError, apiFetch, readBlob, readJson } from "./http";

export type CreateCaseFileRequest = {
  caseFile: {
    caseNumber: string;
    procedureType: string;
    documentCategory: string;
    subject: string;
    description: string;
    responsibleUnit: string;
    responsiblePerson: string;
  };
  recipient: {
    name: string;
    taxId: string;
    postalAddress: string;
    email: string;
    phone: string;
  };
  sender: {
    administrationName: string;
    unitName: string;
    email: string;
    phone: string;
  };
  communication: {
    title: string;
    body: string;
    templateName: string;
    priority: string;
    responseDeadline: string;
  };
  evidenceNoticeAccepted: boolean;
};

export type CreateCaseFileResponse = {
  id: string;
  status: CaseFileLifecycleStatus;
  blockchainStatus: BlockchainStatus;
  onchainRecordId: string;
  commitment: string;
  transactionHash: string | null;
  transactionExplorerUrl: string | null;
  caseNumber: string;
  subject: string;
  procedureType: string;
  recipientName: string;
  responseDeadline: string;
  createdAt: string;
  notificationSchedule: NotificationScheduleItem[];
};

export type CaseFileLifecycleStatus = "ACTIVE" | "PAUSED" | "CLOSING" | "CANCELLING" | "CANCELLED" | "CLOSED";

export type BlockchainStatus =
  | "PENDING_ONCHAIN"
  | "PENDING"
  | "PREPARED"
  | "SUBMITTED"
  | "CONFIRMED"
  | "FAILED_RETRYABLE"
  | "FAILED_FINAL"
  | "SENT";

export type BlockchainTransaction = {
  id: string;
  action: "CREATE_CASE_FILE" | "REGISTER_NOTIFICATION" | "CLOSE_CASE_FILE" | "CANCEL_CASE_FILE" | string;
  status: BlockchainStatus | string;
  chainId: number | null;
  contractAddress: string | null;
  fromAddress: string | null;
  transactionHash: string | null;
  transactionExplorerUrl: string | null;
  errorMessage: string | null;
  attempts: number;
  notificationScheduleId: string | null;
  notificationSequenceNumber: number | null;
  createdAt: string;
  updatedAt: string;
};

export type NotificationScheduleItem = {
  sequenceNumber: number;
  scheduledDate: string;
  channels: string[];
  status: "PENDING" | "SENDING" | "SENT" | "SKIPPED" | "FAILED_RETRYABLE" | "FAILED_FINAL" | "PARTIAL" | "DELIVERY_UNKNOWN";
  timelineStatus: "COMPLETED" | "PENDING" | "PROCESSING" | "UNKNOWN" | "FAILED";
};

export type CaseFileSummary = {
  id: string;
  caseNumber: string;
  subject: string;
  procedureType: string;
  recipientName: string;
  responseDeadline: string;
  status: CaseFileLifecycleStatus;
  blockchainStatus: BlockchainStatus;
  createdAt: string;
  completedNotifications: number;
  pendingNotifications: number;
};

export type CaseFileDetail = CreateCaseFileResponse & {
  documentCategory: string;
  description: string;
  responsibleUnit: string;
  responsiblePerson: string;
  templateName: string;
  priority: string;
  communicationTitle: string;
  communicationBody: string;
  recipient: {
    name: string;
    taxId: string;
    postalAddress: string;
    email: string;
    phone: string;
  };
  sender: {
    administrationName: string;
    unitName: string;
    email: string;
    phone: string;
  };
  completedNotifications: number;
  pendingNotifications: number;
  blockchainTransactions: BlockchainTransaction[];
};

export async function listCaseFiles(signal?: AbortSignal): Promise<CaseFileSummary[]> {
  const response = await apiFetch("/api/v1/case-files", { signal });
  return readJson<CaseFileSummary[]>(response, "No se han podido cargar los expedientes.");
}

export async function getCaseFile(id: string, signal?: AbortSignal): Promise<CaseFileDetail> {
  const response = await apiFetch(`/api/v1/case-files/${caseFileSegment(id)}`, { signal });
  return readJson<CaseFileDetail>(response, "No se ha podido cargar el expediente.");
}

export async function createCaseFile(request: CreateCaseFileRequest): Promise<CreateCaseFileResponse> {
  const response = await apiFetch("/api/v1/case-files", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "Idempotency-Key": crypto.randomUUID(),
    },
    body: JSON.stringify(request),
  });

  return readJson<CreateCaseFileResponse>(response, "No se ha podido registrar el expediente.");
}

export async function pauseCaseFile(id: string): Promise<CaseFileDetail> {
  return updateCaseFileLifecycle(id, "pause", "No se ha podido suspender el expediente.");
}

export async function resumeCaseFile(id: string): Promise<CaseFileDetail> {
  return updateCaseFileLifecycle(id, "resume", "No se ha podido reanudar el expediente.");
}

export async function cancelCaseFile(id: string): Promise<CaseFileDetail> {
  return updateCaseFileLifecycle(id, "cancel", "No se ha podido cancelar el expediente.");
}

export async function closeCaseFile(id: string): Promise<CaseFileDetail> {
  return updateCaseFileLifecycle(id, "close", "No se ha podido cerrar el expediente.");
}

export async function simulateNotification(id: string, sequenceNumber: number): Promise<CaseFileDetail> {
  if (!Number.isSafeInteger(sequenceNumber) || sequenceNumber < 1) {
    throw new ApiError(0, "La secuencia del aviso no es válida.");
  }
  const response = await apiFetch(`/api/v1/case-files/${caseFileSegment(id)}/notifications/simulate?sequenceNumber=${sequenceNumber}`, {
    method: "POST",
  });

  return readJson<CaseFileDetail>(response, "No se ha podido enviar la notificación.");
}

export async function downloadCaseFilePdf(id: string): Promise<Blob> {
  const response = await apiFetch(`/api/v1/case-files/${caseFileSegment(id)}/pdf`);
  return readBlob(response, "No se ha podido generar el PDF.");
}

async function updateCaseFileLifecycle(
  id: string,
  action: "pause" | "resume" | "cancel" | "close",
  fallbackMessage: string,
): Promise<CaseFileDetail> {
  const response = await apiFetch(`/api/v1/case-files/${caseFileSegment(id)}/${action}`, {
    method: "POST",
  });

  return readJson<CaseFileDetail>(response, fallbackMessage);
}

function caseFileSegment(id: string) {
  if (!id || id === "." || id === "..") {
    throw new ApiError(0, "El identificador del expediente no es válido.");
  }
  return encodeURIComponent(id);
}
