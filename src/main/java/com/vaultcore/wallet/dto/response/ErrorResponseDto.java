package com.vaultcore.wallet.dto.response;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.slf4j.MDC;

public record ErrorResponseDto(
        String error,
        String message,
        Instant timestamp,
        String requestId
) {
    public ErrorResponseDto(String error, String message) {
        this(error, message, Instant.now().truncatedTo(ChronoUnit.MICROS), MDC.get("requestId"));
    }

    public ErrorResponseDto(String error, String message, Instant timestamp) {
        this(error, message, timestamp, MDC.get("requestId"));
    }
}
