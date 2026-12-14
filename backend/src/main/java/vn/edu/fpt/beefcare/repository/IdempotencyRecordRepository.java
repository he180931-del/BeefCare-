package vn.edu.fpt.beefcare.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import vn.edu.fpt.beefcare.domain.IdempotencyRecord;

@Repository
public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, Long> {
    Optional<IdempotencyRecord> findByActorIdAndFarmScopeAndActionAndIdempotencyKey(
        Long actorId, Long farmScope, String action, String idempotencyKey
    );

    /** JOB-08 (D97): replay records older than the retention cutoff, oldest first. */
    @Query("select r.id from IdempotencyRecord r where r.createdAt < :before order by r.id")
    List<Long> findIdsCreatedBefore(@Param("before") Instant before, Pageable page);

    @Modifying
    @Query("delete from IdempotencyRecord r where r.id in :ids")
    int deleteByIdIn(@Param("ids") Collection<Long> ids);
}
