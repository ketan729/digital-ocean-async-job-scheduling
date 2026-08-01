package com.sample.jobqueue.api;

import com.sample.jobqueue.api.dto.JobSubmitRequest;
import com.sample.jobqueue.api.dto.JobSubmitResponse;
import com.sample.jobqueue.api.dto.LogsResponse;
import com.sample.jobqueue.api.dto.RunResponse;
import com.sample.jobqueue.service.JobService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/jobs")
public class JobController {

    private final JobService jobService;

    public JobController(JobService jobService) {
        this.jobService = jobService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public JobSubmitResponse submit(@RequestBody JobSubmitRequest request) {
        return jobService.submit(request);
    }

    @GetMapping("/{jobId}")
    public RunResponse status(@PathVariable UUID jobId) {
        return jobService.getRun(jobId);
    }

    @GetMapping("/{jobId}/logs")
    public LogsResponse logs(@PathVariable UUID jobId) {
        return jobService.getRunLogs(jobId);
    }
}
