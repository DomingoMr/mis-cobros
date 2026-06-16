export type CreateDebtRequest = {
  debtor: {
    name: string;
    taxId: string;
    postalAddress: string;
    email: string;
    phone: string;
  };
  creditor: {
    email: string;
    phone: string;
    iban: string;
  };
  debt: {
    amount: number;
    originDate: string;
    reason: string;
  };
  disclaimerAccepted: boolean;
};

export type CreateDebtResponse = {
  id: string;
  status: DebtLifecycleStatus;
  blockchainStatus: "PENDING_ONCHAIN" | "SENT" | "FAILED_RETRYABLE";
  onchainDebtId: string;
  commitment: string;
  transactionHash: string | null;
  amount: number;
  originDate: string;
  createdAt: string;
  notificationSchedule: NotificationScheduleItem[];
};

export type DebtLifecycleStatus = "ACTIVE" | "PAUSED" | "CANCELLED" | "CLOSED";

export type BlockchainTransaction = {
  id: string;
  action: "CREATE_DEBT" | "REGISTER_NOTIFICATION" | "CLOSE_DEBT" | "CANCEL_DEBT" | string;
  status: "PENDING" | "SENT" | "FAILED_RETRYABLE" | string;
  chainId: number | null;
  contractAddress: string | null;
  fromAddress: string | null;
  transactionHash: string | null;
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

export type DebtSummary = {
  id: string;
  debtorName: string;
  amount: number;
  originDate: string;
  status: DebtLifecycleStatus;
  blockchainStatus: "PENDING_ONCHAIN" | "SENT" | "FAILED_RETRYABLE";
  createdAt: string;
  completedNotifications: number;
  pendingNotifications: number;
};

export type DebtDetail = CreateDebtResponse & {
  reason: string;
  debtor: {
    name: string;
    taxId: string;
    postalAddress: string;
    email: string;
    phone: string;
  };
  creditor: {
    email: string;
    phone: string;
    iban: string;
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

export async function listDebts(): Promise<DebtSummary[]> {
  const response = await fetch(`${apiBaseUrl}/api/v1/debts`);
  return readJson<DebtSummary[]>(response, "No se han podido cargar las reclamaciones.");
}

export async function getDebt(id: string): Promise<DebtDetail> {
  const response = await fetch(`${apiBaseUrl}/api/v1/debts/${id}`);
  return readJson<DebtDetail>(response, "No se ha podido cargar la reclamación.");
}

export async function createDebt(request: CreateDebtRequest): Promise<CreateDebtResponse> {
  const response = await fetch(`${apiBaseUrl}/api/v1/debts`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "Idempotency-Key": crypto.randomUUID(),
    },
    body: JSON.stringify(request),
  });

  return readJson<CreateDebtResponse>(response, "No se ha podido registrar la reclamación.");
}

export async function pauseDebt(id: string): Promise<DebtDetail> {
  return updateDebtLifecycle(id, "pause", "No se ha podido pausar la reclamación.");
}

export async function resumeDebt(id: string): Promise<DebtDetail> {
  return updateDebtLifecycle(id, "resume", "No se ha podido reanudar la reclamación.");
}

export async function cancelDebt(id: string): Promise<DebtDetail> {
  return updateDebtLifecycle(id, "cancel", "No se ha podido cancelar la reclamación.");
}

export async function closeDebt(id: string): Promise<DebtDetail> {
  return updateDebtLifecycle(id, "close", "No se ha podido cerrar la reclamación.");
}

export async function simulateNotification(id: string): Promise<DebtDetail> {
  const response = await fetch(`${apiBaseUrl}/api/v1/debts/${id}/notifications/simulate`, {
    method: "POST",
  });

  return readJson<DebtDetail>(response, "No se ha podido generar el aviso simulado.");
}

export async function downloadDebtPdf(id: string): Promise<Blob> {
  const response = await fetch(`${apiBaseUrl}/api/v1/debts/${id}/pdf`);
  if (!response.ok) {
    const problem = await response.json().catch(() => undefined);
    throw new Error(problem?.detail ?? "No se ha podido generar el PDF.");
  }

  return response.blob();
}

async function updateDebtLifecycle(
  id: string,
  action: "pause" | "resume" | "cancel" | "close",
  fallbackMessage: string,
): Promise<DebtDetail> {
  const response = await fetch(`${apiBaseUrl}/api/v1/debts/${id}/${action}`, {
    method: "POST",
  });

  return readJson<DebtDetail>(response, fallbackMessage);
}
