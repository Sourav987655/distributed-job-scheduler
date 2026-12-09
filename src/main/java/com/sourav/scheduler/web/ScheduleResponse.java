package com.sourav.scheduler.web;

import com.sourav.scheduler.model.Schedule;

import java.time.Instant;

public record ScheduleResponse(
        String id, String name, String cron, String jobType, String payload, int priority,
        int maxAttempts, boolean enabled, Instant nextFireAt, Instant lastFiredAt, Instant createdAt) {

    public static ScheduleResponse from(Schedule s) {
        return new ScheduleResponse(s.getId(), s.getName(), s.getCron(), s.getJobType(), s.getPayload(),
                s.getPriority(), s.getMaxAttempts(), s.isEnabled(), s.getNextFireAt(), s.getLastFiredAt(),
                s.getCreatedAt());
    }
}
