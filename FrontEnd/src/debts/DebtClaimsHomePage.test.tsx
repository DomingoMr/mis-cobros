import "@testing-library/jest-dom/vitest";
import { render, screen } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { listDebts } from "../api/debts";
import { DebtClaimsHomePage } from "./DebtClaimsHomePage";

vi.mock("../api/debts", () => ({
  listDebts: vi.fn(),
}));

const listDebtsMock = vi.mocked(listDebts);

describe("DebtClaimsHomePage", () => {
  beforeEach(() => {
    listDebtsMock.mockReset();
  });

  it("lists created debt claims", async () => {
    listDebtsMock.mockResolvedValue([
      {
        id: "claim-1",
        debtorName: "Empresa Ejemplo S.L.",
        amount: 2500,
        originDate: "2026-05-27",
        status: "ACTIVE",
        blockchainStatus: "PENDING_ONCHAIN",
        createdAt: "2026-06-15T03:14:28.731595Z",
        completedNotifications: 2,
        pendingNotifications: 5,
      },
    ]);

    renderWithProviders(<DebtClaimsHomePage />);

    expect(await screen.findByText("Empresa Ejemplo S.L.")).toBeInTheDocument();
    expect(screen.getByText(/2 realizados · 5 pendientes/i)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Empresa Ejemplo S.L./i })).toHaveAttribute(
      "href",
      "/reclamaciones/claim-1",
    );
  });
});

function renderWithProviders(ui: React.ReactNode) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });

  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter>{ui}</MemoryRouter>
    </QueryClientProvider>,
  );
}
