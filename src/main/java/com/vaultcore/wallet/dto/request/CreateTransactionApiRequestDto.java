package com.vaultcore.wallet.dto.request;

import com.vaultcore.wallet.enums.TransactionType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * REST request DTO for single-account transactions (TOPUP, BONUS, SPEND).
 * For non-admin callers, {@code email} is optional because the acting user is
 * always resolved from the authenticated principal; any mismatching non-blank email
 * is rejected as forbidden unless an ADMIN explicitly specifies a target user.
 */
public record CreateTransactionApiRequestDto(
        @NotBlank(message = "idempotencyKey must not be blank")
        String idempotencyKey,

        String email,

        @NotBlank(message = "assetCode must not be blank")
        String assetCode,

        @NotNull(message = "type must not be null")
        TransactionType type,

        @NotNull(message = "amount must not be null")
        @Min(value = 1, message = "amount must be at least 1")
        Long amount
) {
}
