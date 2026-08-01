package com.sample.jobqueue.job;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface JobRunRepository extends JpaRepository<JobRun, UUID> {

    List<JobRun> findByDefinitionIdOrderByFireIndexAsc(UUID definitionId, Pageable pageable);

    long countByDefinitionId(UUID definitionId);

    @Query("""
            select r from JobRun r
            where r.status in (com.sample.jobqueue.job.RunStatus.PENDING, com.sample.jobqueue.job.RunStatus.RETRYING)
              and r.nextRunnableAt <= :now
            order by r.nextRunnableAt asc
            """)
    List<JobRun> findRunnablePending(@Param("now") Instant now, Pageable pageable);

    @Query("""
            select r from JobRun r
            where r.status = com.sample.jobqueue.job.RunStatus.QUEUED
              and r.nextRunnableAt <= :now
            order by r.nextRunnableAt asc
            """)
    List<JobRun> findQueuedReady(@Param("now") Instant now, Pageable pageable);

    @Query("""
            select r from JobRun r
            where r.status = com.sample.jobqueue.job.RunStatus.RUNNING
              and r.leaseUntil is not null
              and r.leaseUntil < :now
            """)
    List<JobRun> findExpiredLeases(@Param("now") Instant now, Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update JobRun r
               set r.status = com.sample.jobqueue.job.RunStatus.RUNNING,
                   r.lockedBy = :workerId,
                   r.lockedAt = :now,
                   r.leaseUntil = :leaseUntil,
                   r.startedAt = coalesce(r.startedAt, :now),
                   r.updatedAt = :now,
                   r.version = r.version + 1
             where r.id = :id
               and r.version = :version
               and r.status in (
                    com.sample.jobqueue.job.RunStatus.QUEUED,
                    com.sample.jobqueue.job.RunStatus.RETRYING,
                    com.sample.jobqueue.job.RunStatus.PENDING
               )
               and (r.lockedBy is null or r.leaseUntil < :now)
            """)
    int claimRun(@Param("id") UUID id,
                 @Param("version") long version,
                 @Param("workerId") String workerId,
                 @Param("now") Instant now,
                 @Param("leaseUntil") Instant leaseUntil);
}
