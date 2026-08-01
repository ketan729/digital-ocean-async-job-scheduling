package com.sample.jobqueue.api;

import com.sample.jobqueue.api.dto.DefinitionResponse;
import com.sample.jobqueue.api.dto.LogsResponse;
import com.sample.jobqueue.api.dto.RunSummaryResponse;
import com.sample.jobqueue.service.JobService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/definitions")
public class DefinitionController {

    private final JobService jobService;

    public DefinitionController(JobService jobService) {
        this.jobService = jobService;
    }

    @GetMapping("/{definitionId}")
    public DefinitionResponse get(@PathVariable UUID definitionId) {
        return jobService.getDefinition(definitionId);
    }

    @GetMapping("/{definitionId}/runs")
    public List<RunSummaryResponse> runs(@PathVariable UUID definitionId,
                                         @RequestParam(defaultValue = "100") int limit) {
        return jobService.listRuns(definitionId, limit);
    }

    @GetMapping("/{definitionId}/logs")
    public LogsResponse logs(@PathVariable UUID definitionId,
                             @RequestParam(required = false) UUID runId,
                             @RequestParam(defaultValue = "200") int limit) {
        return jobService.getDefinitionLogs(definitionId, runId, limit);
    }
}
