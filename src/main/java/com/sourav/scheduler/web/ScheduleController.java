package com.sourav.scheduler.web;

import com.sourav.scheduler.handler.HandlerRegistry;
import com.sourav.scheduler.service.ScheduleService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/schedules")
public class ScheduleController {

    private final ScheduleService scheduleService;
    private final HandlerRegistry registry;

    public ScheduleController(ScheduleService scheduleService, HandlerRegistry registry) {
        this.scheduleService = scheduleService;
        this.registry = registry;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ScheduleResponse create(@Valid @RequestBody CreateScheduleRequest req) {
        if (!registry.supports(req.jobType())) {
            throw new IllegalArgumentException(
                    "Unknown job type '" + req.jobType() + "'. Supported: " + registry.types());
        }
        return ScheduleResponse.from(scheduleService.create(
                req.name(), req.cron(), req.jobType(), JobController.toJson(req.payload()),
                req.priority() == null ? 0 : req.priority(),
                req.maxAttempts() == null ? 3 : req.maxAttempts()));
    }

    @GetMapping
    public List<ScheduleResponse> list() {
        return scheduleService.list().stream().map(ScheduleResponse::from).toList();
    }

    @GetMapping("/{id}")
    public ScheduleResponse get(@PathVariable String id) {
        return ScheduleResponse.from(scheduleService.get(id));
    }

    @PatchMapping("/{id}/enabled")
    public ScheduleResponse setEnabled(@PathVariable String id, @RequestParam boolean value) {
        return ScheduleResponse.from(scheduleService.setEnabled(id, value));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) {
        scheduleService.delete(id);
    }
}
