import "@testing-library/jest-dom/vitest";
import { cleanup, render, screen } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  downloadCaseFilePdf,
  getCaseFile,
  pauseCaseFile,
  simulateNotification,
} from "../api/caseFiles";
import { CaseFileDetailPage } from "./CaseFileDetailPage";

vi.mock("../api/caseFiles", () => ({
  cancelCaseFile: vi.fn(),
  closeCaseFile: vi.fn(),
  downloadCaseFilePdf: vi.fn(),
  getCaseFile: vi.fn(),
  pauseCaseFile: vi.fn(),
  resumeCaseFile: vi.fn(),
  simulateNotification: vi.fn(),
}));

const downloadCaseFilePdfMock = vi.mocked(downloadCaseFilePdf);
const getCaseFileMock = vi.mocked(getCaseFile);
const pauseCaseFileMock = vi.mocked(pauseCaseFile);
const simulateNotificationMock = vi.mocked(simulateNotification);

describe("CaseFileDetailPage", () => {
  afterEach(() => {
    cleanup();
  });

  beforeEach(() => {
    downloadCaseFilePdfMock.mockReset();
    getCaseFileMock.mockReset();
    pauseCaseFileMock.mockReset();
    simulateNotificationMock.mockReset();
  });

  it("renders case file details and blockchain evidence", async () => {
    getCaseFileMock.mockResolvedValue(activeCaseFile());

    renderWithProviders(<CaseFileDetailPage />);

    expect(await screen.findByRole("heading", { name: "Subsanación documental" })).toBeInTheDocument();
    expect(screen.getByText(/EXP-2026-0042/)).toBeInTheDocument();
    expect(screen.getByText("Creación de expediente")).toBeInTheDocument();
    expect(screen.getByText("0xabc")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Suspender/i })).toBeInTheDocument();
  });

  it("pauses active case files", async () => {
    const user = userEvent.setup();
    getCaseFileMock.mockResolvedValue(activeCaseFile());
    pauseCaseFileMock.mockResolvedValue({ ...activeCaseFile(), status: "PAUSED" });

    renderWithProviders(<CaseFileDetailPage />);

    await user.click(await screen.findByRole("button", { name: /Suspender/i }));

    expect(pauseCaseFileMock).toHaveBeenCalledWith("case-file-1");
  });

  it("sends the next notification manually", async () => {
    const user = userEvent.setup();
    getCaseFileMock.mockResolvedValue({ ...activeCaseFile(), blockchainStatus: "PENDING_ONCHAIN" });
    simulateNotificationMock.mockResolvedValue({
      ...activeCaseFile(),
      completedNotifications: 1,
      pendingNotifications: 4,
    });

    renderWithProviders(<CaseFileDetailPage />);

    await user.click(await screen.findByRole("button", { name: /Enviar notificación ahora/i }));

    expect(simulateNotificationMock).toHaveBeenCalledWith("case-file-1");
  });

  it("downloads the evidence PDF", async () => {
    const user = userEvent.setup();
    getCaseFileMock.mockResolvedValue(activeCaseFile());
    downloadCaseFilePdfMock.mockResolvedValue(new Blob(["%PDF"], { type: "application/pdf" }));

    renderWithProviders(<CaseFileDetailPage />);

    await user.click(await screen.findByRole("button", { name: /Descargar evidencia/i }));

    expect(downloadCaseFilePdfMock).toHaveBeenCalledWith("case-file-1");
  });
});

function activeCaseFile() {
  return {
    id: "case-file-1",
    status: "ACTIVE" as const,
    blockchainStatus: "SENT" as const,
    onchainRecordId: "0xabc",
    commitment: "0xdef",
    transactionHash: "0xcreate",
    caseNumber: "EXP-2026-0042",
    subject: "Subsanación documental",
    procedureType: "Procedimiento administrativo común",
    recipientName: "Empresa Ejemplo S.L.",
    responseDeadline: "2026-07-24",
    createdAt: "2026-06-15T03:14:28.731595Z",
    documentCategory: "Requerimiento",
    description: "Expediente de prueba.",
    responsibleUnit: "Servicio de Gestión Tributaria",
    responsiblePerson: "María García",
    templateName: "Requerimiento de subsanación",
    priority: "NORMAL",
    communicationTitle: "Requerimiento de subsanación",
    communicationBody: "Se requiere la aportación de documentación.",
    recipient: {
      name: "Empresa Ejemplo S.L.",
      taxId: "B12345674",
      postalAddress: "Calle Ejemplo 12, 1A, 28001 Madrid",
      email: "destinatario@example.com",
      phone: "600000000",
    },
    sender: {
      administrationName: "Ayuntamiento de Madrid",
      unitName: "Oficina de Atención Ciudadana",
      email: "notificaciones@administracion.es",
      phone: "900000000",
    },
    completedNotifications: 0,
    pendingNotifications: 5,
    notificationSchedule: [
      {
        sequenceNumber: 1,
        scheduledDate: "2026-06-18",
        channels: ["EMAIL", "SMS"],
        status: "PENDING" as const,
        timelineStatus: "PENDING" as const,
      },
    ],
    blockchainTransactions: [
      {
        id: "tx-1",
        action: "CREATE_CASE_FILE",
        status: "SENT",
        chainId: 31337,
        contractAddress: "0x0000000000000000000000000000000000000001",
        fromAddress: "0x0000000000000000000000000000000000000002",
        transactionHash: "0xcreate",
        errorMessage: null,
        attempts: 1,
        notificationScheduleId: null,
        notificationSequenceNumber: null,
        createdAt: "2026-06-15T03:14:28.731595Z",
        updatedAt: "2026-06-15T03:14:28.731595Z",
      },
    ],
  };
}

function renderWithProviders(ui: React.ReactNode) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });

  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={["/expedientes/case-file-1"]}>
        <Routes>
          <Route path="/expedientes/:caseFileId" element={ui} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}
