import {
  Building2,
  CalendarDays,
  CheckCircle2,
  ChevronRight,
  CircleAlert,
  FileCheck2,
  FileSearch,
  Landmark,
  LoaderCircle,
  ScrollText,
  Send,
  UserRound,
  Wand2,
} from "lucide-react";
import { FormEvent, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { createCaseFile, CreateCaseFileResponse } from "../api/caseFiles";
import { caseFileFormSchema, CaseFileFormValues } from "./caseFileFormSchema";
import { NotificationCalendar } from "./NotificationCalendar";

const defaultDeadline = new Date(Date.now() + 15 * 24 * 60 * 60 * 1000).toISOString().slice(0, 10);
const demoDeadline = new Date(Date.now() + 20 * 24 * 60 * 60 * 1000).toISOString().slice(0, 10);

const initialForm: Record<keyof CaseFileFormValues, string | boolean> = {
  caseNumber: "",
  procedureType: "Procedimiento administrativo común",
  documentCategory: "Notificación",
  subject: "",
  description: "",
  responsibleUnit: "",
  responsiblePerson: "",
  recipientName: "",
  recipientTaxId: "",
  recipientPostalAddress: "",
  recipientEmail: "",
  recipientPhone: "",
  administrationName: "",
  senderUnitName: "",
  senderEmail: "",
  senderPhone: "",
  communicationTitle: "",
  communicationBody: "",
  templateName: "Requerimiento de subsanación",
  priority: "NORMAL",
  responseDeadline: defaultDeadline,
  evidenceNoticeAccepted: false,
};

const demoForm: Record<keyof CaseFileFormValues, string | boolean> = {
  caseNumber: `EXP-2026-${String(Math.floor(Math.random() * 9000) + 1000)}`,
  procedureType: "Procedimiento sancionador",
  documentCategory: "Requerimiento",
  subject: "Requerimiento de subsanación de documentación tributaria",
  description:
    "El contribuyente no ha aportado la documentación justificativa requerida en el plazo inicial. " +
    "Se abre un nuevo período para la subsanación conforme al artículo 76 de la Ley 39/2015. " +
    "El incumplimiento conllevará la resolución del expediente con los efectos desfavorables para el interesado.",
  responsibleUnit: "Servicio de Gestión Tributaria",
  responsiblePerson: "Elena Ruiz Martínez",
  recipientName: "MC Fintech Solutions S.L.",
  recipientTaxId: "41581772A",
  recipientPostalAddress: "Avenida de la Innovación 14, 3B, 41092 Sevilla",
  recipientEmail: "domingo@mcfintech.net",
  recipientPhone: "662388866",
  administrationName: "Agencia Estatal de Administración Tributaria",
  senderUnitName: "Dependencia Regional de Gestión Tributaria de Andalucía",
  senderEmail: "notificaciones.andalucia@aeat.es",
  senderPhone: "901335533",
  communicationTitle: "Requerimiento de subsanación documental — Expediente tributario",
  communicationBody:
    "En virtud de las atribuciones conferidas a esta Dependencia, y en el marco del expediente " +
    "indicado, se le requiere la aportación de los siguientes documentos en el plazo de veinte días hábiles: " +
    "(1) Declaración del Impuesto sobre Sociedades del ejercicio 2024, (2) Libro de facturas emitidas y recibidas, " +
    "(3) Justificante bancario de las operaciones señaladas. La falta de atención a este requerimiento " +
    "podrá dar lugar a la estimación de la propuesta de liquidación provisional.",
  templateName: "Requerimiento de subsanación",
  priority: "URGENT",
  responseDeadline: demoDeadline,
  evidenceNoticeAccepted: true,
};

type FieldErrors = Partial<Record<keyof CaseFileFormValues, string>>;

export function NewCaseFilePage() {
  const navigate = useNavigate();
  const [form, setForm] = useState(initialForm);
  const [errors, setErrors] = useState<FieldErrors>({});
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [serverError, setServerError] = useState<string | null>(null);
  const [createdCaseFile, setCreatedCaseFile] = useState<CreateCaseFileResponse | null>(null);

  const updateField = (name: keyof CaseFileFormValues, value: string | boolean) => {
    setForm((current) => ({ ...current, [name]: value }));
    setErrors((current) => ({ ...current, [name]: undefined }));
  };

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (createdCaseFile) {
      return;
    }

    setServerError(null);
    setCreatedCaseFile(null);

    const parsed = caseFileFormSchema.safeParse(form);
    if (!parsed.success) {
      const nextErrors: FieldErrors = {};
      for (const issue of parsed.error.issues) {
        const path = issue.path[0] as keyof CaseFileFormValues | undefined;
        if (path) {
          nextErrors[path] = issue.message;
        }
      }
      setErrors(nextErrors);
      return;
    }

    setIsSubmitting(true);
    try {
      const values = parsed.data;
      const response = await createCaseFile({
        caseFile: {
          caseNumber: values.caseNumber,
          procedureType: values.procedureType,
          documentCategory: values.documentCategory,
          subject: values.subject,
          description: values.description,
          responsibleUnit: values.responsibleUnit,
          responsiblePerson: values.responsiblePerson,
        },
        recipient: {
          name: values.recipientName,
          taxId: values.recipientTaxId,
          postalAddress: values.recipientPostalAddress,
          email: values.recipientEmail,
          phone: values.recipientPhone,
        },
        sender: {
          administrationName: values.administrationName,
          unitName: values.senderUnitName,
          email: values.senderEmail,
          phone: values.senderPhone,
        },
        communication: {
          title: values.communicationTitle,
          body: values.communicationBody,
          templateName: values.templateName,
          priority: values.priority,
          responseDeadline: values.responseDeadline,
        },
        evidenceNoticeAccepted: values.evidenceNoticeAccepted,
      });
      setCreatedCaseFile(response);
    } catch (error) {
      setServerError(error instanceof Error ? error.message : "No se ha podido registrar el expediente.");
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <main className="page">
      <div className="page-inner">
        <nav className="breadcrumb" aria-label="Migas de pan">
          <Link to="/">Inicio</Link>
          <ChevronRight aria-hidden="true" size={18} />
          <span>Nuevo expediente</span>
        </nav>

        <header className="page-heading">
          <div className="page-heading-row">
            <div>
              <h1>Crear expediente notificable</h1>
              <p>Clasifica la comunicación, fija vencimiento y registra evidencia verificable.</p>
            </div>
            {!createdCaseFile && (
              <button
                id="fill-demo-data-btn"
                type="button"
                className="demo-fill-button"
                onClick={() => {
                  setForm({
                    ...demoForm,
                    caseNumber: `EXP-2026-${String(Math.floor(Math.random() * 9000) + 1000)}`,
                  });
                  setErrors({});
                  setServerError(null);
                }}
              >
                <Wand2 size={16} aria-hidden="true" />
                Rellenar datos de demo
              </button>
            )}
          </div>
        </header>

        <form className="case-file-form" onSubmit={submit} noValidate>
          <FormSection icon={<FileCheck2 aria-hidden="true" />} title="Expediente">
            <Field
              label="Número de expediente"
              name="caseNumber"
              value={form.caseNumber as string}
              placeholder="EXP-2026-0042"
              error={errors.caseNumber}
              onChange={updateField}
              required
            />
            <Field
              label="Tipo de procedimiento"
              name="procedureType"
              value={form.procedureType as string}
              placeholder="Procedimiento sancionador"
              error={errors.procedureType}
              onChange={updateField}
              required
            />
            <SelectField
              label="Clasificación documental"
              name="documentCategory"
              value={form.documentCategory as string}
              options={["Notificación", "Requerimiento", "Resolución", "Consulta", "Aportación documental"]}
              error={errors.documentCategory}
              onChange={updateField}
              required
            />
            <Field
              label="Asunto"
              name="subject"
              value={form.subject as string}
              placeholder="Subsanación de documentación pendiente"
              error={errors.subject}
              onChange={updateField}
              required
            />
            <TextArea
              label="Descripción del expediente"
              name="description"
              value={form.description as string}
              placeholder="Contexto interno del trámite, responsables y decisión pendiente"
              error={errors.description}
              onChange={updateField}
              required
            />
            <Field
              label="Unidad responsable"
              name="responsibleUnit"
              value={form.responsibleUnit as string}
              placeholder="Servicio de Gestión Tributaria"
              error={errors.responsibleUnit}
              onChange={updateField}
              required
            />
            <Field
              label="Responsable"
              name="responsiblePerson"
              value={form.responsiblePerson as string}
              placeholder="María García"
              error={errors.responsiblePerson}
              onChange={updateField}
              required
            />
          </FormSection>

          <FormSection icon={<UserRound aria-hidden="true" />} title="Destinatario">
            <Field
              label="Nombre o denominación social"
              name="recipientName"
              value={form.recipientName as string}
              placeholder="Empresa Ejemplo S.L."
              error={errors.recipientName}
              onChange={updateField}
              required
            />
            <Field
              label="DNI / NIE / CIF"
              name="recipientTaxId"
              value={form.recipientTaxId as string}
              placeholder="B12345674"
              error={errors.recipientTaxId}
              onChange={updateField}
              required
            />
            <Field
              className="span-2"
              label="Dirección postal"
              name="recipientPostalAddress"
              value={form.recipientPostalAddress as string}
              placeholder="Calle Ejemplo 12, 1A, 28001 Madrid"
              error={errors.recipientPostalAddress}
              onChange={updateField}
              required
            />
            <Field
              label="Correo electrónico"
              name="recipientEmail"
              type="email"
              value={form.recipientEmail as string}
              placeholder="destinatario@ejemplo.com"
              error={errors.recipientEmail}
              onChange={updateField}
              required
            />
            <Field
              label="Teléfono"
              name="recipientPhone"
              type="tel"
              value={form.recipientPhone as string}
              placeholder="600 000 000"
              error={errors.recipientPhone}
              onChange={updateField}
              required
            />
          </FormSection>

          <FormSection icon={<Building2 aria-hidden="true" />} title="Unidad emisora">
            <Field
              label="Administración"
              name="administrationName"
              value={form.administrationName as string}
              placeholder="Ayuntamiento de Madrid"
              error={errors.administrationName}
              onChange={updateField}
              required
            />
            <Field
              label="Unidad emisora"
              name="senderUnitName"
              value={form.senderUnitName as string}
              placeholder="Oficina de Atención Ciudadana"
              error={errors.senderUnitName}
              onChange={updateField}
              required
            />
            <Field
              label="Correo de la unidad"
              name="senderEmail"
              type="email"
              value={form.senderEmail as string}
              placeholder="notificaciones@administracion.es"
              error={errors.senderEmail}
              onChange={updateField}
              required
            />
            <Field
              label="Teléfono de la unidad"
              name="senderPhone"
              type="tel"
              value={form.senderPhone as string}
              placeholder="900 000 000"
              error={errors.senderPhone}
              onChange={updateField}
              required
            />
          </FormSection>

          <FormSection icon={<Landmark aria-hidden="true" />} title="Comunicación y plazo">
            <SelectField
              label="Plantilla"
              name="templateName"
              value={form.templateName as string}
              options={[
                "Requerimiento de subsanación",
                "Resolución notificada",
                "Recordatorio de vencimiento",
                "Consulta ciudadana",
              ]}
              error={errors.templateName}
              onChange={updateField}
              required
            />
            <SelectField
              label="Prioridad"
              name="priority"
              value={form.priority as string}
              options={["NORMAL", "URGENT", "CRITICAL"]}
              error={errors.priority}
              onChange={updateField}
              required
            />
            <Field
              label="Fecha límite"
              name="responseDeadline"
              type="date"
              value={form.responseDeadline as string}
              error={errors.responseDeadline}
              onChange={updateField}
              required
            />
            <Field
              label="Título de la comunicación"
              name="communicationTitle"
              value={form.communicationTitle as string}
              placeholder="Requerimiento de subsanación documental"
              error={errors.communicationTitle}
              onChange={updateField}
              required
            />
            <TextArea
              label="Contenido de la comunicación"
              name="communicationBody"
              value={form.communicationBody as string}
              placeholder="Se requiere la aportación de la documentación indicada dentro del plazo establecido."
              error={errors.communicationBody}
              onChange={updateField}
              required
            />
          </FormSection>

          <section className="form-section">
            <div className="section-title">
              <ScrollText aria-hidden="true" />
              <h2>Registro de evidencias</h2>
            </div>
            <label className="evidence-notice">
              <input
                type="checkbox"
                checked={form.evidenceNoticeAccepted as boolean}
                onChange={(event) => updateField("evidenceNoticeAccepted", event.target.checked)}
              />
              <span>
                Declaro que los datos del expediente y de la comunicación son correctos y autorizo su
                registro mediante huella digital y transacciones de evidencia en blockchain. La información
                sensible permanece fuera de la red y solo se publica un identificador opaco junto con el
                compromiso criptográfico.
              </span>
            </label>
            {errors.evidenceNoticeAccepted ? <p className="field-error">{errors.evidenceNoticeAccepted}</p> : null}
          </section>

          {serverError ? (
            <div className="alert error-alert" role="alert">
              <CircleAlert aria-hidden="true" />
              <span>{serverError}</span>
            </div>
          ) : null}

          {createdCaseFile ? (
            <>
              <div className="alert success-alert" role="status">
                <CheckCircle2 aria-hidden="true" />
                <span>
                  Expediente registrado correctamente. Estado blockchain:{" "}
                  <strong>{createdCaseFile.blockchainStatus}</strong>
                  {createdCaseFile.transactionHash ? (
                    <>
                      {" · Tx: "}
                      {createdCaseFile.transactionExplorerUrl ? (
                        <a
                          href={createdCaseFile.transactionExplorerUrl}
                          target="_blank"
                          rel="noopener noreferrer"
                          className="tx-explorer-link"
                        >
                          {createdCaseFile.transactionHash.slice(0, 12)}…
                        </a>
                      ) : (
                        <code>{createdCaseFile.transactionHash}</code>
                      )}
                    </>
                  ) : null}
                </span>
              </div>

              <section className="notification-calendar" aria-labelledby="notification-calendar-title">
                <div className="section-title">
                  <CalendarDays aria-hidden="true" />
                  <h2 id="notification-calendar-title">Calendario de avisos</h2>
                </div>
                <NotificationCalendar schedule={createdCaseFile.notificationSchedule} />
              </section>
            </>
          ) : null}

          <div className="form-actions">
            <button type="button" className="secondary-button" onClick={() => navigate("/")}>
              {createdCaseFile ? "Volver al listado" : "Cancelar"}
            </button>
            {createdCaseFile ? (
              <Link className="primary-button" to={`/expedientes/${createdCaseFile.id}`}>
                <FileSearch aria-hidden="true" />
                Consultar evidencia
              </Link>
            ) : (
              <button type="submit" className="primary-button" disabled={isSubmitting}>
                {isSubmitting ? (
                  <>
                    <LoaderCircle className="spin" aria-hidden="true" />
                    Registrando expediente
                  </>
                ) : (
                  <>
                    <Send aria-hidden="true" />
                    Registrar evidencia
                  </>
                )}
              </button>
            )}
          </div>
        </form>
      </div>
    </main>
  );
}

function FormSection({
  icon,
  title,
  children,
}: {
  icon: React.ReactNode;
  title: string;
  children: React.ReactNode;
}) {
  return (
    <section className="form-section">
      <div className="section-title">
        {icon}
        <h2>{title}</h2>
      </div>
      <div className="field-grid">{children}</div>
    </section>
  );
}

function Field({
  label,
  name,
  value,
  placeholder,
  type = "text",
  required,
  error,
  className,
  onChange,
}: {
  label: string;
  name: keyof CaseFileFormValues;
  value: string;
  placeholder?: string;
  type?: string;
  required?: boolean;
  error?: string;
  className?: string;
  onChange: (name: keyof CaseFileFormValues, value: string) => void;
}) {
  return (
    <label className={`field ${className ?? ""}`}>
      <span>
        {label} {required ? <strong>*</strong> : null}
      </span>
      <input
        name={name}
        type={type}
        value={value}
        placeholder={placeholder}
        onChange={(event) => onChange(name, event.target.value)}
        aria-invalid={Boolean(error)}
      />
      {error ? <small>{error}</small> : null}
    </label>
  );
}

function SelectField({
  label,
  name,
  value,
  options,
  required,
  error,
  onChange,
}: {
  label: string;
  name: keyof CaseFileFormValues;
  value: string;
  options: string[];
  required?: boolean;
  error?: string;
  onChange: (name: keyof CaseFileFormValues, value: string) => void;
}) {
  return (
    <label className="field">
      <span>
        {label} {required ? <strong>*</strong> : null}
      </span>
      <select
        name={name}
        value={value}
        onChange={(event) => onChange(name, event.target.value)}
        aria-invalid={Boolean(error)}
      >
        {options.map((option) => (
          <option key={option} value={option}>
            {formatOptionLabel(option)}
          </option>
        ))}
      </select>
      {error ? <small>{error}</small> : null}
    </label>
  );
}

function TextArea({
  label,
  name,
  value,
  placeholder,
  required,
  error,
  onChange,
}: {
  label: string;
  name: keyof CaseFileFormValues;
  value: string;
  placeholder?: string;
  required?: boolean;
  error?: string;
  onChange: (name: keyof CaseFileFormValues, value: string) => void;
}) {
  return (
    <label className="field span-2">
      <span>
        {label} {required ? <strong>*</strong> : null}
      </span>
      <textarea
        name={name}
        value={value}
        placeholder={placeholder}
        onChange={(event) => onChange(name, event.target.value)}
        aria-invalid={Boolean(error)}
      />
      {error ? <small>{error}</small> : null}
    </label>
  );
}

function formatOptionLabel(value: string) {
  const labels: Record<string, string> = {
    NORMAL: "Normal",
    URGENT: "Urgente",
    CRITICAL: "Crítica",
  };

  return labels[value] ?? value;
}
