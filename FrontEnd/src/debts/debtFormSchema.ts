import { z } from "zod";

const DNI_LETTERS = "TRWAGMYFPDXBNJZSQVHLCKE";
const CIF_CONTROL_LETTERS = "JABCDEFGHI";
const CIF_CONTROL_DIGITS = "0123456789";

const emailSchema = z
  .string()
  .trim()
  .toLowerCase()
  .email("Indica un correo electrónico válido.")
  .max(180, "El correo electrónico no puede superar 180 caracteres.");

export const debtFormSchema = z.object({
  debtorName: z
    .string()
    .trim()
    .min(1, "Indica el nombre o denominación social.")
    .max(180, "El nombre o denominación social no puede superar 180 caracteres."),
  debtorTaxId: z
    .string()
    .trim()
    .transform((value) => value.replace(/[\s.-]/g, "").toUpperCase())
    .pipe(z.string().refine(isValidSpanishTaxId, "Indica un DNI/NIE/CIF válido.")),
  debtorPostalAddress: z
    .string()
    .trim()
    .min(1, "Indica la dirección postal.")
    .max(300, "La dirección postal no puede superar 300 caracteres."),
  debtorEmail: emailSchema,
  debtorPhone: spanishPhoneSchema("Indica un teléfono de contacto del deudor válido."),
  creditorEmail: emailSchema,
  creditorPhone: spanishPhoneSchema("Indica un teléfono de contacto del acreedor válido."),
  creditorIban: z
    .string()
    .trim()
    .transform((value) => value.replace(/\s/g, "").toUpperCase())
    .pipe(z.string().refine(isValidIban, "Indica un IBAN válido.")),
  amount: z.coerce
    .number()
    .finite("Indica una cantidad válida.")
    .positive("La cantidad debe ser mayor que cero.")
    .refine((value) => Number.isInteger(value * 100), "La cantidad solo puede tener dos decimales."),
  originDate: z
    .string()
    .min(1, "Indica la fecha de origen.")
    .refine(isValidDate, "Indica una fecha válida.")
    .refine(isNotFutureDate, "La fecha de origen no puede ser futura."),
  reason: z
    .string()
    .trim()
    .min(1, "Describe el motivo de la deuda.")
    .max(5000, "El motivo de la deuda no puede superar 5000 caracteres."),
  disclaimerAccepted: z.literal(true, {
    error: "Debes aceptar el descargo de responsabilidad.",
  }),
});

export type DebtFormValues = z.infer<typeof debtFormSchema>;

function spanishPhoneSchema(message: string) {
  return z
    .string()
    .trim()
    .transform(normalizeSpanishPhone)
    .pipe(z.string().regex(/^\+34[6789]\d{8}$/, message));
}

function normalizeSpanishPhone(value: string) {
  const withoutSeparators = value.replace(/[\s().-]/g, "");
  const withInternationalPrefix = withoutSeparators.replace(/^0034/, "+34");
  return withInternationalPrefix.startsWith("+34") ? withInternationalPrefix : `+34${withInternationalPrefix}`;
}

function isValidSpanishTaxId(value: string) {
  return isValidDni(value) || isValidNie(value) || isValidCif(value);
}

function isValidDni(value: string) {
  if (!/^\d{8}[A-Z]$/.test(value)) {
    return false;
  }

  const number = Number(value.slice(0, 8));
  return DNI_LETTERS[number % 23] === value[8];
}

function isValidNie(value: string) {
  if (!/^[XYZ]\d{7}[A-Z]$/.test(value)) {
    return false;
  }

  const prefixValue = { X: "0", Y: "1", Z: "2" }[value[0] as "X" | "Y" | "Z"];
  const number = Number(`${prefixValue}${value.slice(1, 8)}`);
  return DNI_LETTERS[number % 23] === value[8];
}

function isValidCif(value: string) {
  if (!/^[ABCDEFGHJNPQRSUVW]\d{7}[0-9A-J]$/.test(value)) {
    return false;
  }

  const entityType = value[0];
  const digits = value.slice(1, 8);
  const control = value[8];
  const sum = [...digits].reduce((total, digit, index) => {
    const number = Number(digit);
    if (index % 2 === 0) {
      const doubled = number * 2;
      return total + Math.floor(doubled / 10) + (doubled % 10);
    }
    return total + number;
  }, 0);
  const controlIndex = (10 - (sum % 10)) % 10;
  const expectedDigit = CIF_CONTROL_DIGITS[controlIndex];
  const expectedLetter = CIF_CONTROL_LETTERS[controlIndex];

  if ("KPQS".includes(entityType)) {
    return control === expectedLetter;
  }

  if ("ABEH".includes(entityType)) {
    return control === expectedDigit;
  }

  return control === expectedDigit || control === expectedLetter;
}

function isValidIban(value: string) {
  if (!/^[A-Z]{2}\d{2}[A-Z0-9]{11,30}$/.test(value)) {
    return false;
  }

  const rearranged = `${value.slice(4)}${value.slice(0, 4)}`;
  const numericIban = [...rearranged]
    .map((character) => {
      if (/[A-Z]/.test(character)) {
        return String(character.charCodeAt(0) - 55);
      }
      return character;
    })
    .join("");

  let remainder = 0;
  for (const digit of numericIban) {
    remainder = (remainder * 10 + Number(digit)) % 97;
  }

  return remainder === 1;
}

function isValidDate(value: string) {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (!match) {
    return false;
  }

  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  const date = new Date(Date.UTC(year, month - 1, day));
  return date.getUTCFullYear() === year && date.getUTCMonth() === month - 1 && date.getUTCDate() === day;
}

function isNotFutureDate(value: string) {
  const [year, month, day] = value.split("-").map(Number);
  const originDate = new Date(year, month - 1, day);
  const today = new Date();
  today.setHours(0, 0, 0, 0);
  return originDate <= today;
}
