package com.sourav.scheduler.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

@Component
public class FlakyHandler implements JobHandler {

    private final ObjectMapper mapper;

    public FlakyHandler(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public String type() {
        return "FLAKY";
    }

    @Override
    public String handle(JobContext context) throws Exception {
        double failureRate = mapper.readTree(context.payload()).path("failureRate").asDouble(0.5);
        if (ThreadLocalRandom.current().nextDouble() < failureRate) {
            throw new IllegalStateException("Simulated failure on attempt " + context.attempt());
        }
        return "succeeded on attempt " + context.attempt();
    }
}
