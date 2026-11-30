package dev.pacto.challenge;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ChallengeConcurrencyIntegrationTest {

    private static final String DATABASE = "pacto_challenge_concurrency_test";
    private static final String CREATE = "/api/challenges";
    private static final String CHALLENGE_LOCK =
            "SELECT id FROM challenges WHERE id = ? FOR UPDATE";
    private static final String ACCOUNT_LOCK =
            "SELECT id FROM ledger_accounts WHERE id = ? FOR UPDATE";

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
    void shouldSerializeConcurrentAcceptanceAndCancellation() throws Exception {
        UUID id = create(creatorId, inviteeId, 20, "create-1");

        var responses = race(CHALLENGE_LOCK, id,
                () -> accept(id, inviteeId, "accept-1"),
                () -> post(path(id, "cancel"), creatorId, "cancel-1", null));

        var accepted = responses.first();
        var cancelled = responses.second();
        assertOneSuccessAndOneConflict(accepted, cancelled);

        if (accepted.statusCode() == 200) {
            assertStatus(accepted, 200, "ACCEPTED");
            assertEquals("ACCEPTED", persistedStatus(id));
            assertStored(inviteeId, "ACCEPT_CHALLENGE", "accept-1", accepted);
            assertNoRecord(creatorId, "CANCEL_CHALLENGE", "cancel-1");
            assertBalances(80, 80, 40);
            assertFinancialCounts(1, 0);
            assertEquals(1L, count("""
                    SELECT COUNT(*) FROM ledger_transactions
                    WHERE challenge_id = ? AND kind = 'RESERVE'
                    """, id));
        } else {
            assertStatus(cancelled, 200, "CANCELLED");
            assertEquals("CANCELLED", persistedStatus(id));
            assertStored(creatorId, "CANCEL_CHALLENGE", "cancel-1", cancelled);
            assertNoRecord(inviteeId, "ACCEPT_CHALLENGE", "accept-1");
            assertBalances(100, 100, 0);
            assertFinancialCounts(0, 0);
        }

        assertEquals(1L, count("SELECT COUNT(*) FROM challenges"));
        assertEquals(0L, count("SELECT COUNT(*) FROM confirmations"));
        assertEquals(2L, count("SELECT COUNT(*) FROM idempotency_records"));
    }

    @Test
    void shouldSettleChallengeOnlyOnceWithConcurrentConfirmations() throws Exception {
        UUID id = create(creatorId, inviteeId, 20, "create-1");
        assertStatus(accept(id, inviteeId, "accept-1"), 200, "ACCEPTED");

        var responses = race(CHALLENGE_LOCK, id,
                () -> confirm(id, creatorId, creatorId, "confirm-1"),
                () -> confirm(id, inviteeId, creatorId, "confirm-2"));

        var first = responses.first();
        var second = responses.second();
        assertEquals(200, first.statusCode(), first::body);
        assertEquals(200, second.statusCode(), second::body);
        assertEquals(List.of("AWAITING_RESULT", "SETTLED"),
                List.of(responseStatus(first), responseStatus(second))
                        .stream().sorted().toList());
        assertStored(creatorId, "CONFIRM_RESULT", "confirm-1", first);
        assertStored(inviteeId, "CONFIRM_RESULT", "confirm-2", second);

        assertEquals("SETTLED", persistedStatus(id));
        assertEquals(2L, count("SELECT COUNT(*) FROM confirmations"));
        assertEquals(2L, count("""
                SELECT COUNT(DISTINCT participant_id) FROM confirmations
                WHERE challenge_id = ? AND winner_id = ?
                """, id, creatorId));
        assertEquals(4L, count("SELECT COUNT(*) FROM idempotency_records"));
        assertEquals(1L, count("""
                SELECT COUNT(*) FROM ledger_transactions
                WHERE challenge_id = ? AND kind = 'RESERVE'
                """, id));
        assertEquals(1L, count("""
                SELECT COUNT(*) FROM ledger_transactions
                WHERE challenge_id = ? AND kind = 'SETTLE'
                """, id));
        assertEquals(3L, count("""
                SELECT COUNT(*) FROM ledger_entries e
                JOIN ledger_transactions t ON t.id = e.transaction_id
                WHERE t.challenge_id = ? AND t.kind = 'SETTLE'
                """, id));
        assertBalances(120, 80, 0);
        assertFinancialCounts(1, 1);
    }

    @Test
    void shouldPreventConcurrentReservationsFromOverspendingSharedAccounts() throws Exception {
        UUID challengeA = create(creatorId, inviteeId, 70, "create-1");
        UUID challengeB = create(inviteeId, creatorId, 70, "create-2");

        // Gate the first account in the exact Java UUID order used by the locker.
        UUID firstAccount = List.of(availableAccountId(creatorId),
                availableAccountId(inviteeId)).stream().sorted().findFirst().orElseThrow();

        var responses = race(ACCOUNT_LOCK, firstAccount,
                () -> accept(challengeA, inviteeId, "accept-1"),
                () -> accept(challengeB, creatorId, "accept-2"));

        var first = responses.first();
        var second = responses.second();
        assertOneSuccessAndOneConflict(first, second);

        boolean aWon = first.statusCode() == 200;
        UUID winner = aWon ? challengeA : challengeB;
        UUID loser = aWon ? challengeB : challengeA;
        var success = aWon ? first : second;
        var rejection = aWon ? second : first;

        assertStatus(success, 200, "ACCEPTED");
        assertEquals("Insufficient available balance to accept challenge",
                jsonMapper.readTree(rejection.body()).path("detail").asText(), rejection::body);
        assertEquals("ACCEPTED", persistedStatus(winner));
        assertEquals("OPEN", persistedStatus(loser));
        assertStored(aWon ? inviteeId : creatorId, "ACCEPT_CHALLENGE",
                aWon ? "accept-1" : "accept-2", success);
        assertNoRecord(aWon ? creatorId : inviteeId, "ACCEPT_CHALLENGE",
                aWon ? "accept-2" : "accept-1");

        assertEquals(2L, count("SELECT COUNT(*) FROM challenges"));
        assertEquals(3L, count("SELECT COUNT(*) FROM idempotency_records"));
        assertEquals(0L, count("SELECT COUNT(*) FROM confirmations"));
        assertEquals(1L, count("""
                SELECT COUNT(*) FROM ledger_transactions
                WHERE challenge_id = ? AND kind = 'RESERVE'
                """, winner));
        assertEquals(4L, count("""
                SELECT COUNT(*) FROM ledger_entries e
                JOIN ledger_transactions t ON t.id = e.transaction_id
                WHERE t.challenge_id = ? AND t.kind = 'RESERVE'
                """, winner));
        assertEquals(2L, count("""
                SELECT COUNT(*) FROM ledger_accounts
                WHERE challenge_id = ? AND type = 'CHALLENGE_ESCROW' AND balance = 70
                """, winner));
        assertEquals(0L, count("""
                SELECT COUNT(*) FROM ledger_transactions WHERE challenge_id = ?
                """, loser));
        assertEquals(0L, count("""
                SELECT COUNT(*) FROM ledger_accounts WHERE challenge_id = ?
                """, loser));
        assertBalances(30, 30, 140);
        assertFinancialCounts(1, 0);
    }

    @Test
    void shouldReturn503WhenChallengeLockTimesOutAndAllowRetry() throws Exception {
        UUID id = create(creatorId, inviteeId, 20, "create-1");

        try (Connection gate = openConnection()) {
            gate.setAutoCommit(false);
            try {
                acquireGate(gate, CHALLENGE_LOCK, id);
                // Keep the gate locked until the real HTTP request times out.
                var blocked = accept(id, inviteeId, "accept-1");
                assertEquals(503, blocked.statusCode(), blocked::body);
                assertEquals("1", blocked.headers().firstValue("Retry-After").orElseThrow());
                assertEquals(503, jsonMapper.readTree(blocked.body()).path("status").asInt());
                assertNoRecord(inviteeId, "ACCEPT_CHALLENGE", "accept-1");
                assertEquals("OPEN", persistedStatus(id));
                assertBalances(100, 100, 0);
                assertFinancialCounts(0, 0);
            } finally {
                gate.rollback();
            }
        }

        var retry = accept(id, inviteeId, "accept-1");
        assertStatus(retry, 200, "ACCEPTED");
        assertStored(inviteeId, "ACCEPT_CHALLENGE", "accept-1", retry);
        assertEquals("ACCEPTED", persistedStatus(id));
        assertEquals(2L, count("SELECT COUNT(*) FROM idempotency_records"));
        assertBalances(80, 80, 40);
        assertFinancialCounts(1, 0);
    }

    private record RaceResult(HttpResponse<String> first, HttpResponse<String> second) {}

    private RaceResult race(String lockSql, UUID resourceId,
            Callable<HttpResponse<String>> first, Callable<HttpResponse<String>> second)
            throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);

        try {
            Future<HttpResponse<String>> firstFuture;
            Future<HttpResponse<String>> secondFuture;

            try (Connection gate = openConnection(); Connection observer = openConnection()) {
                gate.setAutoCommit(false);
                try {
                    acquireGate(gate, lockSql, resourceId);
                    int gatePid = backendPid(gate);
                    firstFuture = executor.submit(() -> awaitStart(ready, start, first));
                    secondFuture = executor.submit(() -> awaitStart(ready, start, second));
                    assertTrue(ready.await(5, TimeUnit.SECONDS), "HTTP workers did not become ready");
                    start.countDown();

                    // Require both server transactions to be in the gate's blocking
                    // chain before releasing it. One waiter may block the other.
                    awaitTwoBlockedTransactions(observer, gatePid, firstFuture, secondFuture);
                } finally {
                    gate.rollback();
                }
            }

            return new RaceResult(firstFuture.get(30, TimeUnit.SECONDS),
                    secondFuture.get(30, TimeUnit.SECONDS));
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(30, TimeUnit.SECONDS),
                    "HTTP workers did not terminate");
        }
    }

    private HttpResponse<String> awaitStart(CountDownLatch ready, CountDownLatch start,
            Callable<HttpResponse<String>> command) throws Exception {
        ready.countDown();
        assertTrue(start.await(5, TimeUnit.SECONDS), "HTTP start gate was not released");
        return command.call();
    }

    private void awaitTwoBlockedTransactions(Connection observer, int gatePid,
            Future<?> first, Future<?> second) throws Exception {
        // Observe through an independent autocommit connection so each poll is fresh.
        // Leave headroom before the application's five-second lock timeout.
        long deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos();
        try (var statement = observer.prepareStatement("""
                WITH RECURSIVE blocked(pid) AS (
                    SELECT CAST(? AS integer)
                    UNION
                    SELECT a.pid
                    FROM pg_stat_activity a
                    JOIN blocked b ON b.pid = ANY(pg_blocking_pids(a.pid))
                    WHERE a.datname = current_database()
                      AND a.pid <> pg_backend_pid()
                )
                SELECT COUNT(*) FROM blocked WHERE pid <> ?
                """)) {
            statement.setInt(1, gatePid);
            statement.setInt(2, gatePid);
            statement.setQueryTimeout(2);
            long observed = 0;
            do {
                assertFalse(first.isDone(), "First HTTP request completed before gate release");
                assertFalse(second.isDone(), "Second HTTP request completed before gate release");
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    observed = rows.getLong(1);
                }
                if (observed >= 2) {
                    return;
                }
                TimeUnit.MILLISECONDS.sleep(20);
            } while (System.nanoTime() < deadline);

            fail("Expected two PostgreSQL transactions blocked by gate " + gatePid
                    + "; observed " + observed);
        }
    }

    private Connection openConnection() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private void acquireGate(Connection connection, String sql, UUID id) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            statement.setObject(1, id);
            statement.setQueryTimeout(5);
            try (var rows = statement.executeQuery()) {
                assertTrue(rows.next(), "Gate resource not found: " + id);
                assertEquals(id, rows.getObject(1, UUID.class));
            }
        }
    }

    private int backendPid(Connection connection) throws SQLException {
        try (var statement = connection.createStatement();
                var rows = statement.executeQuery("SELECT pg_backend_pid()")) {
            assertTrue(rows.next());
            return rows.getInt(1);
        }
    }

    private UUID availableAccountId(UUID userId) {
        return jdbcTemplate.queryForObject("""
                SELECT a.id FROM ledger_accounts a JOIN wallets w ON w.id = a.wallet_id
                WHERE w.user_id = ? AND a.type = 'USER_AVAILABLE'
                """, UUID.class, userId);
    }

    private void assertOneSuccessAndOneConflict(HttpResponse<String> first,
            HttpResponse<String> second) {
        assertEquals(List.of(200, 409), List.of(first.statusCode(), second.statusCode())
                .stream().sorted().toList(), () -> "First: " + first.statusCode() + " "
                        + first.body() + "\nSecond: " + second.statusCode() + " " + second.body());
    }

    private void assertNoRecord(UUID actor, String operation, String key) {
        assertEquals(0L, count("""
                SELECT COUNT(*) FROM idempotency_records
                WHERE actor_id = ? AND operation = ? AND idempotency_key = ?
                """, actor, operation, key));
    }

    private String responseStatus(HttpResponse<String> response) {
        return jsonMapper.readTree(response.body()).path("status").asText();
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

    private HttpResponse<String> confirm(UUID id, UUID actor, UUID winner, String key)
            throws Exception {
        return post(path(id, "confirm"), actor, key, """
                {"winnerId":"%s"}
                """.formatted(winner));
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
        // All scenarios in this suite have at most one accepted challenge.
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
        assertEquals(0L, count("""
                SELECT COUNT(*) FROM (
                    SELECT t.id FROM ledger_transactions t
                    LEFT JOIN ledger_entries e ON e.transaction_id = t.id
                    GROUP BY t.id
                    HAVING COUNT(e.id) < 2 OR COALESCE(SUM(e.delta), 0) <> 0
                ) invalid_transactions
                """));
        assertEquals(0L, count("""
                SELECT COUNT(*) FROM (
                    SELECT a.id FROM ledger_accounts a
                    LEFT JOIN ledger_entries e ON e.account_id = a.id
                    GROUP BY a.id, a.balance
                    HAVING a.balance <> COALESCE(SUM(e.delta), 0)
                ) invalid_accounts
                """));
        assertEquals(0L, count("SELECT COUNT(*) FROM ledger_accounts WHERE type <> 'SYSTEM_ISSUANCE' AND balance < 0"));
        assertEquals(200L, count("SELECT COALESCE(SUM(balance), 0)::bigint FROM ledger_accounts WHERE type <> 'SYSTEM_ISSUANCE'"));
        assertEquals(-200L, count("SELECT balance FROM ledger_accounts WHERE type = 'SYSTEM_ISSUANCE'"));
        assertEquals(0L, count("SELECT COALESCE(SUM(balance), 0)::bigint FROM ledger_accounts"));
    }

}
