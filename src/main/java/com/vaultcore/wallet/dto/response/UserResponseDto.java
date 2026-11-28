package com.vaultcore.wallet.dto.response;

import java.util.UUID;

public record UserResponseDto(
        UUID userId,
        String name,
        String email,
        String role,
        boolean enabled,
        boolean hasPassword,
        boolean locked
) {
    public UserResponseDto(UUID userId, String name, String email) {
        this(userId, name, email, "USER", true, false, false);
    }
}
