package dev.pacto.challenge;

import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

final class ConcurrentHttpRace {

    private static final Duration READY_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration START_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration BLOCKING_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration RESPONSE_TIMEOUT = Duration.ofSeconds(30);

    enum GateResource {
        CHALLENGE("SELECT id FROM challenges WHERE id = ? FOR UPDATE"),
        ACCOUNT("SELECT id FROM ledger_accounts WHERE id = ? FOR UPDATE");

        private final String sql;

        GateResource(String sql) {
            this.sql = sql;
        }
    }

    record RaceResult(
            List<HttpResponse<String>> responses,
            long blockedTransactions) {

        RaceResult {
            responses = List.copyOf(responses);
        }
    }

    private final String jdbcUrl;
    private final String username;
    private final String password;
    private final String expectedDatabase;

    ConcurrentHttpRace(String jdbcUrl, String username, String password,
            String expectedDatabase) {
        this.jdbcUrl = Objects.requireNonNull(jdbcUrl);
        this.username = Objects.requireNonNull(username);
        this.password = Objects.requireNonNull(password);
        this.expectedDatabase = Objects.requireNonNull(expectedDatabase);
    }

    RaceResult run(GateResource resource, UUID resourceId,
            List<Callable<HttpResponse<String>>> commands) throws Exception {

        Objects.requireNonNull(resource);
        Objects.requireNonNull(resourceId);
        var requests = List.copyOf(commands);
        if (requests.size() < 2) {
            throw new IllegalArgumentException("At least two HTTP commands are required");
        }

        var executor = Executors.newFixedThreadPool(requests.size());
        var ready = new CountDownLatch(requests.size());
        var start = new CountDownLatch(1);
        var futures = new ArrayList<Future<HttpResponse<String>>>(requests.size());

        try {
            for (var command : requests) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(START_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS),
                            "HTTP start gate was not released");
                    return command.call();
                }));
            }

            assertTrue(ready.await(READY_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS),
                    "HTTP workers did not become ready");

            long blocked;
            try (Connection gate = openConnection(); Connection observer = openConnection()) {
                gate.setAutoCommit(false);
                try {
                    acquireGate(gate, resource, resourceId);
                    int gatePid = backendPid(gate);
                    start.countDown();

                    blocked = awaitBlockedTransactions(observer, gatePid, futures);
                } finally {
                    // Release the database gate before collecting or cancelling workers.
                    gate.rollback();
                }
            }

            long deadline = System.nanoTime() + RESPONSE_TIMEOUT.toNanos();
            var responses = new ArrayList<HttpResponse<String>>(requests.size());
            for (var future : futures) {
                long remaining = deadline - System.nanoTime();
                assertTrue(remaining > 0, "HTTP response collection deadline exceeded");
                responses.add(future.get(remaining, TimeUnit.NANOSECONDS));
            }
            return new RaceResult(responses, blocked);
        } finally {
            // On setup failure, interrupt workers instead of releasing their start latch.
            futures.forEach(future -> future.cancel(true));
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(RESPONSE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS),
                    "HTTP workers did not terminate");
        }
    }

    private long awaitBlockedTransactions(Connection observer, int gatePid,
            List<Future<HttpResponse<String>>> futures) throws Exception {

        // Observe on an independent autocommit connection. A waiter can be
        // blocked indirectly through another application transaction.
        long deadline = System.nanoTime() + BLOCKING_TIMEOUT.toNanos();
        long observed = 0;
        long peak = 0;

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

            do {
                for (int i = 0; i < futures.size(); i++) {
                    var future = futures.get(i);
                    if (future.isDone()) {
                        var response = future.get();
                        fail("HTTP request " + i + " completed before gate release: "
                                + response.statusCode() + " " + response.body());
                    }
                }

                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    observed = rows.getLong(1);
                }
                peak = Math.max(peak, observed);
                if (observed >= futures.size()) {
                    return observed;
                }

                TimeUnit.MILLISECONDS.sleep(20);
            } while (System.nanoTime() < deadline);
        }

        throw new AssertionError("Expected " + futures.size()
                + " PostgreSQL transactions blocked by gate " + gatePid
                + "; last observed " + observed + "; peak " + peak);
    }

    private Connection openConnection() throws SQLException {
        Connection connection = DriverManager.getConnection(jdbcUrl, username, password);
        boolean verified = false;
        try {
            connection.setAutoCommit(true);
            try (var statement = connection.createStatement();
                    var rows = statement.executeQuery("SELECT current_database()")) {
                assertTrue(rows.next());
                assertEquals(expectedDatabase, rows.getString(1),
                        "Refusing to lock a resource outside the isolated test database");
            }
            verified = true;
            return connection;
        } finally {
            if (!verified) {
                connection.close();
            }
        }
    }

    private void acquireGate(Connection connection, GateResource resource, UUID id)
            throws SQLException {
        try (var statement = connection.prepareStatement(resource.sql)) {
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
}
