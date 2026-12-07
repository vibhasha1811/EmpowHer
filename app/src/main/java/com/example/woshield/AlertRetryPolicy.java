package com.example.woshield;

/**
 * Pure-Java exponential backoff calculator for emergency alert retries (2s -> 64s).
 */
public final class AlertRetryPolicy {

    public static final long INITIAL_DELAY_MS = 2_000L;
    public static final long MAX_DELAY_MS = 64_000L;
    public static final int MAX_ATTEMPTS = 6; // 2s, 4s, 8s, 16s, 32s, 64s

    private AlertRetryPolicy() {
    }

    /**
     * Returns the retry delay in milliseconds for the zero-based retry attempt:
     * attempt 0 -> 2000ms, 1 -> 4000ms, 2 -> 8000ms, 3 -> 16000ms, 4 -> 32000ms, >=5 -> 64000ms.
     */
    public static long getBackoffDelayMs(int attempt) {
        if (attempt <= 0) {
            return INITIAL_DELAY_MS;
        }
        int clampedShift = Math.min(attempt, 5);
        long delay = INITIAL_DELAY_MS * (1L << clampedShift);
        return Math.min(MAX_DELAY_MS, delay);
    }

    public static boolean shouldRetry(int attempt) {
        return attempt < MAX_ATTEMPTS;
    }
}
