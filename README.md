# PACTO

**Plataforma de desafios com créditos fictícios, desenvolvida com foco em idempotência, concorrência, consistência de dados e integridade transacional.**

## Sobre o projeto

O PACTO é uma aplicação full stack na qual participantes podem criar e aceitar desafios, reservar créditos fictícios, confirmar resultados e acompanhar os saldos e lançamentos de suas carteiras. O fluxo de negócio do MVP está integrado à interface React.

O principal objetivo do projeto é explorar e demonstrar conceitos de engenharia de software relacionados à confiabilidade de sistemas que processam operações financeiras, incluindo:

- Idempotência persistente de requisições HTTP.
- Transações ACID e rollback.
- Controle de concorrência no banco de dados.
- Bloqueios pessimistas e otimistas.
- Prevenção de movimentações financeiras duplicadas.
- Ledger contábil com lançamentos balanceados.
- Recuperação de operações após falhas transitórias.
- Preservação do estado persistido após retries.
- Testes automatizados utilizando PostgreSQL real.

O sistema utiliza uma arquitetura monolítica modular, priorizando simplicidade arquitetural, consistência, isolamento de responsabilidades e confiabilidade transacional.

Os créditos utilizados pela aplicação são exclusivamente fictícios e não possuem valor monetário.

## Tecnologias

### Backend

- Java 21
- Spring Boot 4
- Maven
- Spring Data JPA
- Hibernate
- Spring JdbcTemplate
- Jackson 3
- PostgreSQL 17
- Flyway

### Frontend

- React
- TypeScript
- Vite
- React Router DOM
- React Context
- Fetch API
- CSS nativo

### Testes

- JUnit 5
- Mockito
- MockMvc
- Testcontainers
- Java HttpClient

### Infraestrutura

- Docker
- Docker Compose
- Git
- GitHub

## Fluxo de negócio

O MVP utiliza dois participantes de demonstração, cada um com um saldo inicial de 100 créditos fictícios.

O fluxo principal consiste nas seguintes etapas:

1. Um participante cria um desafio com uma contribuição inteira positiva.
2. O destinatário aceita o desafio.
3. O sistema reserva atomicamente os créditos dos dois participantes.
4. Cada participante confirma quem venceu.
5. Se ambos concordarem, os créditos reservados são transferidos para o vencedor.
6. Se discordarem, o desafio entra em disputa e os créditos permanecem em custódia.

O criador também pode cancelar um desafio enquanto ele estiver aberto, antes do aceite.

### Exemplo de movimentação financeira

Bruno e Lucas começam com 100 créditos cada. Ambos participam de um desafio com uma contribuição de 20 créditos.

| Operação                      | Bruno | Lucas | Custódia |
| ----------------------------- | ----: | ----: | -------: |
| Saldo inicial                 |   100 |   100 |        0 |
| Aceite do desafio             |    80 |    80 |       40 |
| Liquidação com Bruno vencedor |   120 |    80 |        0 |

Durante todo o ciclo de vida do desafio, os 200 créditos dos participantes são conservados.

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

| Estado            | Descrição                                                       |
| ----------------- | --------------------------------------------------------------- |
| `OPEN`            | Desafio criado e aguardando aceite.                             |
| `ACCEPTED`        | Desafio aceito e créditos reservados.                           |
| `AWAITING_RESULT` | Uma confirmação de resultado foi registrada.                    |
| `SETTLED`         | Resultado confirmado pelos participantes e créditos liquidados. |
| `DISPUTED`        | Confirmações divergentes e créditos mantidos em custódia.       |
| `CANCELLED`       | Desafio cancelado antes do aceite.                              |

## Arquitetura

O backend é um monólito modular Spring Boot, organizado por responsabilidades de domínio.

| Módulo        | Responsabilidade                                                |
| ------------- | --------------------------------------------------------------- |
| `user`        | Usuários e identidades de demonstração.                         |
| `challenge`   | Ciclo de vida dos desafios e transições de estado.              |
| `wallet`      | Carteiras, contas e consulta de saldos.                         |
| `ledger`      | Transações contábeis, lançamentos, reservas e liquidações.      |
| `idempotency` | Aquisição de chaves, hashing de comandos e replay de respostas. |
| `demo`        | Inicialização dos dados de demonstração.                        |

A persistência utiliza PostgreSQL, com esquema gerenciado por migrations Flyway.

O frontend utiliza React e TypeScript, integrado à API REST para seleção de participantes, consulta de carteiras e gerenciamento do ciclo de vida dos desafios. As consultas e os comandos possuem responsabilidades separadas: a leitura recupera o estado atual, enquanto a escrita permanece protegida por idempotência e transações.

### Visão arquitetural

```mermaid
flowchart TD
    UI[React / TypeScript]
    Client[HTTP Client]
    QueryController[Challenge Query Controller]
    QueryService[Challenge Query Service]
    Controller[Challenge Controller]
    Idempotency[Idempotency Service]
    Challenge[Challenge Service]
    Ledger[Ledger Service]
    Locker[Ledger Account Locker]
    JDBC[JdbcTemplate]
    JPA[Spring Data JPA / Hibernate]
    DB[(PostgreSQL)]

    UI --> Client
    Client -->|GET challenges| QueryController
    QueryController --> QueryService
    QueryService --> JPA
    Client -->|POST commands| Controller
    Controller --> Idempotency
    Idempotency --> JDBC
    Idempotency --> Challenge
    Challenge --> Ledger
    Challenge --> JPA
    Ledger --> Locker
    Ledger --> JPA
    Locker --> JPA
    JDBC --> DB
    JPA --> DB
```

### Decisões arquiteturais

