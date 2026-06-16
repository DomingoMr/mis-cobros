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
  cancelDebt,
  closeDebt,
  downloadDebtPdf,
  getDebt,
  pauseDebt,
  resumeDebt,
  simulateNotification,
  type BlockchainTransaction,
  type DebtDetail,
  type DebtLifecycleStatus,
} from "../api/debts";
import { NotificationCalendar } from "./NotificationCalendar";

export function DebtClaimDetailPage() {
  const { debtId } = useParams();
  const queryClient = useQueryClient();
  const {
    data: debt,
    isLoading,
    isError,
  } = useQuery({
    queryKey: ["debt", debtId],
    queryFn: () => getDebt(debtId!),
    enabled: Boolean(debtId),
  });

  const lifecycleMutation = useMutation({
    mutationFn: ({ id, action }: { id: string; action: LifecycleAction }) => runLifecycleAction(id, action),
    onSuccess: (updatedDebt) => {
      queryClient.setQueryData(["debt", updatedDebt.id], updatedDebt);
      void queryClient.invalidateQueries({ queryKey: ["debts"] });
    },
  });

  const pdfMutation = useMutation({
    mutationFn: (id: string) => downloadDebtPdf(id),
    onSuccess: (pdf) => {
      if (!debtId) {
        return;
      }
      const objectUrl = URL.createObjectURL(pdf);
      const link = document.createElement("a");
      link.href = objectUrl;
      link.download = `reclamacion-${debtId}.pdf`;
      document.body.appendChild(link);
      link.click();
      link.remove();
      URL.revokeObjectURL(objectUrl);
    },
  });

  const notificationMutation = useMutation({
    mutationFn: (id: string) => simulateNotification(id),
    onSuccess: (updatedDebt) => {
      queryClient.setQueryData(["debt", updatedDebt.id], updatedDebt);
      void queryClient.invalidateQueries({ queryKey: ["debts"] });
    },
  });

  function handleLifecycleAction(action: LifecycleAction) {
    if (!debtId) {
      return;
    }

    const confirmationMessage = lifecycleConfirmationMessage(action);
    if (confirmationMessage && !window.confirm(confirmationMessage)) {
      return;
    }

    lifecycleMutation.mutate({ id: debtId, action });
  }

  function handlePdfDownload() {
    if (debtId) {
      pdfMutation.mutate(debtId);
    }
  }

  function handleSimulatedNotification() {
    if (debtId) {
      notificationMutation.mutate(debtId);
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
                <span className={`status-pill ${lifecycleStatusClass(debt.status)}`}>
                  {formatLifecycleStatus(debt.status)}
                </span>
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

            <section className="detail-actions" aria-label="Acciones de reclamación">
              <div className="lifecycle-actions">
                {isFinalizingOnChain ? (
                  <LifecycleProcessingNotice action={pendingLifecycleAction} />
                ) : (
                  <>
                    {debt.status === "ACTIVE" ? (
                      <button
                        className="secondary-button"
                        type="button"
                        onClick={() => handleLifecycleAction("pause")}
                        disabled={lifecycleMutation.isPending}
                      >
                        <Pause aria-hidden="true" />
                        Pausar reclamación
                      </button>
                    ) : null}
                    {debt.status === "PAUSED" ? (
                      <button
                        className="secondary-button"
                        type="button"
                        onClick={() => handleLifecycleAction("resume")}
                        disabled={lifecycleMutation.isPending}
                      >
                        <Play aria-hidden="true" />
                        Reanudar reclamación
                      </button>
                    ) : null}
                    {canFinalize(debt.status) ? (
                      <>
                        <button
                          className="secondary-button danger-button"
                          type="button"
                          onClick={() => handleLifecycleAction("cancel")}
                          disabled={lifecycleMutation.isPending}
                        >
                          <Ban aria-hidden="true" />
                          Cancelar reclamación
                        </button>
                        <button
                          className="secondary-button"
                          type="button"
                          onClick={() => handleLifecycleAction("close")}
                          disabled={lifecycleMutation.isPending}
                        >
                          <SquareCheckBig aria-hidden="true" />
                          Cerrar reclamación
                        </button>
                      </>
                    ) : null}
                    {canSimulateNotification(debt) ? (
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
                        {notificationMutation.isPending ? "Registrando aviso..." : "Generar aviso ahora"}
                      </button>
                    ) : null}
                    {isFinalized(debt.status) ? <FinalizedLifecycleNotice debt={debt} /> : null}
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
                {pdfMutation.isPending ? "Generando PDF..." : "Descargar PDF"}
              </button>
            </section>

            {lifecycleMutation.isPending && !isFinalizingOnChain ? (
              <div className="alert info-alert" role="status">
                <LoaderCircle className="spin" aria-hidden="true" />
                <span>Actualizando el estado de la reclamación...</span>
              </div>
            ) : null}

            {lifecycleMutation.isError ? (
              <div className="alert error-alert" role="alert">
                <CircleAlert aria-hidden="true" />
                <span>No se ha podido actualizar el estado de la reclamación.</span>
              </div>
            ) : null}

            {pdfMutation.isError ? (
              <div className="alert error-alert" role="alert">
                <CircleAlert aria-hidden="true" />
                <span>No se ha podido generar el PDF de la reclamación.</span>
              </div>
            ) : null}

            {notificationMutation.isError ? (
              <div className="alert error-alert" role="alert">
                <CircleAlert aria-hidden="true" />
                <span>No se ha podido generar el aviso simulado.</span>
              </div>
            ) : null}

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
                <DetailItem label="Estado de la reclamación" value={formatLifecycleStatus(debt.status)} />
                <DetailItem label="Cantidad" value={formatCurrency(debt.amount)} />
                <DetailItem label="Fecha de origen" value={formatDate(debt.originDate)} />
                <DetailItem label="Motivo" value={debt.reason} wide />
              </DetailSection>

              <DetailSection title="Registro blockchain" icon={<FileSearch aria-hidden="true" />}>
                <DetailItem label="Estado" value={formatBlockchainStatus(debt.blockchainStatus)} />
                <DetailItem label="ID on-chain" value={debt.onchainDebtId} wide mono />
                <DetailItem label="Commitment" value={debt.commitment} wide mono />
                <BlockchainTransactions transactions={debt.blockchainTransactions} />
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

type LifecycleAction = "pause" | "resume" | "cancel" | "close";

function runLifecycleAction(id: string, action: LifecycleAction): Promise<DebtDetail> {
  const actions: Record<LifecycleAction, (id: string) => Promise<DebtDetail>> = {
    pause: pauseDebt,
    resume: resumeDebt,
    cancel: cancelDebt,
    close: closeDebt,
  };

  return actions[action](id);
}

function lifecycleConfirmationMessage(action: LifecycleAction) {
  const messages: Partial<Record<LifecycleAction, string>> = {
    cancel:
      "Vas a cancelar esta reclamación. Esta acción no se puede deshacer. ¿Quieres continuar?",
    close:
      "Vas a cerrar esta reclamación. Esta acción no se puede deshacer. ¿Quieres continuar?",
  };

  return messages[action];
}

function canFinalize(status: DebtLifecycleStatus) {
  return status === "ACTIVE" || status === "PAUSED";
}

function isFinalized(status: DebtLifecycleStatus) {
  return status === "CANCELLED" || status === "CLOSED";
}

function canSimulateNotification(debt: DebtDetail) {
  return debt.status === "ACTIVE" && debt.blockchainStatus === "SENT" && debt.pendingNotifications > 0;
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

function LifecycleProcessingNotice({ action }: { action: LifecycleAction | undefined }) {
  return (
    <div className="transaction-status-card processing" role="status">
      <div className="transaction-status-heading">
        <LoaderCircle className="spin" aria-hidden="true" />
        <strong>{action === "close" ? "Cerrando reclamación" : "Cancelando reclamación"}</strong>
      </div>
      <p>Transacción enviada a blockchain. Esperando confirmación...</p>
      <div className="transaction-progress" aria-hidden="true">
        <span />
      </div>
    </div>
  );
}

function FinalizedLifecycleNotice({ debt }: { debt: DebtDetail }) {
  const transaction = findFinalizationTransaction(debt);
  const closed = debt.status === "CLOSED";
  const actionLabel = closed ? "cerrada" : "cancelada";

  if (transaction?.status === "PENDING") {
    return (
      <div className="transaction-status-card processing" role="status">
        <div className="transaction-status-heading">
          <LoaderCircle className="spin" aria-hidden="true" />
          <strong>Reclamación {actionLabel}. Confirmación blockchain pendiente</strong>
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
          <strong>Reclamación {actionLabel}. Registro blockchain con incidencia</strong>
        </div>
        <p>{transaction.errorMessage ?? "La transacción no se ha podido confirmar."}</p>
      </div>
    );
  }

  return (
    <div className="transaction-status-card completed" role="status">
      <div className="transaction-status-heading">
        <SquareCheckBig aria-hidden="true" />
        <strong>Reclamación {actionLabel} en blockchain</strong>
      </div>
      <p>Hash de la transacción</p>
      <code>{transaction?.transactionHash ?? "Pendiente de registrar"}</code>
    </div>
  );
}

function findFinalizationTransaction(debt: DebtDetail) {
  const action = debt.status === "CLOSED" ? "CLOSE_DEBT" : "CANCEL_DEBT";
  return debt.blockchainTransactions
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
              <dd className="mono">{transaction.transactionHash ?? "Pendiente"}</dd>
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

function formatCurrency(value: number) {
  return new Intl.NumberFormat("es-ES", {
    style: "currency",
    currency: "EUR",
  }).format(value);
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

function formatBlockchainStatus(status: string) {
  const labels: Record<string, string> = {
    PENDING_ONCHAIN: "Pendiente blockchain",
    SENT: "Registrada blockchain",
    FAILED_RETRYABLE: "Reintento blockchain",
  };

  return labels[status] ?? status;
}

function formatBlockchainAction(action: string) {
  const labels: Record<string, string> = {
    CREATE_DEBT: "Creación de reclamación",
    REGISTER_NOTIFICATION: "Registro de notificación",
    CLOSE_DEBT: "Cierre de reclamación",
    CANCEL_DEBT: "Cancelación de reclamación",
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
