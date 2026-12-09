package com.sourav.scheduler.service;

import com.sourav.scheduler.model.Schedule;
import com.sourav.scheduler.repo.ScheduleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class ScheduleService {

    private static final Logger log = LoggerFactory.getLogger(ScheduleService.class);

    private final ScheduleRepository schedules;
    private final JobService jobService;

    public ScheduleService(ScheduleRepository schedules, JobService jobService) {
        this.schedules = schedules;
        this.jobService = jobService;
    }

    public Schedule create(String name, String cron, String jobType, String payload,
                           int priority, int maxAttempts) {
        Instant next = nextFire(cron, Instant.now());
        if (schedules.findByName(name).isPresent()) {
            throw new ConflictException("Schedule '" + name + "' already exists");
        }
        Schedule s = new Schedule();
        s.setId(UUID.randomUUID().toString());
        s.setName(name);
        s.setCron(cron);
        s.setJobType(jobType);
        s.setPayload(payload == null ? "{}" : payload);
        s.setPriority(priority);
        s.setMaxAttempts(maxAttempts);
        s.setEnabled(true);
        s.setNextFireAt(next);
        s.setCreatedAt(Instant.now());
        try {
            return schedules.saveAndFlush(s);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("Schedule '" + name + "' already exists");
        }
    }

    public List<Schedule> list() {
        return schedules.findAll();
    }

    public Schedule get(String id) {
        return schedules.findById(id).orElseThrow(() -> new NotFoundException("Schedule " + id + " not found"));
    }

    public Schedule setEnabled(String id, boolean enabled) {
        Schedule s = get(id);
        s.setEnabled(enabled);
        if (enabled) {
            s.setNextFireAt(nextFire(s.getCron(), Instant.now()));
        }
        return schedules.save(s);
    }

    public void delete(String id) {
        get(id);
        schedules.deleteById(id);
    }

    /** Fires due schedules. Safe to run on every instance: see ScheduleRepository#advance. */
    @Scheduled(fixedDelayString = "${scheduler.cron.tick-interval-ms:1000}")
    public void tick() {
        Instant now = Instant.now();
        List<Schedule> due;
        try {
            due = schedules.findByEnabledTrueAndNextFireAtLessThanEqual(now);
        } catch (RuntimeException e) {
            log.warn("Schedule tick failed: {}", e.toString());
            return;
        }
        for (Schedule s : due) {
            try {
                Instant expected = s.getNextFireAt();
                // If we were down for a while we fire once (no backfill storm) and jump to the future.
                Instant next = nextFire(s.getCron(), now);
                if (schedules.advance(s.getId(), expected, next, now) == 1) {
                    String key = "schedule:" + s.getId() + ":" + expected.getEpochSecond();
                    jobService.create(s.getJobType(), s.getPayload(), s.getPriority(), s.getMaxAttempts(),
                            now, key, s.getId());
                    log.info("Schedule '{}' fired (next at {})", s.getName(), next);
                }
            } catch (RuntimeException e) {
                log.warn("Failed to fire schedule {}: {}", s.getName(), e.toString());
            }
        }
    }

    static Instant nextFire(String cron, Instant from) {
        if (!CronExpression.isValidExpression(cron)) {
            throw new IllegalArgumentException(
                    "Invalid cron '" + cron + "'. Use 6 fields: second minute hour day-of-month month day-of-week");
        }
        ZonedDateTime next = CronExpression.parse(cron).next(ZonedDateTime.ofInstant(from, ZoneOffset.UTC));
        if (next == null) {
            throw new IllegalArgumentException("Cron '" + cron + "' never fires");
        }
        return next.toInstant();
    }
}
