import { Link } from "react-router-dom";

export function NotFoundPage() {
  return (
    <section className="status-panel">
      <span className="eyebrow">Erro 404</span>

      <h1 className="page-title">Página não encontrada</h1>

      <p>A página que você está procurando não existe.</p>

      <Link to="/" className="primary-button">
        Voltar ao início
      </Link>
    </section>
  );
}
