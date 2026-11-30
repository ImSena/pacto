package dev.pacto.ledger;

import dev.pacto.challenge.ChallengeService;
import dev.pacto.challenge.repository.ChallengeRepository;
import dev.pacto.demo.DemoDataService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class PessimisticLockingIntegrationTest {

    private static final String DATABASE = "pacto_pessimistic_locking_test";

    private static final String CHALLENGE_NOWAIT = """
            SELECT id FROM challenges WHERE id = ? FOR UPDATE NOWAIT
            """;

    private static final String ACCOUNT_NOWAIT = """
            SELECT id FROM ledger_accounts WHERE id = ? FOR UPDATE NOWAIT
            """;

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:17")
                    .withDatabaseName(DATABASE);

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private DemoDataService demoDataService;

    @Autowired
    private ChallengeService challengeService;

    @Autowired
    private ChallengeRepository challengeRepository;

    @Autowired
    private LedgerAccountLocker accountLocker;

    @PersistenceContext
    private EntityManager entityManager;

    private UUID creatorId;
    private UUID inviteeId;
    private UUID creatorAvailableId;
    private UUID inviteeAvailableId;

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
        creatorAvailableId = availableAccountId(creatorId);
        inviteeAvailableId = availableAccountId(inviteeId);

        assertFinancialState(100, 100, 0, 0);
    }

    @Test
    void shouldRequireActiveTransactionForAccountLocking() {
        assertThrows(IllegalTransactionStateException.class,
                () -> accountLocker.lockAccounts(List.of(creatorAvailableId)));
    }

    @Test
    void shouldAcquireRealPessimisticChallengeLock() {
        UUID challengeId = createChallenge();

        transaction().executeWithoutResult(status -> {
            assertTrue(challengeRepository.findByIdForUpdate(challengeId).isPresent());

            assertLocked(CHALLENGE_NOWAIT, challengeId);
        });

        assertCanLock(CHALLENGE_NOWAIT, challengeId);
        assertEquals("OPEN", persistedStatus(challengeId));
        assertFinancialState(100, 100, 0, 0);
    }

    @Test
    void shouldAcquireRealPessimisticAccountLocks() {
        transaction().executeWithoutResult(status -> {
            var accounts = accountLocker.lockAccounts(
                    List.of(inviteeAvailableId, creatorAvailableId));

            assertEquals(2, accounts.size());
            assertEquals(100L, accounts.get(creatorAvailableId).getBalance());
            assertEquals(100L, accounts.get(inviteeAvailableId).getBalance());

            assertLocked(ACCOUNT_NOWAIT, creatorAvailableId);
            assertLocked(ACCOUNT_NOWAIT, inviteeAvailableId);
        });

        assertCanLock(ACCOUNT_NOWAIT, creatorAvailableId);
        assertCanLock(ACCOUNT_NOWAIT, inviteeAvailableId);
        assertFinancialState(100, 100, 0, 0);
    }

    @Test
    void shouldReleaseAccountLocksAfterRollback() {
        UUID challengeId = createChallenge();

        transaction().executeWithoutResult(status -> {
            challengeService.accept(challengeId, inviteeId);

            // Force the pending JPA changes to reach PostgreSQL.
            entityManager.flush();

            assertEquals(80L, accountBalance(creatorAvailableId));
            assertEquals(80L, accountBalance(inviteeAvailableId));
            assertEquals("ACCEPTED", persistedStatus(challengeId));
            assertEquals(1L, count("""
                    SELECT COUNT(*) FROM ledger_transactions
                    WHERE kind = 'RESERVE' AND challenge_id = ?
                    """, challengeId));

            assertLocked(ACCOUNT_NOWAIT, creatorAvailableId);
            assertLocked(ACCOUNT_NOWAIT, inviteeAvailableId);
            assertLocked(CHALLENGE_NOWAIT, challengeId);

            status.setRollbackOnly();
        });

        assertCanLock(ACCOUNT_NOWAIT, creatorAvailableId);
        assertCanLock(ACCOUNT_NOWAIT, inviteeAvailableId);
        assertCanLock(CHALLENGE_NOWAIT, challengeId);

        assertEquals("OPEN", persistedStatus(challengeId));
        assertFinancialState(100, 100, 0, 0);
    }

    @Test
    void shouldReadUpdatedBalanceAfterWaitingForAccountLock() {
        UUID challengeId = createChallenge();
        CompletableFuture<Integer> readerPid = new CompletableFuture<>();
        ExecutorService executor = Executors.newSingleThreadExecutor();

        try {
            // The writer holds its transaction open until the reader is
            // demonstrably blocked by it in PostgreSQL.
            Future<Long> reader = transaction().execute(status -> {
                int writerPid = backendPid();

                challengeService.accept(challengeId, inviteeId);
                entityManager.flush();

                assertEquals(80L, accountBalance(creatorAvailableId));

                Future<Long> result = executor.submit(() ->
                        transaction().execute(readerStatus -> {
                            jdbcTemplate.execute("SET LOCAL lock_timeout = '15s'");
                            jdbcTemplate.execute("SET LOCAL statement_timeout = '20s'");

                            readerPid.complete(backendPid());

                            // No LedgerAccount entity is loaded in this
                            // transaction before the pessimistic lock.
                            return accountLocker.lockAccounts(List.of(creatorAvailableId))
                                    .get(creatorAvailableId)
                                    .getBalance();
                        }));

                int waitingPid = await(readerPid, 5);
                assertNotEquals(writerPid, waitingPid);

                awaitBlockedBy(waitingPid, writerPid, Duration.ofSeconds(5));
                assertFalse(result.isDone(), "Reader must still be waiting for the writer");

                // TransactionTemplate commits the writer after this return.
                return result;
            });

            assertNotNull(reader);
            assertEquals(80L, await(reader, 25).longValue());
            assertEquals("ACCEPTED", persistedStatus(challengeId));
            assertFinancialState(80, 80, 40, 1);
        } finally {
            executor.shutdownNow();
            try {
                assertTrue(executor.awaitTermination(25, TimeUnit.SECONDS),
                        "Reader executor did not terminate");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while stopping reader executor", exception);
            }
        }
    }

    private TransactionTemplate transaction() {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        template.setTimeout(30);
        return template;
    }

    private UUID createChallenge() {
        return challengeService.create(
                creatorId, inviteeId, "Locking test", "PCT-016", 20L).getId();
    }

    private int backendPid() {
        return jdbcTemplate.queryForObject("SELECT pg_backend_pid()", Integer.class);
    }

    private void awaitBlockedBy(int waitingPid, int blockingPid, Duration timeout) {
        long startedAt = System.nanoTime();

        while (System.nanoTime() - startedAt < timeout.toNanos()) {
            Boolean blocked = jdbcTemplate.queryForObject(
                    "SELECT ? = ANY(pg_blocking_pids(?))",
                    Boolean.class, blockingPid, waitingPid);

            if (Boolean.TRUE.equals(blocked)) {
                return;
            }

            try {
                TimeUnit.MILLISECONDS.sleep(20);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while observing PostgreSQL locks", exception);
            }
        }

        fail("PostgreSQL backend " + waitingPid
                + " was not observed waiting for backend " + blockingPid);
    }

    private static <T> T await(Future<T> future, long seconds) {
        try {
            return future.get(seconds, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting for concurrent transaction", exception);
        } catch (ExecutionException exception) {
            throw new AssertionError("Concurrent transaction failed", exception.getCause());
        } catch (TimeoutException exception) {
            throw new AssertionError("Concurrent transaction exceeded its wait deadline", exception);
        }
    }

    private void assertLocked(String sql, UUID id) {
        SQLException exception = assertThrows(SQLException.class,
                () -> acquireNowait(sql, id));

        assertEquals("55P03", exception.getSQLState(), exception::getMessage);
    }

    private void assertCanLock(String sql, UUID id) {
        assertDoesNotThrow(() -> acquireNowait(sql, id));
    }

    private void acquireNowait(String sql, UUID id) throws SQLException {
        // A direct JDBC connection is independent of Spring's thread-bound
        // connection, even when called from inside a writer transaction.
        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            connection.setAutoCommit(false);
            try {
                try (var settings = connection.createStatement()) {
                    settings.execute("SET LOCAL statement_timeout = '3s'");
                }
                try (var statement = connection.prepareStatement(sql)) {
                    statement.setObject(1, id);
                    try (var rows = statement.executeQuery()) {
                        assertTrue(rows.next(), "Expected existing row: " + id);
                        assertEquals(id, rows.getObject(1, UUID.class));
                        assertFalse(rows.next());
                    }
                }
            } finally {
                // A failed NOWAIT statement aborts its transaction. Always
                // roll it back before closing this independent connection.
                connection.rollback();
            }
        }
    }

    private UUID userId(String displayName) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE display_name = ?", UUID.class, displayName);
    }

    private UUID availableAccountId(UUID userId) {
        return jdbcTemplate.queryForObject("""
                SELECT a.id FROM ledger_accounts a
                JOIN wallets w ON w.id = a.wallet_id
                WHERE w.user_id = ? AND a.type = 'USER_AVAILABLE'
                """, UUID.class, userId);
    }

    private long accountBalance(UUID accountId) {
        return count("SELECT balance FROM ledger_accounts WHERE id = ?", accountId);
    }

    private String persistedStatus(UUID challengeId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM challenges WHERE id = ?", String.class, challengeId);
    }

    private long count(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, Long.class, args);
    }

    private void assertFinancialState(long creator, long invitee, long escrow, long reserves) {
        assertEquals(creator, accountBalance(creatorAvailableId));
        assertEquals(invitee, accountBalance(inviteeAvailableId));
        assertEquals(escrow, count("""
                SELECT COALESCE(SUM(balance), 0)::bigint FROM ledger_accounts
                WHERE type = 'CHALLENGE_ESCROW'
                """));
        assertEquals(reserves, count("SELECT COUNT(*) FROM ledger_transactions WHERE kind = 'RESERVE'"));
        assertEquals(0L, count("SELECT COUNT(*) FROM ledger_transactions WHERE kind = 'SETTLE'"));
        assertEquals(3L + 2L * reserves, count("SELECT COUNT(*) FROM ledger_accounts"));
        assertEquals(2L + reserves, count("SELECT COUNT(*) FROM ledger_transactions"));
        assertEquals(4L + 4L * reserves, count("SELECT COUNT(*) FROM ledger_entries"));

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
        assertEquals(0L, count("""
                SELECT COUNT(*) FROM ledger_accounts
                WHERE type <> 'SYSTEM_ISSUANCE' AND balance < 0
                """));
        assertEquals(200L, count("""
                SELECT COALESCE(SUM(balance), 0)::bigint FROM ledger_accounts
                WHERE type <> 'SYSTEM_ISSUANCE'
                """));
        assertEquals(-200L, count("SELECT balance FROM ledger_accounts WHERE type = 'SYSTEM_ISSUANCE'"));
        assertEquals(0L, count("SELECT COALESCE(SUM(balance), 0)::bigint FROM ledger_accounts"));
    }
}
