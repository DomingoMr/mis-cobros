import { useQuery } from "@tanstack/react-query";
import { ArrowLeft, CalendarDays, CircleAlert, FileSearch, Landmark, UserRound, Building2 } from "lucide-react";
import { Link, useParams } from "react-router-dom";
import { getDebt } from "../api/debts";
import { NotificationCalendar } from "./NotificationCalendar";

export function DebtClaimDetailPage() {
  const { debtId } = useParams();
  const {
    data: debt,
    isLoading,
    isError,
  } = useQuery({
    queryKey: ["debt", debtId],
    queryFn: () => getDebt(debtId!),
    enabled: Boolean(debtId),
  });

  return (
    <main className="page">
      <div className="page-inner">
        <Link className="back-link" to="/">
          <ArrowLeft aria-hidden="true" />
          Volver al listado
        </Link>

        {isLoading ? <p className="empty-state">Cargando reclamación...</p> : null}
        {isError ? (
          <div className="alert error-alert" role="alert">
            <CircleAlert aria-hidden="true" />
            <span>No se ha podido cargar la reclamación.</span>
          </div>
        ) : null}

        {debt ? (
          <>
            <header className="detail-header">
              <div>
                <h1>Detalle de reclamación</h1>
                <p>
                  {debt.debtor.name} · {formatCurrency(debt.amount)}
                </p>
              </div>
              <div className="detail-counters" aria-label="Resumen de avisos">
                <span>
                  <strong>{debt.completedNotifications}</strong>
                  Avisos realizados
                </span>
                <span>
                  <strong>{debt.pendingNotifications}</strong>
                  Avisos pendientes
                </span>
              </div>
            </header>

            <div className="detail-grid">
              <DetailSection title="Datos del deudor" icon={<UserRound aria-hidden="true" />}>
                <DetailItem label="Nombre o denominación social" value={debt.debtor.name} />
                <DetailItem label="NIF / CIF" value={debt.debtor.taxId} />
                <DetailItem label="Dirección postal" value={debt.debtor.postalAddress} />
                <DetailItem label="Correo electrónico" value={debt.debtor.email} />
                <DetailItem label="Teléfono" value={debt.debtor.phone} />
              </DetailSection>

              <DetailSection title="Datos del acreedor" icon={<Building2 aria-hidden="true" />}>
                <DetailItem label="Correo electrónico" value={debt.creditor.email} />
                <DetailItem label="Teléfono" value={debt.creditor.phone} />
                <DetailItem label="IBAN" value={debt.creditor.iban} />
              </DetailSection>

              <DetailSection title="Datos de la deuda" icon={<Landmark aria-hidden="true" />}>
                <DetailItem label="Cantidad" value={formatCurrency(debt.amount)} />
                <DetailItem label="Fecha de origen" value={formatDate(debt.originDate)} />
                <DetailItem label="Motivo" value={debt.reason} wide />
              </DetailSection>

              <DetailSection title="Registro blockchain" icon={<FileSearch aria-hidden="true" />}>
                <DetailItem label="Estado" value={formatBlockchainStatus(debt.blockchainStatus)} />
                <DetailItem label="ID on-chain" value={debt.onchainDebtId} wide mono />
                <DetailItem label="Commitment" value={debt.commitment} wide mono />
                <DetailItem label="Hash transacción" value={debt.transactionHash ?? "Pendiente"} wide mono />
              </DetailSection>
            </div>

            <section className="notification-calendar" aria-labelledby="detail-calendar-title">
              <div className="section-title">
                <CalendarDays aria-hidden="true" />
                <h2 id="detail-calendar-title">Calendario de reclamaciones</h2>
              </div>
              <NotificationCalendar schedule={debt.notificationSchedule} />
            </section>
          </>
        ) : null}
      </div>
    </main>
  );
}

function DetailSection({
  title,
  icon,
  children,
}: {
  title: string;
  icon: React.ReactNode;
  children: React.ReactNode;
}) {
  return (
    <section className="detail-section">
      <div className="section-title">
        {icon}
        <h2>{title}</h2>
      </div>
      <div className="detail-items">{children}</div>
    </section>
  );
}

function DetailItem({
  label,
  value,
  wide,
  mono,
}: {
  label: string;
  value: string;
  wide?: boolean;
  mono?: boolean;
}) {
  return (
    <div className={`detail-item ${wide ? "wide" : ""}`}>
      <span>{label}</span>
      <strong className={mono ? "mono" : ""}>{value}</strong>
    </div>
  );
}

function formatCurrency(value: number) {
  return new Intl.NumberFormat("es-ES", {
    style: "currency",
    currency: "EUR",
  }).format(value);
}

function formatDate(value: string) {
  return new Intl.DateTimeFormat("es-ES").format(new Date(`${value}T00:00:00`));
}

function formatBlockchainStatus(status: string) {
  const labels: Record<string, string> = {
    PENDING_ONCHAIN: "Pendiente blockchain",
    SENT: "Registrada blockchain",
    FAILED_RETRYABLE: "Reintento blockchain",
  };

  return labels[status] ?? status;
}
