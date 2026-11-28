package com.vaultcore.wallet.dto.response;

import com.vaultcore.wallet.enums.AccountType;
import com.vaultcore.wallet.enums.LedgerEntryType;
import java.time.Instant;
import java.util.UUID;

public record LedgerEntryDetailDto(
        UUID entryId,
        UUID accountId,
        AccountType accountType,
        String owner,
        LedgerEntryType entryType,
        Long amount,
        Long balanceAfter,
        Instant createdAt
) {
}
