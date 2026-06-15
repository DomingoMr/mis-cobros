import {
  Building2,
  CalendarDays,
  CheckCircle2,
  ChevronRight,
  CircleAlert,
  FileSearch,
  Landmark,
  LoaderCircle,
  Scale,
  ScrollText,
  UserRound,
} from "lucide-react";
import { FormEvent, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { createDebt, CreateDebtResponse } from "../api/debts";
import { debtFormSchema, DebtFormValues } from "./debtFormSchema";

const initialForm: Record<keyof DebtFormValues, string | boolean> = {
  debtorName: "",
  debtorTaxId: "",
  debtorPostalAddress: "",
  debtorEmail: "",
  debtorPhone: "",
  creditorEmail: "",
  creditorPhone: "",
  creditorIban: "",
  amount: "",
  originDate: new Date().toISOString().slice(0, 10),
  reason: "",
  disclaimerAccepted: false,
};

type FieldErrors = Partial<Record<keyof DebtFormValues, string>>;

export function NewDebtClaimPage() {
  const navigate = useNavigate();
  const [form, setForm] = useState(initialForm);
  const [errors, setErrors] = useState<FieldErrors>({});
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [serverError, setServerError] = useState<string | null>(null);
  const [createdDebt, setCreatedDebt] = useState<CreateDebtResponse | null>(null);

  const updateField = (name: keyof DebtFormValues, value: string | boolean) => {
    setForm((current) => ({ ...current, [name]: value }));
    setErrors((current) => ({ ...current, [name]: undefined }));
  };

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (createdDebt) {
      return;
    }

    setServerError(null);
    setCreatedDebt(null);

    const parsed = debtFormSchema.safeParse(form);
    if (!parsed.success) {
      const nextErrors: FieldErrors = {};
      for (const issue of parsed.error.issues) {
        const path = issue.path[0] as keyof DebtFormValues | undefined;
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
      const response = await createDebt({
        debtor: {
          name: values.debtorName,
          taxId: values.debtorTaxId,
          postalAddress: values.debtorPostalAddress,
          email: values.debtorEmail,
          phone: values.debtorPhone,
        },
        creditor: {
          email: values.creditorEmail,
          phone: values.creditorPhone,
          iban: values.creditorIban,
        },
        debt: {
          amount: values.amount,
          originDate: values.originDate,
          reason: values.reason,
        },
        disclaimerAccepted: values.disclaimerAccepted,
      });
      setCreatedDebt(response);
    } catch (error) {
      setServerError(error instanceof Error ? error.message : "No se ha podido registrar la reclamación.");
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
          <span>Nueva reclamación</span>
        </nav>

        <header className="page-heading">
          <h1>Crear nueva reclamación</h1>
          <p>Completa todos los datos para registrar la deuda en blockchain.</p>
        </header>

        <form className="claim-form" onSubmit={submit} noValidate>
          <FormSection icon={<UserRound aria-hidden="true" />} title="Datos del deudor">
            <Field
              label="Nombre o Denominación Social"
              name="debtorName"
              value={form.debtorName as string}
              placeholder="Ej: Empresa Ejemplo S.L."
              error={errors.debtorName}
              onChange={updateField}
              required
            />
            <Field
              label="NIF / CIF"
              name="debtorTaxId"
              value={form.debtorTaxId as string}
              placeholder="Ej: B12345674"
              error={errors.debtorTaxId}
              onChange={updateField}
              required
            />
            <Field
              className="span-2"
              label="Dirección Postal"
              name="debtorPostalAddress"
              value={form.debtorPostalAddress as string}
              placeholder="Ej: Calle Ejemplo 12, 1A, 28001 Madrid"
              error={errors.debtorPostalAddress}
              onChange={updateField}
              required
            />
            <Field
              label="Correo electrónico del deudor"
              name="debtorEmail"
              type="email"
              value={form.debtorEmail as string}
              placeholder="deudor@ejemplo.com"
              error={errors.debtorEmail}
              onChange={updateField}
              required
            />
            <Field
              label="Teléfono de contacto del deudor"
              name="debtorPhone"
              type="tel"
              value={form.debtorPhone as string}
              placeholder="+34 600 000 000"
              error={errors.debtorPhone}
              onChange={updateField}
              required
            />
          </FormSection>

          <FormSection icon={<Building2 aria-hidden="true" />} title="Datos del acreedor">
            <Field
              label="Correo electrónico del acreedor"
              name="creditorEmail"
              type="email"
              value={form.creditorEmail as string}
              placeholder="acreedor@miempresa.com"
              error={errors.creditorEmail}
              onChange={updateField}
              required
            />
            <Field
              label="Teléfono de contacto del acreedor"
              name="creditorPhone"
              type="tel"
              value={form.creditorPhone as string}
              placeholder="+34 900 000 000"
              error={errors.creditorPhone}
              onChange={updateField}
              required
            />
            <Field
              label="Número de cuenta bancaria (IBAN)"
              name="creditorIban"
              value={form.creditorIban as string}
              placeholder="ES91 2100 0418 4502 0005 1332"
              error={errors.creditorIban}
              onChange={updateField}
              required
            />
          </FormSection>

          <FormSection icon={<Landmark aria-hidden="true" />} title="Datos de la deuda">
            <Field
              label="Cantidad del pago (€)"
              name="amount"
              type="number"
              value={form.amount as string}
              placeholder="Ej: 2500.00"
              error={errors.amount}
              onChange={updateField}
              required
            />
            <Field
              label="Fecha de origen de la deuda"
              name="originDate"
              type="date"
              value={form.originDate as string}
              error={errors.originDate}
              onChange={updateField}
              required
            />
            <TextArea
              label="Motivo de la deuda"
              name="reason"
              value={form.reason as string}
              placeholder="Describe el motivo de la deuda (factura impagada, préstamo, servicios no abonados...)"
              error={errors.reason}
              onChange={updateField}
              required
            />
          </FormSection>

          <section className="form-section">
            <div className="section-title">
              <ScrollText aria-hidden="true" />
              <h2>Descargo de responsabilidad</h2>
            </div>
            <label className="disclaimer">
              <input
                type="checkbox"
                checked={form.disclaimerAccepted as boolean}
                onChange={(event) => updateField("disclaimerAccepted", event.target.checked)}
              />
              <span>
                Declaro que los datos indicados en esta reclamación son verídicos y que soy el legítimo
                acreedor de la deuda descrita o su representante autorizado. Me hago responsable de la
                veracidad de la información facilitada, eximiendo a <strong>MisCobros</strong> de cualquier
                responsabilidad derivada de datos incorrectos o fraudulentos. Entiendo que{" "}
                <strong>MisCobros</strong> actúa exclusivamente como prestador de un servicio de medios.
              </span>
            </label>
            {errors.disclaimerAccepted ? <p className="field-error">{errors.disclaimerAccepted}</p> : null}
          </section>

          {serverError ? (
            <div className="alert error-alert" role="alert">
              <CircleAlert aria-hidden="true" />
              <span>{serverError}</span>
            </div>
          ) : null}

          {createdDebt ? (
            <>
              <div className="alert success-alert" role="status">
                <CheckCircle2 aria-hidden="true" />
                <span>
                  Reclamación registrada correctamente. Estado blockchain:{" "}
                  <strong>{createdDebt.blockchainStatus}</strong>
                  {createdDebt.transactionHash ? ` · Tx: ${createdDebt.transactionHash}` : ""}
                </span>
              </div>

              <section className="notification-calendar" aria-labelledby="notification-calendar-title">
                <div className="section-title">
                  <CalendarDays aria-hidden="true" />
                  <h2 id="notification-calendar-title">Calendario de reclamaciones</h2>
                </div>
                <CalendarMonths schedule={createdDebt.notificationSchedule} />
              </section>
            </>
          ) : null}

          <div className="form-actions">
            <button type="button" className="secondary-button" onClick={() => navigate("/")}>
              {createdDebt ? "Volver al listado" : "Cancelar"}
            </button>
            {createdDebt ? (
              <Link className="primary-button" to={`/reclamaciones/${createdDebt.id}`}>
                <FileSearch aria-hidden="true" />
                Consultar la transacción creada
              </Link>
            ) : (
              <button type="submit" className="primary-button" disabled={isSubmitting}>
                {isSubmitting ? (
                  <>
                    <LoaderCircle className="spin" aria-hidden="true" />
                    Procesando registro
                  </>
                ) : (
                  <>
                    <Scale aria-hidden="true" />
                    Registrar en blockchain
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

type NotificationScheduleItem = CreateDebtResponse["notificationSchedule"][number];

function CalendarMonths({ schedule }: { schedule: NotificationScheduleItem[] }) {
  const scheduledByDate = new Map(schedule.map((item) => [item.scheduledDate, item]));
  const months = buildCalendarMonths(schedule);

  return (
    <div className="calendar-months">
      {months.map((month) => (
        <section
          key={`${month.year}-${month.month}`}
          className="calendar-month"
          aria-label={formatMonthTitle(month.year, month.month)}
        >
          <h3>{formatMonthTitle(month.year, month.month)}</h3>
          <div className="calendar-weekdays" aria-hidden="true">
            {["L", "M", "X", "J", "V", "S", "D"].map((weekday) => (
              <span key={weekday}>{weekday}</span>
            ))}
          </div>
          <div className="calendar-grid">
            {month.days.map((day, index) => {
              if (!day) {
                return <span key={`empty-${index}`} className="calendar-day empty" aria-hidden="true" />;
              }

              const scheduleItem = scheduledByDate.get(day.isoDate);
              const label = scheduleItem
                ? `${formatScheduleDate(day.isoDate)}: ${scheduleItem.channels
                    .map(formatChannel)
                    .join(" + ")}. ${formatScheduleStatus(scheduleItem.status)}.`
                : formatScheduleDate(day.isoDate);

              return (
                <span
                  key={day.isoDate}
                  className={`calendar-day ${scheduleItem ? "scheduled" : ""}`}
                  aria-label={label}
                >
                  {day.dayNumber}
                </span>
              );
            })}
          </div>
        </section>
      ))}

      <div className="calendar-summary" aria-label="Resumen de reclamaciones programadas">
        {schedule.map((item) => (
          <span key={`${item.sequenceNumber}-${item.scheduledDate}`}>
            {formatShortScheduleDate(item.scheduledDate)} · {item.channels.map(formatChannel).join(" + ")}
          </span>
        ))}
      </div>
    </div>
  );
}

function buildCalendarMonths(schedule: NotificationScheduleItem[]) {
  const monthKeys = Array.from(
    new Set(schedule.map((item) => item.scheduledDate.slice(0, 7))),
  ).sort();

  return monthKeys.map((monthKey) => {
    const [year, month] = monthKey.split("-").map(Number);
    const firstDay = new Date(year, month - 1, 1);
    const daysInMonth = new Date(year, month, 0).getDate();
    const leadingEmptyDays = (firstDay.getDay() + 6) % 7;
    const days: Array<{ dayNumber: number; isoDate: string } | null> = Array.from(
      { length: leadingEmptyDays },
      () => null,
    );

    for (let dayNumber = 1; dayNumber <= daysInMonth; dayNumber++) {
      days.push({
        dayNumber,
        isoDate: `${year}-${String(month).padStart(2, "0")}-${String(dayNumber).padStart(2, "0")}`,
      });
    }

    return { year, month, days };
  });
}

function formatMonthTitle(year: number, month: number) {
  return new Intl.DateTimeFormat("es-ES", {
    month: "long",
    year: "numeric",
  }).format(new Date(year, month - 1, 1));
}

function formatScheduleDate(value: string) {
  return new Intl.DateTimeFormat("es-ES", {
    day: "2-digit",
    month: "long",
    year: "numeric",
  }).format(new Date(`${value}T00:00:00`));
}

function formatShortScheduleDate(value: string) {
  return new Intl.DateTimeFormat("es-ES", {
    day: "2-digit",
    month: "short",
  }).format(new Date(`${value}T00:00:00`));
}

function formatChannel(channel: string) {
  const labels: Record<string, string> = {
    EMAIL: "Correo electrónico",
    SMS: "Mensaje móvil",
  };

  return labels[channel] ?? channel;
}

function formatScheduleStatus(status: string) {
  const labels: Record<string, string> = {
    PENDING: "Programado",
    SENT: "Enviado",
    FAILED_RETRYABLE: "Pendiente de reintento",
    PARTIAL: "Parcial",
  };

  return labels[status] ?? status;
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
  name: keyof DebtFormValues;
  value: string;
  placeholder?: string;
  type?: string;
  required?: boolean;
  error?: string;
  className?: string;
  onChange: (name: keyof DebtFormValues, value: string) => void;
}) {
  return (
    <label className={`field ${className ?? ""}`}>
      <span>
        {label} {required ? <strong>*</strong> : null}
      </span>
      <input
        name={name}
        type={type}
        min={type === "number" ? "0.01" : undefined}
        step={type === "number" ? "0.01" : undefined}
        value={value}
        placeholder={placeholder}
        onChange={(event) => onChange(name, event.target.value)}
        aria-invalid={Boolean(error)}
      />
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
  name: keyof DebtFormValues;
  value: string;
  placeholder?: string;
  required?: boolean;
  error?: string;
  onChange: (name: keyof DebtFormValues, value: string) => void;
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
