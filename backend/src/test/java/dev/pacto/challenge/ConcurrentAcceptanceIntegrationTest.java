package dev.pacto.challenge;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import dev.pacto.demo.DemoDataService;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.hikari.maximum-pool-size=24",
                "spring.datasource.hikari.minimum-idle=20"
        })
class ConcurrentAcceptanceIntegrationTest {

    private static final String DATABASE = "pacto_concurrent_acceptance_test";
    private static final String CREATE = "/api/challenges";
    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:17").withDatabaseName(DATABASE);

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DemoDataService demoDataService;

    @Autowired
    private JsonMapper jsonMapper;

    private final HttpClient client = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private UUID creatorId;
    private UUID inviteeId;

    @BeforeEach
    void setUp() {
        assertEquals(DATABASE, jdbcTemplate.queryForObject(
                "SELECT current_database()", String.class));

        // Reset only the isolated Testcontainers database.
        jdbcTemplate.execute("""
                TRUNCATE TABLE idempotency_records, confirmations,
                    ledger_entries, ledger_transactions, ledger_accounts,
                    challenges, wallets, users
                """);

        demoDataService.initialize();
        creatorId = userId("Bruno");
        inviteeId = userId("Lucas");
        assertBalances(100, 100, 0);
        assertFinancialCounts(0, 0);
    }

    @AfterEach
    void closeClient() {
        client.close();
    }


    @Test
    void shouldPreventOverspendingWithTwentyConcurrentChallenges()
            throws Exception {

        int requests = 20;
        long stake = 20L;
        int expectedSuccesses = 5;
        int expectedConflicts = 15;

        record AcceptanceAttempt(
                UUID challengeId,
                UUID actorId,
                String key) {
        }

        var attempts =
                new ArrayList<AcceptanceAttempt>(requests);

        var commands =
                new ArrayList<Callable<HttpResponse<String>>>(requests);

        var keys = new ArrayList<String>(requests);

        for (int i = 0; i < requests; i++) {

            UUID creator = i % 2 == 0
                    ? creatorId
                    : inviteeId;

            UUID invitee = i % 2 == 0
                    ? inviteeId
                    : creatorId;

            UUID challengeId = create(
                    creator,
                    invitee,
                    stake,
                    "create-" + i);

            String key = "accept-" + i;

            attempts.add(
                    new AcceptanceAttempt(
                            challengeId,
                            invitee,
                            key));

            keys.add(key);

            commands.add(() ->
                    accept(challengeId, invitee, key));
        }

        assertEquals(
                requests,
                count("SELECT COUNT(*) FROM challenges"));

        assertEquals(
                requests,
                count("""
                        SELECT COUNT(*)
                        FROM challenges
                        WHERE status = 'OPEN'
                        """));

        assertBalances(100, 100, 0);

        assertFinancialCounts(0, 0);

        UUID firstAccount = List.of(
                        availableAccountId(creatorId),
                        availableAccountId(inviteeId))
                .stream()
                .sorted()
                .findFirst()
                .orElseThrow();

        var race = new ConcurrentHttpRace(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword(),
                DATABASE);

        var result = race.run(
                ConcurrentHttpRace.GateResource.ACCOUNT,
                firstAccount,
                commands);

        assertEquals(requests, result.responses().size());

        assertTrue(
                result.blockedTransactions() >= requests,
                "All requests must contend in PostgreSQL before gate release");

        var responses = result.responses();

        long successes = responses.stream()
                .filter(response -> response.statusCode() == 200)
                .count();

        long conflicts = responses.stream()
                .filter(response -> response.statusCode() == 409)
                .count();

        assertEquals(
                expectedSuccesses,
                successes,
                () -> describeResponses(keys, responses));

        assertEquals(
                expectedConflicts,
                conflicts,
                () -> describeResponses(keys, responses));

        for (int i = 0; i < requests; i++) {

            var attempt = attempts.get(i);
            var response = responses.get(i);

            if (response.statusCode() == 200) {

                assertStatus(response, 200, "ACCEPTED");

                assertEquals(
                        attempt.challengeId().toString(),
                        jsonMapper.readTree(response.body())
                                .path("id")
                                .asText());

                assertEquals(
                        "ACCEPTED",
                        persistedStatus(attempt.challengeId()));

                assertStored(
                        attempt.actorId(),
                        "ACCEPT_CHALLENGE",
                        attempt.key(),
                        response);

                assertReservation(
                        attempt.challengeId(),
                        stake);

            } else {

                assertEquals(
                        409,
                        response.statusCode(),
                        response::body);

                var problem = jsonMapper.readTree(
                        response.body());

                assertEquals(
                        409,
                        problem.path("status").asInt());

                assertEquals(
                        "Insufficient available balance to accept challenge",
                        problem.path("detail").asText(),
                        response::body);

                assertEquals(
                        "OPEN",
                        persistedStatus(attempt.challengeId()));

                assertNoRecord(
                        attempt.actorId(),
                        "ACCEPT_CHALLENGE",
                        attempt.key());

                assertNoFinancialEffects(
                        attempt.challengeId());
            }
        }

        assertEquals(
                requests,
                count("SELECT COUNT(*) FROM challenges"));

        assertEquals(
                expectedSuccesses,
                count("""
                        SELECT COUNT(*)
                        FROM challenges
                        WHERE status = 'ACCEPTED'
                        """));

        assertEquals(
                expectedConflicts,
                count("""
                        SELECT COUNT(*)
                        FROM challenges
                        WHERE status = 'OPEN'
                        """));

        assertEquals(
                0L,
                count("SELECT COUNT(*) FROM confirmations"));

        assertEquals(
                requests + expectedSuccesses,
                count("SELECT COUNT(*) FROM idempotency_records"));

        assertEquals(
                requests,
                count("""
                        SELECT COUNT(*)
                        FROM idempotency_records
                        WHERE operation = 'CREATE_CHALLENGE'
                        AND state = 'COMPLETED'
                        """));

        assertEquals(
                expectedSuccesses,
                count("""
                        SELECT COUNT(*)
                        FROM idempotency_records
                        WHERE operation = 'ACCEPT_CHALLENGE'
                        AND state = 'COMPLETED'
                        """));

        assertEquals(
                0L,
                count("""
                        SELECT COUNT(*)
                        FROM idempotency_records
                        WHERE state = 'IN_PROGRESS'
                        """));

        assertBalances(0, 0, 200);

        assertFinancialCounts(5, 0);

        assertEquals(
                10L,
                count("""
                        SELECT COUNT(*)
                        FROM ledger_accounts
                        WHERE type = 'CHALLENGE_ESCROW'
                        """));

        assertEquals(
                20L,
                count("""
                        SELECT COUNT(*)
                        FROM ledger_entries e
                        JOIN ledger_transactions t
                            ON t.id = e.transaction_id
                        WHERE t.kind = 'RESERVE'
                        """));
    }

