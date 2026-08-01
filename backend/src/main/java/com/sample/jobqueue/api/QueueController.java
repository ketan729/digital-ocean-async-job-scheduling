package com.sample.jobqueue.api;

import com.sample.jobqueue.api.dto.QueueRemoveRequest;
import com.sample.jobqueue.api.dto.QueueRemoveResponse;
import com.sample.jobqueue.api.dto.QueuesResponse;
import com.sample.jobqueue.service.JobService;
import com.sample.jobqueue.worker.WorkerFactory;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class QueueController {

    private final JobService jobService;
    private final WorkerFactory workerFactory;

    public QueueController(JobService jobService, WorkerFactory workerFactory) {
        this.jobService = jobService;
        this.workerFactory = workerFactory;
    }

    @GetMapping("/queues")
    public QueuesResponse queues() {
        return jobService.getQueues();
    }

    @DeleteMapping("/queues/{queueName}/jobs")
    public QueueRemoveResponse remove(@PathVariable String queueName, @RequestBody QueueRemoveRequest request) {
        return jobService.removeFromQueue(queueName, request);
    }

    @GetMapping("/workers")
    public List<WorkerFactory.WorkerView> workers() {
        return workerFactory.allWorkers();
    }
}
