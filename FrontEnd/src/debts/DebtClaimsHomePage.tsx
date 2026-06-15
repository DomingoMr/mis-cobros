import { Plus } from "lucide-react";
import { Link } from "react-router-dom";

export function DebtClaimsHomePage() {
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
    </main>
  );
}

