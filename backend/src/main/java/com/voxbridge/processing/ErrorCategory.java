package com.voxbridge.processing;

import com.voxbridge.audio.AudioProcessingException;
import com.voxbridge.common.ExternalProviderException;
import com.voxbridge.storage.StorageException;

public enum ErrorCategory {
    TRANSIENT_PROVIDER,
    NON_RETRYABLE_PROVIDER,
    MEDIA_PROCESSING,
    STORAGE,
    INTERNAL;

    public static ErrorCategory classify(Throwable ex) {
        Throwable curr = ex;
        while (curr != null) {
            if (curr instanceof ExternalProviderException providerEx) {
                return providerEx.isRetryable() ? TRANSIENT_PROVIDER : NON_RETRYABLE_PROVIDER;
            }
            if (curr instanceof AudioProcessingException) {
                return MEDIA_PROCESSING;
            }
            if (curr instanceof StorageException) {
                return STORAGE;
            }
            curr = curr.getCause();
        }
        return INTERNAL;
    }
}
