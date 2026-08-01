package com.sample.jobqueue.service;

import com.sample.jobqueue.job.JobLog;
import com.sample.jobqueue.job.JobLogRepository;
import com.sample.jobqueue.job.JobRun;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class JobLogService {

    private final JobLogRepository jobLogRepository;

    public JobLogService(JobLogRepository jobLogRepository) {
        this.jobLogRepository = jobLogRepository;
    }

    @Transactional
    public void log(JobRun run, String level, String message, String workerId) {
        JobLog log = new JobLog();
        log.setRunId(run.getId());
        log.setDefinitionId(run.getDefinitionId());
        log.setAt(Instant.now());
        log.setLevel(level);
        log.setMessage(message.length() > 2000 ? message.substring(0, 2000) : message);
        log.setAttempt(run.getRetryCount() + 1);
        log.setWorkerId(workerId);
        jobLogRepository.save(log);
    }
}
