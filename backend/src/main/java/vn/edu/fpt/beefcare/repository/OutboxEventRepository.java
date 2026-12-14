package vn.edu.fpt.beefcare.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import vn.edu.fpt.beefcare.domain.OutboxEvent;

@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {
    @Query("select distinct e.eventType from OutboxEvent e where e.publishedAt is null and e.availableAt <= :now and (e.claimedUntil is null or e.claimedUntil < :now)")
    List<String> findDueEventTypes(@Param("now") Instant now);

    @Query("select e from OutboxEvent e where e.eventType in :eventTypes and e.publishedAt is null and e.availableAt <= :now and (e.claimedUntil is null or e.claimedUntil < :now) order by e.id")
    List<OutboxEvent> findDueByEventTypeIn(@Param("eventTypes") List<String> eventTypes, @Param("now") Instant now, Pageable pageable);

    @Query("select e from OutboxEvent e where e.publishedAt is null and e.availableAt <= :now and (e.claimedUntil is null or e.claimedUntil < :now) order by e.id")
    List<OutboxEvent> findDue(@Param("now") Instant now, Pageable pageable);

    @Modifying
    @Query("update OutboxEvent e set e.claimedUntil = :until, e.attempts = e.attempts + 1 where e.id = :id and e.publishedAt is null and e.availableAt <= :now and (e.claimedUntil is null or e.claimedUntil < :now)")
    int claim(@Param("id") Long id, @Param("now") Instant now, @Param("until") Instant until);

    /** JOB-08 (D97): already-published outbox events older than the retention cutoff, oldest first. */
    @Query("select e.id from OutboxEvent e where e.publishedAt is not null and e.publishedAt < :before order by e.id")
    List<Long> findIdsPublishedBefore(@Param("before") Instant before, Pageable page);

    @Modifying
    @Query("delete from OutboxEvent e where e.id in :ids")
    int deleteByIdIn(@Param("ids") Collection<Long> ids);
}
