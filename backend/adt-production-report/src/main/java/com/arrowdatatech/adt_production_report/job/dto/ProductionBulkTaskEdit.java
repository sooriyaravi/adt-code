package com.arrowdatatech.adt_production_report.job.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Explicit field mask: omitted fields must retain their current per-task values. */
public record ProductionBulkTaskEdit(List<RecordSelection> records, Set<String> fields,
    List<UUID> employeeIds, List<UUID> processIds, LocalDate assignedDate, LocalDate dueDate,
    UUID taskCreatorId, String description, String status, String title, java.math.BigDecimal estimateHours, String complexity, String serverPath) {
    public ProductionBulkTaskEdit(List<RecordSelection> records, Set<String> fields, List<UUID> employeeIds, List<UUID> processIds, LocalDate assignedDate, LocalDate dueDate, UUID taskCreatorId, String description, String status) {
        this(records,fields,employeeIds,processIds,assignedDate,dueDate,taskCreatorId,description,status,null,null,null,null);
    }
    public record RecordSelection(UUID recordId, List<UUID> taskIds) {}
}
