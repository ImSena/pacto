package dev.pacto.challenge;

import dev.pacto.challenge.controller.ChallengeQueryController;
import dev.pacto.demo.DemoDataService;
import dev.pacto.user.entity.User;
import dev.pacto.user.repository.UserRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class ChallengeQueryIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer("postgres:17")
                    .withDatabaseName("pacto_challenge_query_test");

    @Autowired
    private ChallengeService challengeService;

    @Autowired
    private ChallengeQueryService challengeQueryService;

    @Autowired
    private DemoDataService demoDataService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;

    private UUID creatorId;
    private UUID inviteeId;

    @BeforeEach
    void setUp() {
        assertEquals(
                "pacto_challenge_query_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class));

        jdbcTemplate.execute("""
                TRUNCATE TABLE
                    idempotency_records,
                    confirmations,
                    ledger_entries,
                    ledger_transactions,
                    ledger_accounts,
                    challenges,
                    wallets,
                    users
                """);

        demoDataService.initialize();

        creatorId = userRepository.findByDisplayName("Bruno")
                .orElseThrow()
                .getId();

        inviteeId = userRepository.findByDisplayName("Lucas")
                .orElseThrow()
                .getId();

        mockMvc = MockMvcBuilders
                .standaloneSetup(
                        new ChallengeQueryController(
                                challengeQueryService))
                .build();
    }

    private UUID createChallenge() {
        return challengeService.create(
                creatorId,
                inviteeId,
                "Query integration test",
                "Challenge query",
                20L)
                .getId();
    }

    @Test
    void shouldReturnEmptyListWhenNoChallengesExist()
            throws Exception {

        mockMvc.perform(
                get("/api/challenges")
                        .header("X-Actor-Id", creatorId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void shouldListChallengesForBothParticipants()
            throws Exception {

        UUID challengeId = createChallenge();

        for (UUID actorId : new UUID[] { creatorId, inviteeId }) {

            mockMvc.perform(
                    get("/api/challenges")
                            .header("X-Actor-Id", actorId.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].challenge.id")
                            .value(challengeId.toString()))
                    .andExpect(jsonPath("$[0].challenge.status")
                            .value("OPEN"))
                    .andExpect(jsonPath("$[0].confirmations.length()")
                            .value(0));
        }
    }

    @Test
    void shouldReturnFirstConfirmation()
            throws Exception {

        UUID challengeId = createChallenge();

        challengeService.accept(challengeId, inviteeId);

        challengeService.confirm(
                challengeId,
                creatorId,
                creatorId);

        mockMvc.perform(
                get("/api/challenges/{id}", challengeId)
                        .header("X-Actor-Id", inviteeId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge.status")
                        .value("AWAITING_RESULT"))
                .andExpect(jsonPath("$.confirmations.length()")
                        .value(1))
                .andExpect(jsonPath("$.confirmations[0].participantId")
                        .value(creatorId.toString()))
                .andExpect(jsonPath("$.confirmations[0].winnerId")
                        .value(creatorId.toString()))
                .andExpect(jsonPath("$.winnerId").doesNotExist());
    }

    @Test
    void shouldReturnOfficialWinnerAfterSettlement()
            throws Exception {

        UUID challengeId = createChallenge();

        challengeService.accept(challengeId, inviteeId);

        challengeService.confirm(
                challengeId,
                creatorId,
                creatorId);

        challengeService.confirm(
                challengeId,
                inviteeId,
                creatorId);

        mockMvc.perform(
                get("/api/challenges/{id}", challengeId)
                        .header("X-Actor-Id", creatorId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge.status")
                        .value("SETTLED"))
                .andExpect(jsonPath("$.confirmations.length()")
                        .value(2))
                .andExpect(jsonPath("$.winnerId")
                        .value(creatorId.toString()));
    }

    @Test
    void shouldReturnDisputedChallengeWithoutOfficialWinner()
            throws Exception {

        UUID challengeId = createChallenge();

        challengeService.accept(challengeId, inviteeId);

        challengeService.confirm(
                challengeId,
                creatorId,
                creatorId);

        challengeService.confirm(
                challengeId,
                inviteeId,
                inviteeId);

        mockMvc.perform(
                get("/api/challenges/{id}", challengeId)
                        .header("X-Actor-Id", creatorId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge.status")
                        .value("DISPUTED"))
                .andExpect(jsonPath("$.confirmations.length()")
                        .value(2))
                .andExpect(jsonPath("$.winnerId").doesNotExist());
    }

    @Test
    void shouldRejectUnknownActor()
            throws Exception {

        mockMvc.perform(
                get("/api/challenges")
                        .header("X-Actor-Id", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectMissingActorHeader()
            throws Exception {

        mockMvc.perform(get("/api/challenges"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturnNotFoundForUnknownChallenge()
            throws Exception {

        mockMvc.perform(
                get("/api/challenges/{id}", UUID.randomUUID())
                        .header("X-Actor-Id", creatorId.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldPreventAccessByNonParticipant()
            throws Exception {

        UUID challengeId = createChallenge();

        UUID outsiderId = userRepository
                .save(new User("Outsider"))
                .getId();

        mockMvc.perform(
                get("/api/challenges")
                        .header("X-Actor-Id", outsiderId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(
                get("/api/challenges/{id}", challengeId)
                        .header("X-Actor-Id", outsiderId.toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldReturnCancelledChallenge()
            throws Exception {

        UUID challengeId = createChallenge();

        challengeService.cancel(challengeId, creatorId);

        mockMvc.perform(
                get("/api/challenges/{id}", challengeId)
                        .header("X-Actor-Id", creatorId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge.status")
                        .value("CANCELLED"))
                .andExpect(jsonPath("$.confirmations.length()")
                        .value(0));
    }
}