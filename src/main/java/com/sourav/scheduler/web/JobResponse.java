package com.sourav.scheduler.web;

import com.sourav.scheduler.model.Job;
import com.sourav.scheduler.model.JobStatus;

import java.time.Instant;

public record JobResponse(
        String id, String type, String payload, JobStatus status, int priority,
        int attempts, int maxAttempts, Instant runAt, Instant leaseUntil, String lockedBy,
        String idempotencyKey, String scheduleId, String lastError, String result,
        Instant createdAt, Instant updatedAt, Instant startedAt, Instant finishedAt) {

    public static JobResponse from(Job j) {
        boolean running = j.getStatus() == JobStatus.RUNNING;
        return new JobResponse(j.getId(), j.getJobType(), j.getPayload(), j.getStatus(), j.getPriority(),
                j.getAttempts(), j.getMaxAttempts(), j.getRunAt(),
                running ? j.getLeaseUntil() : null,
                running ? j.getLockedBy() : null,
                j.getIdempotencyKey(), j.getScheduleId(),
                blankToNull(j.getLastError()), blankToNull(j.getResult()),
                j.getCreatedAt(), j.getUpdatedAt(), j.getStartedAt(), j.getFinishedAt());
    }

    private static String blankToNull(String s) {
        return (s == null || s.isEmpty()) ? null : s;
    }
}
