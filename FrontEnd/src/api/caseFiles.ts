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
  blockchainStatus: "PENDING_ONCHAIN" | "SENT" | "FAILED_RETRYABLE";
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

export type CaseFileLifecycleStatus = "ACTIVE" | "PAUSED" | "CANCELLED" | "CLOSED";

export type BlockchainTransaction = {
  id: string;
  action: "CREATE_CASE_FILE" | "REGISTER_NOTIFICATION" | "CLOSE_CASE_FILE" | "CANCEL_CASE_FILE" | string;
  status: "PENDING" | "SENT" | "FAILED_RETRYABLE" | string;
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
  status: "PENDING" | "SENT" | "FAILED_RETRYABLE" | "PARTIAL";
  timelineStatus: "COMPLETED" | "PENDING";
};

export type CaseFileSummary = {
  id: string;
  caseNumber: string;
  subject: string;
  procedureType: string;
  recipientName: string;
  responseDeadline: string;
  status: CaseFileLifecycleStatus;
  blockchainStatus: "PENDING_ONCHAIN" | "SENT" | "FAILED_RETRYABLE";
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

const apiBaseUrl = import.meta.env.VITE_API_BASE_URL ?? "http://localhost:8080";

async function readJson<T>(response: Response, fallbackMessage: string): Promise<T> {
  if (!response.ok) {
    const problem = await response.json().catch(() => undefined);
    throw new Error(problem?.detail ?? fallbackMessage);
  }

  return response.json() as Promise<T>;
}

export async function listCaseFiles(): Promise<CaseFileSummary[]> {
  const response = await fetch(`${apiBaseUrl}/api/v1/case-files`);
  return readJson<CaseFileSummary[]>(response, "No se han podido cargar los expedientes.");
}

export async function getCaseFile(id: string): Promise<CaseFileDetail> {
  const response = await fetch(`${apiBaseUrl}/api/v1/case-files/${id}`);
  return readJson<CaseFileDetail>(response, "No se ha podido cargar el expediente.");
}

export async function createCaseFile(request: CreateCaseFileRequest): Promise<CreateCaseFileResponse> {
  const response = await fetch(`${apiBaseUrl}/api/v1/case-files`, {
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

export async function simulateNotification(id: string): Promise<CaseFileDetail> {
  const response = await fetch(`${apiBaseUrl}/api/v1/case-files/${id}/notifications/simulate`, {
    method: "POST",
  });

  return readJson<CaseFileDetail>(response, "No se ha podido enviar la notificación.");
}

export async function downloadCaseFilePdf(id: string): Promise<Blob> {
  const response = await fetch(`${apiBaseUrl}/api/v1/case-files/${id}/pdf`);
  if (!response.ok) {
    const problem = await response.json().catch(() => undefined);
    throw new Error(problem?.detail ?? "No se ha podido generar el PDF.");
  }

  return response.blob();
}

async function updateCaseFileLifecycle(
  id: string,
  action: "pause" | "resume" | "cancel" | "close",
  fallbackMessage: string,
): Promise<CaseFileDetail> {
  const response = await fetch(`${apiBaseUrl}/api/v1/case-files/${id}/${action}`, {
    method: "POST",
  });

  return readJson<CaseFileDetail>(response, fallbackMessage);
}
