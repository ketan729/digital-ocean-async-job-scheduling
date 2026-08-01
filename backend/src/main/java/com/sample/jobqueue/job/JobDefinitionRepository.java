package com.sample.jobqueue.job;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JobDefinitionRepository extends JpaRepository<JobDefinition, UUID> {

    Optional<JobDefinition> findByIdempotencyKey(String idempotencyKey);

    @Query("""
            select d from JobDefinition d
            where d.status = com.sample.jobqueue.job.DefinitionStatus.ACTIVE
              and d.nextFireAt is not null
              and d.nextFireAt <= :now
            order by d.nextFireAt asc
            """)
    List<JobDefinition> findDueDefinitions(@Param("now") Instant now, Pageable pageable);
}
