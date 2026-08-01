package com.sample.jobqueue.job;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface JobLogRepository extends JpaRepository<JobLog, Long> {

    List<JobLog> findByRunIdOrderByAtAsc(UUID runId);

    List<JobLog> findByDefinitionIdOrderByAtAsc(UUID definitionId, Pageable pageable);

    List<JobLog> findByDefinitionIdAndRunIdOrderByAtAsc(UUID definitionId, UUID runId, Pageable pageable);
}
