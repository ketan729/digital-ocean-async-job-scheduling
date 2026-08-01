package com.sample.jobqueue.api.dto;

import java.util.List;
import java.util.UUID;

public record QueueRemoveRequest(List<UUID> jobIds) {
}
