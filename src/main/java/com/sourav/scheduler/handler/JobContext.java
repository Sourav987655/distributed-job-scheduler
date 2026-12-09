package com.sourav.scheduler.handler;

public record JobContext(String jobId, String jobType, String payload, int attempt) {
}
