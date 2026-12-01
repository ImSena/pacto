package dev.pacto.challenge.dto;

import dev.pacto.challenge.Challenge;
import dev.pacto.challenge.Confirmation;
import dev.pacto.challenge.ChallengeStatus;

import java.util.List;
import java.util.UUID;

public record ChallengeViewResponse(
        ChallengeResponse challenge,
        List<ConfirmationResponse> confirmations,
        UUID winnerId) {

    public static ChallengeViewResponse from(
            Challenge challenge,
            List<Confirmation> confirmations) {

        UUID winnerId = null;

        if (challenge.getStatus() == ChallengeStatus.SETTLED) {
            winnerId = confirmations.stream()
                    .findFirst()
                    .orElseThrow(() ->
                            new IllegalStateException(
                                    "Settled challenge must have confirmations"))
                    .getWinnerId();
        }

        return new ChallengeViewResponse(
                ChallengeResponse.from(challenge),
                confirmations.stream()
                        .map(ConfirmationResponse::from)
                        .toList(),
                winnerId);
    }
}