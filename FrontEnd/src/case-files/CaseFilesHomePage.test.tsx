import { TestAccess } from "../test/TestAccess";
import "@testing-library/jest-dom/vitest";
import { render, screen } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { listCaseFiles } from "../api/caseFiles";
import { CaseFilesHomePage } from "./CaseFilesHomePage";

vi.mock("../api/caseFiles", () => ({
  listCaseFiles: vi.fn(),
}));

const listCaseFilesMock = vi.mocked(listCaseFiles);

describe("CaseFilesHomePage", () => {
  beforeEach(() => {
    listCaseFilesMock.mockReset();
  });

  it("lists created case files", async () => {
    listCaseFilesMock.mockResolvedValue([
      {
        id: "case-file-1",
        caseNumber: "EXP-2026-0042",
        subject: "Subsanación documental",
        procedureType: "Procedimiento administrativo común",
        recipientName: "Empresa Ejemplo S.L.",
        responseDeadline: "2026-07-24",
        status: "ACTIVE",
        blockchainStatus: "PENDING_ONCHAIN",
        createdAt: "2026-06-15T03:14:28.731595Z",
        completedNotifications: 2,
        pendingNotifications: 5,
      },
    ]);

    renderWithProviders(<CaseFilesHomePage />);

    expect(await screen.findByText("Subsanación documental")).toBeInTheDocument();
    expect(screen.getByText(/EXP-2026-0042/i)).toBeInTheDocument();
    expect(screen.getByText(/2 procesados · 5 pendientes/i)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Subsanación documental/i })).toHaveAttribute(
      "href",
      "/expedientes/case-file-1",
    );
  });
});

function renderWithProviders(ui: React.ReactNode) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });

  return render(
    <TestAccess><QueryClientProvider client={queryClient}>
      <MemoryRouter>{ui}</MemoryRouter>
    </QueryClientProvider></TestAccess>,
  );
}
