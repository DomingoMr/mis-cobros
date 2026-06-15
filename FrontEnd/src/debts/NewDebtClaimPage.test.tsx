import "@testing-library/jest-dom/vitest";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { createDebt } from "../api/debts";
import { NewDebtClaimPage } from "./NewDebtClaimPage";

vi.mock("../api/debts", () => ({
  createDebt: vi.fn(),
}));

const createDebtMock = vi.mocked(createDebt);

describe("NewDebtClaimPage", () => {
  beforeEach(() => {
    createDebtMock.mockReset();
  });

  it("shows the generated notification calendar after creating a claim", async () => {
    createDebtMock.mockResolvedValue({
      id: "27318fd9-913c-4634-b6ed-e6a67e9b69c8",
      status: "ACTIVE",
      blockchainStatus: "PENDING_ONCHAIN",
      onchainDebtId: "0xc0b3fdbd2c6aefebe398cdc95312fa1728283048ad369c3244d55816d41448ab",
      commitment: "0x0986818447818f3ba2900dccf24d15d1a818675932c32fae632d7af2f54799a8",
      transactionHash: null,
      amount: 2500,
      originDate: "2026-05-27",
      createdAt: "2026-06-15T03:14:28.731595Z",
      notificationSchedule: [
        {
          sequenceNumber: 1,
          scheduledDate: "2026-06-18",
          channels: ["EMAIL", "SMS"],
          status: "PENDING",
          timelineStatus: "PENDING",
        },
      ],
    });

    const user = userEvent.setup();
    render(
      <MemoryRouter>
        <NewDebtClaimPage />
      </MemoryRouter>,
    );

    await user.type(screen.getByRole("textbox", { name: "Nombre o Denominación Social *" }), "Empresa Ejemplo S.L.");
    await user.type(screen.getByRole("textbox", { name: "NIF / CIF *" }), "B12345674");
    await user.type(
      screen.getByRole("textbox", { name: "Dirección Postal *" }),
      "Calle Ejemplo 12, 1A, 28001 Madrid",
    );
    await user.type(screen.getByRole("textbox", { name: "Correo electrónico del deudor *" }), "deudor@example.com");
    await user.type(screen.getByRole("textbox", { name: "Teléfono de contacto del deudor *" }), "600 000 000");
    await user.type(screen.getByRole("textbox", { name: "Correo electrónico del acreedor *" }), "acreedor@example.com");
    await user.type(screen.getByRole("textbox", { name: "Teléfono de contacto del acreedor *" }), "900 000 000");
    await user.type(
      screen.getByRole("textbox", { name: "Número de cuenta bancaria (IBAN) *" }),
      "ES91 2100 0418 4502 0005 1332",
    );
    await user.type(screen.getByRole("spinbutton", { name: "Cantidad del pago (€) *" }), "2500.00");
    await user.type(
      screen.getByRole("textbox", { name: "Motivo de la deuda *" }),
      "Factura impagada de servicios profesionales",
    );
    await user.click(screen.getByRole("checkbox"));
    await user.click(screen.getByRole("button", { name: "Registrar en blockchain" }));

    expect(await screen.findByText(/Reclamación registrada correctamente/i)).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Calendario de reclamaciones" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "junio de 2026" })).toBeInTheDocument();
    expect(
      screen.getByLabelText("18 de junio de 2026: Correo electrónico + Mensaje móvil. Pendiente."),
    ).toHaveTextContent("18");
    expect(screen.queryByRole("button", { name: "Registrar en blockchain" })).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Consultar la transacción creada" })).toHaveAttribute(
      "href",
      "/reclamaciones/27318fd9-913c-4634-b6ed-e6a67e9b69c8",
    );
  });
});
