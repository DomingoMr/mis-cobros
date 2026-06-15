import { CalendarCheck2, Plus } from "lucide-react";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { listDebts, type DebtLifecycleStatus } from "../api/debts";

export function DebtClaimsHomePage() {
  const { data: debts = [], isLoading, isError } = useQuery({
    queryKey: ["debts"],
    queryFn: listDebts,
  });

  return (
    <main className="home-page">
      <section className="home-hero">
        <div>
          <h1>Reclamaciones de deuda</h1>
          <p>
            Bienvenido, <strong>admin</strong>. Gestiona todas tus reclamaciones desde aquí.
          </p>
        </div>
        <Link className="primary-button hero-action" to="/reclamaciones/nueva">
          <Plus aria-hidden="true" />
          Crear nueva reclamación
        </Link>
      </section>

      <section className="claims-panel" aria-labelledby="claims-list-title">
        <div className="panel-heading">
          <h2 id="claims-list-title">Reclamaciones creadas</h2>
          <span>{debts.length} reclamaciones</span>
        </div>

        {isLoading ? <p className="empty-state">Cargando reclamaciones...</p> : null}
        {isError ? <p className="empty-state error-text">No se han podido cargar las reclamaciones.</p> : null}

        {!isLoading && !isError && debts.length === 0 ? (
          <p className="empty-state">Todavía no has creado ninguna reclamación.</p>
        ) : null}

        {debts.length > 0 ? (
          <div className="claims-list">
            {debts.map((debt) => (
              <Link key={debt.id} className="claim-row" to={`/reclamaciones/${debt.id}`}>
                <div>
                  <strong>{debt.debtorName}</strong>
                  <span>
                    {formatCurrency(debt.amount)} · Origen {formatDate(debt.originDate)}
                  </span>
                </div>
                <div className="claim-row-meta">
                  <span className={`status-pill ${lifecycleStatusClass(debt.status)}`}>
                    {formatLifecycleStatus(debt.status)}
                  </span>
                  <span className="status-pill neutral">{formatBlockchainStatus(debt.blockchainStatus)}</span>
                  <span className="notice-count">
                    <CalendarCheck2 aria-hidden="true" />
                    {debt.completedNotifications} realizados · {debt.pendingNotifications} pendientes
                  </span>
                </div>
              </Link>
            ))}
          </div>
        ) : null}
      </section>
    </main>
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

function lifecycleStatusClass(status: DebtLifecycleStatus) {
  const classes: Record<DebtLifecycleStatus, string> = {
    ACTIVE: "success",
    PAUSED: "warning",
    CANCELLED: "danger",
    CLOSED: "neutral",
  };

  return classes[status];
}

function formatLifecycleStatus(status: DebtLifecycleStatus) {
  const labels: Record<DebtLifecycleStatus, string> = {
    ACTIVE: "Activa",
    PAUSED: "Pausada",
    CANCELLED: "Cancelada",
    CLOSED: "Cerrada",
  };

  return labels[status];
}

function formatBlockchainStatus(status: string) {
  const labels: Record<string, string> = {
    PENDING_ONCHAIN: "Pendiente blockchain",
    SENT: "Registrada blockchain",
    FAILED_RETRYABLE: "Reintento blockchain",
  };

  return labels[status] ?? status;
}
