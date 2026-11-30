package dev.pacto.user.dto;

import java.util.UUID;

public record UserResponse(
        UUID id,
        String displayName) {
}