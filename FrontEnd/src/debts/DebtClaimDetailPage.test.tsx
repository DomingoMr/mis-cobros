import "@testing-library/jest-dom/vitest";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { getDebt } from "../api/debts";
import { DebtClaimDetailPage } from "./DebtClaimDetailPage";

vi.mock("../api/debts", () => ({
  getDebt: vi.fn(),
}));

const getDebtMock = vi.mocked(getDebt);

describe("DebtClaimDetailPage", () => {
  beforeEach(() => {
    getDebtMock.mockReset();
  });

  it("renders full claim data and notification timeline", async () => {
    getDebtMock.mockResolvedValue({
      id: "claim-1",
      status: "ACTIVE",
      blockchainStatus: "PENDING_ONCHAIN",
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
      notificationSchedule: [
        {
          sequenceNumber: 1,
          scheduledDate: "2026-06-18",
          channels: ["EMAIL", "SMS"],
          status: "PENDING",
          timelineStatus: "COMPLETED",
        },
      ],
    });

    renderWithProviders(<DebtClaimDetailPage />);

    expect(await screen.findByRole("heading", { name: "Detalle de reclamación" })).toBeInTheDocument();
    expect(screen.getByText("Empresa Ejemplo S.L.")).toBeInTheDocument();
    expect(screen.getByText("Factura impagada de servicios profesionales")).toBeInTheDocument();
    expect(screen.getByText("Avisos realizados")).toBeInTheDocument();
    expect(screen.getByText("Avisos pendientes")).toBeInTheDocument();
    expect(
      screen.getByLabelText("18 de junio de 2026: Correo electrónico + Mensaje móvil. Aviso realizado."),
    ).toHaveTextContent("18");
  });
});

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
