import { Link } from "react-router-dom";

import "../styles/home.css";

interface HomePageProps {
  displayName: string;
}

export function HomePage({ displayName }: HomePageProps) {
  return (
    <div className="home">
      <section className="home-introduction" aria-labelledby="home-title">
        <h1 id="home-title">Olá, {displayName}.</h1>

        <p>
          Gerencie sua carteira, acompanhe seus desafios e confirme resultados
          em uma plataforma construída com foco em integridade transacional.
        </p>
      </section>

      <section className="home-grid" aria-label="Funcionalidades">
        <Link to="/wallet" className="home-card">
          <h2>Carteira</h2>

          <p>
            Consulte seus créditos disponíveis, reservados e o histórico de
            movimentações.
          </p>

          <span className="home-card-link">Acessar carteira</span>
        </Link>

        <Link to="/challenges" className="home-card">
          <h2>Desafios</h2>

          <p>Crie desafios, aceite compromissos e confirme resultados.</p>

          <span className="home-card-link">Acessar desafios</span>
        </Link>
      </section>

      <section className="home-grid home-details" aria-label="Garantias da plataforma">
        <article>
          <h2>Integridade</h2>

          <p>
            Movimentações contábeis balanceadas e operações financeiras
            atômicas.
          </p>
        </article>

        <article>
          <h2>Confiabilidade</h2>

          <p>
            Idempotência persistente e controle de concorrência para prevenir
            efeitos duplicados.
          </p>
        </article>
      </section>
    </div>
  );
}