    private UUID availableAccountId(UUID userId) {

        return jdbcTemplate.queryForObject("""
                SELECT a.id
                FROM ledger_accounts a
                JOIN wallets w ON w.id = a.wallet_id
                WHERE w.user_id = ?
                AND a.type = 'USER_AVAILABLE'
                """,
                UUID.class,
                userId);
    }

    private void assertNoFinancialEffects(UUID challengeId) {

        assertEquals(
                0L,
                count("""
                        SELECT COUNT(*)
                        FROM ledger_transactions
                        WHERE challenge_id = ?
                        """,
                        challengeId));

        assertEquals(
                0L,
                count("""
                        SELECT COUNT(*)
                        FROM ledger_accounts
                        WHERE challenge_id = ?
                        """,
                        challengeId));

        assertEquals(
                0L,
                count("""
                        SELECT COUNT(*)
                        FROM ledger_entries e
                        JOIN ledger_transactions t
                            ON t.id = e.transaction_id
                        WHERE t.challenge_id = ?
                        """,
                        challengeId));
    }

    @Test
    void shouldReplayConcurrentAcceptancesWithSameIdempotencyKey()
            throws Exception {

        int requests = 20;

        String key = "accept-shared-key";

        UUID challengeId = create(
                creatorId,
                inviteeId,
                20,
                "create-1");

        var commands =
                new ArrayList<Callable<HttpResponse<String>>>(requests);

        for (int i = 0; i < requests; i++) {

            commands.add(() ->
                    accept(challengeId, inviteeId, key));
        }

        var race = new ConcurrentHttpRace(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword(),
                DATABASE);

        var result = race.run(
                ConcurrentHttpRace.GateResource.CHALLENGE,
                challengeId,
                commands);

        assertEquals(requests, result.responses().size());

        assertTrue(
                result.blockedTransactions() >= requests,
                "All requests must contend in PostgreSQL before gate release");

        var responses = result.responses();

        long successes = responses.stream()
                .filter(response -> response.statusCode() == 200)
                .count();

        assertEquals(
                requests,
                successes,
                () -> describeResponses(
                        java.util.Collections.nCopies(requests, key),
                        responses));

        var referenceResponse = responses.getFirst();

        assertStatus(referenceResponse, 200, "ACCEPTED");

        var referenceBody =
                jsonMapper.readTree(referenceResponse.body());

        assertEquals(
                challengeId.toString(),
                referenceBody.path("id").asText());

        for (var response : responses) {

            assertStatus(response, 200, "ACCEPTED");

            var responseBody =
                    jsonMapper.readTree(response.body());

            assertEquals(
                    referenceBody,
                    responseBody,
                    "All requests must return equivalent historical responses");

            assertStored(
                    inviteeId,
                    "ACCEPT_CHALLENGE",
                    key,
                    response);
        }

        assertEquals(
                "ACCEPTED",
                persistedStatus(challengeId));

        assertEquals(
                1L,
                count("SELECT COUNT(*) FROM challenges"));

        assertEquals(
                0L,
                count("SELECT COUNT(*) FROM confirmations"));

        assertEquals(
                2L,
                count("SELECT COUNT(*) FROM idempotency_records"));

        assertEquals(
                1L,
                count("""
                        SELECT COUNT(*)
                        FROM idempotency_records
                        WHERE operation = 'ACCEPT_CHALLENGE'
                        AND state = 'COMPLETED'
                        """));

        assertEquals(
                0L,
                count("""
                        SELECT COUNT(*)
                        FROM idempotency_records
                        WHERE state = 'IN_PROGRESS'
                        """));

        assertBalances(80, 80, 40);

        assertFinancialCounts(1, 0);

        assertReservation(challengeId, 20);
    }

