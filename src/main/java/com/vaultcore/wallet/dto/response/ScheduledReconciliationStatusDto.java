package com.vaultcore.wallet.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ScheduledReconciliationStatusDto(
        Instant lastRunAt,
        boolean passed,
        String summary,
        List<UUID> mismatchedAccountIds,
        List<UUID> invalidTransactionIds
) {
}
