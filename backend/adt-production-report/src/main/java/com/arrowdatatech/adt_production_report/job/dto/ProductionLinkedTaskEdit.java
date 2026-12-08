package com.arrowdatatech.adt_production_report.job.dto;

import com.arrowdatatech.adt_production_report.task.dto.CreateTaskRequest;

/** The ordinary Task Management edit payload, plus consent for changes shared by a grouped row. */
public record ProductionLinkedTaskEdit(CreateTaskRequest task, boolean confirmSharedChanges) {}
