import { NavLink } from "react-router-dom";

export function Navigation() {
  return (
    <nav className="app-navigation" aria-label="Navegação principal">
      <div className="navigation-content">
        <NavLink to="/" end className="navigation-link">
          Início
        </NavLink>

        <NavLink to="/wallet" className="navigation-link">
          Carteira
        </NavLink>

        <NavLink to="/challenges" className="navigation-link">
          Desafios
        </NavLink>
      </div>
    </nav>
  );
}
