import { useRef, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  ArrowLeft,
  Ban,
  BellRing,
  Building2,
  CalendarDays,
  CircleAlert,
  Download,
  FileSearch,
  Landmark,
  LoaderCircle,
  Pause,
  Play,
  SquareCheckBig,
  UserRound,
} from "lucide-react";
import { Link, useParams } from "react-router-dom";
import {
  cancelCaseFile,
  closeCaseFile,
  downloadCaseFilePdf,
  getCaseFile,
  pauseCaseFile,
  resumeCaseFile,
  simulateNotification,
  type BlockchainTransaction,
  type CaseFileDetail,
  type CaseFileLifecycleStatus,
} from "../api/caseFiles";
import { NotificationCalendar } from "./NotificationCalendar";

export function CaseFileDetailPage() {
  const { caseFileId } = useParams();
  const [lastNotificationTx, setLastNotificationTx] = useState<{ hash: string; url: string | null } | null>(null);
  const notificationTimeoutRef = useRef<number>();
  const queryClient = useQueryClient();
  const {
    data: caseFile,
    isLoading,
    isError,
  } = useQuery({
    queryKey: ["case-file", caseFileId],
    queryFn: () => getCaseFile(caseFileId!),
    enabled: Boolean(caseFileId),
  });

  const lifecycleMutation = useMutation({
    mutationFn: ({ id, action }: { id: string; action: LifecycleAction }) => runLifecycleAction(id, action),
    onSuccess: (updatedCaseFile) => {
      queryClient.setQueryData(["case-file", updatedCaseFile.id], updatedCaseFile);
      void queryClient.invalidateQueries({ queryKey: ["case-files"] });
    },
  });

  const pdfMutation = useMutation({
    mutationFn: (id: string) => downloadCaseFilePdf(id),
    onSuccess: (pdf) => {
      if (!caseFileId) {
        return;
      }
      const objectUrl = URL.createObjectURL(pdf);
      const link = document.createElement("a");
      link.href = objectUrl;
      link.download = `expediente-${caseFileId}.pdf`;
      document.body.appendChild(link);
      link.click();
      link.remove();
      URL.revokeObjectURL(objectUrl);
    },
  });

  const notificationMutation = useMutation({
    mutationFn: (id: string) => simulateNotification(id),
    onSuccess: (updatedCaseFile) => {
      queryClient.setQueryData(["case-file", updatedCaseFile.id], updatedCaseFile);
      void queryClient.invalidateQueries({ queryKey: ["case-files"] });

      const notificationTx = [...updatedCaseFile.blockchainTransactions]
        .filter((t) => t.action === "REGISTER_NOTIFICATION")
        .sort((a, b) => new Date(b.updatedAt).getTime() - new Date(a.updatedAt).getTime())[0];

      if (notificationTx && notificationTx.transactionHash) {
        setLastNotificationTx({
          hash: notificationTx.transactionHash,
          url: notificationTx.transactionExplorerUrl,
        });

        if (notificationTimeoutRef.current) {
          window.clearTimeout(notificationTimeoutRef.current);
        }
        notificationTimeoutRef.current = window.setTimeout(() => {
          setLastNotificationTx(null);
        }, 10000);
      }
    },
  });

  function handleLifecycleAction(action: LifecycleAction) {
    if (!caseFileId) {
      return;
    }

    const confirmationMessage = lifecycleConfirmationMessage(action);
    if (confirmationMessage && !window.confirm(confirmationMessage)) {
      return;
    }

    lifecycleMutation.mutate({ id: caseFileId, action });
  }

  function handlePdfDownload() {
    if (caseFileId) {
      pdfMutation.mutate(caseFileId);
    }
  }

  function handleSimulatedNotification() {
    if (caseFileId) {
      notificationMutation.mutate(caseFileId);
    }
  }

  const pendingLifecycleAction = lifecycleMutation.variables?.action;
  const isFinalizingOnChain =
    lifecycleMutation.isPending && (pendingLifecycleAction === "cancel" || pendingLifecycleAction === "close");

  return (
    <main className="page">
      <div className="page-inner">
        <Link className="back-link" to="/">
          <ArrowLeft aria-hidden="true" />
          Volver al listado
        </Link>

        {isLoading ? <p className="empty-state">Cargando expediente...</p> : null}
        {isError ? (
          <div className="alert error-alert" role="alert">
            <CircleAlert aria-hidden="true" />
            <span>No se ha podido cargar el expediente.</span>
          </div>
        ) : null}

        {caseFile ? (
          <>
            <header className="detail-header">
              <div>
                <h1>{caseFile.subject}</h1>
                <p>
                  {caseFile.caseNumber} · {caseFile.procedureType} · Vence {formatDate(caseFile.responseDeadline)}
                </p>
                <span className={`status-pill ${lifecycleStatusClass(caseFile.status)}`}>
                  {formatLifecycleStatus(caseFile.status)}
                </span>
              </div>
              <div className="detail-counters" aria-label="Resumen de avisos">
                <span>
                  <strong>{caseFile.completedNotifications}</strong>
                  Avisos realizados
                </span>
                <span>
                  <strong>{caseFile.pendingNotifications}</strong>
                  Avisos pendientes
                </span>
              </div>
            </header>

            <section className="detail-actions" aria-label="Acciones de expediente">
              <div className="lifecycle-actions">
                {isFinalizingOnChain ? (
                  <LifecycleProcessingNotice action={pendingLifecycleAction} />
                ) : (
                  <>
                    {caseFile.status === "ACTIVE" ? (
                      <button
                        className="secondary-button"
                        type="button"
                        onClick={() => handleLifecycleAction("pause")}
                        disabled={lifecycleMutation.isPending}
                      >
                        <Pause aria-hidden="true" />
                        Suspender
                      </button>
                    ) : null}
                    {caseFile.status === "PAUSED" ? (
                      <button
                        className="secondary-button"
                        type="button"
                        onClick={() => handleLifecycleAction("resume")}
                        disabled={lifecycleMutation.isPending}
                      >
                        <Play aria-hidden="true" />
                        Reanudar
                      </button>
                    ) : null}
                    {canFinalize(caseFile.status) ? (
                      <>
                        <button
                          className="secondary-button danger-button"
                          type="button"
                          onClick={() => handleLifecycleAction("cancel")}
                          disabled={lifecycleMutation.isPending}
                        >
                          <Ban aria-hidden="true" />
                          Cancelar
                        </button>
                        <button
                          className="secondary-button"
                          type="button"
                          onClick={() => handleLifecycleAction("close")}
                          disabled={lifecycleMutation.isPending}
                        >
                          <SquareCheckBig aria-hidden="true" />
                          Cerrar
                        </button>
                      </>
                    ) : null}
                    {canSimulateNotification(caseFile) ? (
                      <button
                        className="secondary-button"
                        type="button"
                        onClick={handleSimulatedNotification}
                        disabled={notificationMutation.isPending || lifecycleMutation.isPending}
                      >
                        {notificationMutation.isPending ? (
                          <LoaderCircle className="spin" aria-hidden="true" />
                        ) : (
                          <BellRing aria-hidden="true" />
                        )}
                        {notificationMutation.isPending ? "Enviando notificación..." : "Enviar notificación ahora"}
                      </button>
                    ) : null}
                    {lastNotificationTx ? (
                      <div className="transaction-status-card completed" role="status" style={{ minWidth: "auto", padding: "8px 12px" }}>
                        <div className="transaction-status-heading">
                          <SquareCheckBig aria-hidden="true" />
                          <strong>Aviso registrado</strong>
                        </div>
                        <p style={{ marginTop: 4 }}>
                          Tx:{" "}
                          {lastNotificationTx.url ? (
                            <a href={lastNotificationTx.url} target="_blank" rel="noopener noreferrer" className="tx-explorer-link">
                              {lastNotificationTx.hash.slice(0, 16)}…
                            </a>
                          ) : (
                            <code>{lastNotificationTx.hash}</code>
                          )}
                        </p>
                      </div>
                    ) : null}
                    {isFinalized(caseFile.status) ? <FinalizedLifecycleNotice caseFile={caseFile} /> : null}
                  </>
                )}
              </div>

              <button
                className="secondary-button"
                type="button"
                onClick={handlePdfDownload}
                disabled={pdfMutation.isPending}
              >
                <Download aria-hidden="true" />
                {pdfMutation.isPending ? "Generando PDF..." : "Descargar evidencia"}
              </button>
            </section>

            {lifecycleMutation.isPending && !isFinalizingOnChain ? (
              <div className="alert info-alert" role="status">
                <LoaderCircle className="spin" aria-hidden="true" />
                <span>Actualizando el estado del expediente...</span>
              </div>
            ) : null}

            {lifecycleMutation.isError ? (
              <div className="alert error-alert" role="alert">
                <CircleAlert aria-hidden="true" />
                <span>No se ha podido actualizar el estado del expediente.</span>
              </div>
            ) : null}

            {pdfMutation.isError ? (
              <div className="alert error-alert" role="alert">
                <CircleAlert aria-hidden="true" />
                <span>No se ha podido generar el PDF de evidencia.</span>
              </div>
            ) : null}

            {notificationMutation.isError ? (
              <div className="alert error-alert" role="alert">
                <CircleAlert aria-hidden="true" />
                <span>{notificationMutation.error.message}</span>
              </div>
            ) : null}

            <div className="detail-grid">
              <DetailSection title="Expediente" icon={<Landmark aria-hidden="true" />}>
                <DetailItem label="Estado" value={formatLifecycleStatus(caseFile.status)} />
                <DetailItem label="Clasificación" value={caseFile.documentCategory} />
                <DetailItem label="Unidad responsable" value={caseFile.responsibleUnit} />
                <DetailItem label="Responsable" value={caseFile.responsiblePerson} />
                <DetailItem label="Descripción" value={caseFile.description} wide />
              </DetailSection>

              <DetailSection title="Destinatario" icon={<UserRound aria-hidden="true" />}>
                <DetailItem label="Nombre o denominación social" value={caseFile.recipient.name} />
                <DetailItem label="DNI / NIE / CIF" value={caseFile.recipient.taxId} />
                <DetailItem label="Dirección postal" value={caseFile.recipient.postalAddress} />
                <DetailItem label="Correo electrónico" value={caseFile.recipient.email} />
                <DetailItem label="Teléfono" value={caseFile.recipient.phone} />
              </DetailSection>

              <DetailSection title="Unidad emisora" icon={<Building2 aria-hidden="true" />}>
                <DetailItem label="Administración" value={caseFile.sender.administrationName} />
                <DetailItem label="Unidad" value={caseFile.sender.unitName} />
                <DetailItem label="Correo electrónico" value={caseFile.sender.email} />
                <DetailItem label="Teléfono" value={caseFile.sender.phone} />
              </DetailSection>

              <DetailSection title="Comunicación" icon={<CalendarDays aria-hidden="true" />}>
                <DetailItem label="Plantilla" value={caseFile.templateName} />
                <DetailItem label="Prioridad" value={formatPriority(caseFile.priority)} />
                <DetailItem label="Fecha límite" value={formatDate(caseFile.responseDeadline)} />
                <DetailItem label="Título" value={caseFile.communicationTitle} />
                <DetailItem label="Contenido" value={caseFile.communicationBody} wide />
              </DetailSection>

              <DetailSection title="Registro blockchain" icon={<FileSearch aria-hidden="true" />}>
                <DetailItem label="Estado" value={formatBlockchainStatus(caseFile.blockchainStatus)} />
                <DetailItem label="ID on-chain" value={caseFile.onchainRecordId} wide mono />
                <DetailItem label="Commitment" value={caseFile.commitment} wide mono />
                <BlockchainTransactions transactions={caseFile.blockchainTransactions} />
              </DetailSection>
            </div>

            <section className="notification-calendar" aria-labelledby="detail-calendar-title">
              <div className="section-title">
                <CalendarDays aria-hidden="true" />
                <h2 id="detail-calendar-title">Calendario de avisos</h2>
              </div>
              <NotificationCalendar schedule={caseFile.notificationSchedule} />
            </section>
          </>
        ) : null}
      </div>
    </main>
  );
}