    @ParameterizedTest(name = "{0} concurrent accepts with distinct keys")
    @ValueSource(ints = {10, 20})
    void shouldReserveOnlyOnceWithDistinctIdempotencyKeys(int requests) throws Exception {
        UUID challengeId = create(creatorId, inviteeId, 20, "create-1");

        var commands = new ArrayList<Callable<HttpResponse<String>>>(requests);
        var keys = new ArrayList<String>(requests);
        for (int i = 0; i < requests; i++) {
            String key = "accept-" + i;
            keys.add(key);
            commands.add(() -> accept(challengeId, inviteeId, key));
        }

        var race = new ConcurrentHttpRace(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword(), DATABASE);

        var result = race.run(ConcurrentHttpRace.GateResource.CHALLENGE,
                challengeId, commands);

        assertEquals(requests, result.responses().size());
        assertTrue(result.blockedTransactions() >= requests,
                "All requests must contend in PostgreSQL before gate release");

        var responses = result.responses();
        long successes = responses.stream().filter(r -> r.statusCode() == 200).count();
        long conflicts = responses.stream().filter(r -> r.statusCode() == 409).count();

        assertEquals(1L, successes, () -> describeResponses(keys, responses));
        assertEquals(requests - 1L, conflicts, () -> describeResponses(keys, responses));

        // Responses are collected in command submission order, not completion order.
        for (int i = 0; i < requests; i++) {
            var response = responses.get(i);
            String key = keys.get(i);
            if (response.statusCode() == 200) {
                assertStatus(response, 200, "ACCEPTED");
                assertEquals(challengeId.toString(),
                        jsonMapper.readTree(response.body()).path("id").asText());
                assertStored(inviteeId, "ACCEPT_CHALLENGE", key, response);
            } else {
                assertEquals(409, response.statusCode(), response::body);
                assertEquals(409, jsonMapper.readTree(response.body()).path("status").asInt());
                assertNoRecord(inviteeId, "ACCEPT_CHALLENGE", key);
            }
        }

        assertEquals("ACCEPTED", persistedStatus(challengeId));
        assertEquals(1L, count("SELECT COUNT(*) FROM challenges"));
        assertEquals(0L, count("SELECT COUNT(*) FROM confirmations"));
        assertEquals(2L, count("SELECT COUNT(*) FROM idempotency_records"));
        assertEquals(1L, count("""
                SELECT COUNT(*) FROM idempotency_records
                WHERE operation = 'ACCEPT_CHALLENGE' AND state = 'COMPLETED'
                """));
        assertBalances(80, 80, 40);
        assertFinancialCounts(1, 0);
        assertReservation(challengeId, 20);
    }

    private String describeResponses(List<String> keys, List<HttpResponse<String>> responses) {
        var description = new StringBuilder();
        for (int i = 0; i < responses.size(); i++) {
            var response = responses.get(i);
            description.append(keys.get(i)).append(": ")
                    .append(response.statusCode()).append(" ")
                    .append(response.body()).append(System.lineSeparator());
        }
        return description.toString();
    }

