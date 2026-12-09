package com.sourav.scheduler;

import com.sourav.scheduler.model.Job;
import com.sourav.scheduler.model.JobStatus;
import com.sourav.scheduler.repo.JobRepository;
import com.sourav.scheduler.service.JobService;
import com.sourav.scheduler.service.LeaseReaper;
import com.sourav.scheduler.service.ScheduleService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1",
        "scheduler.worker.poll-interval-ms=100",
        "scheduler.worker.heartbeat-interval-ms=200",
        "scheduler.reaper.interval-ms=3600000",
        "scheduler.retry.base-delay-ms=50",
        "scheduler.retry.max-delay-ms=200",
        "scheduler.cron.tick-interval-ms=200"
})
class JobSchedulerIntegrationTest {

    @Autowired JobService jobService;
    @Autowired JobRepository jobRepository;
    @Autowired LeaseReaper leaseReaper;
    @Autowired ScheduleService scheduleService;

    private JobStatus statusOf(String id) {
        return jobService.get(id).getStatus();
    }

    @Test
    void echoJobRunsToCompletion() {
        Job job = jobService.create("ECHO", "{\"hello\":\"world\"}", 0, 3, null, null, null);

        await().atMost(Duration.ofSeconds(10)).until(() -> statusOf(job.getId()) == JobStatus.SUCCEEDED);

        Job done = jobService.get(job.getId());
        assertThat(done.getAttempts()).isEqualTo(1);
        assertThat(done.getResult()).contains("world");
    }

    @Test
    void failingJobIsRetriedThenDeadLetteredAndCanBeReplayed() {
        Job job = jobService.create("FLAKY", "{\"failureRate\":1.0}", 0, 2, null, null, null);

        await().atMost(Duration.ofSeconds(10)).until(() -> statusOf(job.getId()) == JobStatus.DEAD);

        Job dead = jobService.get(job.getId());
        assertThat(dead.getAttempts()).isEqualTo(2);
        assertThat(dead.getLastError()).contains("Simulated failure");

        Job replayed = jobService.requeue(job.getId());
        assertThat(replayed.getAttempts()).isZero();
        assertThat(replayed.getStatus()).isIn(JobStatus.QUEUED, JobStatus.RUNNING, JobStatus.DEAD);
    }

    @Test
    void sameIdempotencyKeyReturnsSameJob() {
        String key = "order-" + UUID.randomUUID();
        Job first = jobService.create("ECHO", "{}", 0, 3, null, key, null);
        Job second = jobService.create("ECHO", "{}", 0, 3, null, key, null);
        assertThat(second.getId()).isEqualTo(first.getId());
    }

    @Test
    void delayedJobDoesNotRunEarlyAndCanBeCancelled() {
        Job job = jobService.create("ECHO", "{}", 0, 3, Instant.now().plusSeconds(3600), null, null);
        assertThat(statusOf(job.getId())).isEqualTo(JobStatus.QUEUED);

        Job cancelled = jobService.cancel(job.getId());
        assertThat(cancelled.getStatus()).isEqualTo(JobStatus.CANCELLED);
    }

    @Test
    void unknownJobTypeIsRejected() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> jobService.create("NOPE", "{}", 0, 3, null, null, null));
    }

    @Test
    void jobWithExpiredLeaseIsRecoveredAndCompleted() {
        Instant now = Instant.now();
        Job orphan = new Job();
        orphan.setId(UUID.randomUUID().toString());
        orphan.setJobType("ECHO");
        orphan.setPayload("{\"recovered\":true}");
        orphan.setStatus(JobStatus.RUNNING);
        orphan.setPriority(0);
        orphan.setAttempts(1);
        orphan.setMaxAttempts(3);
        orphan.setRunAt(now.minusSeconds(60));
        orphan.setLeaseUntil(now.minusSeconds(30));
        orphan.setLockedBy("crashed-worker");
        orphan.setClaimToken(UUID.randomUUID().toString());
        orphan.setCreatedAt(now);
        orphan.setUpdatedAt(now);
        jobRepository.saveAndFlush(orphan);

        leaseReaper.reapOnce();

        await().atMost(Duration.ofSeconds(10)).until(() -> statusOf(orphan.getId()) == JobStatus.SUCCEEDED);
        assertThat(jobService.get(orphan.getId()).getAttempts()).isEqualTo(2);
    }

    @Test
    void cronScheduleSpawnsJobsWithoutDuplicates() {
        var schedule = scheduleService.create("every-second-" + UUID.randomUUID(), "* * * * * *",
                "ECHO", "{}", 0, 3);

        await().atMost(Duration.ofSeconds(10)).until(() ->
                jobRepository.findAll().stream().filter(j -> schedule.getId().equals(j.getScheduleId())).count() >= 2);

        var keys = jobRepository.findAll().stream()
                .filter(j -> schedule.getId().equals(j.getScheduleId()))
                .map(Job::getIdempotencyKey).toList();
        assertThat(keys).doesNotHaveDuplicates();

        scheduleService.setEnabled(schedule.getId(), false);
    }
}
