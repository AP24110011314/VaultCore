package com.vaultcore.wallet.dto.response;

import java.util.UUID;

public record AdminAccountResponseDto(
        UUID accountId,
        UUID userId,
        String email,
        String assetCode,
        String assetName,
        Long balance
) {
}
