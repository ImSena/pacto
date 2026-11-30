# PACTO

**Plataforma de desafios com créditos fictícios, desenvolvida para estudar idempotência, concorrência e integridade transacional.**

## Sobre o projeto

O PACTO é uma aplicação full stack em desenvolvimento, na qual dois participantes podem criar desafios, reservar créditos fictícios e confirmar resultados.

O principal objetivo é demonstrar conceitos de engenharia de software relacionados à confiabilidade de operações, incluindo:

- Idempotência persistente de requisições HTTP.
- Transações ACID e rollback.
- Controle de concorrência com PostgreSQL.
- Bloqueios pessimistas e restrições de unicidade.
- Ledger contábil imutável com lançamentos balanceados.
- Integridade de dados sob falhas e requisições simultâneas.
- Testes automatizados utilizando PostgreSQL real.

O sistema utiliza uma arquitetura monolítica modular, sem microserviços, priorizando simplicidade arquitetural, consistência e confiabilidade.

## Tecnologias

**Backend**

- Java 21
- Spring Boot 4
- Maven
- Spring Data JPA
- Hibernate
- Spring JdbcTemplate
- Jackson 3
- PostgreSQL 17
- Flyway

**Frontend**

- React
- TypeScript
- Vite

**Testes**

- JUnit 5
- Mockito
- MockMvc
- Testcontainers
- Java HttpClient

**Infraestrutura**

- Docker Compose
- Git
- GitHub

## Fluxo de negócio

1. Dois usuários de demonstração recebem 100 créditos fictícios cada.
2. Um participante cria um desafio com uma contribuição inteira positiva.
3. O destinatário aceita o desafio.
4. O sistema reserva atomicamente os créditos dos dois participantes.
5. Cada participante confirma quem venceu.
6. Se ambos concordarem, os créditos reservados são transferidos para o vencedor.
7. Se discordarem, os créditos permanecem bloqueados em custódia.

O criador também pode cancelar um desafio enquanto ele estiver aberto, antes do aceite.

Exemplo: Bruno e Lucas começam com 100 créditos cada. Ambos reservam 20 para um desafio. Se Bruno for confirmado como vencedor pelos dois, ele terminará com 120 créditos disponíveis e Lucas com 80.

### Estados de um desafio

```mermaid
stateDiagram-v2
    [*] --> OPEN
    OPEN --> ACCEPTED
    OPEN --> CANCELLED
    ACCEPTED --> AWAITING_RESULT
    AWAITING_RESULT --> SETTLED
    AWAITING_RESULT --> DISPUTED
    CANCELLED --> [*]
    SETTLED --> [*]
    DISPUTED --> [*]
```

## Arquitetura

O backend é um monólito modular Spring Boot organizado por responsabilidades de domínio:

- `user`: usuários e identidades de demonstração.
- `challenge`: ciclo de vida dos desafios, aceite, cancelamento, confirmações e disputas.
- `wallet`: carteiras, contas, saldos e custódia.
- `ledger`: transações contábeis, lançamentos, reservas e liquidações.
- `idempotency`: aquisição de chaves idempotentes, identificação de payloads e recuperação de respostas persistidas.

A persistência utiliza PostgreSQL, com esquema gerenciado por migrations Flyway.

O frontend utiliza React e TypeScript, com integração à API REST prevista nas próximas etapas do desenvolvimento.

### Visão arquitetural

```mermaid
flowchart TD
    Client[HTTP Client]
    Controller[Challenge Controller]
    Idempotency[Idempotency Service]
    Challenge[Challenge Service]
    Ledger[Ledger Service]
    JDBC[JdbcTemplate]
    JPA[Spring Data JPA / Hibernate]
    DB[(PostgreSQL)]

    Client --> Controller
    Controller --> Idempotency
    Idempotency --> JDBC
    Idempotency --> Challenge
    Challenge --> Ledger
    Challenge --> JPA
    Ledger --> JPA
    JDBC --> DB
    JPA --> DB
```

## Ledger e integridade transacional

As movimentações contábeis são registradas em um ledger imutável, utilizando lançamentos balanceados e saldos materializados reconciliáveis.

O sistema possui mecanismos para preservar as seguintes invariantes:

- A soma dos lançamentos de cada transação contábil deve ser igual a zero.
- Os saldos materializados devem corresponder aos respectivos lançamentos.
- Contas sujeitas à restrição de saldo não podem apresentar valores negativos.
- Reservas e liquidações devem ocorrer atomicamente.
- Falhas durante operações financeiras devem provocar rollback.
- Desafios contestados devem manter os créditos em custódia.
- Retries de comandos bem-sucedidos não devem duplicar movimentações financeiras.

