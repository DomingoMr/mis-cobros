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

const textSchema = (message: string, max = 180) => z.string().trim().min(1, message).max(max);

export const caseFileFormSchema = z.object({
  caseNumber: textSchema("Indica el número de expediente.", 80),
  procedureType: textSchema("Indica el tipo de procedimiento.", 120),
  documentCategory: textSchema("Indica la clasificación documental.", 120),
  subject: textSchema("Indica el asunto del expediente.", 220),
  description: textSchema("Describe el contexto del expediente.", 5000),
  responsibleUnit: textSchema("Indica la unidad responsable.", 160),
  responsiblePerson: textSchema("Indica la persona responsable.", 160),
  recipientName: textSchema("Indica el nombre o denominación social del destinatario.", 180),
  recipientTaxId: z
    .string()
    .trim()
    .transform((value) => value.replace(/[\s.-]/g, "").toUpperCase())
    .pipe(z.string().refine(isValidSpanishTaxId, "Indica un DNI/NIE/CIF válido.")),
  recipientPostalAddress: textSchema("Indica la dirección postal del destinatario.", 300),
  recipientEmail: emailSchema,
  recipientPhone: spanishPhoneSchema("Indica un teléfono de contacto válido."),
  administrationName: textSchema("Indica la administración emisora.", 180),
  senderUnitName: textSchema("Indica la unidad emisora.", 160),
  senderEmail: emailSchema,
  senderPhone: spanishPhoneSchema("Indica un teléfono de la unidad emisora válido."),
  communicationTitle: textSchema("Indica el título de la comunicación.", 220),
  communicationBody: textSchema("Redacta el contenido de la comunicación.", 5000),
  templateName: textSchema("Selecciona o indica una plantilla.", 120),
  priority: z.enum(["NORMAL", "URGENT", "CRITICAL"], {
    error: "Selecciona la prioridad.",
  }),
  responseDeadline: z
    .string()
    .min(1, "Indica la fecha límite.")
    .refine(isValidDate, "Indica una fecha válida.")
    .refine(isNotPastDate, "La fecha límite no puede estar vencida."),
  evidenceNoticeAccepted: z.literal(true, {
    error: "Debes aceptar el aviso de registro de evidencias.",
  }),
});

export type CaseFileFormValues = z.infer<typeof caseFileFormSchema>;

function spanishPhoneSchema(message: string) {
  return z
    .string()
    .trim()
    .transform(normalizeSpanishPhone)
    .pipe(z.string().regex(/^[6789]\d{8}$/, message));
}

function normalizeSpanishPhone(value: string) {
  return value.replace(/[\s().-]/g, "");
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

function isNotPastDate(value: string) {
  const [year, month, day] = value.split("-").map(Number);
  const deadline = new Date(year, month - 1, day);
  const today = new Date();
  today.setHours(0, 0, 0, 0);
  return deadline >= today;
}
