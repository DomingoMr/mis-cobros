import { useEffect, useRef, useState } from "react";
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
import { useAccessPermissions } from "../auth/AccessContext";
import { safeExternalUrl } from "../api/safeExternalUrl";
import { NotificationCalendar } from "./NotificationCalendar";
import { formatBlockchainStatus, hasPendingBlockchainState } from "./caseFileStatus";

export function CaseFileDetailPage() {
  const access = useAccessPermissions();
  const { caseFileId } = useParams();
  const [lastNotificationSequence, setLastNotificationSequence] = useState<number | null>(null);
  const notificationTimeoutRef = useRef<number | undefined>(undefined);
  const queryClient = useQueryClient();
  const {
    data: caseFile,
    isLoading,
    isError,
  } = useQuery({
    queryKey: ["case-file", caseFileId],
    queryFn: ({ signal }) => getCaseFile(caseFileId!, signal),
    enabled: Boolean(caseFileId) && access.canRead,
    refetchInterval: (query) => query.state.data && needsPolling(query.state.data) ? 2000 : false,
  });

  useEffect(() => () => {
    if (notificationTimeoutRef.current) {
      window.clearTimeout(notificationTimeoutRef.current);
    }
  }, []);

  const lastNotificationTx = caseFile?.blockchainTransactions
    .filter((transaction) => transaction.action === "REGISTER_NOTIFICATION"
      && transaction.notificationSequenceNumber === lastNotificationSequence)
    .sort((left, right) => new Date(right.updatedAt).getTime() - new Date(left.updatedAt).getTime())[0];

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
    mutationFn: ({ id, sequenceNumber }: { id: string; sequenceNumber: number }) => simulateNotification(id, sequenceNumber),
    onSuccess: (updatedCaseFile, { sequenceNumber }) => {
      queryClient.setQueryData(["case-file", updatedCaseFile.id], updatedCaseFile);
      void queryClient.invalidateQueries({ queryKey: ["case-files"] });

      setLastNotificationSequence(sequenceNumber);
      if (notificationTimeoutRef.current) {
        window.clearTimeout(notificationTimeoutRef.current);
      }
      notificationTimeoutRef.current = window.setTimeout(() => {
        setLastNotificationSequence(null);
      }, 10000);
    },
  });

  function handleLifecycleAction(action: LifecycleAction) {
    if (!caseFileId || !access.canWrite) {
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
    const retrySequence = notificationMutation.isError ? notificationMutation.variables?.sequenceNumber : undefined;
    const next = caseFile && notificationForAction(caseFile, retrySequence);
    if (access.canWrite && access.manualNotificationsEnabled && caseFileId && caseFile && next && canSimulateNotification(caseFile, retrySequence)) {
      notificationMutation.mutate({ id: caseFileId, sequenceNumber: next.sequenceNumber });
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
                  Avisos procesados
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
                    {access.canWrite && caseFile.status === "ACTIVE" ? (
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
                    {access.canWrite && caseFile.status === "PAUSED" ? (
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
                    {access.canWrite && canFinalize(caseFile.status) ? (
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
                    {access.canWrite && access.manualNotificationsEnabled && canSimulateNotification(caseFile, notificationMutation.isError ? notificationMutation.variables?.sequenceNumber : undefined) ? (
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
                        {notificationMutation.isPending ? "Enviando notificación..." : notificationMutation.isError ? "Reintentar solicitud" : "Enviar notificación ahora"}
                      </button>
                    ) : null}
                    {lastNotificationTx ? (
                      <div className={`transaction-status-card ${lastNotificationTx.status === "CONFIRMED" ? "completed" : "processing"}`} role="status" style={{ minWidth: "auto", padding: "8px 12px" }}>
                        <div className="transaction-status-heading">
                          {lastNotificationTx.status === "CONFIRMED" ? <SquareCheckBig aria-hidden="true" /> : <FileSearch aria-hidden="true" />}
                          <strong>{lastNotificationTx.status === "CONFIRMED" ? "Aviso confirmado en blockchain" : formatBlockchainStatus(lastNotificationTx.status)}</strong>
                        </div>
                        <p style={{ marginTop: 4 }}>
                          Tx:{" "}
                          {lastNotificationTx.transactionExplorerUrl && lastNotificationTx.transactionHash ? (
                            <a href={safeExternalUrl(lastNotificationTx.transactionExplorerUrl)} target="_blank" rel="noopener noreferrer" className="tx-explorer-link">
                              {lastNotificationTx.transactionHash.slice(0, 16)}…
                            </a>
                          ) : (
                            <code>{lastNotificationTx.transactionHash ?? "Pendiente de envío"}</code>
                          )}
                        </p>
                      </div>
                    ) : null}
                    {isFinalizationRequested(caseFile.status) ? <FinalizedLifecycleNotice caseFile={caseFile} /> : null}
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

            {nextNotification(caseFile)?.status === "DELIVERY_UNKNOWN" ? (
              <div className="alert info-alert" role="status">
                <CircleAlert aria-hidden="true" />
                <span>El resultado del envío es desconocido. Revisa su estado con el proveedor antes de volver a enviar.</span>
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
              <p>La aceptación del proveedor no acredita la entrega ni la lectura del mensaje.</p>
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

function isFinalizationRequested(status: CaseFileLifecycleStatus) {
  return ["CANCELLING", "CLOSING", "CANCELLED", "CLOSED"].includes(status);
}

function canSimulateNotification(caseFile: CaseFileDetail, retrySequence?: number) {
  const next = notificationForAction(caseFile, retrySequence);
  return caseFile.status === "ACTIVE"
    && caseFile.blockchainStatus === "CONFIRMED"
    && next !== undefined
    && next.status !== "DELIVERY_UNKNOWN"
    && next.status !== "SENDING";
}

function notificationForAction(caseFile: CaseFileDetail, retrySequence?: number) {
  return retrySequence === undefined
    ? nextNotification(caseFile)
    : caseFile.notificationSchedule.find((item) => item.sequenceNumber === retrySequence);
}

function nextNotification(caseFile: CaseFileDetail) {
  return [...caseFile.notificationSchedule]
    .sort((left, right) => left.sequenceNumber - right.sequenceNumber)
    .find((item) => !["SENT", "SKIPPED", "FAILED_FINAL"].includes(item.status));
}

function needsPolling(caseFile: CaseFileDetail) {
  return hasPendingBlockchainState(caseFile.blockchainStatus)
    || caseFile.blockchainTransactions.some((transaction) => hasPendingBlockchainState(transaction.status))
    || caseFile.notificationSchedule.some((item) => item.status === "SENDING" || item.status === "FAILED_RETRYABLE")
    || caseFile.status === "CLOSING"
    || caseFile.status === "CANCELLING";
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

function LifecycleProcessingNotice({ action }: { action: LifecycleAction | undefined }) {
  return (
    <div className="transaction-status-card processing" role="status">
      <div className="transaction-status-heading">
        <LoaderCircle className="spin" aria-hidden="true" />
        <strong>{action === "close" ? "Cerrando expediente" : "Cancelando expediente"}</strong>
      </div>
      <p>Registrando la solicitud. La confirmación blockchain se comprobará por separado.</p>
      <div className="transaction-progress" aria-hidden="true">
        <span />
      </div>
    </div>
  );
}

function FinalizedLifecycleNotice({ caseFile }: { caseFile: CaseFileDetail }) {
  const transaction = findFinalizationTransaction(caseFile);
  const closed = caseFile.status === "CLOSED" || caseFile.status === "CLOSING";
  const actionLabel = closed ? "cerrado" : "cancelado";

  if (!transaction || !["CONFIRMED", "FAILED_RETRYABLE", "FAILED_FINAL"].includes(transaction.status)) {
    return (
      <div className="transaction-status-card processing" role="status">
        <div className="transaction-status-heading">
          <LoaderCircle className="spin" aria-hidden="true" />
          <strong>{closed ? "Cierre solicitado" : "Cancelación solicitada"}. Confirmación blockchain pendiente</strong>
        </div>
        <p>La solicitud está guardada. Su confirmación en blockchain todavía no se ha verificado.</p>
        <div className="transaction-progress" aria-hidden="true">
          <span />
        </div>
      </div>
    );
  }

  if (transaction.status === "FAILED_RETRYABLE" || transaction.status === "FAILED_FINAL") {
    return (
      <div className="transaction-status-card failed" role="alert">
        <div className="transaction-status-heading">
          <CircleAlert aria-hidden="true" />
          <strong>{closed ? "Cierre" : "Cancelación"} con incidencia en blockchain</strong>
        </div>
        <p>{transaction.errorMessage ?? formatBlockchainStatus(transaction.status)}</p>
      </div>
    );
  }

  return (
    <div className="transaction-status-card completed" role="status">
      <div className="transaction-status-heading">
        <SquareCheckBig aria-hidden="true" />
        <strong>Expediente {actionLabel}, confirmado en blockchain</strong>
      </div>
      <p>Hash de la transacción</p>
      {transaction?.transactionHash ? (
        transaction.transactionExplorerUrl ? (
          <a
            href={safeExternalUrl(transaction.transactionExplorerUrl)}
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
  const action = caseFile.status === "CLOSED" || caseFile.status === "CLOSING" ? "CLOSE_CASE_FILE" : "CANCEL_CASE_FILE";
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
                      href={safeExternalUrl(transaction.transactionExplorerUrl)}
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
  return formatBlockchainStatus(status);
}

function blockchainTransactionStatusClass(status: string) {
  const classes: Record<string, string> = {
    PENDING: "warning",
    PENDING_ONCHAIN: "warning",
    PREPARED: "warning",
    SUBMITTED: "warning",
    CONFIRMED: "success",
    SENT: "warning",
    FAILED_RETRYABLE: "danger",
    FAILED_FINAL: "danger",
  };

  return classes[status] ?? "neutral";
}
