package dev.pacto.challenge.dto;

import dev.pacto.challenge.Confirmation;

import java.time.Instant;
import java.util.UUID;

public record ConfirmationResponse(
        UUID participantId,
        UUID winnerId,
        Instant createdAt) {

    public static ConfirmationResponse from(
            Confirmation confirmation) {

        return new ConfirmationResponse(
                confirmation.getParticipantId(),
                confirmation.getWinnerId(),
                confirmation.getCreatedAt());
    }
}