O projeto prioriza:

- Separação entre regras de negócio e infraestrutura.
- Transações gerenciadas pelo Spring.
- PostgreSQL como fonte de verdade do estado persistido.
- Integridade financeira garantida por regras de domínio, transações e restrições de persistência.
- Ausência de dependências distribuídas desnecessárias.
- Testabilidade das operações críticas.
- Separação entre serviços de leitura e comandos de alteração de desafios.
- Consultas de desafios e confirmações em um snapshot transacional consistente.
- Preservação de chaves e payloads de operações pendentes no cliente.

Não são utilizados microserviços, Redis ou mecanismos de sincronização distribuída nesta versão.

## Ledger e integridade transacional

As movimentações financeiras são registradas em um ledger contábil, utilizando lançamentos balanceados, histórico de operações e saldos materializados reconciliáveis.

O histórico de lançamentos é preservado pelas operações de negócio, permitindo auditar a origem e o destino dos créditos.

### Tipos de contas contábeis

| Tipo               | Responsabilidade                                     |
| ------------------ | ---------------------------------------------------- |
| `SYSTEM_ISSUANCE`  | Conta responsável pela emissão inicial dos créditos. |
| `USER_AVAILABLE`   | Créditos disponíveis de um participante.             |
| `CHALLENGE_ESCROW` | Créditos reservados para um desafio específico.      |

### Tipos de transações contábeis

| Tipo            | Responsabilidade                                        |
| --------------- | ------------------------------------------------------- |
| `INITIAL_GRANT` | Concessão inicial de créditos.                          |
| `RESERVE`       | Transferência de créditos disponíveis para custódia.    |
| `SETTLE`        | Transferência dos créditos em custódia para o vencedor. |

### Exemplo de reserva

Uma reserva de 20 créditos por participante produz quatro lançamentos:

| Conta              | Movimentação |
| ------------------ | -----------: |
| Bruno — disponível |          -20 |
| Bruno — custódia   |          +20 |
| Lucas — disponível |          -20 |
| Lucas — custódia   |          +20 |
| **Total**          |        **0** |

### Exemplo de liquidação

Caso Bruno seja confirmado como vencedor:

| Conta              | Movimentação |
| ------------------ | -----------: |
| Bruno — custódia   |          -20 |
| Lucas — custódia   |          -20 |
| Bruno — disponível |          +40 |
| **Total**          |        **0** |

### Invariantes financeiras

O sistema possui mecanismos para preservar as seguintes invariantes:

- A soma dos lançamentos de cada transação contábil deve ser igual a zero.
- Os saldos materializados devem corresponder aos respectivos lançamentos.
- Contas sujeitas à restrição de saldo não podem apresentar valores negativos.
- Os créditos dos participantes devem ser conservados.
- Reservas e liquidações devem ocorrer atomicamente.
- Um desafio aceito não pode produzir reservas duplicadas.
- Uma liquidação não pode pagar o vencedor mais de uma vez.
- Falhas transacionais devem provocar rollback dos efeitos da operação.
- Desafios contestados devem manter os créditos em custódia.
- Retries de comandos bem-sucedidos não devem duplicar movimentações financeiras.

As operações críticas são executadas dentro de transações gerenciadas pelo Spring.

## Idempotência persistente

Todos os comandos de alteração de desafios são protegidos por chaves idempotentes persistidas no PostgreSQL.

O mecanismo permite que o cliente repita um comando sem executar novamente seus efeitos de negócio quando a operação original já foi concluída com sucesso.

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

A chave idempotente deve ser reutilizada pelo cliente ao repetir o mesmo comando.

### Escopo da chave

Cada registro idempotente é identificado pela combinação de:

- Identificador do usuário.
- Tipo de operação.
- Chave idempotente.

Uma mesma chave textual pode ser utilizada em operações ou por atores diferentes, respeitando seus respectivos escopos.

### Identificação de payloads

O sistema utiliza SHA-256 sobre uma representação canonicalizada dos parâmetros do comando.

Essa estratégia permite identificar comandos semanticamente equivalentes, independentemente de determinadas diferenças na representação original do JSON.

Por exemplo, contribuições representadas como `20` e `20.0` produzem o mesmo hash quando correspondem ao mesmo comando válido.

### Comportamento das requisições

| Cenário                              | Comportamento                     |
| ------------------------------------ | --------------------------------- |
| Nova chave válida                    | Executa a operação.               |
| Chave persistida e mesmo payload     | Retorna a resposta original.      |
| Chave persistida e payload diferente | HTTP 409 Conflict.                |
| Chave ausente ou inválida            | HTTP 400 Bad Request.             |
| Usuário inexistente                  | HTTP 403 Forbidden.               |
| Timeout de bloqueio tratado          | HTTP 503 Service Unavailable.     |
| Falha durante a transação            | Rollback dos efeitos da operação. |

Na implementação atual, somente respostas bem-sucedidas são persistidas como resultados idempotentes.

O replay preserva:

- Status HTTP original.
- Conteúdo semântico da resposta JSON.
- Header `Location` nas operações de criação.

A resposta recuperada representa o resultado histórico do comando, não necessariamente o estado atual do recurso.

### Fluxo de execução

```mermaid
flowchart TD
    A[Receive command] --> B[Validate actor, key and payload]
    B --> C[Acquire idempotency record]
    C --> D{Record already completed?}

    D -->|Yes| E{Same payload hash?}
    E -->|Yes| F[Replay persisted response]
    E -->|No| G[HTTP 409 Conflict]

    D -->|No| H[Execute business operation]
    H --> I{Operation successful?}

    I -->|Yes| J[Persist response]
    J --> K[Commit transaction]
    K --> L[Return response]

    I -->|No| M[Rollback transaction]
```

