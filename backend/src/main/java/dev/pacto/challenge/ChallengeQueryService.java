package dev.pacto.challenge;

import dev.pacto.challenge.dto.ChallengeViewResponse;
import dev.pacto.challenge.repository.ChallengeRepository;
import dev.pacto.challenge.repository.ConfirmationRepository;
import dev.pacto.user.repository.UserRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ)
public class ChallengeQueryService {

    private final ChallengeRepository challengeRepository;
    private final ConfirmationRepository confirmationRepository;
    private final UserRepository userRepository;

    public ChallengeQueryService(
            ChallengeRepository challengeRepository,
            ConfirmationRepository confirmationRepository,
            UserRepository userRepository) {

        this.challengeRepository = challengeRepository;
        this.confirmationRepository = confirmationRepository;
        this.userRepository = userRepository;
    }

    public List<ChallengeViewResponse> getChallenges(
            UUID actorId) {

        validateActor(actorId);

        List<Challenge> challenges =
                challengeRepository.findByParticipantId(actorId);

        if (challenges.isEmpty()) {
            return List.of();
        }

        List<UUID> challengeIds = challenges.stream()
                .map(Challenge::getId)
                .toList();

        Map<UUID, List<Confirmation>> confirmationsByChallenge =
                confirmationRepository
                        .findByChallengeIdInOrderByCreatedAtAscIdAsc(
                                challengeIds)
                        .stream()
                        .collect(Collectors.groupingBy(
                                Confirmation::getChallengeId));

        return challenges.stream()
                .map(challenge ->
                        ChallengeViewResponse.from(
                                challenge,
                                confirmationsByChallenge.getOrDefault(
                                        challenge.getId(),
                                        List.of())))
                .toList();
    }

    public ChallengeViewResponse getChallenge(
            UUID challengeId,
            UUID actorId) {

        validateActor(actorId);

        Challenge challenge = challengeRepository
                .findById(challengeId)
                .orElseThrow(() ->
                        new ChallengeNotFoundException(challengeId));

        if (!challenge.isParticipant(actorId)) {
            throw new InvalidChallengeActorException(
                    "Only challenge participants can access the challenge");
        }

        List<Confirmation> confirmations =
                confirmationRepository
                        .findByChallengeIdInOrderByCreatedAtAscIdAsc(
                                List.of(challengeId));

        return ChallengeViewResponse.from(
                challenge,
                confirmations);
    }

    private void validateActor(UUID actorId) {
        if (userRepository.findById(actorId).isEmpty()) {
            throw new InvalidChallengeActorException(
                    "Unknown challenge actor");
        }
    }
}