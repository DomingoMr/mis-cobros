import { describe, expect, it } from "vitest";
import { caseFileFormSchema } from "./caseFileFormSchema";

const validForm = {
  caseNumber: "EXP-2026-0042",
  procedureType: "Procedimiento administrativo común",
  documentCategory: "Requerimiento",
  subject: "Subsanación documental",
  description: "Expediente de prueba.",
  responsibleUnit: "Servicio de Gestión Tributaria",
  responsiblePerson: "María García",
  recipientName: "Empresa Ejemplo S.L.",
  recipientTaxId: "B12345674",
  recipientPostalAddress: "Calle Ejemplo 12, 1A, 28001 Madrid",
  recipientEmail: "DESTINATARIO@EJEMPLO.COM",
  recipientPhone: "600 000 000",
  administrationName: "Ayuntamiento de Madrid",
  senderUnitName: "Oficina de Atención Ciudadana",
  senderEmail: "NOTIFICACIONES@ADMINISTRACION.ES",
  senderPhone: "900 000 000",
  communicationTitle: "Requerimiento de subsanación",
  communicationBody: "Se requiere la aportación de documentación.",
  templateName: "Requerimiento de subsanación",
  priority: "NORMAL",
  responseDeadline: "2999-01-01",
  evidenceNoticeAccepted: true,
};

describe("caseFileFormSchema", () => {
  it("normalizes valid form values", () => {
    const parsed = caseFileFormSchema.parse(validForm);

    expect(parsed.recipientTaxId).toBe("B12345674");
    expect(parsed.recipientEmail).toBe("destinatario@ejemplo.com");
    expect(parsed.senderEmail).toBe("notificaciones@administracion.es");
    expect(parsed.recipientPhone).toBe("600000000");
    expect(parsed.senderPhone).toBe("900000000");
  });

  it.each([
    ["recipientTaxId", "B12345678"],
    ["recipientEmail", "correo-invalido"],
    ["senderEmail", "correo@sin-tld"],
    ["recipientPhone", "123456"],
    ["senderPhone", "+34 900 000 000"],
    ["responseDeadline", "2000-01-01"],
    ["evidenceNoticeAccepted", false],
  ])("rejects invalid %s", (field, value) => {
    const parsed = caseFileFormSchema.safeParse({ ...validForm, [field]: value });

    expect(parsed.success).toBe(false);
  });
});