### Garantias transacionais

O registro idempotente e os efeitos da operação de negócio são persistidos dentro da mesma transação.

A implementação utiliza:

- Restrição de unicidade no PostgreSQL.
- `INSERT ON CONFLICT DO NOTHING`.
- `SELECT FOR UPDATE`.
- Isolamento `READ COMMITTED`.
- Persistência das respostas em `JSONB`.
- Timeout de bloqueio configurado localmente na transação.
- Rollback compartilhado entre idempotência e operações financeiras.

Não são utilizados caches distribuídos ou mecanismos de sincronização em memória para coordenar a idempotência.

### Decisões de persistência

O projeto utiliza Spring Data JPA para persistência das entidades de domínio e `JdbcTemplate` para o módulo de idempotência.

Essa abordagem permite controlar explicitamente instruções SQL específicas do PostgreSQL, mantendo o gerenciamento transacional do Spring.

Ambas as tecnologias compartilham o mesmo `DataSource` e participam da mesma transação.

O repository de idempotência utiliza `SQLErrorCodeSQLExceptionTranslator` para traduzir erros específicos do PostgreSQL.

Falhas transitórias de aquisição de bloqueio, como o SQLSTATE `55P03`, são tratadas através do contrato HTTP 503 com o header `Retry-After`.

## Controle de concorrência

O PACTO utiliza bloqueios pessimistas no PostgreSQL para coordenar operações concorrentes que disputam os mesmos recursos, inclusive quando utilizam chaves idempotentes diferentes.

### Estratégia de bloqueios

As operações críticas seguem uma hierarquia de aquisição de bloqueios:

1. Registro de idempotência.
2. Desafio existente.
3. Contas contábeis em ordem determinística de UUID.

Os bloqueios permanecem ativos até o encerramento da transação.

```mermaid
flowchart TD
    I[Idempotency Record]
    C[Challenge]
    L[Ledger Account Locker]
    A[First Ledger Account]
    B[Next Ledger Account]
    T[Commit or Rollback]

    I --> C
    C --> L
    L --> A
    A --> B
    B --> T
```

### Bloqueio de desafios

As operações de aceite, cancelamento e confirmação utilizam consultas com `PESSIMISTIC_WRITE`.

Isso permite serializar alterações concorrentes sobre um mesmo desafio antes da execução das regras de negócio.

O versionamento otimista através de `@Version` é mantido como mecanismo complementar de proteção.

### Bloqueio de contas contábeis

O `LedgerAccountLocker` centraliza a aquisição dos bloqueios das contas utilizadas nas operações financeiras.

Sua implementação:

- Recebe os identificadores das contas.
- Remove UUIDs duplicados.
- Ordena os UUIDs pela ordem natural do Java.
- Adquire os bloqueios pessimistas sequencialmente.
- Exige uma transação ativa através de `Propagation.MANDATORY`.
- Interrompe a operação caso a aquisição de um bloqueio falhe.

As operações de reserva e liquidação utilizam consultas escalares para identificar as contas antes de carregar suas entidades com bloqueio pessimista.

As operações de concessão inicial, reserva e liquidação utilizam a estratégia centralizada de aquisição de bloqueios.

A ordenação determinística reduz o risco de deadlocks entre operações que disputam contas compartilhadas, mas não garante sua inexistência em todos os cenários possíveis.

### Idempotência versus concorrência

Idempotência e controle de concorrência são mecanismos complementares.

| Mecanismo                | Responsabilidade                                                    |
| ------------------------ | ------------------------------------------------------------------- |
| Idempotência             | Impedir a execução duplicada de um comando bem-sucedido.            |
| Controle de concorrência | Proteger recursos compartilhados entre comandos independentes.      |
| Atomicidade              | Impedir a persistência parcial de uma operação.                     |
| Ledger                   | Registrar e permitir a reconciliação das movimentações financeiras. |

Esses mecanismos atuam dentro das mesmas fronteiras transacionais.

### Timeouts e falhas transitórias

A aquisição de bloqueios possui um timeout configurado de cinco segundos por tentativa de aquisição.

O serviço de idempotência também possui um timeout transacional configurado de 15 segundos, cuja aplicação depende dos mecanismos de gerenciamento transacional e das operações executadas.

Falhas transitórias de bloqueio tratadas pela aplicação retornam:

```http
HTTP/1.1 503 Service Unavailable
Retry-After: 1
```

O cliente deve aguardar antes de repetir o comando com a mesma chave idempotente e o mesmo payload.

## Testes de alta concorrência

A aplicação possui testes de integração que submetem a API a múltiplas requisições concorrentes, utilizando PostgreSQL real, chamadas HTTP e transações independentes.

Os testes verificam a combinação entre idempotência persistente, bloqueios pessimistas e integridade do ledger.

### Cenários validados

| Cenário                                 | Requisições | HTTP 200 | HTTP 409 | Reservas |
| --------------------------------------- | ----------: | -------: | -------: | -------: |
| Mesmo desafio, chaves distintas         |          10 |        1 |        9 |        1 |
| Mesmo desafio, chaves distintas         |          20 |        1 |       19 |        1 |
| Mesmo desafio, mesma chave              |          20 |       20 |        0 |        1 |
| Desafios distintos, saldo compartilhado |          20 |        5 |       15 |        5 |

Cada cenário é executado de maneira independente, com o banco de testes reinicializado.

Os resultados representam cenários de contenção controlada, nos quais as operações são processadas dentro dos timeouts configurados.

### Mesmo desafio e chaves distintas

