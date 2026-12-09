package com.sourav.scheduler.service;

import com.sourav.scheduler.handler.HandlerRegistry;
import com.sourav.scheduler.handler.JobContext;
import com.sourav.scheduler.handler.JobHandler;
import com.sourav.scheduler.model.Job;
import com.sourav.scheduler.model.JobStatus;
import com.sourav.scheduler.repo.JobRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.net.InetAddress;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;


@Service
public class WorkerService {

    private static final Logger log = LoggerFactory.getLogger(WorkerService.class);
    private static final int MAX_ERROR_LENGTH = 1900;
    private static final int MAX_RESULT_LENGTH = 3900;

    private final JobRepository jobs;
    private final HandlerRegistry registry;
    private final BackoffPolicy backoff;
    private final String workerId;
    private final int concurrency;
    private final int batchSize;
    private final long leaseMs;
    private final long shutdownWaitSeconds;

    private final ThreadPoolExecutor executor;
    private final AtomicInteger inFlight = new AtomicInteger();
    private volatile boolean accepting = true;

    private final Counter succeeded;
    private final Counter retried;
    private final Counter dead;
    private final Counter lostLease;

    public WorkerService(JobRepository jobs,
                         HandlerRegistry registry,
                         BackoffPolicy backoff,
                         MeterRegistry meters,
                         @Value("${scheduler.worker.id:}") String configuredId,
                         @Value("${scheduler.worker.concurrency:4}") int concurrency,
                         @Value("${scheduler.worker.batch-size:10}") int batchSize,
                         @Value("${scheduler.worker.lease-ms:30000}") long leaseMs,
                         @Value("${scheduler.worker.shutdown-wait-seconds:20}") long shutdownWaitSeconds) {
        this.jobs = jobs;
        this.registry = registry;
        this.backoff = backoff;
        this.workerId = (configuredId == null || configuredId.isBlank()) ? generateWorkerId() : configuredId;
        this.concurrency = Math.max(1, concurrency);
        this.batchSize = Math.max(1, batchSize);
        this.leaseMs = leaseMs;
        this.shutdownWaitSeconds = shutdownWaitSeconds;

        AtomicInteger threadCounter = new AtomicInteger();
        ThreadFactory factory = runnable -> {
            Thread t = new Thread(runnable, "job-worker-" + threadCounter.incrementAndGet());
            t.setDaemon(false);
            return t;
        };
        this.executor = new ThreadPoolExecutor(this.concurrency, this.concurrency, 0L,
                TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(), factory);

        this.succeeded = Counter.builder("scheduler.jobs").tag("outcome", "succeeded").register(meters);
        this.retried = Counter.builder("scheduler.jobs").tag("outcome", "retried").register(meters);
        this.dead = Counter.builder("scheduler.jobs").tag("outcome", "dead").register(meters);
        this.lostLease = Counter.builder("scheduler.jobs").tag("outcome", "lost_lease").register(meters);
        meters.gauge("scheduler.jobs.inflight", inFlight);

        log.info("Worker {} started: concurrency={}, batchSize={}, leaseMs={}", workerId, this.concurrency,
                this.batchSize, leaseMs);
    }

    public String getWorkerId() {
        return workerId;
    }

    public int getInFlight() {
        return inFlight.get();
    }

    public int getConcurrency() {
        return concurrency;
    }

    @Scheduled(fixedDelayString = "${scheduler.worker.poll-interval-ms:1000}")
    public void poll() {
        if (!accepting) {
            return;
        }
        int free = concurrency - inFlight.get();
        if (free <= 0) {
            return;
        }
        Instant now = Instant.now();
        String token = UUID.randomUUID().toString();
        int claimed;
        try {
            claimed = jobs.claimBatch(workerId, token, now.plusMillis(leaseMs), now, Math.min(free, batchSize));
        } catch (RuntimeException e) {
            log.warn("Polling failed: {}", e.toString());
            return;
        }
        if (claimed == 0) {
            return;
        }
        List<Job> claimedJobs = jobs.findByClaimTokenAndStatus(token, JobStatus.RUNNING);
        for (Job job : claimedJobs) {
            inFlight.incrementAndGet();
            try {
                executor.execute(() -> {
                    try {
                        process(job);
                    } finally {
                        inFlight.decrementAndGet();
                    }
                });
            } catch (RejectedExecutionException e) {
                // Shutting down: leave the job RUNNING; the lease reaper will re-queue it.
                inFlight.decrementAndGet();
            }
        }
    }

    @Scheduled(fixedDelayString = "${scheduler.worker.heartbeat-interval-ms:5000}")
    public void heartbeat() {
        if (inFlight.get() == 0) {
            return;
        }
        try {
            Instant now = Instant.now();
            jobs.heartbeat(workerId, now.plusMillis(leaseMs), now);
        } catch (RuntimeException e) {
            log.warn("Heartbeat failed: {}", e.toString());
        }
    }

    private void process(Job job) {
        log.info("[{}] running job {} type={} attempt={}/{}", workerId, job.getId(), job.getJobType(),
                job.getAttempts(), job.getMaxAttempts());
        try {
            JobHandler handler = registry.find(job.getJobType());
            if (handler == null) {
                throw new IllegalStateException("No handler registered for type " + job.getJobType());
            }
            String result = handler.handle(new JobContext(job.getId(), job.getJobType(), job.getPayload(),
                    job.getAttempts()));
            int updated = jobs.markSucceeded(job.getId(), job.getClaimToken(),
                    truncate(result, MAX_RESULT_LENGTH), Instant.now());
            if (updated == 1) {
                succeeded.increment();
            } else {
                lostLease.increment();
                log.warn("Job {} finished but its lease was lost; result discarded", job.getId());
            }
        } catch (Throwable t) {
            if (t instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            handleFailure(job, t);
        }
    }

    private void handleFailure(Job job, Throwable t) {
        String error = truncate(t.getClass().getSimpleName() + ": " + t.getMessage(), MAX_ERROR_LENGTH);
        Instant now = Instant.now();
        try {
            int updated;
            if (job.getAttempts() >= job.getMaxAttempts()) {
                updated = jobs.markDead(job.getId(), job.getClaimToken(), error, now);
                if (updated == 1) {
                    dead.increment();
                    log.warn("Job {} moved to DEAD after {} attempts: {}", job.getId(), job.getAttempts(), error);
                }
            } else {
                long delay = backoff.delayMillis(job.getAttempts());
                updated = jobs.markForRetry(job.getId(), job.getClaimToken(), now.plusMillis(delay), error, now);
                if (updated == 1) {
                    retried.increment();
                    log.info("Job {} failed (attempt {}/{}), retrying in {}ms: {}", job.getId(),
                            job.getAttempts(), job.getMaxAttempts(), delay, error);
                }
            }
            if (updated == 0) {
                lostLease.increment();
                log.warn("Job {} failed but its lease was lost; outcome discarded", job.getId());
            }
        } catch (RuntimeException e) {
            log.error("Could not record failure of job {}; lease reaper will recover it", job.getId(), e);
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String generateWorkerId() {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            host = "worker";
        }
        return host + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    @PreDestroy
    public void shutdown() {
        accepting = false;
        executor.shutdown();
        try {
            if (!executor.awaitTermination(shutdownWaitSeconds, TimeUnit.SECONDS)) {
                log.warn("Worker {} forcing shutdown with {} jobs in flight", workerId, inFlight.get());
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
