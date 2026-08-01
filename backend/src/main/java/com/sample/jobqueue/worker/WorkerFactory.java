package com.sample.jobqueue.worker;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sample.jobqueue.config.AppProperties;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class WorkerFactory {

    private final AppProperties appProperties;
    private final ObjectMapper objectMapper;
    private final Map<String, Worker> workers = new LinkedHashMap<>();

    public WorkerFactory(AppProperties appProperties, ObjectMapper objectMapper) {
        this.appProperties = appProperties;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    void initializeFromConfig() {
        for (String id : appProperties.workerIds()) {
            workers.put(id, createWorker(new WorkerConfig(id, "simulated")));
        }
    }

    public Worker createWorker(WorkerConfig config) {
        if ("simulated".equalsIgnoreCase(config.type()) || config.type() == null) {
            return new SimulatedWorker(config.id(), objectMapper);
        }
        throw new IllegalArgumentException("Unsupported worker type: " + config.type());
    }

    public List<Worker> getIdleWorkers() {
        List<Worker> idle = new ArrayList<>();
        for (Worker worker : workers.values()) {
            if (worker.isIdle()) {
                idle.add(worker);
            }
        }
        return idle;
    }

    public Optional<Worker> getWorker(String id) {
        return Optional.ofNullable(workers.get(id));
    }

    public List<WorkerView> allWorkers() {
        List<WorkerView> views = new ArrayList<>();
        for (Worker worker : workers.values()) {
            views.add(new WorkerView(worker.getId(), worker.isIdle()));
        }
        return views;
    }

    public boolean exists(String id) {
        return workers.containsKey(id);
    }

    public record WorkerView(String id, boolean idle) {
    }
}
