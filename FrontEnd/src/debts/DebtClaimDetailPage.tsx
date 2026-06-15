import { ArrowLeft, FileSearch } from "lucide-react";
import { Link, useParams } from "react-router-dom";

export function DebtClaimDetailPage() {
  const { debtId } = useParams();

  return (
    <main className="page">
      <div className="page-inner">
        <Link className="back-link" to="/">
          <ArrowLeft aria-hidden="true" />
          Volver al listado
        </Link>

        <section className="detail-placeholder" aria-labelledby="debt-detail-title">
          <FileSearch aria-hidden="true" />
          <div>
            <h1 id="debt-detail-title">Detalle de reclamación</h1>
            <p>La pantalla de consulta de la reclamación se implementará en la siguiente iteración.</p>
            {debtId ? <code>{debtId}</code> : null}
          </div>
        </section>
      </div>
    </main>
  );
}
