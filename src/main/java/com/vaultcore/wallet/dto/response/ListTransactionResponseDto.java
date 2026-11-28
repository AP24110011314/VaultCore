package com.vaultcore.wallet.dto.response;

import com.vaultcore.wallet.enums.Status;
import com.vaultcore.wallet.enums.TransactionType;
import java.time.Instant;
import java.util.UUID;

public record ListTransactionResponseDto(
        UUID transactionId,
        TransactionType transactionType,
        Long amount,
        String assetCode,
        Status status,
        Instant createdAt,
        String direction,
        String counterpartyEmail,
        UUID reversedByTransactionId,
        UUID originalTransactionId,
        Long balanceAfter
) {
    public ListTransactionResponseDto(
            UUID transactionId,
            TransactionType transactionType,
            Status status,
            Instant createdAt
    ) {
        this(transactionId, transactionType, null, null, status, createdAt, null, null, null, null, null);
    }

    public ListTransactionResponseDto(
            UUID transactionId,
            TransactionType transactionType,
            Long amount,
            String assetCode,
            Status status,
            Instant createdAt
    ) {
        this(transactionId, transactionType, amount, assetCode, status, createdAt, null, null, null, null, null);
    }

    public ListTransactionResponseDto(
            UUID transactionId,
            TransactionType transactionType,
            Long amount,
            String assetCode,
            Status status,
            Instant createdAt,
            String direction,
            String counterpartyEmail,
            UUID reversedByTransactionId,
            UUID originalTransactionId
    ) {
        this(transactionId, transactionType, amount, assetCode, status, createdAt, direction, counterpartyEmail, reversedByTransactionId, originalTransactionId, null);
    }
}
