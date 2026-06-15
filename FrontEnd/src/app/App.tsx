import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { Scale } from "lucide-react";
import { BrowserRouter, Route, Routes } from "react-router-dom";
import { DebtClaimDetailPage } from "../debts/DebtClaimDetailPage";
import { DebtClaimsHomePage } from "../debts/DebtClaimsHomePage";
import { NewDebtClaimPage } from "../debts/NewDebtClaimPage";

const queryClient = new QueryClient();

export function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <BrowserRouter>
        <div className="app-frame">
          <header className="topbar">
            <div className="brand">
              <span className="brand-mark" aria-hidden="true">
                <Scale size={26} />
              </span>
              <span>MisCobros</span>
            </div>
            <div className="user-menu">
              <span className="avatar">A</span>
              <span>admin</span>
              <button type="button" className="logout-button">
                Cerrar sesión
              </button>
            </div>
          </header>
          <Routes>
            <Route path="/" element={<DebtClaimsHomePage />} />
            <Route path="/reclamaciones/nueva" element={<NewDebtClaimPage />} />
            <Route path="/reclamaciones/:debtId" element={<DebtClaimDetailPage />} />
          </Routes>
        </div>
      </BrowserRouter>
    </QueryClientProvider>
  );
}
