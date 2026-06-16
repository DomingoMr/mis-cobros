import "@testing-library/jest-dom/vitest";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  cancelDebt,
  closeDebt,
  downloadDebtPdf,
  getDebt,
  pauseDebt,
  resumeDebt,
  simulateNotification,
} from "../api/debts";
import { DebtClaimDetailPage } from "./DebtClaimDetailPage";

vi.mock("../api/debts", () => ({
  cancelDebt: vi.fn(),
  closeDebt: vi.fn(),
  downloadDebtPdf: vi.fn(),
  getDebt: vi.fn(),
  pauseDebt: vi.fn(),
  resumeDebt: vi.fn(),
  simulateNotification: vi.fn(),
}));

const cancelDebtMock = vi.mocked(cancelDebt);
const closeDebtMock = vi.mocked(closeDebt);
const downloadDebtPdfMock = vi.mocked(downloadDebtPdf);
const getDebtMock = vi.mocked(getDebt);
const pauseDebtMock = vi.mocked(pauseDebt);
const resumeDebtMock = vi.mocked(resumeDebt);
const simulateNotificationMock = vi.mocked(simulateNotification);

describe("DebtClaimDetailPage", () => {
  beforeEach(() => {
    cancelDebtMock.mockReset();
    closeDebtMock.mockReset();
    downloadDebtPdfMock.mockReset();
    getDebtMock.mockReset();
    pauseDebtMock.mockReset();
    resumeDebtMock.mockReset();
    simulateNotificationMock.mockReset();
    vi.spyOn(URL, "createObjectURL").mockReturnValue("blob:pdf");
    vi.spyOn(URL, "revokeObjectURL").mockImplementation(() => undefined);
    vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => undefined);
  });

  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it("renders full claim data and notification timeline", async () => {
    getDebtMock.mockResolvedValue(activeDebt());

    renderWithProviders(<DebtClaimDetailPage />);

    expect(await screen.findByRole("heading", { name: "Detalle de reclamación" })).toBeInTheDocument();
    expect(screen.getByText("Empresa Ejemplo S.L.")).toBeInTheDocument();
    expect(screen.getByText("Factura impagada de servicios profesionales")).toBeInTheDocument();
    expect(screen.getByText("Avisos realizados")).toBeInTheDocument();
    expect(screen.getByText("Avisos pendientes")).toBeInTheDocument();
    expect(
      screen.getByLabelText("18 de junio de 2026: Correo electrónico + Mensaje móvil. Aviso realizado."),
    ).toHaveTextContent("18");
    expect(screen.getByRole("button", { name: /Pausar reclamación/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Generar aviso ahora/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Descargar PDF/i })).toBeInTheDocument();
    expect(screen.getByText("Creación de reclamación")).toBeInTheDocument();
    expect(screen.getByText("Registro de notificación")).toBeInTheDocument();
    expect(screen.getByText("0xcreate")).toBeInTheDocument();
    expect(screen.getByText("0xnotify")).toBeInTheDocument();
  });

  it("does not show manual notification button before on-chain creation is confirmed", async () => {
    getDebtMock.mockResolvedValue({
      ...activeDebt(),
      blockchainStatus: "PENDING_ONCHAIN",
    });

    renderWithProviders(<DebtClaimDetailPage />);

    expect(await screen.findByRole("heading", { name: "Detalle de reclamación" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Generar aviso ahora/i })).not.toBeInTheDocument();
  });

  it("pauses active debt claims", async () => {
    const user = userEvent.setup();
    getDebtMock.mockResolvedValue(activeDebt());
    pauseDebtMock.mockResolvedValue({ ...activeDebt(), status: "PAUSED" });

    renderWithProviders(<DebtClaimDetailPage />);

    await user.click(await screen.findByRole("button", { name: /Pausar reclamación/i }));

    expect(pauseDebtMock).toHaveBeenCalledWith("claim-1");
  });

  it("confirms irreversible cancellation", async () => {
    const user = userEvent.setup();
    vi.spyOn(window, "confirm").mockReturnValue(true);
    getDebtMock.mockResolvedValue(activeDebt());
    cancelDebtMock.mockImplementation(() => new Promise(() => undefined));

    renderWithProviders(<DebtClaimDetailPage />);

    await user.click(await screen.findByRole("button", { name: /Cancelar reclamación/i }));

    expect(window.confirm).toHaveBeenCalledWith(expect.stringContaining("no se puede deshacer"));
    expect(cancelDebtMock).toHaveBeenCalledWith("claim-1");
    expect(await screen.findByRole("status")).toHaveTextContent("Transacción enviada a blockchain");
  });

  it("simulates the next debtor notification", async () => {
    const user = userEvent.setup();
    getDebtMock.mockResolvedValue(activeDebt());
    simulateNotificationMock.mockResolvedValue({
      ...activeDebt(),
      completedNotifications: 1,
      pendingNotifications: 4,
      notificationSchedule: [
        {
          sequenceNumber: 1,
          scheduledDate: "2026-06-18",
          channels: ["EMAIL", "SMS"],
          status: "SENT",
          timelineStatus: "COMPLETED",
        },
      ],
      blockchainTransactions: [
        ...activeDebt().blockchainTransactions,
        {
          id: "tx-notification-2",
          action: "REGISTER_NOTIFICATION",
          status: "SENT",
          chainId: 31337,
          contractAddress: "0x0000000000000000000000000000000000000001",
          fromAddress: "0x0000000000000000000000000000000000000002",
          transactionHash: "0xmanual-notification",
          errorMessage: null,
          attempts: 1,
          notificationScheduleId: "schedule-2",
          notificationSequenceNumber: 2,
          createdAt: "2026-06-20T09:00:00.000000Z",
          updatedAt: "2026-06-20T09:01:00.000000Z",
        },
      ],
    });

    renderWithProviders(<DebtClaimDetailPage />);

    await user.click(await screen.findByRole("button", { name: /Generar aviso ahora/i }));

    expect(simulateNotificationMock).toHaveBeenCalledWith("claim-1");
    expect(await screen.findByText("0xmanual-notification")).toBeInTheDocument();
  });

  it("shows final cancellation transaction hash instead of lifecycle buttons", async () => {
    getDebtMock.mockResolvedValue(cancelledDebt());

    renderWithProviders(<DebtClaimDetailPage />);

    expect(await screen.findByText("Reclamación cancelada en blockchain")).toBeInTheDocument();
    expect(screen.getAllByText("0xcancel")).toHaveLength(2);
    expect(screen.queryByRole("button", { name: /Pausar reclamación/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Cancelar reclamación/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Cerrar reclamación/i })).not.toBeInTheDocument();
  });

  it("shows final close transaction hash instead of lifecycle buttons", async () => {
    getDebtMock.mockResolvedValue(closedDebt());

    renderWithProviders(<DebtClaimDetailPage />);

    expect(await screen.findByText("Reclamación cerrada en blockchain")).toBeInTheDocument();
    expect(screen.getAllByText("0xclose")).toHaveLength(2);
    expect(screen.queryByRole("button", { name: /Cancelar reclamación/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Cerrar reclamación/i })).not.toBeInTheDocument();
  });

  it("downloads a pdf report", async () => {
    const user = userEvent.setup();
    getDebtMock.mockResolvedValue(activeDebt());
    downloadDebtPdfMock.mockResolvedValue(new Blob(["%PDF"], { type: "application/pdf" }));

    renderWithProviders(<DebtClaimDetailPage />);

    await user.click(await screen.findByRole("button", { name: /Descargar PDF/i }));

    expect(downloadDebtPdfMock).toHaveBeenCalledWith("claim-1");
  });
});

