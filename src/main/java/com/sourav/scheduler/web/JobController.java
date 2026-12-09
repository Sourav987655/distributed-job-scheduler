package com.sourav.scheduler.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.sourav.scheduler.model.JobStatus;
import com.sourav.scheduler.service.JobService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/jobs")
public class JobController {

    private final JobService jobService;

    public JobController(JobService jobService) {
        this.jobService = jobService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public JobResponse submit(@Valid @RequestBody SubmitJobRequest req) {
        Instant runAt = req.runAt();
        if (runAt == null && req.delaySeconds() != null) {
            runAt = Instant.now().plusSeconds(req.delaySeconds());
        }
        String payload = toJson(req.payload());
        return JobResponse.from(jobService.create(
                req.type(),
                payload,
                req.priority() == null ? 0 : req.priority(),
                req.maxAttempts() == null ? 3 : req.maxAttempts(),
                runAt,
                req.idempotencyKey(),
                null));
    }

    @GetMapping("/{id}")
    public JobResponse get(@PathVariable String id) {
        return JobResponse.from(jobService.get(id));
    }

    @GetMapping
    public List<JobResponse> list(@RequestParam(required = false) JobStatus status,
                                  @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "50") int size) {
        return jobService.list(status, page, size).stream().map(JobResponse::from).toList();
    }

    /** Dead-letter queue: jobs that exhausted all attempts. */
    @GetMapping("/dead-letter")
    public List<JobResponse> deadLetter(@RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "50") int size) {
        return jobService.list(JobStatus.DEAD, page, size).stream().map(JobResponse::from).toList();
    }

    @PostMapping("/{id}/cancel")
    public JobResponse cancel(@PathVariable String id) {
        return JobResponse.from(jobService.cancel(id));
    }

    /** Manual replay of a DEAD or CANCELLED job. */
    @PostMapping("/{id}/retry")
    public JobResponse retry(@PathVariable String id) {
        return JobResponse.from(jobService.requeue(id));
    }

    static String toJson(JsonNode node) {
        return (node == null || node.isNull() || node.isMissingNode()) ? "{}" : node.toString();
    }
}
