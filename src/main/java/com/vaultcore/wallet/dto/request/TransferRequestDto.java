package com.vaultcore.wallet.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record TransferRequestDto(
        @NotBlank(message = "Sender email is required")
        @Email(message = "Invalid sender email format")
        String senderEmail,

        @NotBlank(message = "Receiver email is required")
        @Email(message = "Invalid receiver email format")
        String receiverEmail,

        @NotBlank(message = "Asset code is required")
        String assetCode,

        @NotNull(message = "Amount is required")
        @Positive(message = "Amount must be greater than 0")
        Long amount,

        @NotBlank(message = "Idempotency key is required")
        @Size(min = 1, max = 100, message = "Idempotency key must be between 1 and 100 characters")
        String idempotencyKey
) {
}