Múltiplas requisições tentam aceitar o mesmo desafio utilizando chaves idempotentes diferentes.

Somente uma operação consegue realizar a transição de estado e efetivar a reserva financeira.

As demais são rejeitadas sem produzir efeitos financeiros adicionais.

### Mesmo desafio e mesma chave

Vinte requisições tentam executar o mesmo comando utilizando uma única chave idempotente.

Uma requisição executa a operação original, enquanto as demais recuperam a resposta persistida.

O resultado é uma única reserva financeira e vinte respostas bem-sucedidas.

### Desafios distintos e saldo compartilhado

Vinte desafios independentes disputam o saldo dos mesmos participantes.

Cada participante possui 100 créditos iniciais, e cada desafio exige 20 créditos.

Somente cinco reservas podem ser efetivadas.

| Informação                                 | Resultado esperado |
| ------------------------------------------ | -----------------: |
| Desafios aceitos                           |                  5 |
| Desafios rejeitados por saldo insuficiente |                 15 |
| Créditos disponíveis                       |                  0 |
| Créditos em custódia                       |                200 |
| Reservas financeiras                       |                  5 |
| Lançamentos de reserva                     |                 20 |

O cenário também alterna os papéis de criador e convidado para exercitar a ordenação determinística dos bloqueios contábeis.

### Infraestrutura de testes concorrentes

A classe auxiliar `ConcurrentHttpRace` centraliza a coordenação das requisições concorrentes.

A infraestrutura utiliza:

- `ExecutorService` para gerenciamento dos workers.
- `CountDownLatch` para sincronização das requisições.
- Java `HttpClient` para chamadas HTTP reais.
- Conexões JDBC independentes.
- Bloqueios temporários para sincronizar a contenção.
- Consultas recursivas utilizando `pg_blocking_pids()`.
- Timeouts explícitos para execução e coleta dos resultados.
- PostgreSQL 17 isolado através de Testcontainers.

O pool de conexões é dimensionado exclusivamente no ambiente de testes para comportar vinte transações concorrentes.

A contenção é verificada diretamente no PostgreSQL, evitando depender exclusivamente da execução simultânea de threads ou de esperas temporais.

## Recuperação de falhas e retries

O PACTO utiliza idempotência persistente e transações atômicas para permitir a recuperação segura de comandos quando o cliente desconhece o resultado de uma operação.

### Estratégia de recuperação

```mermaid
flowchart TD
    A[Original command] --> B{Transaction outcome}

    B -->|Committed| C[Persisted response]
    B -->|Rolled back| D[No committed command effects]

    C --> E[Retry with same key and payload]
    D --> F[Retry with same key and payload]

    E --> G[Replay original response]
    F --> H[Execute command again if valid]

    G --> I[Single financial effect]
    H --> I
```

### Retry após falhas transitórias

Quando uma operação sofre rollback, seus efeitos financeiros, alterações de estado e registros idempotentes são revertidos.

Uma nova tentativa pode executar o comando caso suas condições de negócio continuem válidas.

Os testes de integração validam:

- Timeout durante a aquisição de bloqueios contábeis.
- Retorno HTTP 503 com o header `Retry-After`.
- Rollback integral de uma liquidação interrompida.
- Recuperação após liberação do recurso bloqueado.
- Liquidação única após sucessivas tentativas.
- Igualdade do estado persistido antes e depois da operação revertida.

### Retry após commit

Quando uma operação já foi confirmada no banco, repetir o comando com a mesma chave e o mesmo payload recupera a resposta histórica armazenada.

O comando não é executado novamente.

Os testes simulam o descarte da resposta original pelo cliente, verificam o commit diretamente no PostgreSQL e realizam novas tentativas.

O conteúdo persistido deve permanecer inalterado após cada replay.

### Replay durante o ciclo de vida

As respostas idempotentes representam o resultado original do comando, independentemente do estado atual do desafio.

| Comando original                | Resposta histórica           |
| ------------------------------- | ---------------------------- |
| Criação                         | HTTP 201 — `OPEN`            |
| Aceite                          | HTTP 200 — `ACCEPTED`        |
| Primeira confirmação            | HTTP 200 — `AWAITING_RESULT` |
| Segunda confirmação concordante | HTTP 200 — `SETTLED`         |
| Cancelamento                    | HTTP 200 — `CANCELLED`       |

Mesmo após a liquidação de um desafio, repetir sua requisição original de criação deve retornar a resposta histórica com estado `OPEN`.

O estado atual permanece `SETTLED`.

Para consultar o estado atualizado do recurso, o cliente deve utilizar os endpoints de consulta.

Os testes de ciclo de vida validam ambos os possíveis vencedores e realizam sucessivas rodadas de replay sem modificar o estado persistido.

## Persistência após reinicialização

A idempotência não depende exclusivamente da memória da aplicação.

O teste `IdempotencyRestartIntegrationTest` inicializa dois contextos independentes do Spring Boot, utilizando o mesmo banco PostgreSQL.

```mermaid
flowchart TD
    A[Spring Boot Context A]
    B[Create and settle challenge]
    C[(PostgreSQL)]
    D[Close Context A]
    E[Start Context B]
    F[Replay original commands]
    G[Compare persisted snapshots]

    A --> B
    B --> C
    B --> D
    D --> E
    E --> F
    F --> C
    F --> G
    C --> G
```

O primeiro contexto executa o ciclo completo de um desafio e é encerrado.

O segundo contexto recupera as respostas idempotentes persistidas e executa vinte replays dos comandos originais.

O teste verifica:

