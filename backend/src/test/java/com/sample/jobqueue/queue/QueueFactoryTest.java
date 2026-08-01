package com.sample.jobqueue.queue;

import com.sample.jobqueue.job.Priority;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class QueueFactoryTest {

    @Test
    void createAllDefaultLanes_createsReadyAndDlqPairPerPriority() {
        QueueFactory factory = new QueueFactory();
        Map<Priority, PriorityLane> lanes = factory.createAllDefaultLanes();
        assertEquals(3, lanes.size());
        for (Priority priority : Priority.values()) {
            PriorityLane lane = lanes.get(priority);
            assertNotNull(lane);
            assertEquals(priority, lane.getPriority());
            assertNotNull(lane.getReadyQueue());
            assertNotNull(lane.getDlq());
        }
    }
}
