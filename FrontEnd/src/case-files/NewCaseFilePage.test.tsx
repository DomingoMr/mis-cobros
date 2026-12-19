import { TestAccess } from "../test/TestAccess";
import "@testing-library/jest-dom/vitest";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { createCaseFile } from "../api/caseFiles";
import { NewCaseFilePage } from "./NewCaseFilePage";

vi.mock("../api/caseFiles", () => ({
  createCaseFile: vi.fn(),
}));

const createCaseFileMock = vi.mocked(createCaseFile);

describe("NewCaseFilePage", () => {
  beforeEach(() => {
    createCaseFileMock.mockReset();
  });

  it("shows the generated notification calendar after creating a case file", async () => {
    createCaseFileMock.mockResolvedValue({
      id: "27318fd9-913c-4634-b6ed-e6a67e9b69c8",
      status: "ACTIVE",
      blockchainStatus: "PENDING_ONCHAIN",
      onchainRecordId: "0xc0b3fdbd2c6aefebe398cdc95312fa1728283048ad369c3244d55816d41448ab",
      commitment: "0x0986818447818f3ba2900dccf24d15d1a818675932c32fae632d7af2f54799a8",
      transactionHash: null,
      transactionExplorerUrl: null,
      caseNumber: "EXP-2026-0042",
      subject: "Subsanación documental",
      procedureType: "Procedimiento administrativo común",
      recipientName: "Empresa Ejemplo S.L.",
      responseDeadline: "2026-07-24",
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
    const fillTextField = async (name: RegExp, value: string) => {
      await user.click(screen.getByRole("textbox", { name }));
      await user.paste(value);
    };
    render(
      <TestAccess><MemoryRouter>
        <NewCaseFilePage />
      </MemoryRouter></TestAccess>,
    );

    const responseDeadline = (screen.getByLabelText(/Fecha límite/i) as HTMLInputElement).value;
    await fillTextField(/Número de expediente/i, "EXP-2026-0042");
    await fillTextField(/Asunto/i, "Subsanación documental");
    await fillTextField(/Descripción del expediente/i, "Expediente de prueba.");
    await fillTextField(/Unidad responsable/i, "Servicio de Gestión Tributaria");
    await fillTextField(/^Responsable/i, "María García");
    await fillTextField(/Nombre o denominación social/i, "Empresa Ejemplo S.L.");
    await fillTextField(/DNI \/ NIE \/ CIF/i, "B12345674");
    await fillTextField(/Dirección postal/i, "Calle Ejemplo 12, 1A, 28001 Madrid");
    await fillTextField(/^Correo electrónico/i, "destinatario@example.com");
    await fillTextField(/^Teléfono \*/i, "600 000 000");
    await fillTextField(/Administración/i, "Ayuntamiento de Madrid");
    await fillTextField(/Unidad emisora/i, "Oficina de Atención Ciudadana");
    await fillTextField(/Correo de la unidad/i, "notificaciones@administracion.es");
    await fillTextField(/Teléfono de la unidad/i, "900 000 000");
    await fillTextField(/Título de la comunicación/i, "Requerimiento de subsanación");
    await fillTextField(/Contenido de la comunicación/i, "Se requiere la aportación de documentación.");
    await user.click(screen.getByRole("checkbox"));
    await user.click(screen.getByRole("button", { name: /Registrar evidencia/i }));

    expect(await screen.findByText(/Expediente registrado correctamente/i)).toBeInTheDocument();
    expect(createCaseFileMock).toHaveBeenCalledTimes(1);
    expect(createCaseFileMock).toHaveBeenCalledWith({
      caseFile: {
        caseNumber: "EXP-2026-0042",
        procedureType: "Procedimiento administrativo común",
        documentCategory: "Notificación",
        subject: "Subsanación documental",
        description: "Expediente de prueba.",
        responsibleUnit: "Servicio de Gestión Tributaria",
        responsiblePerson: "María García",
      },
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
      communication: {
        title: "Requerimiento de subsanación",
        body: "Se requiere la aportación de documentación.",
        templateName: "Requerimiento de subsanación",
        priority: "NORMAL",
        responseDeadline,
      },
      evidenceNoticeAccepted: true,
    });
    expect(screen.getByRole("heading", { name: "Calendario de avisos" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "junio de 2026" })).toBeInTheDocument();
    expect(
      screen.getByLabelText("18 de junio de 2026: Correo electrónico + Mensaje móvil. Pendiente de envío."),
    ).toHaveTextContent("18");
    expect(screen.queryByRole("button", { name: /Registrar evidencia/i })).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Consultar evidencia/i })).toHaveAttribute(
      "href",
      "/expedientes/27318fd9-913c-4634-b6ed-e6a67e9b69c8",
    );
  });
});