- Preservação dos usuários e carteiras.
- Preservação dos identificadores dos registros.
- Preservação das respostas históricas.
- Preservação do header `Location`.
- Ausência de novas reservas ou liquidações.
- Ausência de novas concessões iniciais.
- Integridade dos saldos e lançamentos contábeis.
- Igualdade dos snapshots antes e depois da reinicialização.

A reinicialização ocorre dentro da mesma JVM, mantendo o PostgreSQL ativo durante todo o cenário.

## Auditoria e integridade financeira

Os testes financeiros realizam verificações independentes diretamente no PostgreSQL.

O objetivo é validar não apenas os códigos HTTP retornados, mas também os efeitos reais das operações sobre o banco de dados.

### Auditoria das invariantes

As consultas SQL verificam:

- Conservação dos 200 créditos dos participantes.
- Ausência de saldos negativos nas contas sujeitas a essa restrição.
- Balanceamento de cada transação contábil.
- Reconciliação entre saldos materializados e lançamentos.
- Ausência de lançamentos duplicados.
- Composição correta das concessões iniciais.
- Preservação do saldo da conta de emissão.
- Reserva única por desafio aceito.
- Liquidação única por desafio resolvido.
- Destinação correta dos créditos ao vencedor.
- Ausência de efeitos financeiros em comandos rejeitados.
- Ausência de registros idempotentes incompletos.
- Equivalência das respostas recuperadas por replay.

### Snapshots do estado persistido

Os testes de recuperação utilizam snapshots determinísticos do conteúdo das seguintes tabelas:

| Tabela                | Informação auditada                     |
| --------------------- | --------------------------------------- |
| `users`               | Identidades dos participantes.          |
| `wallets`             | Carteiras associadas aos usuários.      |
| `challenges`          | Estado e informações dos desafios.      |
| `confirmations`       | Confirmações de resultado.              |
| `ledger_accounts`     | Contas contábeis e saldos.              |
| `ledger_transactions` | Histórico de transações financeiras.    |
| `ledger_entries`      | Lançamentos contábeis.                  |
| `idempotency_records` | Chaves, hashes e respostas persistidas. |

Os snapshots são construídos através de consultas SQL utilizando JSONB e ordenação determinística.

Exemplo da estratégia utilizada:

```sql
SELECT COALESCE(
    jsonb_agg(
        to_jsonb(r)
        ORDER BY to_jsonb(r)
    ),
    '[]'::jsonb
)::text
FROM ledger_accounts r;
```

A comparação permite identificar alterações indevidas no conteúdo persistido, incluindo:

- Identificadores.
- Timestamps.
- Versões de entidades.
- Estados de desafios.
- Saldos contábeis.
- Lançamentos financeiros.
- Respostas idempotentes.

Os snapshots são utilizados em cenários isolados, sem operações concorrentes externas durante a comparação.

### Auditoria de múltiplos desafios

A suíte também valida múltiplos desafios compartilhando as mesmas carteiras.

O cenário contempla:

- Dois desafios aceitos com contribuições diferentes.
- Liquidações com vencedores diferentes.
- Preservação da custódia de desafios independentes.
- Cancelamento de um terceiro desafio.
- Quarenta e cinco replays de comandos previamente executados.
- Rejeição de novas operações sobre desafios liquidados.
- Ausência de movimentações financeiras adicionais.

A evolução financeira esperada é:

| Operação                  | Bruno | Lucas | Custódia |
| ------------------------- | ----: | ----: | -------: |
| Saldo inicial             |   100 |   100 |        0 |
| Reserva do desafio A      |    80 |    80 |       40 |
| Reserva do desafio B      |    50 |    50 |      100 |
| Liquidação do desafio A   |    90 |    50 |       60 |
| Liquidação do desafio B   |    90 |   110 |        0 |
| Cancelamento do desafio C |    90 |   110 |        0 |
| Replays adicionais        |    90 |   110 |        0 |

Ao final do cenário, os 200 créditos permanecem conservados.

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

Defina uma senha local em `.env.pacto`.

Esse arquivo não deve ser versionado.

Inicie o PostgreSQL:

```bash
docker compose --env-file .env.pacto up -d
```

### 3. Iniciar o backend

A partir da raiz do repositório:

```bash
set -a
source .env.pacto
set +a

cd backend
./mvnw spring-boot:run
```

O backend estará disponível em:

```text
http://localhost:8080
```

Para verificar a saúde da aplicação:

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

Em outro terminal, a partir da raiz do repositório:

```bash
cd frontend
npm ci
npm run dev
```

Abra o endereço informado pelo Vite, normalmente:

```text
http://localhost:5173
```

### Arquitetura do frontend

O frontend utiliza React e TypeScript, organizado em
camadas com responsabilidades distintas.

| Camada       | Responsabilidade                            |
| ------------ | ------------------------------------------- |
| `api`        | Contratos TypeScript e comunicação HTTP.    |
| `components` | Componentes visuais reutilizáveis.          |
| `contexts`   | Gerenciamento de estado compartilhado.      |
| `hooks`      | Abstrações reutilizáveis do React.          |
| `pages`      | Telas e funcionalidades da aplicação.       |
| `styles`     | Identidade visual e estilos compartilhados. |
| `utils`      | Formatação, regras de apresentação e armazenamento de comandos pendentes. |

A comunicação com o backend utiliza a Fetch API através
de um cliente HTTP centralizado.

O cliente oferece suporte a:

- Requisições GET e POST.
- Contratos TypeScript.
- Tratamento de erros HTTP.
- Interpretação de respostas Problem Details.
- Headers X-Actor-Id e Idempotency-Key.
- Preservação dos headers de resposta.
- Cancelamento de consultas através de AbortSignal.

