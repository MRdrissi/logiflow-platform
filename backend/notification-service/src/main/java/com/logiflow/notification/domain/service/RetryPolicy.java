package com.logiflow.notification.domain.service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

// Five attempts in about 30 minutes. Empty when the failure is definitive.
public final class RetryPolicy {

    private static final List<Duration> DELAYS = List.of(
            Duration.ofMinutes(1), Duration.ofMinutes(4),
            Duration.ofMinutes(10), Duration.ofMinutes(15));

    private RetryPolicy() {
    }

    public static Optional<Duration> delayAfter(int failedAttempt) {
        return failedAttempt > DELAYS.size()
                ? Optional.empty() : Optional.of(DELAYS.get(failedAttempt - 1));
    }
}
