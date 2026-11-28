package com.vaultcore.wallet.dto.request;

import jakarta.validation.constraints.NotNull;

public record AdminSetEnabledRequestDto(
        @NotNull(message = "enabled must not be null")
        Boolean enabled
) {
}