A navegação utiliza React Router DOM com BrowserRouter.

Durante o desenvolvimento, o proxy do Vite encaminha
requisições destinadas a /api para o Spring Boot.

### Identidade de demonstração

Os participantes são recuperados diretamente do backend
através do endpoint:

GET /api/users

O endpoint retorna os identificadores UUID e os nomes
dos usuários persistidos no PostgreSQL.

O React Context disponibiliza o participante ativo
para toda a aplicação, permitindo alternar entre
as identidades de demonstração.

A identidade selecionada não representa autenticação
ou autorização real.

### Navegação

| Rota          | Responsabilidade       |
| ------------- | ---------------------- |
| `/`           | Página inicial.        |
| `/wallet`     | Página da carteira.    |
| `/challenges` | Página de desafios.    |
| Demais rotas  | Página não encontrada. |

A estrutura visual, a navegação, o dashboard financeiro e o gerenciamento de desafios estão integrados ao backend.

### Dashboard financeiro

A página de carteira disponibiliza uma visão dos créditos
do participante ativo, utilizando os dados persistidos
no PostgreSQL.

O dashboard apresenta:

- Saldo disponível.
- Saldo reservado em custódia.
- Saldo total.
- Distribuição proporcional dos créditos.
- Atualização manual dos saldos.

Os valores são recuperados através do endpoint:

`GET /api/users/{userId}/wallet/balance`

### Extrato contábil

O extrato apresenta os lançamentos registrados no ledger,
preservando a individualidade de cada movimentação.

| Informação     | Descrição                               |
| -------------- | --------------------------------------- |
| Movimentação   | Tipo de transação contábil.             |
| Conta          | Conta contábil afetada.                 |
| Data e horário | Momento de registro do lançamento.      |
| Créditos       | Variação positiva ou negativa na conta. |

A consulta utiliza o endpoint:

`GET /api/users/{userId}/wallet/statement?page=0&size=10`

A paginação é realizada no servidor, utilizando os
metadados retornados pelo Spring Data.

### Gerenciamento de desafios

A página `/challenges` permite executar o ciclo de vida completo dos desafios entre os participantes de demonstração.

A interface disponibiliza:

- Criação de desafios com validação de título, convidado e contribuição inteira positiva.
- Listagem de desafios do participante ativo e filtros locais por situação.
- Aceite pelo convidado, com reserva atômica de créditos no backend.
- Cancelamento pelo criador antes do aceite, sem movimentação contábil.
- Confirmação individual do vencedor com seleção restrita aos participantes.
- Acompanhamento das confirmações registradas.
- Visualização do vencedor oficial, da liquidação ou dos resultados divergentes.
- Indicação dos créditos mantidos em custódia em caso de disputa.

| Estado | Criador | Convidado |
| --- | --- | --- |
| `OPEN` | Cancelar | Aceitar |
| `ACCEPTED` | Confirmar resultado | Confirmar resultado |
| `AWAITING_RESULT` | Confirmar, se ainda não confirmou | Confirmar, se ainda não confirmou |
| `SETTLED` | Nenhuma ação | Nenhuma ação |
| `DISPUTED` | Nenhuma ação | Nenhuma ação |
| `CANCELLED` | Nenhuma ação | Nenhuma ação |

A matriz de ações é utilizada para orientar a apresentação dos controles. O backend continua responsável por validar o ator, as transições de estado e as condições financeiras de cada operação.

### Consulta de desafios

| Método | Endpoint | Responsabilidade |
| --- | --- | --- |
| GET | `/api/challenges` | Listar os desafios do participante ativo. |
| GET | `/api/challenges/{challengeId}` | Consultar um desafio específico. |

Ambos os endpoints exigem o header `X-Actor-Id`, sem exigir chave de idempotência. A listagem é restrita aos desafios dos quais o ator participa e a consulta individual rejeita atores que não são participantes. Atores inexistentes são rejeitados com HTTP 403; desafios inexistentes retornam HTTP 404 para um ator válido.

O `ChallengeQueryController` e o `ChallengeQueryService` separam as consultas das operações de escrita. O serviço utiliza transações `readOnly` com isolamento `REPEATABLE_READ` para recuperar desafios e confirmações em um mesmo snapshot do PostgreSQL.

As confirmações são consultadas em lote para evitar o problema N+1 na listagem. Os desafios são ordenados por data de criação e UUID, em ordem decrescente.

O contrato `ChallengeViewResponse` reúne:

- `challenge`: dados e estado do desafio.
- `confirmations`: confirmações persistidas, com participante, vencedor indicado e data de registro.
- `winnerId`: vencedor oficial apenas quando o desafio está liquidado.

O contrato de leitura é separado do `ChallengeResponse` utilizado nas respostas dos comandos idempotentes. Dessa forma, a consulta ao estado atual não modifica o formato das respostas históricas já persistidas.

### Comandos, idempotência e recuperação no frontend

Criação, aceite, cancelamento e confirmação usam o mesmo mecanismo de envio. Cada participante pode ter uma criação pendente e uma ação pendente por desafio. Uma ação pendente em um desafio não impede ações em outros desafios. O frontend gera uma chave com `crypto.randomUUID()` no início de cada comando e persiste o ator, a operação, o identificador do desafio quando aplicável, a chave e o payload antes do POST. O gerenciador bloqueia envios simultâneos do mesmo registro durante navegação, desmontagem da tela e troca de participante.

