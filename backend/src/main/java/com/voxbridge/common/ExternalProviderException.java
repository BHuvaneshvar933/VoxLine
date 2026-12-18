package com.voxbridge.common;

public class ExternalProviderException extends RuntimeException {
    private final boolean retryable;

    public ExternalProviderException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    public ExternalProviderException(String message, Throwable cause, boolean retryable) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean isRetryable() {
        return retryable;
    }
}