As operações críticas são executadas dentro de transações gerenciadas pelo Spring.

## Idempotência persistente

Todos os comandos de alteração de desafios são protegidos por chaves idempotentes persistidas no PostgreSQL.

### Endpoints protegidos

| Método | Endpoint                       | Status de sucesso |
| ------ | ------------------------------ | ----------------- |
| POST   | `/api/challenges`              | 201 Created       |
| POST   | `/api/challenges/{id}/accept`  | 200 OK            |
| POST   | `/api/challenges/{id}/confirm` | 200 OK            |
| POST   | `/api/challenges/{id}/cancel`  | 200 OK            |

Esses endpoints exigem os seguintes headers:

```http
X-Actor-Id: <user-uuid>
Idempotency-Key: <unique-command-key>
```

Cada chave é identificada pela combinação de:

- Identificador do usuário.
- Tipo de operação.
- Chave idempotente.

O sistema utiliza SHA-256 sobre uma representação canonicalizada dos parâmetros do comando para identificar payloads semanticamente equivalentes.

Por exemplo, contribuições representadas como `20` e `20.0` produzem o mesmo hash quando correspondem ao mesmo comando válido.

### Comportamento das requisições

| Cenário                              | Comportamento                    |
| ------------------------------------ | -------------------------------- |
| Nova chave válida                    | Executa a operação               |
| Chave persistida e mesmo payload     | Retorna a resposta original      |
| Chave persistida e payload diferente | HTTP 409 Conflict                |
| Chave ausente ou inválida            | HTTP 400 Bad Request             |
| Usuário inexistente                  | HTTP 403 Forbidden               |
| Timeout de bloqueio tratado          | HTTP 503 Service Unavailable     |
| Falha durante a transação            | Rollback dos efeitos da operação |

Na implementação atual, somente respostas bem-sucedidas são persistidas.

O replay preserva o status HTTP original, o conteúdo semântico da resposta JSON e, nas operações de criação, o header `Location`.

Uma resposta recuperada representa o resultado histórico do comando, não necessariamente o estado atual do recurso.

### Garantias transacionais

O registro idempotente e os efeitos da operação de negócio são persistidos dentro da mesma transação.

A implementação utiliza:

- Restrição de unicidade no PostgreSQL.
- `INSERT ON CONFLICT DO NOTHING`.
- `SELECT FOR UPDATE`.
- Isolamento `READ COMMITTED`.
- Persistência de respostas em `JSONB`.
- Timeout de bloqueio configurado por transação.
- Rollback compartilhado entre idempotência e operações financeiras.

Não são utilizados Redis, caches distribuídos ou mecanismos de sincronização em memória para coordenar a idempotência.

### Decisões de persistência

O projeto utiliza Spring Data JPA para persistência das entidades de domínio e `JdbcTemplate` para o módulo de idempotência.

Essa abordagem permite controlar explicitamente a execução de instruções SQL específicas do PostgreSQL, sem abrir mão do gerenciamento transacional do Spring.

Ambas as tecnologias compartilham o mesmo `DataSource` e participam da mesma transação.

O repository de idempotência utiliza `SQLErrorCodeSQLExceptionTranslator` para traduzir erros específicos do PostgreSQL.

Falhas de aquisição de bloqueio, como o SQLSTATE `55P03`, são tratadas como falhas transitórias, retornando HTTP 503 com o header `Retry-After`.

## Controle de concorrência

O PACTO utiliza bloqueios pessimistas no PostgreSQL para
coordenar operações concorrentes que disputam os mesmos
recursos, inclusive quando utilizam chaves idempotentes
diferentes.

### Testes de alta concorrência

O PACTO possui testes de integração que submetem a API
a múltiplas requisições concorrentes, utilizando PostgreSQL
real e transações independentes.

Os testes verificam a combinação entre idempotência
persistente, bloqueios pessimistas e integridade do ledger.

| Cenário                                 | Requisições | HTTP 200 | HTTP 409 | Reservas |
| --------------------------------------- | ----------: | -------: | -------: | -------: |
| Mesmo desafio, chaves distintas         |          10 |        1 |        9 |        1 |
| Mesmo desafio, chaves distintas         |          20 |        1 |       19 |        1 |
| Mesmo desafio, mesma chave              |          20 |       20 |        0 |        1 |
| Desafios distintos, saldo compartilhado |          20 |        5 |       15 |        5 |

Cada cenário é executado de maneira independente, com
o banco de dados reinicializado.

No cenário de saldo compartilhado, cada participante possui
100 créditos iniciais e cada desafio exige 20 créditos.
Somente cinco reservas podem ser efetivadas.