type LifecycleAction = "pause" | "resume" | "cancel" | "close";

function runLifecycleAction(id: string, action: LifecycleAction): Promise<CaseFileDetail> {
  const actions: Record<LifecycleAction, (id: string) => Promise<CaseFileDetail>> = {
    pause: pauseCaseFile,
    resume: resumeCaseFile,
    cancel: cancelCaseFile,
    close: closeCaseFile,
  };

  return actions[action](id);
}

function lifecycleConfirmationMessage(action: LifecycleAction) {
  const messages: Partial<Record<LifecycleAction, string>> = {
    cancel: "Vas a cancelar este expediente. Esta acción no se puede deshacer. ¿Quieres continuar?",
    close: "Vas a cerrar este expediente. Esta acción no se puede deshacer. ¿Quieres continuar?",
  };

  return messages[action];
}

function canFinalize(status: CaseFileLifecycleStatus) {
  return status === "ACTIVE" || status === "PAUSED";
}

function isFinalized(status: CaseFileLifecycleStatus) {
  return status === "CANCELLED" || status === "CLOSED";
}

function canSimulateNotification(caseFile: CaseFileDetail) {
  return caseFile.status === "ACTIVE" && caseFile.pendingNotifications > 0;
}

function lifecycleStatusClass(status: CaseFileLifecycleStatus) {
  const classes: Record<CaseFileLifecycleStatus, string> = {
    ACTIVE: "success",
    PAUSED: "warning",
    CANCELLED: "danger",
    CLOSED: "neutral",
  };

  return classes[status];
}

