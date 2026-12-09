package com.sourav.scheduler.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;
@Component
public class BackoffPolicy {

    private final long baseDelayMs;
    private final long maxDelayMs;

    public BackoffPolicy(@Value("${scheduler.retry.base-delay-ms:2000}") long baseDelayMs,
                         @Value("${scheduler.retry.max-delay-ms:300000}") long maxDelayMs) {
        this.baseDelayMs = baseDelayMs;
        this.maxDelayMs = maxDelayMs;
    }

    public long delayMillis(int attempt) {
        int exponent = Math.min(Math.max(attempt - 1, 0), 30);
        double raw = (double) baseDelayMs * Math.pow(2, exponent);
        double capped = Math.min(raw, (double) maxDelayMs);
        double jitter = 0.8 + ThreadLocalRandom.current().nextDouble() * 0.4;
        return Math.max(1L, (long) (capped * jitter));
    }
}
