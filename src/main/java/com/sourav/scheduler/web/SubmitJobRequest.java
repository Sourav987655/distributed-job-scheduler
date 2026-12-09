package com.sourav.scheduler.web;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

import java.time.Instant;


public record SubmitJobRequest(
        @NotBlank String type,
        JsonNode payload,
        @Min(-100) @Max(100) Integer priority,
        Instant runAt,
        @Min(0) Long delaySeconds,
        @Min(1) @Max(20) Integer maxAttempts,
        String idempotencyKey) {
}