function formatLifecycleStatus(status: CaseFileLifecycleStatus) {
  const labels: Record<CaseFileLifecycleStatus, string> = {
    ACTIVE: "En curso",
    PAUSED: "Suspendido",
    CANCELLED: "Cancelado",
    CLOSED: "Cerrado",
  };

  return labels[status];
}

function LifecycleProcessingNotice({ action }: { action: LifecycleAction | undefined }) {
  return (
    <div className="transaction-status-card processing" role="status">
      <div className="transaction-status-heading">
        <LoaderCircle className="spin" aria-hidden="true" />
        <strong>{action === "close" ? "Cerrando expediente" : "Cancelando expediente"}</strong>
      </div>
      <p>Transacción enviada a blockchain. Esperando confirmación...</p>
      <div className="transaction-progress" aria-hidden="true">
        <span />
      </div>
    </div>
  );
}

function FinalizedLifecycleNotice({ caseFile }: { caseFile: CaseFileDetail }) {
  const transaction = findFinalizationTransaction(caseFile);
  const closed = caseFile.status === "CLOSED";
  const actionLabel = closed ? "cerrado" : "cancelado";

  if (transaction?.status === "PENDING") {
    return (
      <div className="transaction-status-card processing" role="status">
        <div className="transaction-status-heading">
          <LoaderCircle className="spin" aria-hidden="true" />
          <strong>Expediente {actionLabel}. Confirmación blockchain pendiente</strong>
        </div>
        <p>La operación está registrada y la transacción sigue procesándose.</p>
        <div className="transaction-progress" aria-hidden="true">
          <span />
        </div>
      </div>
    );
  }

  if (transaction?.status === "FAILED_RETRYABLE") {
    return (
      <div className="transaction-status-card failed" role="alert">
        <div className="transaction-status-heading">
          <CircleAlert aria-hidden="true" />
          <strong>Expediente {actionLabel}. Registro blockchain con incidencia</strong>
        </div>
        <p>{transaction.errorMessage ?? "La transacción no se ha podido confirmar."}</p>
      </div>
    );
  }

  return (
    <div className="transaction-status-card completed" role="status">
      <div className="transaction-status-heading">
        <SquareCheckBig aria-hidden="true" />
        <strong>Expediente {actionLabel} en blockchain</strong>
      </div>
      <p>Hash de la transacción</p>
      {transaction?.transactionHash ? (
        transaction.transactionExplorerUrl ? (
          <a
            href={transaction.transactionExplorerUrl}
            target="_blank"
            rel="noopener noreferrer"
            className="tx-explorer-link"
          >
            {transaction.transactionHash}
          </a>
        ) : (
          <code>{transaction.transactionHash}</code>
        )
      ) : (
        <code>Pendiente de registrar</code>
      )}
    </div>
  );
}

