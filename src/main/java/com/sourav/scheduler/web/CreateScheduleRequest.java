package com.sourav.scheduler.web;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;


public record CreateScheduleRequest(
        @NotBlank String name,
        @NotBlank String cron,
        @NotBlank String jobType,
        JsonNode payload,
        @Min(-100) @Max(100) Integer priority,
        @Min(1) @Max(20) Integer maxAttempts) {
}
