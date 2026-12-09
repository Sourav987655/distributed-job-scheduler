package com.sourav.scheduler.handler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class EchoHandler implements JobHandler {

    private static final Logger log = LoggerFactory.getLogger(EchoHandler.class);

    @Override
    public String type() {
        return "ECHO";
    }

    @Override
    public String handle(JobContext context) {
        log.info("ECHO job {} (attempt {}): {}", context.jobId(), context.attempt(), context.payload());
        return context.payload();
    }
}