function findFinalizationTransaction(caseFile: CaseFileDetail) {
  const action = caseFile.status === "CLOSED" ? "CLOSE_CASE_FILE" : "CANCEL_CASE_FILE";
  return caseFile.blockchainTransactions
    .filter((transaction) => transaction.action === action)
    .sort((left, right) => new Date(right.updatedAt).getTime() - new Date(left.updatedAt).getTime())[0];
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

function BlockchainTransactions({ transactions }: { transactions: BlockchainTransaction[] }) {
  if (transactions.length === 0) {
    return (
      <div className="blockchain-transactions wide">
        <p className="empty-state">Todavía no hay transacciones blockchain registradas.</p>
      </div>
    );
  }

  return (
    <div className="blockchain-transactions wide">
      {transactions.map((transaction) => (
        <article key={transaction.id} className="blockchain-transaction">
          <div className="transaction-heading">
            <strong>{formatBlockchainAction(transaction.action)}</strong>
            <span className={`status-pill ${blockchainTransactionStatusClass(transaction.status)}`}>
              {formatBlockchainTransactionStatus(transaction.status)}
            </span>
          </div>
          <dl>
            <div>
              <dt>ID interno</dt>
              <dd className="mono">{transaction.id}</dd>
            </div>
            {transaction.notificationSequenceNumber ? (
              <div>
                <dt>Aviso asociado</dt>
                <dd>{transaction.notificationSequenceNumber}</dd>
              </div>
            ) : null}
            <div>
              <dt>Hash</dt>
              <dd className="mono">
                {transaction.transactionHash ? (
                  transaction.transactionExplorerUrl ? (
                    <a
                      href={transaction.transactionExplorerUrl}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="tx-explorer-link"
                      title={transaction.transactionHash}
                    >
                      {transaction.transactionHash.slice(0, 16)}…
                      <span className="tx-explorer-badge">↗ Polygonscan</span>
                    </a>
                  ) : (
                    transaction.transactionHash
                  )
                ) : (
                  "Pendiente"
                )}
              </dd>
            </div>
            <div>
              <dt>Chain ID</dt>
              <dd>{transaction.chainId ?? "Pendiente"}</dd>
            </div>
            <div>
              <dt>Contrato</dt>
              <dd className="mono">{transaction.contractAddress ?? "Pendiente"}</dd>
            </div>
            <div>
              <dt>Emisor</dt>
              <dd className="mono">{transaction.fromAddress ?? "Pendiente"}</dd>
            </div>
            <div>
              <dt>Fecha registro</dt>
              <dd>{formatDateTime(transaction.createdAt)}</dd>
            </div>
            {transaction.errorMessage ? (
              <div>
                <dt>Error</dt>
                <dd>{transaction.errorMessage}</dd>
              </div>
            ) : null}
          </dl>
        </article>
      ))}
    </div>
  );
}

function formatDate(value: string) {
  return new Intl.DateTimeFormat("es-ES").format(new Date(`${value}T00:00:00`));
}

function formatDateTime(value: string) {
  return new Intl.DateTimeFormat("es-ES", {
    dateStyle: "short",
    timeStyle: "short",
  }).format(new Date(value));
}

function formatPriority(priority: string) {
  const labels: Record<string, string> = {
    NORMAL: "Normal",
    URGENT: "Urgente",
    CRITICAL: "Crítica",
  };

  return labels[priority] ?? priority;
}

function formatBlockchainStatus(status: string) {
  const labels: Record<string, string> = {
    PENDING_ONCHAIN: "Pendiente blockchain",
    SENT: "Evidencia registrada",
    FAILED_RETRYABLE: "Reintento blockchain",
  };

  return labels[status] ?? status;
}

function formatBlockchainAction(action: string) {
  const labels: Record<string, string> = {
    CREATE_CASE_FILE: "Creación de expediente",
    REGISTER_NOTIFICATION: "Registro de notificación",
    CLOSE_CASE_FILE: "Cierre de expediente",
    CANCEL_CASE_FILE: "Cancelación de expediente",
  };

  return labels[action] ?? action;
}

function formatBlockchainTransactionStatus(status: string) {
  const labels: Record<string, string> = {
    PENDING: "Pendiente de envío",
    SENT: "Enviada a blockchain",
    FAILED_RETRYABLE: "Fallida, reintentable",
  };

  return labels[status] ?? status;
}

function blockchainTransactionStatusClass(status: string) {
  const classes: Record<string, string> = {
    PENDING: "warning",
    SENT: "success",
    FAILED_RETRYABLE: "danger",
  };

  return classes[status] ?? "neutral";
}
