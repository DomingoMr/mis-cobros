import { TestAccess } from "../test/TestAccess";
import type { AccessPermissions } from "../auth/AccessContext";
import "@testing-library/jest-dom/vitest";
import { act, cleanup, render, screen } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  downloadCaseFilePdf,
  closeCaseFile,
  getCaseFile,
  pauseCaseFile,
  simulateNotification,
  type CaseFileDetail,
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
const closeCaseFileMock = vi.mocked(closeCaseFile);

describe("CaseFileDetailPage", () => {
  afterEach(() => {
    cleanup();
  });

  beforeEach(() => {
    downloadCaseFilePdfMock.mockReset();
    getCaseFileMock.mockReset();
    pauseCaseFileMock.mockReset();
    simulateNotificationMock.mockReset();
    closeCaseFileMock.mockReset();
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

  it("keeps read-only users from mutation actions while allowing the PDF", async () => {
    getCaseFileMock.mockResolvedValue(activeCaseFile());
    renderWithProviders(<CaseFileDetailPage />, { canRead: true, canWrite: false, manualNotificationsEnabled: true });
    await screen.findByRole("heading", { name: "Subsanación documental" });
    expect(screen.queryByRole("button", { name: /Suspender|Cancelar|Cerrar|Enviar notificación ahora/i })).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Descargar evidencia/i })).toBeInTheDocument();
  });

  it("hides manual sending when the backend capability is disabled", async () => {
    getCaseFileMock.mockResolvedValue(activeCaseFile());
    renderWithProviders(<CaseFileDetailPage />, { canRead: true, canWrite: true, manualNotificationsEnabled: false });
    await screen.findByRole("heading", { name: "Subsanación documental" });
    expect(screen.queryByRole("button", { name: /Enviar notificación ahora/i })).not.toBeInTheDocument();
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
    getCaseFileMock.mockResolvedValue(activeCaseFile());
    simulateNotificationMock.mockResolvedValue({
      ...activeCaseFile(),
      completedNotifications: 1,
      pendingNotifications: 4,
    });

    renderWithProviders(<CaseFileDetailPage />);

    await user.click(await screen.findByRole("button", { name: /Enviar notificación ahora/i }));

    expect(simulateNotificationMock).toHaveBeenCalledWith("case-file-1", 1);
  });

  it("waits for verified blockchain confirmation before allowing a notification", async () => {
    getCaseFileMock.mockResolvedValue({ ...activeCaseFile(), blockchainStatus: "SUBMITTED" });

    renderWithProviders(<CaseFileDetailPage />);

    expect(await screen.findByText("Enviada; confirmación pendiente")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Enviar notificación ahora/i })).not.toBeInTheDocument();
    expect(screen.queryByText("Evidencia registrada")).not.toBeInTheDocument();
  });

  it("does not report a submitted notification hash as confirmed", async () => {
    const user = userEvent.setup();
    const detail = activeCaseFile();
    getCaseFileMock.mockResolvedValue(detail);
    simulateNotificationMock.mockResolvedValue({
      ...detail,
      blockchainTransactions: [...detail.blockchainTransactions, notificationTransaction("SUBMITTED")],
    });

    renderWithProviders(<CaseFileDetailPage />);
    await user.click(await screen.findByRole("button", { name: /Enviar notificación ahora/i }));

    expect(await screen.findAllByText("Enviada; confirmación pendiente")).not.toHaveLength(0);
    expect(screen.queryByText("Aviso confirmado en blockchain")).not.toBeInTheDocument();
    expect(screen.queryByText("Aviso registrado")).not.toBeInTheDocument();
  });

  it("reports notification evidence as confirmed only for a confirmed transaction", async () => {
    const user = userEvent.setup();
    const detail = activeCaseFile();
    getCaseFileMock.mockResolvedValue(detail);
    simulateNotificationMock.mockResolvedValue({
      ...detail,
      blockchainTransactions: [...detail.blockchainTransactions, notificationTransaction("CONFIRMED")],
    });

    renderWithProviders(<CaseFileDetailPage />);
    await user.click(await screen.findByRole("button", { name: /Enviar notificación ahora/i }));

    expect(await screen.findByText("Aviso confirmado en blockchain")).toBeInTheDocument();
  });

  it("retries the same notification sequence after a request failure", async () => {
    const user = userEvent.setup();
    const detail = activeCaseFile();
    getCaseFileMock.mockResolvedValue(detail);
    simulateNotificationMock.mockRejectedValueOnce(new Error("No se ha podido confirmar la respuesta"))
      .mockResolvedValueOnce(detail);

    const { queryClient } = renderWithProviders(<CaseFileDetailPage />);
    await user.click(await screen.findByRole("button", { name: /Enviar notificación ahora/i }));
    await screen.findByText("No se ha podido confirmar la respuesta");
    act(() => queryClient.setQueryData(["case-file", "case-file-1"], {
      ...detail,
      notificationSchedule: [
        { ...detail.notificationSchedule[0], status: "SENT", timelineStatus: "COMPLETED" },
        { ...detail.notificationSchedule[0], sequenceNumber: 2 },
      ],
    }));
    await user.click(await screen.findByRole("button", { name: /Reintentar solicitud/i }));

    expect(simulateNotificationMock).toHaveBeenNthCalledWith(1, "case-file-1", 1);
    expect(simulateNotificationMock).toHaveBeenNthCalledWith(2, "case-file-1", 1);
  });

  it("does not resend an unknown provider outcome or advance to the next sequence", async () => {
    const detail = activeCaseFile();
    getCaseFileMock.mockResolvedValue({
      ...detail,
      notificationSchedule: [
        { ...detail.notificationSchedule[0], status: "DELIVERY_UNKNOWN", timelineStatus: "UNKNOWN" },
        { ...detail.notificationSchedule[0], sequenceNumber: 2 },
      ],
    });

    renderWithProviders(<CaseFileDetailPage />);

    expect(await screen.findByText(/El resultado del envío es desconocido/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Enviar notificación ahora/i })).not.toBeInTheDocument();
    expect(screen.getByText(/Resultado del envío desconocido/)).toBeInTheDocument();
    expect(simulateNotificationMock).not.toHaveBeenCalled();
  });

  it("keeps a requested close pending and blocks further operations", async () => {
    const user = userEvent.setup();
    const detail = activeCaseFile();
    vi.spyOn(window, "confirm").mockReturnValueOnce(true);
    getCaseFileMock.mockResolvedValue(detail);
    closeCaseFileMock.mockResolvedValue({
      ...detail,
      status: "CLOSING",
      blockchainTransactions: [...detail.blockchainTransactions, {
        ...notificationTransaction("SUBMITTED"), action: "CLOSE_CASE_FILE",
      }],
    });

    renderWithProviders(<CaseFileDetailPage />);
    await user.click(await screen.findByRole("button", { name: /^Cerrar$/i }));

    expect(await screen.findByText("Cierre solicitado. Confirmación blockchain pendiente")).toBeInTheDocument();
    expect(screen.queryByText(/Expediente cerrado, confirmado en blockchain/)).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Enviar notificación ahora/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^Cerrar$/i })).not.toBeInTheDocument();
  });

  it("does not claim confirmed finalization when its transaction is missing", async () => {
    getCaseFileMock.mockResolvedValue({ ...activeCaseFile(), status: "CLOSED", blockchainTransactions: [] });

    renderWithProviders(<CaseFileDetailPage />);

    expect(await screen.findByText("Cierre solicitado. Confirmación blockchain pendiente")).toBeInTheDocument();
    expect(screen.queryByText(/Expediente cerrado, confirmado en blockchain/)).not.toBeInTheDocument();
  });

  it("refreshes a pending close until the worker confirms it", async () => {
    const detail = activeCaseFile();
    const transaction = { ...notificationTransaction("SUBMITTED"), action: "CLOSE_CASE_FILE" };
    getCaseFileMock.mockResolvedValueOnce({ ...detail, status: "CLOSING", blockchainTransactions: [transaction] })
      .mockResolvedValue({
        ...detail,
        status: "CLOSED",
        blockchainTransactions: [{ ...transaction, status: "CONFIRMED" }],
      });

    renderWithProviders(<CaseFileDetailPage />);

    expect(await screen.findByText("Cierre solicitado. Confirmación blockchain pendiente")).toBeInTheDocument();
    expect(await screen.findByText("Expediente cerrado, confirmado en blockchain", {}, { timeout: 3500 }))
      .toBeInTheDocument();
  });

  it("shows a definitive chain failure without a successful finalization", async () => {
    const detail = activeCaseFile();
    getCaseFileMock.mockResolvedValue({
      ...detail,
      status: "CLOSING",
      blockchainTransactions: [{ ...notificationTransaction("FAILED_FINAL"), action: "CLOSE_CASE_FILE" }],
    });

    renderWithProviders(<CaseFileDetailPage />);

    expect(await screen.findByText("Cierre con incidencia en blockchain")).toBeInTheDocument();
    expect(screen.getAllByText("Fallo definitivo")).not.toHaveLength(0);
    expect(screen.queryByText(/Expediente cerrado, confirmado en blockchain/)).not.toBeInTheDocument();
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

function activeCaseFile(): CaseFileDetail {
  return {
    id: "case-file-1",
    status: "ACTIVE" as const,
    blockchainStatus: "CONFIRMED" as const,
    onchainRecordId: "0xabc",
    commitment: "0xdef",
    transactionHash: "0xcreate",
    transactionExplorerUrl: null,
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
        status: "CONFIRMED",
        chainId: 31337,
        contractAddress: "0x0000000000000000000000000000000000000001",
        fromAddress: "0x0000000000000000000000000000000000000002",
        transactionHash: "0xcreate",
        transactionExplorerUrl: null,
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

function notificationTransaction(status: string) {
  return {
    ...activeCaseFile().blockchainTransactions[0],
    id: "tx-notification",
    action: "REGISTER_NOTIFICATION",
    status,
    transactionHash: "0xnotification",
    notificationSequenceNumber: 1,
  };
}

function renderWithProviders(ui: React.ReactNode, permissions?: AccessPermissions) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });

  const result = render(
    <TestAccess permissions={permissions}><QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={["/expedientes/case-file-1"]}>
        <Routes>
          <Route path="/expedientes/:caseFileId" element={ui} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider></TestAccess>,
  );

  return { ...result, queryClient };
}
