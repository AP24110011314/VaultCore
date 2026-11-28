package com.vaultcore.wallet.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateAssetRequestDto(
        @NotBlank(message = "Asset name is required")
        @Size(max = 50, message = "Asset name must not exceed 50 characters")
        String name,

        @NotBlank(message = "Asset code is required")
        @Size(max = 50, message = "Asset code must not exceed 50 characters")
        @Pattern(regexp = "^[A-Za-z0-9_]+$", message = "Asset code must be alphanumeric with underscores")
        String code
) {
}
