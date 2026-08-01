package com.sample.jobqueue.job;

public enum RunStatus {
    PENDING,
    QUEUED,
    RUNNING,
    RETRYING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
    DLQ
}
