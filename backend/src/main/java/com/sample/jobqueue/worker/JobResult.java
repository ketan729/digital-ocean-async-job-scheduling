package com.sample.jobqueue.worker;

public record JobResult(boolean success, String message, boolean timeout) {

    public static JobResult ok(String message) {
        return new JobResult(true, message, false);
    }

    public static JobResult fail(String message) {
        return new JobResult(false, message, false);
    }

    public static JobResult timedOut(String message) {
        return new JobResult(false, message, true);
    }
}
