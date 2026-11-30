
package dev.pacto.challenge;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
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

        private static final String DATABASE =
            "pacto_concurrent_acceptance_test";

        private static final String CREATE = "/api/challenges";

        @Container
        @ServiceConnection
        static final PostgreSQLContainer POSTGRES =
                new PostgreSQLContainer("postgres:17")
                        .withDatabaseName(DATABASE);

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

                assertEquals(
                        DATABASE,
                        jdbcTemplate.queryForObject(
                                "SELECT current_database()",
                                String.class));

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
        void shouldPreserveLedgerAcrossMultipleChallengesAndRepeatedCommands()
                throws Exception {

                long firstStake = 20L;
                long secondStake = 30L;

                UUID firstChallenge = create(
                        creatorId,
                        inviteeId,
                        firstStake,
                        "create-a");

                UUID secondChallenge = create(
                        creatorId,
                        inviteeId,
                        secondStake,
                        "create-b");

                UUID cancelledChallenge = create(
                        creatorId,
                        inviteeId,
                        10L,
                        "create-c");

                assertBalances(100, 100, 0);

                assertFinancialCounts(0, 0);

                var firstAcceptance = accept(
                        firstChallenge,
                        inviteeId,
                        "accept-a");

                var secondAcceptance = accept(
                        secondChallenge,
                        inviteeId,
                        "accept-b");

                assertStatus(firstAcceptance, 200, "ACCEPTED");
                assertStatus(secondAcceptance, 200, "ACCEPTED");

                assertBalances(50, 50, 100);

                assertFinancialCounts(2, 0);

                assertReservation(firstChallenge, firstStake);
                assertReservation(secondChallenge, secondStake);

                var firstConfirmationA = confirm(
                        firstChallenge,
                        creatorId,
                        creatorId,
                        "confirm-a-1");

                assertStatus(
                        firstConfirmationA,
                        200,
                        "AWAITING_RESULT");

                var firstSettlement = confirm(
                        firstChallenge,
                        inviteeId,
                        creatorId,
                        "confirm-a-2");

                assertStatus(firstSettlement, 200, "SETTLED");

                assertBalances(90, 50, 60);

                assertFinancialCounts(2, 1);

                assertSettlementPostings(
                        firstChallenge,
                        creatorId,
                        firstStake);

                assertReservation(
                        secondChallenge,
                        secondStake);

                assertEquals(
                        "ACCEPTED",
                        persistedStatus(secondChallenge));

                var intermediateSnapshot = persistedSnapshot();

                for (int i = 0; i < 5; i++) {

                        assertReplay(
                                firstAcceptance,
                                accept(
                                        firstChallenge,
                                        inviteeId,
                                        "accept-a"));

                        assertReplay(
                                firstSettlement,
                                confirm(
                                        firstChallenge,
                                        inviteeId,
                                        creatorId,
                                        "confirm-a-2"));

                        assertEquals(
                                intermediateSnapshot,
                                persistedSnapshot(),
                                "Replay must preserve the independent active challenge");
                }

                assertBalances(90, 50, 60);

                assertFinancialCounts(2, 1);

                assertReservation(
                        secondChallenge,
                        secondStake);

                var firstConfirmationB = confirm(
                        secondChallenge,
                        creatorId,
                        inviteeId,
                        "confirm-b-1");

                assertStatus(
                        firstConfirmationB,
                        200,
                        "AWAITING_RESULT");

                var secondSettlement = confirm(
                        secondChallenge,
                        inviteeId,
                        inviteeId,
                        "confirm-b-2");

                assertStatus(secondSettlement, 200, "SETTLED");

                assertBalances(90, 110, 0);

                assertFinancialCounts(2, 2);

                assertSettlementPostings(
                        firstChallenge,
                        creatorId,
                        firstStake);

                assertSettlementPostings(
                        secondChallenge,
                        inviteeId,
                        secondStake);

                var cancellation = post(
                        path(cancelledChallenge, "cancel"),
                        creatorId,
                        "cancel-c",
                        null);

                assertStatus(cancellation, 200, "CANCELLED");

                assertStored(
                        creatorId,
                        "CANCEL_CHALLENGE",
                        "cancel-c",
                        cancellation);

                assertNoFinancialEffects(cancelledChallenge);

                assertBalances(90, 110, 0);

                assertFinancialCounts(2, 2);

                var finalSnapshot = persistedSnapshot();

                record ReplayAttempt(
                        HttpResponse<String> original,
                        Callable<HttpResponse<String>> command) {
                }

                var replays = List.of(
                        new ReplayAttempt(
                                firstAcceptance,
                                () -> accept(
                                        firstChallenge,
                                        inviteeId,
                                        "accept-a")),

                        new ReplayAttempt(
                                secondAcceptance,
                                () -> accept(
                                        secondChallenge,
                                        inviteeId,
                                        "accept-b")),

                        new ReplayAttempt(
                                firstConfirmationA,
                                () -> confirm(
                                        firstChallenge,
                                        creatorId,
                                        creatorId,
                                        "confirm-a-1")),

                        new ReplayAttempt(
                                firstSettlement,
                                () -> confirm(
                                        firstChallenge,
                                        inviteeId,
                                        creatorId,
                                        "confirm-a-2")),

                        new ReplayAttempt(
                                firstConfirmationB,
                                () -> confirm(
                                        secondChallenge,
                                        creatorId,
                                        inviteeId,
                                        "confirm-b-1")),

                        new ReplayAttempt(
                                secondSettlement,
                                () -> confirm(
                                        secondChallenge,
                                        inviteeId,
                                        inviteeId,
                                        "confirm-b-2")),

                        new ReplayAttempt(
                                cancellation,
                                () -> post(
                                        path(cancelledChallenge, "cancel"),
                                        creatorId,
                                        "cancel-c",
                                        null)));

                for (int round = 0; round < 5; round++) {

                        for (var attempt : replays) {

                        var replay = attempt.command().call();

                        assertReplay(
                                attempt.original(),
                                replay);

                        assertEquals(
                                finalSnapshot,
                                persistedSnapshot(),
                                "Every replay must preserve the complete ledger");
                        }
                }

                var rejectedAcceptance = accept(
                        firstChallenge,
                        inviteeId,
                        "accept-settled-challenge");

                assertEquals(
                        409,
                        rejectedAcceptance.statusCode(),
                        rejectedAcceptance::body);

                assertNoRecord(
                        inviteeId,
                        "ACCEPT_CHALLENGE",
                        "accept-settled-challenge");

                assertEquals(
                        finalSnapshot,
                        persistedSnapshot(),
                        "Rejected command must not modify persisted state");

                assertEquals(
                        "SETTLED",
                        persistedStatus(firstChallenge));

                assertEquals(
                        "SETTLED",
                        persistedStatus(secondChallenge));

                assertEquals(
                        "CANCELLED",
                        persistedStatus(cancelledChallenge));

                assertEquals(
                        3L,
                        count("SELECT COUNT(*) FROM challenges"));

                assertEquals(
                        4L,
                        count("SELECT COUNT(*) FROM confirmations"));

                assertEquals(
                        10L,
                        count("SELECT COUNT(*) FROM idempotency_records"));

                assertBalances(90, 110, 0);

                assertFinancialCounts(2, 2);

                assertSettlementPostings(
                        firstChallenge,
                        creatorId,
                        firstStake);

                assertSettlementPostings(
                        secondChallenge,
                        inviteeId,
                        secondStake);

                assertNoFinancialEffects(cancelledChallenge);

                assertEquals(
                        finalSnapshot,
                        persistedSnapshot(),
                        "Final ledger must remain unchanged after all retries");
        }

        @Test
        void shouldReplayCommittedAcceptanceWhenOriginalResponseIsDiscarded()
                throws Exception {

                UUID challengeId = create(
                        creatorId,
                        inviteeId,
                        20L,
                        "create-1");

                String key = "accept-discarded-response";

                assertEquals(
                        "OPEN",
                        persistedStatus(challengeId));

                assertBalances(100, 100, 0);

                assertFinancialCounts(0, 0);

                var request = HttpRequest.newBuilder(
                                URI.create(
                                        "http://localhost:"
                                                + port
                                                + path(challengeId, "accept")))
                        .timeout(Duration.ofSeconds(25))
                        .header("X-Actor-Id", inviteeId.toString())
                        .header("Idempotency-Key", key)
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .build();

                client.send(
                        request,
                        HttpResponse.BodyHandlers.discarding());

                assertEquals(
                        "ACCEPTED",
                        persistedStatus(challengeId));

                assertEquals(
                        2L,
                        count("SELECT COUNT(*) FROM idempotency_records"));

                assertEquals(
                        0L,
                        count("SELECT COUNT(*) FROM confirmations"));

                assertEquals(
                        1L,
                        count("""
                                SELECT COUNT(*)
                                FROM idempotency_records
                                WHERE actor_id = ?
                                AND operation = 'ACCEPT_CHALLENGE'
                                AND idempotency_key = ?
                                AND state = 'COMPLETED'
                                AND http_status = 200
                                AND completed_at IS NOT NULL
                                """,
                                inviteeId,
                                key));

                assertBalances(80, 80, 40);

                assertFinancialCounts(1, 0);

                assertReservation(challengeId, 20L);

                String storedResponse = jdbcTemplate.queryForObject("""
                        SELECT response_body::text
                        FROM idempotency_records
                        WHERE actor_id = ?
                        AND operation = 'ACCEPT_CHALLENGE'
                        AND idempotency_key = ?
                        """,
                        String.class,
                        inviteeId,
                        key);

                assertNotNull(storedResponse);

                var expectedBody = jsonMapper.readTree(storedResponse);

                assertEquals(
                        challengeId.toString(),
                        expectedBody.path("id").asText());

                assertEquals(
                        "ACCEPTED",
                        expectedBody.path("status").asText());

                var beforeRetry = persistedSnapshot();

                var retry = accept(
                        challengeId,
                        inviteeId,
                        key);

                assertStatus(retry, 200, "ACCEPTED");

                assertEquals(
                        expectedBody,
                        jsonMapper.readTree(retry.body()),
                        "Retry must return the committed historical response");

                assertStored(
                        inviteeId,
                        "ACCEPT_CHALLENGE",
                        key,
                        retry);

                assertEquals(
                        beforeRetry,
                        persistedSnapshot(),
                        "Retry must not modify persisted state");

                assertBalances(80, 80, 40);

                assertFinancialCounts(1, 0);

                assertReservation(challengeId, 20L);

                for (int i = 0; i < 5; i++) {

                        var replay = accept(
                                challengeId,
                                inviteeId,
                                key);

                        assertReplay(retry, replay);

                        assertEquals(
                                beforeRetry,
                                persistedSnapshot(),
                                "Repeated retry must not modify persisted state");
                }

                assertEquals(
                        "ACCEPTED",
                        persistedStatus(challengeId));

                assertBalances(80, 80, 40);

                assertFinancialCounts(1, 0);

                assertReservation(challengeId, 20L);
        }


        private List<String> persistedSnapshot() {

                List<String> tables = List.of(
                        "users",
                        "wallets",
                        "challenges",
                        "confirmations",
                        "ledger_accounts",
                        "ledger_transactions",
                        "ledger_entries",
                        "idempotency_records");

                var snapshot = new ArrayList<String>(tables.size());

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

                        String rows = jdbcTemplate.queryForObject(
                                sql,
                                String.class);

                        snapshot.add(table + ":" + rows);
                }

                return List.copyOf(snapshot);
        }


        @ParameterizedTest(
                name = "Lifecycle retries with creatorWins={0}")
        @ValueSource(booleans = {true, false})
        void shouldPreserveHistoricalResponsesAndLedgerThroughoutLifecycle(
                boolean creatorWins) throws Exception {

                long stake = 20L;

                UUID winnerId = creatorWins
                        ? creatorId
                        : inviteeId;

                String createKey = "create-lifecycle";
                String acceptKey = "accept-lifecycle";
                String firstConfirmKey = "confirm-first";
                String secondConfirmKey = "confirm-second";

                String createBody = """
                        {
                                "inviteeId":"%s",
                                "title":"Football",
                                "description":"Description",
                                "stakePerParticipant":%d
                        }
                        """.formatted(inviteeId, stake);

                var created = post(
                        CREATE,
                        creatorId,
                        createKey,
                        createBody);

                assertStatus(created, 201, "OPEN");

                UUID challengeId = UUID.fromString(
                        jsonMapper.readTree(created.body())
                                .path("id")
                                .asText());

                assertEquals(
                        CREATE + "/" + challengeId,
                        created.headers()
                                .firstValue("Location")
                                .orElseThrow());

                assertStored(
                        creatorId,
                        "CREATE_CHALLENGE",
                        createKey,
                        created);

                assertEquals(
                        "OPEN",
                        persistedStatus(challengeId));

                assertBalances(100, 100, 0);

                assertFinancialCounts(0, 0);

                var afterCreation = persistedSnapshot();

                assertReplay(
                        created,
                        post(
                                CREATE,
                                creatorId,
                                createKey,
                                createBody));

                assertEquals(
                        afterCreation,
                        persistedSnapshot(),
                        "Creation replay must preserve persisted state");

                var accepted = accept(
                        challengeId,
                        inviteeId,
                        acceptKey);

                assertStatus(accepted, 200, "ACCEPTED");

                assertStored(
                        inviteeId,
                        "ACCEPT_CHALLENGE",
                        acceptKey,
                        accepted);

                assertEquals(
                        "ACCEPTED",
                        persistedStatus(challengeId));

                assertBalances(80, 80, 40);

                assertFinancialCounts(1, 0);

                assertReservation(challengeId, stake);

                var afterAcceptance = persistedSnapshot();

                assertReplay(
                        accepted,
                        accept(
                                challengeId,
                                inviteeId,
                                acceptKey));

                assertReplay(
                        created,
                        post(
                                CREATE,
                                creatorId,
                                createKey,
                                createBody));

                assertEquals(
                        afterAcceptance,
                        persistedSnapshot(),
                        "Historical replays must not modify acceptance state");

                var firstConfirmation = confirm(
                        challengeId,
                        creatorId,
                        winnerId,
                        firstConfirmKey);

                assertStatus(
                        firstConfirmation,
                        200,
                        "AWAITING_RESULT");

                assertStored(
                        creatorId,
                        "CONFIRM_RESULT",
                        firstConfirmKey,
                        firstConfirmation);

                assertEquals(
                        "AWAITING_RESULT",
                        persistedStatus(challengeId));

                assertEquals(
                        1L,
                        count("SELECT COUNT(*) FROM confirmations"));

                assertBalances(80, 80, 40);

                assertFinancialCounts(1, 0);

                var afterFirstConfirmation = persistedSnapshot();

                assertReplay(
                        firstConfirmation,
                        confirm(
                                challengeId,
                                creatorId,
                                winnerId,
                                firstConfirmKey));

                assertReplay(
                        accepted,
                        accept(
                                challengeId,
                                inviteeId,
                                acceptKey));

                assertEquals(
                        afterFirstConfirmation,
                        persistedSnapshot(),
                        "Confirmation replay must not settle the challenge");

                var settled = confirm(
                        challengeId,
                        inviteeId,
                        winnerId,
                        secondConfirmKey);

                assertStatus(settled, 200, "SETTLED");

                assertStored(
                        inviteeId,
                        "CONFIRM_RESULT",
                        secondConfirmKey,
                        settled);

                assertEquals(
                        "SETTLED",
                        persistedStatus(challengeId));

                long expectedCreatorBalance =
                        creatorWins ? 120L : 80L;

                long expectedInviteeBalance =
                        creatorWins ? 80L : 120L;

                assertBalances(
                        expectedCreatorBalance,
                        expectedInviteeBalance,
                        0L);

                assertFinancialCounts(1, 1);

                assertSettlementPostings(
                        challengeId,
                        winnerId,
                        stake);

                assertEquals(
                        1L,
                        count("SELECT COUNT(*) FROM challenges"));

                assertEquals(
                        2L,
                        count("SELECT COUNT(*) FROM confirmations"));

                assertEquals(
                        4L,
                        count("SELECT COUNT(*) FROM idempotency_records"));

                var afterSettlement = persistedSnapshot();

                for (int i = 0; i < 5; i++) {

                        var creationReplay = post(
                                CREATE,
                                creatorId,
                                createKey,
                                createBody);

                        assertStatus(
                                creationReplay,
                                201,
                                "OPEN");

                        assertReplay(
                                created,
                                creationReplay);

                        assertEquals(
                                afterSettlement,
                                persistedSnapshot(),
                                "Creation replay must preserve settled state");

                        var acceptanceReplay = accept(
                                challengeId,
                                inviteeId,
                                acceptKey);

                        assertStatus(
                                acceptanceReplay,
                                200,
                                "ACCEPTED");

                        assertReplay(
                                accepted,
                                acceptanceReplay);

                        assertEquals(
                                afterSettlement,
                                persistedSnapshot(),
                                "Acceptance replay must not reserve funds again");

                        var firstConfirmationReplay = confirm(
                                challengeId,
                                creatorId,
                                winnerId,
                                firstConfirmKey);

                        assertStatus(
                                firstConfirmationReplay,
                                200,
                                "AWAITING_RESULT");

                        assertReplay(
                                firstConfirmation,
                                firstConfirmationReplay);

                        assertEquals(
                                afterSettlement,
                                persistedSnapshot(),
                                "First confirmation replay must preserve settled state");

                        var settlementReplay = confirm(
                                challengeId,
                                inviteeId,
                                winnerId,
                                secondConfirmKey);

                        assertStatus(
                                settlementReplay,
                                200,
                                "SETTLED");

                        assertReplay(
                                settled,
                                settlementReplay);

                        assertEquals(
                                afterSettlement,
                                persistedSnapshot(),
                                "Settlement replay must not pay the winner again");
                }

                assertEquals(
                        "SETTLED",
                        persistedStatus(challengeId));

                assertEquals(
                        1L,
                        count("SELECT COUNT(*) FROM challenges"));

                assertEquals(
                        2L,
                        count("SELECT COUNT(*) FROM confirmations"));

                assertEquals(
                        4L,
                        count("SELECT COUNT(*) FROM idempotency_records"));

                assertBalances(
                        expectedCreatorBalance,
                        expectedInviteeBalance,
                        0L);

                assertFinancialCounts(1, 1);

                assertSettlementPostings(
                        challengeId,
                        winnerId,
                        stake);

                assertEquals(
                        afterSettlement,
                        persistedSnapshot(),
                        "The complete lifecycle replay must preserve persisted state");
        }

        @ParameterizedTest(
                name = "{0} concurrent accepts with distinct keys")
        @ValueSource(ints = {10, 20})
        void shouldReserveOnlyOnceWithDistinctIdempotencyKeys(
                int requests) throws Exception {

                UUID challengeId = create(
                        creatorId,
                        inviteeId,
                        20L,
                        "create-1");

                var commands =
                        new ArrayList<Callable<HttpResponse<String>>>(requests);

                var keys = new ArrayList<String>(requests);

                for (int i = 0; i < requests; i++) {

                String key = "accept-" + i;

                keys.add(key);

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

                long conflicts = responses.stream()
                        .filter(response -> response.statusCode() == 409)
                        .count();

                assertEquals(
                        1L,
                        successes,
                        () -> describeResponses(keys, responses));

                assertEquals(
                        requests - 1L,
                        conflicts,
                        () -> describeResponses(keys, responses));

                for (int i = 0; i < requests; i++) {

                var response = responses.get(i);

                String key = keys.get(i);

                if (response.statusCode() == 200) {

                        assertStatus(response, 200, "ACCEPTED");

                        assertEquals(
                                challengeId.toString(),
                                jsonMapper.readTree(response.body())
                                        .path("id")
                                        .asText());

                        assertStored(
                                inviteeId,
                                "ACCEPT_CHALLENGE",
                                key,
                                response);

                } else {

                        assertEquals(
                                409,
                                response.statusCode(),
                                response::body);

                        assertEquals(
                                409,
                                jsonMapper.readTree(response.body())
                                        .path("status")
                                        .asInt());

                        assertNoRecord(
                                inviteeId,
                                "ACCEPT_CHALLENGE",
                                key);
                }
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

                assertBalances(80, 80, 40);

                assertFinancialCounts(1, 0);

                assertReservation(challengeId, 20L);
        }

        @Test
        void shouldReplayConcurrentAcceptancesWithSameIdempotencyKey()
                throws Exception {

                int requests = 20;

                String key = "accept-shared-key";

                UUID challengeId = create(
                        creatorId,
                        inviteeId,
                        20L,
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
                                Collections.nCopies(requests, key),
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

                assertReplay(referenceResponse, response);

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

                assertReservation(challengeId, 20L);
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

        @Test
        void shouldRetrySettlementAfterLedgerAccountLockTimeout()
                throws Exception {

                UUID challengeId = create(
                        creatorId,
                        inviteeId,
                        20L,
                        "create-1");

                var accepted = accept(
                        challengeId,
                        inviteeId,
                        "accept-1");

                assertStatus(accepted, 200, "ACCEPTED");

                var first = confirm(
                        challengeId,
                        creatorId,
                        creatorId,
                        "confirm-1");

                assertStatus(first, 200, "AWAITING_RESULT");

                String settlementKey = "confirm-2";

                assertEquals(
                        "AWAITING_RESULT",
                        persistedStatus(challengeId));

                assertEquals(
                        1L,
                        count("SELECT COUNT(*) FROM confirmations"));

                assertEquals(
                        3L,
                        count("SELECT COUNT(*) FROM idempotency_records"));

                assertBalances(80, 80, 40);

                assertFinancialCounts(1, 0);

                assertReservation(challengeId, 20L);

                UUID winnerAccountId =
                        availableAccountId(creatorId);

                try (var connection = DriverManager.getConnection(
                        POSTGRES.getJdbcUrl(),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword())) {

                connection.setAutoCommit(false);

                try {

                        try (var statement = connection.prepareStatement("""
                                SELECT id
                                FROM ledger_accounts
                                WHERE id = ?
                                FOR UPDATE
                                """)) {

                        statement.setObject(
                                1,
                                winnerAccountId);

                        statement.setQueryTimeout(5);

                        try (var rows = statement.executeQuery()) {

                                assertTrue(
                                        rows.next(),
                                        "Winner account must exist");

                                assertEquals(
                                        winnerAccountId,
                                        rows.getObject(
                                                "id",
                                                UUID.class));
                        }
                        }

                        var blocked = confirm(
                                challengeId,
                                inviteeId,
                                creatorId,
                                settlementKey);

                        assertEquals(
                                503,
                                blocked.statusCode(),
                                blocked::body);

                        assertEquals(
                                "1",
                                blocked.headers()
                                        .firstValue("Retry-After")
                                        .orElseThrow());

                        var problem = jsonMapper.readTree(
                                blocked.body());

                        assertEquals(
                                503,
                                problem.path("status").asInt());

                        assertEquals(
                                "Operation temporarily unavailable. "
                                        + "Retry using the same Idempotency-Key",
                                problem.path("detail").asText(),
                                blocked::body);

                } finally {

                        connection.rollback();
                }
                }

                assertEquals(
                        "AWAITING_RESULT",
                        persistedStatus(challengeId));

                assertEquals(
                        1L,
                        count("SELECT COUNT(*) FROM confirmations"));

                assertEquals(
                        3L,
                        count("SELECT COUNT(*) FROM idempotency_records"));

                assertNoRecord(
                        inviteeId,
                        "CONFIRM_RESULT",
                        settlementKey);

                assertStored(
                        creatorId,
                        "CONFIRM_RESULT",
                        "confirm-1",
                        first);

                assertBalances(80, 80, 40);

                assertFinancialCounts(1, 0);

                assertReservation(challengeId, 20L);

                var retry = confirm(
                        challengeId,
                        inviteeId,
                        creatorId,
                        settlementKey);

                assertStatus(retry, 200, "SETTLED");

                assertStored(
                        inviteeId,
                        "CONFIRM_RESULT",
                        settlementKey,
                        retry);

                assertEquals(
                        "SETTLED",
                        persistedStatus(challengeId));

                assertEquals(
                        2L,
                        count("SELECT COUNT(*) FROM confirmations"));

                assertEquals(
                        4L,
                        count("SELECT COUNT(*) FROM idempotency_records"));

                assertBalances(120, 80, 0);

                assertFinancialCounts(1, 1);

                assertSettlementPostings(
                        challengeId,
                        creatorId,
                        20L);

                for (int i = 0; i < 5; i++) {

                var replay = confirm(
                        challengeId,
                        inviteeId,
                        creatorId,
                        settlementKey);

                assertReplay(retry, replay);
                }

                assertReplay(
                        first,
                        confirm(
                                challengeId,
                                creatorId,
                                creatorId,
                                "confirm-1"));

                assertReplay(
                        accepted,
                        accept(
                                challengeId,
                                inviteeId,
                                "accept-1"));

                assertEquals(
                        "SETTLED",
                        persistedStatus(challengeId));

                assertEquals(
                        2L,
                        count("SELECT COUNT(*) FROM confirmations"));

                assertEquals(
                        4L,
                        count("SELECT COUNT(*) FROM idempotency_records"));

                assertBalances(120, 80, 0);

                assertFinancialCounts(1, 1);

                assertSettlementPostings(
                        challengeId,
                        creatorId,
                        20L);
        }

        private UUID create(
                UUID creator,
                UUID invitee,
                long stake,
                String key) throws Exception {

                var response = post(
                        CREATE,
                        creator,
                        key,
                        """
                        {
                        "inviteeId":"%s",
                        "title":"Football",
                        "description":"Description",
                        "stakePerParticipant":%d
                        }
                        """.formatted(invitee, stake));

                assertStatus(response, 201, "OPEN");

                UUID id = UUID.fromString(
                        jsonMapper.readTree(response.body())
                                .path("id")
                                .asText());

                assertEquals(
                        CREATE + "/" + id,
                        response.headers()
                                .firstValue("Location")
                                .orElseThrow());

                return id;
        }

        private String path(UUID id, String action) {

                return CREATE + "/" + id + "/" + action;
        }

        private HttpResponse<String> accept(
                UUID id,
                UUID actor,
                String key) throws Exception {

                return post(
                        path(id, "accept"),
                        actor,
                        key,
                        null);
        }

        private HttpResponse<String> confirm(
                UUID challengeId,
                UUID actorId,
                UUID winnerId,
                String key) throws Exception {

                return post(
                        path(challengeId, "confirm"),
                        actorId,
                        key,
                        """
                        {"winnerId":"%s"}
                        """.formatted(winnerId));
        }

        private HttpResponse<String> post(
                String path,
                UUID actor,
                String key,
                String body) throws Exception {

                var builder = HttpRequest.newBuilder(
                                URI.create(
                                        "http://localhost:" + port + path))
                        .timeout(Duration.ofSeconds(25))
                        .header("X-Actor-Id", actor.toString())
                        .header("Idempotency-Key", key);

                if (body == null) {

                builder.POST(
                        HttpRequest.BodyPublishers.noBody());

                } else {

                builder.header(
                                "Content-Type",
                                "application/json")
                        .POST(
                                HttpRequest.BodyPublishers.ofString(body));
                }

                return client.send(
                        builder.build(),
                        HttpResponse.BodyHandlers.ofString());
        }

        private void assertStatus(
                HttpResponse<String> response,
                int status,
                String state) {

                assertEquals(
                        status,
                        response.statusCode(),
                        response::body);

                assertTrue(
                        response.headers()
                                .firstValue("Content-Type")
                                .orElse("")
                                .startsWith("application/json"));

                assertEquals(
                        state,
                        jsonMapper.readTree(response.body())
                                .path("status")
                                .asText());
        }

        private void assertReplay(
                HttpResponse<String> original,
                HttpResponse<String> replay) {

                assertEquals(
                        original.statusCode(),
                        replay.statusCode(),
                        replay::body);

                assertEquals(
                        jsonMapper.readTree(original.body()),
                        jsonMapper.readTree(replay.body()),
                        "Replay must return the original response");

                assertEquals(
                        original.headers().firstValue("Location"),
                        replay.headers().firstValue("Location"),
                        "Replay must preserve the original Location");
        }

        private String describeResponses(
                List<String> keys,
                List<HttpResponse<String>> responses) {

                var description = new StringBuilder();

                for (int i = 0; i < responses.size(); i++) {

                var response = responses.get(i);

                description.append(keys.get(i))
                        .append(": ")
                        .append(response.statusCode())
                        .append(" ")
                        .append(response.body())
                        .append(System.lineSeparator());
                }

                return description.toString();
        }

        private void assertStored(
                UUID actor,
                String operation,
                String key,
                HttpResponse<String> response) {

                assertEquals(
                        1L,
                        count("""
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
                                actor,
                                operation,
                                key,
                                response.statusCode(),
                                response.body()));
        }

        private void assertNoRecord(
                UUID actor,
                String operation,
                String key) {

                assertEquals(
                        0L,
                        count("""
                                SELECT COUNT(*)
                                FROM idempotency_records
                                WHERE actor_id = ?
                                AND operation = ?
                                AND idempotency_key = ?
                                """,
                                actor,
                                operation,
                                key));
        }

        private UUID userId(String name) {

                return jdbcTemplate.queryForObject(
                        """
                        SELECT id
                        FROM users
                        WHERE display_name = ?
                        """,
                        UUID.class,
                        name);
        }

        private UUID availableAccountId(UUID userId) {

                return jdbcTemplate.queryForObject(
                        """
                        SELECT a.id
                        FROM ledger_accounts a
                        JOIN wallets w
                        ON w.id = a.wallet_id
                        WHERE w.user_id = ?
                        AND a.type = 'USER_AVAILABLE'
                        """,
                        UUID.class,
                        userId);
        }

        private String persistedStatus(UUID id) {

                return jdbcTemplate.queryForObject(
                        """
                        SELECT status
                        FROM challenges
                        WHERE id = ?
                        """,
                        String.class,
                        id);
        }

        private long count(
                String sql,
                Object... args) {

                return jdbcTemplate.queryForObject(
                        sql,
                        Long.class,
                        args);
        }

        private long available(UUID userId) {

                return count("""
                        SELECT a.balance
                        FROM ledger_accounts a
                        JOIN wallets w
                        ON w.id = a.wallet_id
                        WHERE w.user_id = ?
                        AND a.type = 'USER_AVAILABLE'
                        """,
                        userId);
        }

        private long reserved(UUID userId) {

                return count("""
                        SELECT COALESCE(SUM(a.balance), 0)::bigint
                        FROM ledger_accounts a
                        JOIN wallets w
                        ON w.id = a.wallet_id
                        WHERE w.user_id = ?
                        AND a.type = 'CHALLENGE_ESCROW'
                        """,
                        userId);
        }

        private void assertBalances(
                long creator,
                long invitee,
                long escrow) {

                assertEquals(
                        creator,
                        available(creatorId));

                assertEquals(
                        invitee,
                        available(inviteeId));

                assertEquals(
                        escrow,
                        count("""
                                SELECT COALESCE(SUM(balance), 0)::bigint
                                FROM ledger_accounts
                                WHERE type = 'CHALLENGE_ESCROW'
                                """));

                assertEquals(
                        escrow / 2,
                        reserved(creatorId));

                assertEquals(
                        escrow / 2,
                        reserved(inviteeId));

                assertEquals(
                        200L,
                        creator + invitee + escrow);

                assertLedgerIntegrity();
        }

        private void assertFinancialCounts(
                long reserves,
                long settlements) {

                assertEquals(
                        reserves,
                        count("""
                                SELECT COUNT(*)
                                FROM ledger_transactions
                                WHERE kind = 'RESERVE'
                                """));

                assertEquals(
                        settlements,
                        count("""
                                SELECT COUNT(*)
                                FROM ledger_transactions
                                WHERE kind = 'SETTLE'
                                """));

                assertEquals(
                        3L + 2L * reserves,
                        count("SELECT COUNT(*) FROM ledger_accounts"));

                assertEquals(
                        2L + reserves + settlements,
                        count("SELECT COUNT(*) FROM ledger_transactions"));

                assertEquals(
                        4L + 4L * reserves + 3L * settlements,
                        count("SELECT COUNT(*) FROM ledger_entries"));

                assertEquals(
                        0L,
                        count("""
                                SELECT COUNT(*)
                                FROM idempotency_records
                                WHERE state <> 'COMPLETED'
                                """));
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

        private void assertReservation(
                UUID challengeId,
                long stake) {

                assertEquals(
                        1L,
                        count("""
                                SELECT COUNT(*)
                                FROM ledger_transactions
                                WHERE challenge_id = ?
                                AND kind = 'RESERVE'
                                """,
                                challengeId));

                assertEquals(
                        4L,
                        count("""
                                SELECT COUNT(*)
                                FROM ledger_entries e
                                JOIN ledger_transactions t
                                ON t.id = e.transaction_id
                                WHERE t.challenge_id = ?
                                AND t.kind = 'RESERVE'
                                """,
                                challengeId));

                assertEquals(
                        2L,
                        count("""
                                SELECT COUNT(*)
                                FROM ledger_accounts
                                WHERE challenge_id = ?
                                AND type = 'CHALLENGE_ESCROW'
                                AND balance = ?
                                """,
                                challengeId,
                                stake));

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
                                WHERE t.challenge_id = ?
                                AND t.kind = 'RESERVE'
                                AND w.user_id = ?
                                AND a.type = 'USER_AVAILABLE'
                                AND e.delta = ?
                                """,
                                challengeId,
                                userId,
                                -stake));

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
                                WHERE t.challenge_id = ?
                                AND t.kind = 'RESERVE'
                                AND w.user_id = ?
                                AND a.type = 'CHALLENGE_ESCROW'
                                AND a.challenge_id = ?
                                AND e.delta = ?
                                """,
                                challengeId,
                                userId,
                                challengeId,
                                stake));
                }
        }

        private void assertSettlementPostings(
                UUID challengeId,
                UUID winnerId,
                long stake) {

                assertEquals(
                        1L,
                        count("""
                                SELECT COUNT(*)
                                FROM ledger_transactions
                                WHERE challenge_id = ?
                                AND kind = 'SETTLE'
                                """,
                                challengeId),
                        "Exactly one settlement must exist");

                assertEquals(
                        3L,
                        count("""
                                SELECT COUNT(*)
                                FROM ledger_entries e
                                JOIN ledger_transactions t
                                ON t.id = e.transaction_id
                                WHERE t.challenge_id = ?
                                AND t.kind = 'SETTLE'
                                """,
                                challengeId),
                        "Settlement must contain exactly three postings");

                for (UUID participantId : List.of(creatorId, inviteeId)) {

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
                                WHERE t.challenge_id = ?
                                AND t.kind = 'SETTLE'
                                AND a.challenge_id = ?
                                AND a.type = 'CHALLENGE_ESCROW'
                                AND w.user_id = ?
                                AND e.delta = ?
                                """,
                                challengeId,
                                challengeId,
                                participantId,
                                -stake),
                        "Invalid participant escrow debit");
                }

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
                                WHERE t.challenge_id = ?
                                AND t.kind = 'SETTLE'
                                AND a.type = 'USER_AVAILABLE'
                                AND w.user_id = ?
                                AND e.delta = ?
                                """,
                                challengeId,
                                winnerId,
                                Math.multiplyExact(stake, 2L)),
                        "Invalid winner payout");

                assertEquals(
                        2L,
                        count("""
                                SELECT COUNT(*)
                                FROM ledger_accounts
                                WHERE challenge_id = ?
                                AND type = 'CHALLENGE_ESCROW'
                                AND balance = 0
                                """,
                                challengeId),
                        "Both escrow accounts must be empty");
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