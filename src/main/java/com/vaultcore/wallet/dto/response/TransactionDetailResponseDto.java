package com.vaultcore.wallet.dto.response;

import com.vaultcore.wallet.enums.Status;
import com.vaultcore.wallet.enums.TransactionType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record TransactionDetailResponseDto(
        UUID transactionId,
        TransactionType transactionType,
        Status status,
        String idempotencyKey,
        Instant createdAt,
        String assetCode,
        String assetName,
        Long amount,
        UUID originalTransactionId,
        UUID reversedByTransactionId,
        String reversalReason,
        List<LedgerEntryDetailDto> entries
) {
}
