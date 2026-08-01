package com.sample.jobqueue.job;

public enum Priority {
    P1,
    P2,
    P3;

    public String readyQueueName() {
        return name();
    }

    public String dlqName() {
        return name() + "_DLQ";
    }

    public static Priority fromQueueName(String queueName) {
        if (queueName == null) {
            throw new IllegalArgumentException("queueName required");
        }
        String name = queueName.toUpperCase();
        if (name.endsWith("_DLQ")) {
            name = name.substring(0, name.length() - 4);
        }
        return Priority.valueOf(name);
    }

    public static boolean isDlq(String queueName) {
        return queueName != null && queueName.toUpperCase().endsWith("_DLQ");
    }
}
