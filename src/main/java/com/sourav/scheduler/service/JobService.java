package com.sourav.scheduler.service;

import com.sourav.scheduler.handler.HandlerRegistry;
import com.sourav.scheduler.model.Job;
import com.sourav.scheduler.model.JobStatus;
import com.sourav.scheduler.repo.JobRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class JobService {

    private final JobRepository jobs;
    private final HandlerRegistry registry;

    public JobService(JobRepository jobs, HandlerRegistry registry) {
        this.jobs = jobs;
        this.registry = registry;
    }

    public Job create(String type, String payload, int priority, int maxAttempts,
                      Instant runAt, String idempotencyKey, String scheduleId) {
        if (!registry.supports(type)) {
            throw new IllegalArgumentException("Unknown job type '" + type + "'. Supported: " + registry.types());
        }
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            var existing = jobs.findByIdempotencyKey(idempotencyKey);
            if (existing.isPresent()) {
                return existing.get();
            }
        } else {
            idempotencyKey = null;
        }

        Instant now = Instant.now();
        Job job = new Job();
        job.setId(UUID.randomUUID().toString());
        job.setJobType(type);
        job.setPayload(payload == null ? "{}" : payload);
        job.setStatus(JobStatus.QUEUED);
        job.setPriority(priority);
        job.setAttempts(0);
        job.setMaxAttempts(maxAttempts);
        job.setRunAt(runAt == null ? now : runAt);
        job.setIdempotencyKey(idempotencyKey);
        job.setScheduleId(scheduleId);
        job.setCreatedAt(now);
        job.setUpdatedAt(now);
        try {
            return jobs.saveAndFlush(job);
        } catch (DataIntegrityViolationException e) {
            if (idempotencyKey != null) {
                return jobs.findByIdempotencyKey(idempotencyKey).orElseThrow(() -> e);
            }
            throw e;
        }
    }

    public Job get(String id) {
        return jobs.findById(id).orElseThrow(() -> new NotFoundException("Job " + id + " not found"));
    }

    public List<Job> list(JobStatus status, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 200));
        if (status == null) {
            return jobs.findAllByOrderByCreatedAtDesc(pageable);
        }
        return jobs.findByStatusOrderByUpdatedAtDesc(status, pageable);
    }

    public Job cancel(String id) {
        get(id);
        if (jobs.cancelIfQueued(id, Instant.now()) == 0) {
            throw new ConflictException("Job " + id + " can only be cancelled while QUEUED");
        }
        return get(id);
    }

    public Job requeue(String id) {
        get(id);
        if (jobs.requeue(id, Instant.now()) == 0) {
            throw new ConflictException("Job " + id + " can only be replayed from DEAD or CANCELLED");
        }
        return get(id);
    }

    public Map<JobStatus, Long> stats() {
        Map<JobStatus, Long> result = new EnumMap<>(JobStatus.class);
        for (JobStatus s : JobStatus.values()) {
            result.put(s, 0L);
        }
        for (Object[] row : jobs.countByStatus()) {
            result.put((JobStatus) row[0], ((Number) row[1]).longValue());
        }
        return result;
    }
}
