package com.arrowdatatech.adt_production_report.workwise.dto;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class StopTaskResponse {

    private TimeLogResponse timeLog;
    private boolean         taskCompleted;

    private ValidationTarget validationTarget;

    public record ValidationTarget(java.util.UUID jobId, String jobCode,
                                   java.util.UUID taskId, java.util.UUID assignmentId) {}

    // Next task auto-suggested after completion
    private MyTaskOption    nextTask;
    private String          message;
}