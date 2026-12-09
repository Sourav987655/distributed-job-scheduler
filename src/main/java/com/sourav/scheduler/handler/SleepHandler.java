package com.sourav.scheduler.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

@Component
public class SleepHandler implements JobHandler {

    private final ObjectMapper mapper;

    public SleepHandler(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public String type() {
        return "SLEEP";
    }

    @Override
    public String handle(JobContext context) throws Exception {
        long millis = mapper.readTree(context.payload()).path("millis").asLong(1000);
        Thread.sleep(millis);
        return "slept " + millis + "ms";
    }
}
