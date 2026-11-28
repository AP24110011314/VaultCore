package com.vaultcore.wallet.dto.response;

import com.vaultcore.wallet.enums.TransactionType;
import java.time.Instant;
import java.util.UUID;

public record BalanceHistoryPointDto(
        UUID transactionId,
        TransactionType transactionType,
        Long amount,
        Long balanceAfter,
        Instant createdAt
) {
}
