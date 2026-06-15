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
  status: string;
  blockchainStatus: "PENDING_ONCHAIN" | "SENT" | "FAILED_RETRYABLE";
  onchainDebtId: string;
  commitment: string;
  transactionHash: string | null;
  amount: number;
  originDate: string;
  createdAt: string;
  notificationSchedule: Array<{
    sequenceNumber: number;
    scheduledDate: string;
    channels: string[];
    status: "PENDING" | "SENT" | "FAILED_RETRYABLE" | "PARTIAL";
  }>;
};

const apiBaseUrl = import.meta.env.VITE_API_BASE_URL ?? "http://localhost:8080";

export async function createDebt(request: CreateDebtRequest): Promise<CreateDebtResponse> {
  const response = await fetch(`${apiBaseUrl}/api/v1/debts`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "Idempotency-Key": crypto.randomUUID(),
    },
    body: JSON.stringify(request),
  });

  if (!response.ok) {
    const problem = await response.json().catch(() => undefined);
    throw new Error(problem?.detail ?? "No se ha podido registrar la reclamación.");
  }

  return response.json() as Promise<CreateDebtResponse>;
}
