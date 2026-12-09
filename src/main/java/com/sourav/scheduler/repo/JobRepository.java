package com.sourav.scheduler.repo;

import com.sourav.scheduler.model.Job;
import com.sourav.scheduler.model.JobStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;


public interface JobRepository extends JpaRepository<Job, String> {

    Optional<Job> findByIdempotencyKey(String idempotencyKey);

    List<Job> findByClaimTokenAndStatus(String claimToken, JobStatus status);

    List<Job> findByStatusOrderByUpdatedAtDesc(JobStatus status, Pageable pageable);

    List<Job> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @Query("select j.status, count(j) from Job j group by j.status")
    List<Object[]> countByStatus();


    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE jobs
               SET status = 'RUNNING', locked_by = :worker, claim_token = :token,
                   lease_until = :lease, attempts = attempts + 1,
                   started_at = :now, updated_at = :now
             WHERE status = 'QUEUED'
               AND id IN (SELECT id FROM (
                      SELECT id FROM jobs
                       WHERE status = 'QUEUED' AND run_at <= :now
                       ORDER BY priority DESC, run_at ASC
                       LIMIT :batch) picked)
            """, nativeQuery = true)
    int claimBatch(@Param("worker") String worker,
                   @Param("token") String token,
                   @Param("lease") Instant lease,
                   @Param("now") Instant now,
                   @Param("batch") int batch);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE jobs SET lease_until = :lease, updated_at = :now
             WHERE locked_by = :worker AND status = 'RUNNING'
            """, nativeQuery = true)
    int heartbeat(@Param("worker") String worker, @Param("lease") Instant lease, @Param("now") Instant now);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE jobs SET status = 'SUCCEEDED', result = :result, last_error = '',
                   finished_at = :now, updated_at = :now, locked_by = '', lease_until = :now
             WHERE id = :id AND claim_token = :token AND status = 'RUNNING'
            """, nativeQuery = true)
    int markSucceeded(@Param("id") String id, @Param("token") String token,
                      @Param("result") String result, @Param("now") Instant now);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE jobs SET status = 'QUEUED', run_at = :nextRun, last_error = :error,
                   updated_at = :now, locked_by = '', claim_token = '', lease_until = :now
             WHERE id = :id AND claim_token = :token AND status = 'RUNNING'
            """, nativeQuery = true)
    int markForRetry(@Param("id") String id, @Param("token") String token,
                     @Param("nextRun") Instant nextRun, @Param("error") String error,
                     @Param("now") Instant now);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE jobs SET status = 'DEAD', last_error = :error, finished_at = :now,
                   updated_at = :now, locked_by = '', lease_until = :now
             WHERE id = :id AND claim_token = :token AND status = 'RUNNING'
            """, nativeQuery = true)
    int markDead(@Param("id") String id, @Param("token") String token,
                 @Param("error") String error, @Param("now") Instant now);


    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE jobs
               SET status = CASE WHEN attempts >= max_attempts THEN 'DEAD' ELSE 'QUEUED' END,
                   run_at = :now, locked_by = '', claim_token = '',
                   last_error = 'Lease expired (worker crashed or stalled)',
                   updated_at = :now
             WHERE status = 'RUNNING' AND lease_until < :now
            """, nativeQuery = true)
    int reapExpired(@Param("now") Instant now);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE jobs SET status = 'CANCELLED', finished_at = :now, updated_at = :now
             WHERE id = :id AND status = 'QUEUED'
            """, nativeQuery = true)
    int cancelIfQueued(@Param("id") String id, @Param("now") Instant now);

   @Transactional
    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE jobs SET status = 'QUEUED', attempts = 0, run_at = :now, updated_at = :now,
                   finished_at = NULL
             WHERE id = :id AND status IN ('DEAD', 'CANCELLED')
            """, nativeQuery = true)
    int requeue(@Param("id") String id, @Param("now") Instant now);
}