### Infraestrutura de testes concorrentes

A classe auxiliar `ConcurrentHttpRace` centraliza a
coordenação das requisições concorrentes.

A infraestrutura utiliza:

- ExecutorService para gerenciamento dos workers.
- CountDownLatch para sincronização das requisições.
- Java HttpClient para chamadas HTTP reais.
- Conexões JDBC independentes.
- Bloqueios temporários para sincronizar a contenção.
- Consultas recursivas utilizando pg_blocking_pids().
- Timeouts explícitos para execução e coleta dos resultados.
- PostgreSQL 17 isolado através de Testcontainers.

O pool de conexões é dimensionado exclusivamente no
ambiente de testes para permitir até 20 transações
concorrentes sem introduzir contenção artificial no pool.

A contenção é comprovada diretamente no PostgreSQL,
em vez de depender exclusivamente da execução simultânea
de threads ou de esperas temporais.

### Auditoria das invariantes financeiras

Após cada cenário, consultas SQL independentes verificam:

- Conservação dos 200 créditos dos participantes.
- Ausência de saldos negativos nas contas dos usuários.
- Balanceamento de cada transação contábil.
- Reconciliação entre saldos materializados e lançamentos.
- Ausência de lançamentos duplicados.
- Composição correta das concessões iniciais.
- Preservação do saldo da conta de emissão.
- Reserva única por desafio aceito.
- Ausência de efeitos financeiros em comandos rejeitados.
- Ausência de registros idempotentes incompletos.
- Equivalência das respostas recuperadas por replay.

Esses testes validam a correção das operações sob contenção
controlada. Não constituem benchmarks de desempenho nem
garantem ausência de falhas em todos os cenários possíveis
de concorrência.

### Executar os testes de alta concorrência

Com o Docker em execução:

```bash
cd backend
./mvnw -Dtest=ConcurrentAcceptanceIntegrationTest test
```

### Estratégia de bloqueios

As operações seguem uma hierarquia de aquisição de bloqueios:

1. Registro de idempotência.
2. Desafio existente.
3. Contas contábeis em ordem determinística de UUID.

Os bloqueios permanecem ativos até o encerramento da
transação.

```mermaid
flowchart TD
    I[Idempotency Record] --> C[Challenge]
    C --> L[LedgerAccountLocker]
    L --> A[Ledger Account A]
    A --> B[Ledger Account B]
    B --> T[Commit or Rollback]
```

### Bloqueio de desafios

As operações de aceite, cancelamento e confirmação utilizam
consultas com PESSIMISTIC_WRITE.

Isso permite serializar alterações concorrentes sobre um
mesmo desafio antes de executar as regras de negócio.

O versionamento otimista através de @Version é mantido
como mecanismo complementar de proteção.

### Bloqueio de contas contábeis

O LedgerAccountLocker centraliza a aquisição dos bloqueios
das contas utilizadas nas operações financeiras.

Sua implementação:

- Identifica as contas pelos respectivos UUIDs.
- Remove identificadores duplicados.
- Ordena os UUIDs pela ordem natural do Java.
- Adquire os bloqueios pessimistas sequencialmente.
- Exige uma transação ativa através de Propagation.MANDATORY.
- Interrompe a operação caso a aquisição de um bloqueio falhe.

As operações de reserva e liquidação utilizam consultas
escalares para identificar as contas antes de carregar
suas entidades com bloqueio pessimista.

As operações de concessão inicial, reserva e liquidação
utilizam a mesma estratégia centralizada de aquisição
de bloqueios.

A ordenação determinística reduz o risco de deadlocks
entre operações que disputam contas compartilhadas,
mas não garante sua inexistência em todos os cenários.

### Idempotência versus concorrência

A idempotência protege contra a repetição de comandos
que utilizam a mesma chave.

O controle de concorrência protege recursos compartilhados
entre comandos independentes, mesmo quando utilizam
chaves diferentes.

Esses mecanismos são complementares e participam das
mesmas fronteiras transacionais.

### Validação com PostgreSQL real

Os testes de integração verificam:

- Aquisição efetiva de bloqueios pessimistas.
- Exigência de uma transação ativa.
- Liberação de bloqueios após rollback.
- Leitura de saldos atualizados após espera por bloqueios.
- Aceite e cancelamento concorrentes.
- Confirmações simultâneas e liquidação única.
- Reservas concorrentes disputando contas compartilhadas.
- Timeout de bloqueios JPA e recuperação através de retry.
- Conservação dos créditos e integridade do ledger.

Os testes utilizam conexões independentes, TransactionTemplate,
ExecutorService e mecanismos nativos do PostgreSQL, incluindo
SELECT FOR UPDATE NOWAIT e pg_blocking_pids().

