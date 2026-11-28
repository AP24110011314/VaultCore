package com.vaultcore.wallet.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * REST request DTO for peer-to-peer wallet transfers.
 * {@code senderEmail} is optional because the sender is always derived from
 * the authenticated principal; supplying a different sender is forbidden.
 */
public record TransferApiRequestDto(
        @NotBlank(message = "idempotencyKey must not be blank")
        String idempotencyKey,

        String senderEmail,

        @NotBlank(message = "receiverEmail must not be blank")
        String receiverEmail,

        @NotBlank(message = "assetCode must not be blank")
        String assetCode,

        @NotNull(message = "amount must not be null")
        @Min(value = 1, message = "amount must be at least 1")
        Long amount
) {
}
