package com.sourav.scheduler.web;

import com.sourav.scheduler.handler.HandlerRegistry;
import com.sourav.scheduler.model.JobStatus;
import com.sourav.scheduler.service.JobService;
import com.sourav.scheduler.service.WorkerService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;

@RestController
@RequestMapping("/api/stats")
public class StatsController {

    private final JobService jobService;
    private final WorkerService worker;
    private final HandlerRegistry registry;

    public StatsController(JobService jobService, WorkerService worker, HandlerRegistry registry) {
        this.jobService = jobService;
        this.worker = worker;
        this.registry = registry;
    }

    @GetMapping
    public Map<String, Object> stats() {
        Map<JobStatus, Long> counts = jobService.stats();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobsByStatus", counts);
        body.put("servedBy", worker.getWorkerId());
        body.put("inFlightOnThisInstance", worker.getInFlight());
        body.put("concurrencyOnThisInstance", worker.getConcurrency());
        body.put("supportedJobTypes", new TreeSet<>(registry.types()));
        return body;
    }
}