function activeDebt() {
  return {
    id: "claim-1",
    status: "ACTIVE" as const,
    blockchainStatus: "SENT" as const,
    onchainDebtId: "0xabc",
    commitment: "0xdef",
    transactionHash: null,
    amount: 2500,
    originDate: "2026-05-27",
    reason: "Factura impagada de servicios profesionales",
    createdAt: "2026-06-15T03:14:28.731595Z",
    debtor: {
      name: "Empresa Ejemplo S.L.",
      taxId: "B12345674",
      postalAddress: "Calle Ejemplo 12, Madrid",
      email: "deudor@example.com",
      phone: "600000000",
    },
    creditor: {
      email: "acreedor@example.com",
      phone: "900000000",
      iban: "ES9121000418450200051332",
    },
    completedNotifications: 2,
    pendingNotifications: 5,
    blockchainTransactions: [
      {
        id: "tx-create",
        action: "CREATE_DEBT",
        status: "SENT",
        chainId: 80002,
        contractAddress: "0x0000000000000000000000000000000000000001",
        fromAddress: "0x0000000000000000000000000000000000000002",
        transactionHash: "0xcreate",
        errorMessage: null,
        attempts: 1,
        notificationScheduleId: null,
        notificationSequenceNumber: null,
        createdAt: "2026-06-15T03:14:28.731595Z",
        updatedAt: "2026-06-15T03:15:28.731595Z",
      },
      {
        id: "tx-notification-1",
        action: "REGISTER_NOTIFICATION",
        status: "SENT",
        chainId: 80002,
        contractAddress: "0x0000000000000000000000000000000000000001",
        fromAddress: "0x0000000000000000000000000000000000000002",
        transactionHash: "0xnotify",
        errorMessage: null,
        attempts: 1,
        notificationScheduleId: "schedule-1",
        notificationSequenceNumber: 1,
        createdAt: "2026-06-18T09:00:00.000000Z",
        updatedAt: "2026-06-18T09:01:00.000000Z",
      },
    ],
    notificationSchedule: [
      {
        sequenceNumber: 1,
        scheduledDate: "2026-06-18",
        channels: ["EMAIL", "SMS"],
        status: "PENDING" as const,
        timelineStatus: "COMPLETED" as const,
      },
    ],
  };
}