O `sessionStorage` usa `pacto:pending:create-challenge:{actorId}` para criações e `pacto:pending:challenge-action:{actorId}:{challengeId}` para novas ações. Ações antigas em `pacto:pending:challenge-action:{actorId}` continuam vinculadas ao desafio gravado no registro. Após recarregar a página ou voltar ao participante, o usuário pode repetir o comando com o payload bloqueado. A nova tentativa utiliza a mesma chave, o mesmo ator, o mesmo alvo e o mesmo payload. Se a persistência falhar, o envio fica bloqueado. Registros inválidos ou incompatíveis são preservados para evitar substituir uma operação cujo resultado pode ser desconhecido.

Falhas de rede, respostas inválidas, indisponibilidade transitória e erros inesperados do servidor preservam o comando. A interface diferencia validação, falta de permissão, recurso inexistente e conflitos. Os handlers usam o mesmo tipo de Problem Details para conflitos de saldo, estado, confirmação duplicada e idempotência. O detalhe textual orienta a mensagem em português, com fallback genérico. A decisão de encerrar uma operação usa o contexto da tentativa e o status HTTP confirmado pelo Problem Details, sem comparar mensagens.

Uma rejeição HTTP 400, 403, 404 ou 409, confirmada pelo Problem Details na primeira tentativa de uma chave recém-gerada, libera o registro. A primeira tentativa rejeitada por conflito de idempotência significa que a chave está associada a outro payload. Se já existia um registro pendente, uma rejeição posterior mantém o comando. A atualização manual da listagem ajuda a consultar o estado atual, mas esse estado não identifica qual chave produziu o resultado. O contrato atual pode deixar esses comandos pendentes sem uma forma segura de encerrá-los pela interface.

Os retries de comandos são manuais. Um `Retry-After` válido, em segundos ou data HTTP, bloqueia o reenvio até o prazo informado. O prazo é persistido junto ao registro para sobreviver ao recarregamento. Valores ausentes, inválidos ou já expirados deixam o retry disponível. Se a gravação do prazo falhar, o bloqueio continua em memória enquanto a aplicação permanece carregada.

Um sucesso confirmado é exibido mesmo se a remoção do registro ou a consulta seguinte falhar. A listagem consulta novamente o backend e ignora o corpo histórico do POST para atualizar os dados exibidos. A carteira consulta o backend para obter saldos e extrato. O serviço de idempotência e o PostgreSQL continuam responsáveis pela proteção contra efeitos duplicados.

### Gerenciamento de consultas

As consultas de carteira e desafios utilizam hooks especializados:

- `useWalletBalance`
- `useWalletStatement`
- `useChallenges`

Esses hooks implementam:

- Estados de carregamento, sucesso e erro.
- Atualização manual de dados.
- Cancelamento de requisições com AbortController.
- Proteção contra respostas obsoletas.
- Isolamento dos dados entre participantes.
- Recuperação manual após falhas de comunicação.

As consultas de saldo e extrato são independentes,
permitindo que uma falha não impeça necessariamente
a apresentação dos demais dados financeiros.

O frontend não realiza movimentações contábeis
diretamente. O backend permanece responsável pelas
regras de negócio e pela integridade financeira.

## Testes e validação

O PACTO utiliza diferentes níveis de testes automatizados para validar regras de negócio, contratos HTTP, persistência e garantias transacionais.

### Testes unitários

Validam individualmente:

- Regras de domínio.
- Transições de estado.
- Validação de parâmetros.
- Operações contábeis.
- Reservas e liquidações.
- Ordenação determinística de bloqueios.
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
- Preservação do header `Location`.

### Testes de integração

Utilizam Testcontainers com PostgreSQL 17 real para validar:

- Persistência de dados e migrations.
- Reservas e liquidações financeiras.
- Rollback de operações.
- Falhas durante o commit.
- Compartilhamento transacional entre JPA e JDBC.
- Replay de respostas persistidas.
- Conflitos de payload.
- Aquisição efetiva de bloqueios pessimistas.
- Liberação de bloqueios após rollback.
- Leitura de saldos atualizados após contenção.
- Aceites e cancelamentos concorrentes.
- Confirmações simultâneas e liquidação única.
- Requisições concorrentes com chaves iguais e distintas.
- Prevenção de reservas acima do saldo disponível.
- Timeouts reais de bloqueio.
- Retries após rollback e commit.
- Persistência após reinicialização da aplicação.
- Auditoria integral do estado persistido.
- Integridade do ledger e conservação de créditos.
- Consulta de desafios e confirmações, vencedor oficial, estados de disputa e cancelamento.
- Rejeição de atores inexistentes ou não participantes e validação de headers obrigatórios nas consultas.

Os testes de integração utilizam bancos de dados isolados, independentes do banco de desenvolvimento.

### Principais classes de integração

| Classe                                 | Responsabilidade                                       |
| -------------------------------------- | ------------------------------------------------------ |
| `ChallengeIntegrationTest`             | Criação, aceite e atomicidade dos desafios.            |
| `ChallengeResolutionIntegrationTest`   | Confirmações, disputas e liquidações.                  |
| `ChallengeQueryIntegrationTest`        | Listagem, consulta individual, estados e restrições de acesso. |
| `LedgerIntegrationTest`                | Persistência e operações contábeis.                    |
| `IdempotencyRepositoryIntegrationTest` | Persistência e atomicidade dos registros idempotentes. |
| `ChallengeIdempotencyIntegrationTest`  | Idempotência através da API HTTP.                      |
| `PessimisticLockingIntegrationTest`    | Aquisição e liberação de bloqueios reais.              |
| `ChallengeConcurrencyIntegrationTest`  | Concorrência entre operações de negócio.               |
| `ConcurrentAcceptanceIntegrationTest`  | Alta concorrência, retries e auditoria financeira.     |
| `IdempotencyRestartIntegrationTest`    | Persistência idempotente após reinicialização.         |