A sobreposição das transações é verificada diretamente
no banco de dados, evitando depender exclusivamente de
esperas temporais para simular concorrência.

Não são utilizados mecanismos de sincronização em memória
como substitutos dos bloqueios transacionais do PostgreSQL.

## Como executar localmente

### Pré-requisitos

- JDK 21
- Node.js e npm compatíveis com o Vite
- Docker com Docker Compose
- Git

### 1. Clonar o repositório

```bash
git clone https://github.com/ImSena/pacto.git
cd pacto
```

### 2. Configurar o banco de dados

Na raiz do projeto, crie o arquivo de configuração local:

```bash
cp .env.example .env.pacto
```

Defina uma senha local em `.env.pacto`. Esse arquivo não deve ser versionado.

Inicie o PostgreSQL:

```bash
docker compose --env-file .env.pacto up -d
```

### 3. Iniciar o backend

No terminal, a partir da raiz do repositório:

```bash
set -a
source .env.pacto
set +a

cd backend
./mvnw spring-boot:run
```

O backend estará disponível em:

http://localhost:8080

Para verificar sua saúde:

```bash
curl http://localhost:8080/actuator/health
```

Resposta esperada:

```json
{
  "status": "UP"
}
```

### 4. Iniciar o frontend

Em outro terminal:

```bash
cd frontend
npm install
npm run dev
```

Abra o endereço informado pelo Vite, normalmente:

http://localhost:5173

O frontend ainda está em desenvolvimento.

## Testes e validação

O PACTO utiliza diferentes níveis de testes automatizados para validar regras de negócio, contratos HTTP e garantias transacionais.

### Testes unitários

Validam individualmente:

- Regras de domínio.
- Transições de estado.
- Validação de parâmetros.
- Operações do ledger.
- Canonicalização e hashing de payloads.
- Validação de chaves idempotentes.
- Orquestração de comandos.

### Testes de controller

Utilizam MockMvc e Mockito para validar:

- Contratos HTTP.
- Headers obrigatórios.
- Códigos de resposta.
- Serialização JSON.
- Tratamento de exceções.
- Recuperação de respostas idempotentes.

### Testes de integração

Utilizam Testcontainers com PostgreSQL 17 real para validar:

- Persistência de dados e migrations.
- Reservas e liquidações financeiras.
- Rollback de operações.
- Falhas durante o commit.
- Compartilhamento transacional entre JPA e JDBC.
- Replay de respostas persistidas.
- Conflitos de payload.
- Requisições concorrentes com a mesma chave.
- Timeouts reais de bloqueio.
- Retries após rollback.
- Integridade do ledger e conservação de créditos.

Os testes financeiros também realizam verificações independentes diretamente no PostgreSQL.

### Executar todos os testes do backend

Com o Docker em execução:

```bash
cd backend
./mvnw clean verify
```

Os testes de integração que utilizam Testcontainers criam bancos de dados isolados, independentes do banco de desenvolvimento.

### Executar os testes de idempotência

```bash
cd backend

./mvnw \
-Dtest=IdempotencyKeyValidatorTest,PayloadHasherTest,IdempotencyServiceTest,IdempotencyRepositoryIntegrationTest,ChallengeIdempotencyControllerTest,ChallengeIdempotencyIntegrationTest \
test
```

### Validar o build do frontend

```bash
cd frontend
npm install
npm run build
```

## Limitações

Este é um projeto educacional e de portfólio.

- Os créditos não possuem valor monetário.
- Não há depósitos, saques, pagamentos reais ou integração bancária.
- O MVP utiliza usuários fixos de demonstração, sem autenticação real.
- Resultados contestados permanecem com créditos em custódia, sem resolução administrativa nesta versão.
- Registros idempotentes ainda não possuem política de expiração.
- Respostas de erro não são persistidas como resultados idempotentes.
- O controle de concorrência foi validado em cenários de contenção entre duas transações. Testes de concorrência intensiva e benchmarks de desempenho ainda estão pendentes.
- A ordenação dos bloqueios reduz o risco de deadlocks, mas não elimina todos os possíveis cenários de contenção.
- O frontend ainda está em desenvolvimento.

O sistema não deve ser utilizado como serviço financeiro de produção.

## Documentação técnica

- [Especificação do MVP](docs/mvp.md)
- [Modelo de domínio e ADRs](docs/domain-model.md)

## Autor

**Bruno Moura**

Projeto pessoal de engenharia de software, desenvolvido com foco em arquitetura de sistemas, consistência de dados, confiabilidade transacional e testes automatizados.

[GitHub](https://github.com/ImSena)
