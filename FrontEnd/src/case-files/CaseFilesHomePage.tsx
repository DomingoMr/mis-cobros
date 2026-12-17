import { CalendarCheck2, FilePlus2, TimerReset } from "lucide-react";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { listCaseFiles, type CaseFileLifecycleStatus } from "../api/caseFiles";
import { useAccessPermissions } from "../auth/AccessContext";
import { formatBlockchainStatus, hasPendingBlockchainState } from "./caseFileStatus";

export function CaseFilesHomePage() {
  const access = useAccessPermissions();
  const { data: caseFiles = [], isLoading, isError } = useQuery({
    queryKey: ["case-files"],
    queryFn: ({ signal }) => listCaseFiles(signal),
    enabled: access.canRead,
    refetchInterval: (query) => query.state.data?.some((caseFile) =>
      hasPendingBlockchainState(caseFile.blockchainStatus)
      || caseFile.status === "CLOSING"
      || caseFile.status === "CANCELLING") ? 2000 : false,
  });

  const openCount = caseFiles.filter((caseFile) => caseFile.status === "ACTIVE").length;
  const pendingNotifications = caseFiles.reduce((total, caseFile) => total + caseFile.pendingNotifications, 0);

  return (
    <main className="home-page">
      <section className="home-hero">
        <div>
          <h1>Expedientes y notificaciones</h1>
          <p>
            Evidencia digital, avisos automáticos y trazabilidad blockchain para comunicaciones administrativas.
          </p>
        </div>
        {access.canWrite ? <Link className="primary-button hero-action" to="/expedientes/nuevo">
          <FilePlus2 aria-hidden="true" />
          Nuevo expediente
        </Link> : null}
      </section>

      <section className="metric-strip" aria-label="Resumen operativo">
        <span>
          <strong>{caseFiles.length}</strong>
          Expedientes
        </span>
        <span>
          <strong>{openCount}</strong>
          En curso
        </span>
        <span>
          <strong>{pendingNotifications}</strong>
          Avisos pendientes
        </span>
      </section>

      <section className="case-files-panel" aria-labelledby="case-files-list-title">
        <div className="panel-heading">
          <h2 id="case-files-list-title">Bandeja de expedientes</h2>
          <span>{caseFiles.length} expedientes</span>
        </div>

        {isLoading ? <p className="empty-state">Cargando expedientes...</p> : null}
        {isError ? <p className="empty-state error-text">No se han podido cargar los expedientes.</p> : null}

        {!isLoading && !isError && caseFiles.length === 0 ? (
          <p className="empty-state">Todavía no has creado ningún expediente.</p>
        ) : null}

        {caseFiles.length > 0 ? (
          <div className="case-files-list">
            {caseFiles.map((caseFile) => (
              <Link key={caseFile.id} className="case-file-row" to={`/expedientes/${caseFile.id}`}>
                <div>
                  <strong>{caseFile.subject}</strong>
                  <span>
                    {caseFile.caseNumber} · {caseFile.procedureType} · {caseFile.recipientName}
                  </span>
                </div>
                <div className="case-file-row-meta">
                  <span className={`status-pill ${lifecycleStatusClass(caseFile.status)}`}>
                    {formatLifecycleStatus(caseFile.status)}
                  </span>
                  <span className="status-pill neutral">{formatBlockchainStatus(caseFile.blockchainStatus)}</span>
                  <span className="notice-count">
                    <TimerReset aria-hidden="true" />
                    Vence {formatDate(caseFile.responseDeadline)}
                  </span>
                  <span className="notice-count">
                    <CalendarCheck2 aria-hidden="true" />
                    {caseFile.completedNotifications} procesados · {caseFile.pendingNotifications} pendientes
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

function formatDate(value: string) {
  return new Intl.DateTimeFormat("es-ES").format(new Date(`${value}T00:00:00`));
}

function lifecycleStatusClass(status: CaseFileLifecycleStatus) {
  const classes: Record<CaseFileLifecycleStatus, string> = {
    ACTIVE: "success",
    PAUSED: "warning",
    CLOSING: "warning",
    CANCELLING: "warning",
    CANCELLED: "danger",
    CLOSED: "neutral",
  };

  return classes[status];
}

function formatLifecycleStatus(status: CaseFileLifecycleStatus) {
  const labels: Record<CaseFileLifecycleStatus, string> = {
    ACTIVE: "En curso",
    PAUSED: "Suspendido",
    CLOSING: "Cierre solicitado",
    CANCELLING: "Cancelación solicitada",
    CANCELLED: "Cancelado",
    CLOSED: "Cerrado",
  };

  return labels[status];
}
