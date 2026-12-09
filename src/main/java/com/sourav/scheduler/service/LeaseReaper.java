package com.sourav.scheduler.service;

import com.sourav.scheduler.repo.JobRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
public class LeaseReaper {

    private static final Logger log = LoggerFactory.getLogger(LeaseReaper.class);

    private final JobRepository jobs;
    private final Counter reaped;

    public LeaseReaper(JobRepository jobs, MeterRegistry meters) {
        this.jobs = jobs;
        this.reaped = Counter.builder("scheduler.jobs").tag("outcome", "reaped").register(meters);
    }

    @Scheduled(fixedDelayString = "${scheduler.reaper.interval-ms:10000}")
    public void reapOnce() {
        try {
            int count = jobs.reapExpired(Instant.now());
            if (count > 0) {
                reaped.increment(count);
                log.warn("Reaped {} job(s) with expired leases", count);
            }
        } catch (RuntimeException e) {
            log.warn("Lease reaper failed: {}", e.toString());
        }
    }
}
