package com.sample.jobqueue.job;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PriorityTest {

    @Test
    void queueNames_andParsing() {
        assertEquals("P1", Priority.P1.readyQueueName());
        assertEquals("P1_DLQ", Priority.P1.dlqName());
        assertEquals(Priority.P2, Priority.fromQueueName("P2"));
        assertEquals(Priority.P3, Priority.fromQueueName("p3_dlq"));
        assertTrue(Priority.isDlq("P1_DLQ"));
        assertFalse(Priority.isDlq("P1"));
    }
}
