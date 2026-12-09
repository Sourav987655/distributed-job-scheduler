package com.sourav.scheduler.repo;

import com.sourav.scheduler.model.Schedule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ScheduleRepository extends JpaRepository<Schedule, String> {

    Optional<Schedule> findByName(String name);

    List<Schedule> findByEnabledTrueAndNextFireAtLessThanEqual(Instant now);

    /**
     * Compare-and-set on next_fire_at: exactly one instance wins the right to fire a given tick,
     * so a cron schedule never double-fires when several instances are running.
     */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE schedules SET next_fire_at = :next, last_fired_at = :now
             WHERE id = :id AND next_fire_at = :expected AND enabled = TRUE
            """, nativeQuery = true)
    int advance(@Param("id") String id, @Param("expected") Instant expected,
                @Param("next") Instant next, @Param("now") Instant now);
}
