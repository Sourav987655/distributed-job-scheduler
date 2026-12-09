package com.sourav.scheduler.handler;


public interface JobHandler {

    String type();

    String handle(JobContext context) throws Exception;
}
