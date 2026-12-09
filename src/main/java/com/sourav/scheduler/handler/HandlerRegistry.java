package com.sourav.scheduler.handler;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class HandlerRegistry {

    private final Map<String, JobHandler> handlers = new HashMap<>();

    public HandlerRegistry(List<JobHandler> all) {
        for (JobHandler handler : all) {
            JobHandler previous = handlers.put(handler.type(), handler);
            if (previous != null) {
                throw new IllegalStateException("Duplicate job handler for type " + handler.type());
            }
        }
    }

    public JobHandler find(String type) {
        return handlers.get(type);
    }

    public boolean supports(String type) {
        return handlers.containsKey(type);
    }

    public Set<String> types() {
        return Set.copyOf(handlers.keySet());
    }
}
