import { Link } from "react-router-dom";

interface HomePageProps {
  displayName: string;
}

export function HomePage({ displayName }: HomePageProps) {
  return (
    <>
      <section className="page-introduction">
        <span className="eyebrow">Ambiente de demonstração</span>

        <h1 className="page-title">Olá, {displayName}.</h1>

        <p className="page-description">
          Gerencie sua carteira, acompanhe seus desafios e confirme resultados
          em uma plataforma construída com foco em integridade transacional.
        </p>
      </section>

      <section className="feature-grid" aria-label="Funcionalidades">
        <Link to="/wallet" className="feature-card feature-card--interactive">
          <span className="feature-number">01 — WALLET</span>

          <h2>Carteira</h2>

          <p>
            Consulte seus créditos disponíveis, reservados e o histórico de
            movimentações.
          </p>

          <span className="feature-link">Acessar carteira →</span>
        </Link>

        <Link
          to="/challenges"
          className="feature-card feature-card--interactive"
        >
          <span className="feature-number">02 — CHALLENGES</span>

          <h2>Desafios</h2>

          <p>Crie desafios, aceite compromissos e confirme resultados.</p>

          <span className="feature-link">Acessar desafios →</span>
        </Link>

        <article className="feature-card">
          <span className="feature-number">03 — LEDGER</span>

          <h2>Integridade</h2>

          <p>
            Movimentações contábeis balanceadas e operações financeiras
            atômicas.
          </p>
        </article>

        <article className="feature-card">
          <span className="feature-number">04 — RELIABILITY</span>

          <h2>Confiabilidade</h2>

          <p>
            Idempotência persistente e controle de concorrência para prevenir
            efeitos duplicados.
          </p>
        </article>
      </section>
    </>
  );
}
