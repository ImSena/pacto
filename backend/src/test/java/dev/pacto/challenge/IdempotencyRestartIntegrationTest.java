
package dev.pacto.challenge;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import dev.pacto.demo.DemoDataService;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class IdempotencyRestartIntegrationTest {

    private static final String DATABASE =
            "pacto_idempotency_restart_test";

    private static final String CREATE = "/api/challenges";

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:17")
                    .withDatabaseName(DATABASE);

    private record Command(
            String path,
            UUID actorId,
            String key,
            String operation,
            String body,
            int expectedStatus,
            String expectedState) {
    }

    private record ExecutedCommand(
            Command command,
            HttpResponse<String> response) {
    }

    @Test
    void shouldReplayPersistedCommandsAfterApplicationRestart()
            throws Exception {

        var executed = new ArrayList<ExecutedCommand>();

        List<String> beforeRestart;

        UUID creatorId;
        UUID inviteeId;
        UUID challengeId;

        var firstContext = startApplication();

        try (firstContext; var client = newHttpClient()) {

            var jdbc = firstContext.getBean(JdbcTemplate.class);
            var mapper = firstContext.getBean(JsonMapper.class);

            assertTestDatabase(jdbc);

            firstContext.getBean(DemoDataService.class)
                    .initialize();

            creatorId = userId(jdbc, "Bruno");
            inviteeId = userId(jdbc, "Lucas");

            assertEquals(
                    0L,
                    count(jdbc, "SELECT COUNT(*) FROM challenges"));

            assertEquals(100L, available(jdbc, creatorId));
            assertEquals(100L, available(jdbc, inviteeId));

            var createCommand = new Command(
                    CREATE,
                    creatorId,
                    "restart-create",
                    "CREATE_CHALLENGE",
                    """
                    {
                        "inviteeId":"%s",
                        "title":"Football",
                        "description":"Restart integration test",
                        "stakePerParticipant":20
                    }
                    """.formatted(inviteeId),
                    201,
                    "OPEN");

            var created = execute(
                    firstContext,
                    client,
                    createCommand);

            executed.add(created);

            challengeId = UUID.fromString(
                    mapper.readTree(created.response().body())
                            .path("id")
                            .asText());

            assertEquals(
                    CREATE + "/" + challengeId,
                    created.response()
                            .headers()
                            .firstValue("Location")
                            .orElseThrow());

            var acceptCommand = new Command(
                    path(challengeId, "accept"),
                    inviteeId,
                    "restart-accept",
                    "ACCEPT_CHALLENGE",
                    null,
                    200,
                    "ACCEPTED");

            executed.add(
                    execute(
                            firstContext,
                            client,
                            acceptCommand));

            String confirmationBody = """
                    {"winnerId":"%s"}
                    """.formatted(creatorId);

            var firstConfirmation = new Command(
                    path(challengeId, "confirm"),
                    creatorId,
                    "restart-confirm-first",
                    "CONFIRM_RESULT",
                    confirmationBody,
                    200,
                    "AWAITING_RESULT");

            executed.add(
                    execute(
                            firstContext,
                            client,
                            firstConfirmation));

            var secondConfirmation = new Command(
                    path(challengeId, "confirm"),
                    inviteeId,
                    "restart-confirm-second",
                    "CONFIRM_RESULT",
                    confirmationBody,
                    200,
                    "SETTLED");

            executed.add(
                    execute(
                            firstContext,
                            client,
                            secondConfirmation));

            assertEquals(4, executed.size());

            assertFinalState(
                    jdbc,
                    challengeId,
                    creatorId,
                    inviteeId);

            beforeRestart = persistedSnapshot(jdbc);
        }

        assertFalse(
                firstContext.isActive(),
                "The first application context must be closed");

        assertTrue(
                POSTGRES.isRunning(),
                "PostgreSQL must survive application shutdown");

        try (var secondContext = startApplication();
             var client = newHttpClient()) {

            assertNotSame(firstContext, secondContext);

            assertTrue(secondContext.isActive());

            var jdbc = secondContext.getBean(JdbcTemplate.class);
            var mapper = secondContext.getBean(JsonMapper.class);

            assertTestDatabase(jdbc);

            assertEquals(
                    beforeRestart,
                    persistedSnapshot(jdbc),
                    "Application startup must preserve persisted state");

            assertEquals(
                    creatorId,
                    userId(jdbc, "Bruno"));

            assertEquals(
                    inviteeId,
                    userId(jdbc, "Lucas"));

            assertFinalState(
                    jdbc,
                    challengeId,
                    creatorId,
                    inviteeId);

            for (int round = 0; round < 5; round++) {

                for (var original : executed) {

                    var replay = execute(
                            secondContext,
                            client,
                            original.command());

                    assertReplay(
                            mapper,
                            original.response(),
                            replay.response());

                    assertEquals(
                            beforeRestart,
                            persistedSnapshot(jdbc),
                            "Replay after restart must preserve all rows: "
                                    + original.command().key());
                }
            }

            assertFinalState(
                    jdbc,
                    challengeId,
                    creatorId,
                    inviteeId);

            assertEquals(
                    beforeRestart,
                    persistedSnapshot(jdbc),
                    "Restart and retries must not modify persisted state");
        }

        assertTrue(POSTGRES.isRunning());
    }

    private ConfigurableApplicationContext startApplication()
            throws Exception {

        return new SpringApplicationBuilder(
                applicationClass())
                .run(
                        "--server.port=0",
                        "--server.address=127.0.0.1",
                        "--spring.datasource.url="
                                + POSTGRES.getJdbcUrl(),
                        "--spring.datasource.username="
                                + POSTGRES.getUsername(),
                        "--spring.datasource.password="
                                + POSTGRES.getPassword(),
                        "--spring.flyway.url="
                                + POSTGRES.getJdbcUrl(),
                        "--spring.flyway.user="
                                + POSTGRES.getUsername(),
                        "--spring.flyway.password="
                                + POSTGRES.getPassword(),
                        "--spring.flyway.clean-disabled=true",
                        "--spring.jpa.hibernate.ddl-auto=validate",
                        "--spring.datasource.hikari.maximum-pool-size=4",
                        "--spring.datasource.hikari.minimum-idle=1");
    }

    private Class<?> applicationClass()
            throws ClassNotFoundException {

        var scanner =
                new ClassPathScanningCandidateComponentProvider(false);

        scanner.addIncludeFilter(
                new AnnotationTypeFilter(
                        SpringBootApplication.class));

        var candidates =
                scanner.findCandidateComponents("dev.pacto");

        assertEquals(
                1,
                candidates.size(),
                "Exactly one Spring Boot application must exist");

        String className = candidates.iterator()
                .next()
                .getBeanClassName();

        assertNotNull(className);

        return Class.forName(className);
    }

    private int port(
            ConfigurableApplicationContext context) {

        return context.getEnvironment()
                .getRequiredProperty(
                        "local.server.port",
                        Integer.class);
    }

    private void assertTestDatabase(JdbcTemplate jdbc) {

        assertEquals(
                DATABASE,
                jdbc.queryForObject(
                        "SELECT current_database()",
                        String.class),
                "Integration test must use its isolated database");
    }

    private HttpClient newHttpClient() {

        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    private String path(UUID id, String action) {

        return CREATE + "/" + id + "/" + action;
    }

    private ExecutedCommand execute(
            ConfigurableApplicationContext context,
            HttpClient client,
            Command command) throws Exception {

        var builder = HttpRequest.newBuilder(
                        URI.create(
                                "http://127.0.0.1:"
                                        + port(context)
                                        + command.path()))
                .timeout(Duration.ofSeconds(25))
                .header(
                        "X-Actor-Id",
                        command.actorId().toString())
                .header(
                        "Idempotency-Key",
                        command.key());

        if (command.body() == null) {

            builder.POST(
                    HttpRequest.BodyPublishers.noBody());

        } else {

            builder.header(
                            "Content-Type",
                            "application/json")
                    .POST(
                            HttpRequest.BodyPublishers.ofString(
                                    command.body()));
        }

        var response = client.send(
                builder.build(),
                HttpResponse.BodyHandlers.ofString());

        var mapper = context.getBean(JsonMapper.class);
        var jdbc = context.getBean(JdbcTemplate.class);

        assertEquals(
                command.expectedStatus(),
                response.statusCode(),
                response::body);

        assertTrue(
                response.headers()
                        .firstValue("Content-Type")
                        .orElse("")
                        .startsWith("application/json"));

        assertEquals(
                command.expectedState(),
                mapper.readTree(response.body())
                        .path("status")
                        .asText());

        assertStored(jdbc, command, response);

        return new ExecutedCommand(command, response);
    }

    private void assertReplay(
            JsonMapper mapper,
            HttpResponse<String> original,
            HttpResponse<String> replay) {

        assertEquals(
                original.statusCode(),
                replay.statusCode(),
                replay::body);

        assertEquals(
                mapper.readTree(original.body()),
                mapper.readTree(replay.body()),
                "Replay after restart must return the original body");

        assertEquals(
                original.headers().firstValue("Location"),
                replay.headers().firstValue("Location"),
                "Replay after restart must preserve Location");
    }

    private void assertStored(
            JdbcTemplate jdbc,
            Command command,
            HttpResponse<String> response) {

        assertEquals(
                1L,
                count(jdbc, """
                        SELECT COUNT(*)
                        FROM idempotency_records
                        WHERE actor_id = ?
                          AND operation = ?
                          AND idempotency_key = ?
                          AND state = 'COMPLETED'
                          AND completed_at IS NOT NULL
                          AND http_status = ?
                          AND response_body = CAST(? AS JSONB)
                        """,
                        command.actorId(),
                        command.operation(),
                        command.key(),
                        response.statusCode(),
                        response.body()));
    }

    private long count(
            JdbcTemplate jdbc,
            String sql,
            Object... args) {

        return jdbc.queryForObject(
                sql,
                Long.class,
                args);
    }

    private UUID userId(
            JdbcTemplate jdbc,
            String name) {

        return jdbc.queryForObject(
                """
                SELECT id
                FROM users
                WHERE display_name = ?
                """,
                UUID.class,
                name);
    }

    private long available(
            JdbcTemplate jdbc,
            UUID userId) {

        return count(jdbc, """
                SELECT a.balance
                FROM ledger_accounts a
                JOIN wallets w
                    ON w.id = a.wallet_id
                WHERE w.user_id = ?
                  AND a.type = 'USER_AVAILABLE'
                """,
                userId);
    }

    private List<String> persistedSnapshot(
            JdbcTemplate jdbc) {

        List<String> tables = List.of(
                "users",
                "wallets",
                "challenges",
                "confirmations",
                "ledger_accounts",
                "ledger_transactions",
                "ledger_entries",
                "idempotency_records");

        var snapshot =
                new ArrayList<String>(tables.size());

        for (String table : tables) {

            String sql = """
                    SELECT COALESCE(
                        jsonb_agg(
                            to_jsonb(r)
                            ORDER BY to_jsonb(r)
                        ),
                        '[]'::jsonb
                    )::text
                    FROM %s r
                    """.formatted(table);

            String rows = jdbc.queryForObject(
                    sql,
                    String.class);

            snapshot.add(table + ":" + rows);
        }

        return List.copyOf(snapshot);
    }

    private void assertFinalState(
            JdbcTemplate jdbc,
            UUID challengeId,
            UUID creatorId,
            UUID inviteeId) {

        assertEquals(
                "SETTLED",
                jdbc.queryForObject(
                        """
                        SELECT status
                        FROM challenges
                        WHERE id = ?
                        """,
                        String.class,
                        challengeId));

        assertEquals(
                2L,
                count(jdbc, "SELECT COUNT(*) FROM users"));

        assertEquals(
                2L,
                count(jdbc, "SELECT COUNT(*) FROM wallets"));

        assertEquals(
                1L,
                count(jdbc, "SELECT COUNT(*) FROM challenges"));

        assertEquals(
                2L,
                count(jdbc, "SELECT COUNT(*) FROM confirmations"));

        assertEquals(
                4L,
                count(jdbc, "SELECT COUNT(*) FROM idempotency_records"));

        assertEquals(
                0L,
                count(jdbc, """
                        SELECT COUNT(*)
                        FROM idempotency_records
                        WHERE state <> 'COMPLETED'
                        """));

        assertEquals(
                120L,
                available(jdbc, creatorId));

        assertEquals(
                80L,
                available(jdbc, inviteeId));

        assertEquals(
                2L,
                count(jdbc, """
                        SELECT COUNT(*)
                        FROM ledger_accounts
                        WHERE challenge_id = ?
                          AND type = 'CHALLENGE_ESCROW'
                          AND balance = 0
                        """,
                        challengeId));

        assertEquals(
                5L,
                count(jdbc, "SELECT COUNT(*) FROM ledger_accounts"));

        assertEquals(
                4L,
                count(jdbc, "SELECT COUNT(*) FROM ledger_transactions"));

        assertEquals(
                11L,
                count(jdbc, "SELECT COUNT(*) FROM ledger_entries"));

        assertEquals(
                2L,
                count(jdbc, """
                        SELECT COUNT(*)
                        FROM ledger_transactions
                        WHERE kind = 'INITIAL_GRANT'
                        """));

        assertEquals(
                1L,
                count(jdbc, """
                        SELECT COUNT(*)
                        FROM ledger_transactions
                        WHERE kind = 'RESERVE'
                          AND challenge_id = ?
                        """,
                        challengeId));

        assertEquals(
                1L,
                count(jdbc, """
                        SELECT COUNT(*)
                        FROM ledger_transactions
                        WHERE kind = 'SETTLE'
                          AND challenge_id = ?
                        """,
                        challengeId));

        assertLedgerIntegrity(jdbc);
    }

    private void assertLedgerIntegrity(JdbcTemplate jdbc) {

        assertEquals(
                0L,
                count(jdbc, """
                        SELECT COUNT(*)
                        FROM (
                            SELECT t.id
                            FROM ledger_transactions t
                            LEFT JOIN ledger_entries e
                                ON e.transaction_id = t.id
                            GROUP BY t.id
                            HAVING COUNT(e.id) < 2
                                OR COALESCE(SUM(e.delta), 0) <> 0
                        ) invalid_transactions
                        """),
                "Every ledger transaction must be balanced");

        assertEquals(
                0L,
                count(jdbc, """
                        SELECT COUNT(*)
                        FROM (
                            SELECT a.id
                            FROM ledger_accounts a
                            LEFT JOIN ledger_entries e
                                ON e.account_id = a.id
                            GROUP BY a.id, a.balance
                            HAVING a.balance
                                <> COALESCE(SUM(e.delta), 0)
                        ) invalid_accounts
                        """),
                "Materialized balances must match postings");

        assertEquals(
                0L,
                count(jdbc, """
                        SELECT COUNT(*)
                        FROM (
                            SELECT transaction_id, account_id
                            FROM ledger_entries
                            GROUP BY transaction_id, account_id
                            HAVING COUNT(*) > 1
                        ) duplicate_entries
                        """),
                "Duplicate account entries detected");

        assertEquals(
                0L,
                count(jdbc, """
                        SELECT COUNT(*)
                        FROM ledger_accounts
                        WHERE type <> 'SYSTEM_ISSUANCE'
                          AND balance < 0
                        """));

        assertEquals(
                200L,
                count(jdbc, """
                        SELECT COALESCE(SUM(balance), 0)::bigint
                        FROM ledger_accounts
                        WHERE type <> 'SYSTEM_ISSUANCE'
                        """));

        assertEquals(
                -200L,
                count(jdbc, """
                        SELECT balance
                        FROM ledger_accounts
                        WHERE type = 'SYSTEM_ISSUANCE'
                        """));

        assertEquals(
                0L,
                count(jdbc, """
                        SELECT COALESCE(SUM(balance), 0)::bigint
                        FROM ledger_accounts
                        """));
    }
}
