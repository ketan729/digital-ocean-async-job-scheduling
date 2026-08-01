package com.sample.jobqueue.worker;

import com.sample.jobqueue.job.JobRun;

public interface Worker {

    String getId();

    boolean isIdle();

    JobResult execute(JobRun run);
}
