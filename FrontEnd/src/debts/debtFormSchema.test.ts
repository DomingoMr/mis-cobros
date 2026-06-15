import { describe, expect, it } from "vitest";
import { debtFormSchema } from "./debtFormSchema";

const validForm = {
  debtorName: "Empresa Ejemplo S.L.",
  debtorTaxId: "B12345674",
  debtorPostalAddress: "Calle Ejemplo 12, 1A, 28001 Madrid",
  debtorEmail: "DEUDOR@EJEMPLO.COM",
  debtorPhone: "+34 600 000 000",
  creditorEmail: "ACREEDOR@MIEMPRESA.COM",
  creditorPhone: "900 000 000",
  creditorIban: "ES91 2100 0418 4502 0005 1332",
  amount: "2500.00",
  originDate: "2024-05-27",
  reason: "Factura impagada de servicios profesionales",
  disclaimerAccepted: true,
};

describe("debtFormSchema", () => {
  it("accepts and normalizes valid claim input", () => {
    const parsed = debtFormSchema.parse(validForm);

    expect(parsed.debtorTaxId).toBe("B12345674");
    expect(parsed.debtorEmail).toBe("deudor@ejemplo.com");
    expect(parsed.creditorEmail).toBe("acreedor@miempresa.com");
    expect(parsed.debtorPhone).toBe("+34600000000");
    expect(parsed.creditorPhone).toBe("+34900000000");
    expect(parsed.creditorIban).toBe("ES9121000418450200051332");
    expect(parsed.amount).toBe(2500);
  });

  it.each([
    ["DNI", "12345678Z"],
    ["NIE", "X1234567L"],
    ["CIF", "B12345674"],
  ])("accepts a valid %s", (_label, taxId) => {
    const parsed = debtFormSchema.safeParse({ ...validForm, debtorTaxId: taxId });

    expect(parsed.success).toBe(true);
  });

  it.each([
    ["debtorTaxId", "B12345678"],
    ["debtorEmail", "correo-invalido"],
    ["creditorEmail", "acreedor@sin-tld"],
    ["debtorPhone", "123456"],
    ["creditorPhone", "+34 500 000 000"],
    ["creditorIban", "ES00 2100 0418 4502 0005 1332"],
    ["amount", "2500.999"],
    ["originDate", "2999-01-01"],
  ])("rejects invalid %s format", (field, value) => {
    const parsed = debtFormSchema.safeParse({ ...validForm, [field]: value });

    expect(parsed.success).toBe(false);
    if (!parsed.success) {
      expect(parsed.error.issues.some((issue) => issue.path[0] === field)).toBe(true);
    }
  });
});