    private void assertReservation(UUID challengeId, long stake) {
        assertEquals(1L, count("""
                SELECT COUNT(*) FROM ledger_transactions
                WHERE challenge_id = ? AND kind = 'RESERVE'
                """, challengeId));
        assertEquals(4L, count("""
                SELECT COUNT(*) FROM ledger_entries e
                JOIN ledger_transactions t ON t.id = e.transaction_id
                WHERE t.challenge_id = ? AND t.kind = 'RESERVE'
                """, challengeId));
        assertEquals(2L, count("""
                SELECT COUNT(*) FROM ledger_accounts
                WHERE challenge_id = ? AND type = 'CHALLENGE_ESCROW' AND balance = ?
                """, challengeId, stake));

        // Independently verify both participants' debit and escrow credit.
        for (UUID userId : List.of(creatorId, inviteeId)) {
            assertEquals(1L, count("""
                    SELECT COUNT(*) FROM ledger_entries e
                    JOIN ledger_transactions t ON t.id = e.transaction_id
                    JOIN ledger_accounts a ON a.id = e.account_id
                    JOIN wallets w ON w.id = a.wallet_id
                    WHERE t.challenge_id = ? AND t.kind = 'RESERVE'
                      AND w.user_id = ? AND a.type = 'USER_AVAILABLE'
                      AND e.delta = ?
                    """, challengeId, userId, -stake));
            assertEquals(1L, count("""
                    SELECT COUNT(*) FROM ledger_entries e
                    JOIN ledger_transactions t ON t.id = e.transaction_id
                    JOIN ledger_accounts a ON a.id = e.account_id
                    JOIN wallets w ON w.id = a.wallet_id
                    WHERE t.challenge_id = ? AND t.kind = 'RESERVE'
                      AND w.user_id = ? AND a.type = 'CHALLENGE_ESCROW'
                      AND a.challenge_id = ? AND e.delta = ?
                    """, challengeId, userId, challengeId, stake));
        }
    }

    private void assertNoRecord(UUID actor, String operation, String key) {
        assertEquals(0L, count("""
                SELECT COUNT(*) FROM idempotency_records
                WHERE actor_id = ? AND operation = ? AND idempotency_key = ?
                """, actor, operation, key));
    }

    private UUID create(UUID creator, UUID invitee, long stake, String key) throws Exception {
        var response = post(CREATE, creator, key, """
                {"inviteeId":"%s","title":"Football","description":"Description",
                 "stakePerParticipant":%d}
                """.formatted(invitee, stake));
        assertStatus(response, 201, "OPEN");
        UUID id = UUID.fromString(jsonMapper.readTree(response.body()).path("id").asText());
        assertEquals(CREATE + "/" + id, response.headers().firstValue("Location").orElseThrow());
        return id;
    }

    private String path(UUID id, String action) {
        return CREATE + "/" + id + "/" + action;
    }

    private HttpResponse<String> accept(UUID id, UUID actor, String key) throws Exception {
        return post(path(id, "accept"), actor, key, null);
    }

