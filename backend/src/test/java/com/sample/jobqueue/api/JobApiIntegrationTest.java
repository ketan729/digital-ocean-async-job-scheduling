package com.sample.jobqueue.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class JobApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void submitStatusLogsAndQueues_endToEnd() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "name", "api-once",
                "priority", "P1",
                "scheduleType", "ONCE",
                "maxRetries", 1,
                "timeoutMs", 1000,
                "queueWaitTimeoutMs", 60000,
                "idempotencyKey", "api-" + UUID.randomUUID(),
                "payload", Map.of("durationMs", 5, "message", "hi")
        ));

        MvcResult submit = mockMvc.perform(post("/api/v1/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.definitionId", notNullValue()))
                .andExpect(jsonPath("$.runId", notNullValue()))
                .andExpect(jsonPath("$.runStatus", is("QUEUED")))
                .andReturn();

        JsonNode json = objectMapper.readTree(submit.getResponse().getContentAsString());
        String runId = json.get("runId").asText();
        String definitionId = json.get("definitionId").asText();

        mockMvc.perform(get("/api/v1/jobs/" + runId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobId", is(runId)))
                .andExpect(jsonPath("$.definitionId", is(definitionId)))
                .andExpect(jsonPath("$.status", is("QUEUED")));

        mockMvc.perform(get("/api/v1/jobs/" + runId + "/logs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.logs", hasSize(greaterThanOrEqualTo(1))));

        mockMvc.perform(get("/api/v1/definitions/" + definitionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.definitionId", is(definitionId)))
                .andExpect(jsonPath("$.status", is("COMPLETED")));

        mockMvc.perform(get("/api/v1/definitions/" + definitionId + "/runs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].runId", is(runId)));

        mockMvc.perform(get("/api/v1/definitions/" + definitionId + "/logs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.logs", hasSize(greaterThanOrEqualTo(1))));

        mockMvc.perform(get("/api/v1/queues"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.queues", hasSize(6)))
                .andExpect(jsonPath("$.workers", hasSize(2)));

        mockMvc.perform(get("/api/v1/workers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id", notNullValue()));

        mockMvc.perform(delete("/api/v1/queues/P1/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("jobIds", new String[]{runId}))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.removed[0]", is(runId)));

        mockMvc.perform(get("/api/v1/jobs/" + runId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("CANCELLED")));
    }

    @Test
    void submitCron_withoutEnd_returnsBadRequest() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "name", "bad-cron",
                "priority", "P2",
                "scheduleType", "CRON",
                "cronExpression", "0 0/5 * * * *",
                "maxRuns", 5,
                "payload", Map.of("durationMs", 5)
        ));

        mockMvc.perform(post("/api/v1/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void submitScheduled_andFetchMissingRun_404() throws Exception {
        Instant when = Instant.now().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MINUTES);
        String body = """
                {
                  "name":"later",
                  "priority":"P3",
                  "scheduleType":"SCHEDULED",
                  "scheduledAt":"%s",
                  "payload":{"durationMs":5}
                }
                """.formatted(when.toString());

        mockMvc.perform(post("/api/v1/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status", is("ACTIVE")))
                .andExpect(jsonPath("$.runId").value(nullValue()));

        mockMvc.perform(get("/api/v1/jobs/" + UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }
}
