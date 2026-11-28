package com.vaultcore.wallet.dto.response;

/**
 * Minimal recipient verification response returned for transfer receiver lookups.
 */
public record ReceiverLookupDto(
        String displayName
) {
}
