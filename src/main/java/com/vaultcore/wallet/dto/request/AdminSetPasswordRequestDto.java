package com.vaultcore.wallet.dto.request;

import jakarta.validation.constraints.NotBlank;

public record AdminSetPasswordRequestDto(
        @NotBlank(message = "password must not be blank")
        String password
) {
}
