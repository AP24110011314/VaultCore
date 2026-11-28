package com.vaultcore.wallet.exception;

/**
 * Thrown when a client exceeds an endpoint rate limit (for example receiver directory lookups).
 */
public class TooManyRequestsException extends RuntimeException {

    public TooManyRequestsException(String message) {
        super(message);
    }
}
