package com.sample.jobqueue.queue;

import com.sample.jobqueue.job.Priority;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;

@Component
public class QueueFactory {

    public PriorityLane createPriorityLane(Priority priority) {
        return new PriorityLane(priority);
    }

    public Map<Priority, PriorityLane> createAllDefaultLanes() {
        Map<Priority, PriorityLane> lanes = new EnumMap<>(Priority.class);
        for (Priority priority : Priority.values()) {
            lanes.put(priority, createPriorityLane(priority));
        }
        return lanes;
    }
}