    private HttpResponse<String> post(String path, UUID actor, String key, String body)
            throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(25))
                .header("X-Actor-Id", actor.toString())
                .header("Idempotency-Key", key);
        if (body == null) {
            builder.POST(HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body));
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private void assertStatus(HttpResponse<String> response, int status, String state) {
        assertEquals(status, response.statusCode(), response::body);
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("application/json"));
        assertEquals(state, jsonMapper.readTree(response.body()).path("status").asText());
    }

    private void assertStored(UUID actor, String operation, String key, HttpResponse<String> response) {
        assertEquals(1L, count("""
                SELECT COUNT(*) FROM idempotency_records
                WHERE actor_id = ? AND operation = ? AND idempotency_key = ?
                  AND state = 'COMPLETED' AND completed_at IS NOT NULL
                  AND http_status = ? AND response_body = CAST(? AS JSONB)
                """, actor, operation, key, response.statusCode(), response.body()));
    }

    private UUID userId(String name) {
        return jdbcTemplate.queryForObject("SELECT id FROM users WHERE display_name = ?", UUID.class, name);
    }

    private String persistedStatus(UUID id) {
        return jdbcTemplate.queryForObject("SELECT status FROM challenges WHERE id = ?", String.class, id);
    }

    private long count(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, Long.class, args);
    }

    private long available(UUID userId) {
        return count("""
                SELECT a.balance FROM ledger_accounts a JOIN wallets w ON w.id = a.wallet_id
                WHERE w.user_id = ? AND a.type = 'USER_AVAILABLE'
                """, userId);
    }

    private long reserved(UUID userId) {
        return count("""
                SELECT COALESCE(SUM(a.balance), 0)::bigint
                FROM ledger_accounts a JOIN wallets w ON w.id = a.wallet_id
                WHERE w.user_id = ? AND a.type = 'CHALLENGE_ESCROW'
                """, userId);
    }

    private void assertBalances(long creator, long invitee, long escrow) {
        assertEquals(creator, available(creatorId));
        assertEquals(invitee, available(inviteeId));
        assertEquals(escrow, count("SELECT COALESCE(SUM(balance), 0)::bigint FROM ledger_accounts WHERE type = 'CHALLENGE_ESCROW'"));
        assertEquals(escrow / 2, reserved(creatorId));
        assertEquals(escrow / 2, reserved(inviteeId));
        assertEquals(200L, creator + invitee + escrow);
        assertLedgerIntegrity();
    }

    private void assertFinancialCounts(long reserves, long settlements) {
        assertEquals(reserves, count("SELECT COUNT(*) FROM ledger_transactions WHERE kind = 'RESERVE'"));
        assertEquals(settlements, count("SELECT COUNT(*) FROM ledger_transactions WHERE kind = 'SETTLE'"));
        assertEquals(3L + 2L * reserves, count("SELECT COUNT(*) FROM ledger_accounts"));
        assertEquals(2L + reserves + settlements, count("SELECT COUNT(*) FROM ledger_transactions"));
        assertEquals(4L + 4L * reserves + 3L * settlements, count("SELECT COUNT(*) FROM ledger_entries"));
        assertEquals(0L, count("SELECT COUNT(*) FROM idempotency_records WHERE state <> 'COMPLETED'"));
    }

   
    private void assertLedgerIntegrity() {

        assertEquals(
                0L,
                count("""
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
                count("""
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
                "Materialized balances must match ledger entries");

        assertEquals(
                0L,
                count("""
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
                count("""
                        SELECT COUNT(*)
                        FROM ledger_accounts
                        WHERE type <> 'SYSTEM_ISSUANCE'
                        AND balance < 0
                        """),
                "Negative user or escrow balance detected");

        assertEquals(
                200L,
                count("""
                        SELECT COALESCE(SUM(balance), 0)::bigint
                        FROM ledger_accounts
                        WHERE type <> 'SYSTEM_ISSUANCE'
                        """),
                "Participant credits must be conserved");

        assertEquals(
                -200L,
                count("""
                        SELECT balance
                        FROM ledger_accounts
                        WHERE type = 'SYSTEM_ISSUANCE'
                        """),
                "Unexpected system issuance balance");

        assertEquals(
                0L,
                count("""
                        SELECT COALESCE(SUM(balance), 0)::bigint
                        FROM ledger_accounts
                        """),
                "The complete ledger must balance to zero");

        assertInitialGrantIntegrity();
    }


    private void assertInitialGrantIntegrity() {

        assertEquals(
                2L,
                count("""
                        SELECT COUNT(*)
                        FROM ledger_transactions
                        WHERE kind = 'INITIAL_GRANT'
                        """),
                "Exactly two initial grants must exist");

        assertEquals(
                0L,
                count("""
                        SELECT COUNT(*)
                        FROM (
                            SELECT t.id
                            FROM ledger_transactions t
                            LEFT JOIN ledger_entries e
                                ON e.transaction_id = t.id
                            LEFT JOIN ledger_accounts a
                                ON a.id = e.account_id
                            WHERE t.kind = 'INITIAL_GRANT'
                            GROUP BY t.id
                            HAVING COUNT(e.id) <> 2
                                OR COUNT(e.id) FILTER (
                                    WHERE a.type = 'SYSTEM_ISSUANCE'
                                    AND e.delta = -100
                                ) <> 1
                                OR COUNT(e.id) FILTER (
                                    WHERE a.type = 'USER_AVAILABLE'
                                    AND e.delta = 100
                                ) <> 1
                        ) invalid_grants
                        """),
                "Invalid initial grant postings detected");

        for (UUID userId : List.of(creatorId, inviteeId)) {

            assertEquals(
                    1L,
                    count("""
                            SELECT COUNT(*)
                            FROM ledger_entries e
                            JOIN ledger_transactions t
                                ON t.id = e.transaction_id
                            JOIN ledger_accounts a
                                ON a.id = e.account_id
                            JOIN wallets w
                                ON w.id = a.wallet_id
                            WHERE t.kind = 'INITIAL_GRANT'
                            AND a.type = 'USER_AVAILABLE'
                            AND w.user_id = ?
                            AND e.delta = 100
                            """,
                            userId),
                    "Each participant must receive exactly one initial grant: "
                            + userId);
        }
    }
}
