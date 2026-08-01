package com.sample.jobqueue.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Arrays;
import java.util.List;

@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private String workers = "w1,w2,w3";
    private long dispatchIntervalMs = 250;
    private int materializeBatchSize = 15;
    private int readyPeekSize = 15;
    private int defaultMaxRuns = 100;
    private int absoluteMaxRuns = 500;
    private String corsOrigins = "http://localhost:5173,http://localhost:3000,http://localhost";

    public List<String> workerIds() {
        return Arrays.stream(workers.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    public List<String> corsOriginList() {
        return Arrays.stream(corsOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    public String getWorkers() {
        return workers;
    }

    public void setWorkers(String workers) {
        this.workers = workers;
    }

    public long getDispatchIntervalMs() {
        return dispatchIntervalMs;
    }

    public void setDispatchIntervalMs(long dispatchIntervalMs) {
        this.dispatchIntervalMs = dispatchIntervalMs;
    }

    public int getMaterializeBatchSize() {
        return materializeBatchSize;
    }

    public void setMaterializeBatchSize(int materializeBatchSize) {
        this.materializeBatchSize = materializeBatchSize;
    }

    public int getReadyPeekSize() {
        return readyPeekSize;
    }

    public void setReadyPeekSize(int readyPeekSize) {
        this.readyPeekSize = readyPeekSize;
    }

    public int getDefaultMaxRuns() {
        return defaultMaxRuns;
    }

    public void setDefaultMaxRuns(int defaultMaxRuns) {
        this.defaultMaxRuns = defaultMaxRuns;
    }

    public int getAbsoluteMaxRuns() {
        return absoluteMaxRuns;
    }

    public void setAbsoluteMaxRuns(int absoluteMaxRuns) {
        this.absoluteMaxRuns = absoluteMaxRuns;
    }

    public String getCorsOrigins() {
        return corsOrigins;
    }

    public void setCorsOrigins(String corsOrigins) {
        this.corsOrigins = corsOrigins;
    }
}