function cancelledDebt() {
  return {
    ...activeDebt(),
    status: "CANCELLED" as const,
    blockchainStatus: "SENT" as const,
    blockchainTransactions: [
      ...activeDebt().blockchainTransactions,
      {
        id: "tx-cancel",
        action: "CANCEL_DEBT",
        status: "SENT",
        chainId: 31337,
        contractAddress: "0x0000000000000000000000000000000000000001",
        fromAddress: "0x0000000000000000000000000000000000000002",
        transactionHash: "0xcancel",
        errorMessage: null,
        attempts: 1,
        notificationScheduleId: null,
        notificationSequenceNumber: null,
        createdAt: "2026-06-20T10:00:00.000000Z",
        updatedAt: "2026-06-20T10:01:00.000000Z",
      },
    ],
  };
}

function closedDebt() {
  return {
    ...activeDebt(),
    status: "CLOSED" as const,
    blockchainStatus: "SENT" as const,
    blockchainTransactions: [
      ...activeDebt().blockchainTransactions,
      {
        id: "tx-close",
        action: "CLOSE_DEBT",
        status: "SENT",
        chainId: 31337,
        contractAddress: "0x0000000000000000000000000000000000000001",
        fromAddress: "0x0000000000000000000000000000000000000002",
        transactionHash: "0xclose",
        errorMessage: null,
        attempts: 1,
        notificationScheduleId: null,
        notificationSequenceNumber: null,
        createdAt: "2026-06-20T10:00:00.000000Z",
        updatedAt: "2026-06-20T10:01:00.000000Z",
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
      <MemoryRouter initialEntries={["/reclamaciones/claim-1"]}>
        <Routes>
          <Route path="/reclamaciones/:debtId" element={ui} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}
