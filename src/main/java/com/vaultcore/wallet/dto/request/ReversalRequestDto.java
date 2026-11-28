package com.vaultcore.wallet.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ReversalRequestDto(
        @NotBlank(message = "Idempotency key is required")
        @Size(min = 1, max = 100, message = "Idempotency key must be between 1 and 100 characters")
        String idempotencyKey,

        @Size(max = 255, message = "Reason must not exceed 255 characters")
        String reason
) {
}