### Executar todos os testes do backend

Com o Docker em execução, acesse o diretório `backend`:

```bash
cd backend
./mvnw clean verify
```

### Executar os testes de consulta de desafios

```bash
./mvnw -Dtest=ChallengeQueryIntegrationTest test
```

### Executar os testes de idempotência

```bash
./mvnw \
-Dtest=IdempotencyKeyValidatorTest,PayloadHasherTest,IdempotencyServiceTest,IdempotencyRepositoryIntegrationTest,ChallengeIdempotencyControllerTest,ChallengeIdempotencyIntegrationTest \
test
```

### Executar os testes de bloqueios e concorrência

```bash
./mvnw \
-Dtest=LedgerAccountLockerTest,PessimisticLockingIntegrationTest,ChallengeConcurrencyIntegrationTest \
test
```

### Executar os testes de alta concorrência

```bash
./mvnw -Dtest=ConcurrentAcceptanceIntegrationTest test
```

### Executar os testes de persistência após reinicialização

```bash
./mvnw -Dtest=IdempotencyRestartIntegrationTest test
```

### Executar os testes de recuperação e integridade financeira

```bash
./mvnw \
-Dtest=ConcurrentAcceptanceIntegrationTest,IdempotencyRestartIntegrationTest \
test
```

### Executar rodadas independentes de validação

```bash
for i in 1 2 3; do
    echo "Validation run: $i"

    ./mvnw \
    -Dtest=ConcurrentAcceptanceIntegrationTest,IdempotencyRestartIntegrationTest \
    test || break
done
```

### Validar o build do frontend

A partir da raiz do repositório:

```bash
cd frontend
npm ci
npm run build
npm run lint
npm test
```

Os testes de frontend usam o executor nativo do Node.js 25, conforme `.tool-versions`. Exercitam os contratos no gerenciador de comandos e no cliente HTTP com substitutos de `fetch` e `sessionStorage`, incluindo concorrência de envio, recuperação de registros anteriores, falhas de armazenamento e `Retry-After`. A regressão transacional e financeira é executada no backend com Docker e Testcontainers.

### Validação funcional integrada

Com o backend e o frontend em execução, utilize os participantes de demonstração para verificar:

- Criação, aceite, cancelamento e confirmações pela interface.
- Liquidação após resultados concordantes e disputa após resultados divergentes.
- Atualização de saldos e lançamentos contábeis ao consultar a carteira.
- Filtros de desafios, paginação do extrato e troca de participante.
- Preservação da chave e do payload em retries manuais, navegação, recarregamento e troca de participante durante o envio.
- Falha e retry de consultas, troca rápida de participante, bloqueio durante `Retry-After` e sucesso de POST seguido de falha da listagem.

As verificações funcionais do navegador complementam os testes automatizados do backend; o build e o lint do frontend não substituem testes de comportamento.

## Limitações

Este é um projeto educacional e de portfólio.

### Limitações de negócio

- Os créditos não possuem valor monetário.
- Não há depósitos, saques, pagamentos reais ou integração bancária.
- O MVP utiliza usuários fixos de demonstração, sem autenticação real.
- Resultados contestados permanecem com créditos em custódia, sem resolução administrativa nesta versão.

### Limitações técnicas

- Registros idempotentes ainda não possuem política de expiração.
- Respostas de erro não são persistidas como resultados idempotentes.
- A ordenação determinística dos bloqueios reduz o risco de deadlocks, mas não elimina todos os possíveis cenários de contenção.
- A comparação de snapshots verifica o estado persistido observado nos cenários de teste, não alterações transitórias entre consultas ou efeitos externos.
- As consultas de saldo e extrato são independentes e podem representar momentos distintos do estado persistido durante operações concorrentes.
- A listagem de desafios ainda não possui paginação no servidor; os filtros são aplicados no navegador.
- O `sessionStorage` preserva comandos pendentes durante recarregamentos na mesma sessão da aba, mas não garante recuperação após seu encerramento nem coordenação entre abas.
- Uma operação com resultado incerto pode permanecer pendente mesmo após uma rejeição em tentativa posterior, exigindo recuperação conservadora.
- As confirmações retornadas pela API não possuem sigilo; a interface exibe os vencedores indicados individualmente apenas após liquidação ou disputa.

### Limitações da validação

- O controle de concorrência foi validado em cenários controlados com até vinte requisições simultâneas.
- Os testes de concorrência verificam correção transacional e integridade financeira, não constituindo benchmarks de desempenho.
- Testes de carga prolongada, escalabilidade e execução em ambientes distribuídos ainda não foram realizados.
- A reinicialização da aplicação ocorre através de contextos Spring Boot independentes dentro da mesma JVM.
- A recuperação após encerramento abrupto do processo Java ainda não foi validada.
- Falhas físicas do banco de dados e interrupções reais de conexões TCP não são simuladas pelos testes atuais.
- Os testes de consulta de desafios verificam os estados persistidos, mas não exercitam especificamente escritas concorrentes durante a leitura do snapshot.
- Os testes automatizados do frontend cobrem o gerenciador de comandos e o cliente HTTP. A interação e a apresentação no navegador são verificadas manualmente.

O sistema não deve ser utilizado como serviço financeiro de produção.

## Documentação técnica

- [Especificação do MVP](docs/mvp.md)
- [Modelo de domínio e ADRs](docs/domain-model.md)

## Autor

**Bruno Moura**

Projeto pessoal de engenharia de software, desenvolvido com foco em arquitetura de sistemas, consistência de dados, confiabilidade transacional, concorrência e testes automatizados.

[GitHub](https://github.com/ImSena)
