package com.arrowdatatech.adt_production_report.job.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** One employee assignment for a task linked to the selected production job. */
@Getter
@Builder(toBuilder = true)
public class ProductionWorkDetailResponse {
    @lombok.Setter private boolean taskCreated;
    private boolean pendingTaskChanges;
    private boolean pendingTaskConflict;
    private boolean pendingTaskStatusOnly;
    @lombok.Setter private boolean taskUpdateProtected;
    @lombok.Setter private boolean grouped;
    @lombok.Setter private boolean groupProtected;
    @lombok.Setter private boolean groupConflict;
    @lombok.Setter private java.util.List<UUID> employeeIds;
    @lombok.Setter private java.util.List<UUID> processIds;
    @lombok.Setter private java.util.Map<UUID,String> employeeNames;
    @lombok.Setter private java.util.Map<UUID,String> processNames;
    @lombok.Setter private java.util.Map<UUID,java.util.List<UUID>> processEmployeeIds;
    @lombok.Setter
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private Integer displayOrder;
    @lombok.Setter private UUID sourceFileId;
    @lombok.Setter private String sourceFileName;
    @lombok.Setter private Integer sourcePageCount;
    @lombok.Setter private boolean importedFile;
    private UUID taskId;
    @lombok.Setter private UUID bulkTaskGroupId;
    public record LinkedTask(UUID id, String label) {}
    @lombok.Setter private java.util.List<LinkedTask> linkedTasks;
    @lombok.Setter private boolean linkedScheduleEditable;
    @lombok.Setter private boolean linkedAllocationEditable;
    private boolean draft;
    private Integer draftStartPage;
    private Integer draftEndPage;
    private String draftStartPageLabel;
    private String draftEndPageLabel;
    @lombok.Setter
    private String clientKey;
    @lombok.Setter private ProductionWorkNote note;
    private UUID assignmentId;
    private UUID employeeId;
    private UUID taskCreatorId;
    private String taskCreatorName;
    private UUID processId;
    private LocalDate dueDate;
    private LocalDate completedDate;
    private String completedPageRange;
    private String remarks;
    private String employeeName;
    private String processName;
    private String chapterArticleBatch;
    private String isbn;
    @lombok.Setter private String pdfName;
    private String assignedPagesStr;
    private Integer assignedPages;
    private Integer pagesCompleted;
    @lombok.Setter private Integer remainingPages;
    @lombok.Setter private String progressColor;
    @lombok.Setter private String liveStatus;
    @lombok.Setter private boolean validationRequired;
    @lombok.Setter private String status;
    private LocalDate assignedDate;
    @lombok.Setter private OffsetDateTime assignedAt;
    @lombok.Setter private OffsetDateTime completedAt;
    @lombok.Setter private OffsetDateTime workwiseStartedAt;
    @lombok.Setter private OffsetDateTime workwiseEndedAt;
    @lombok.Setter private Long processSeconds;
    @lombok.Setter private boolean handoverProtected;
    private boolean transferred;
    @lombok.Setter private java.util.List<UUID> transferredEmployeeIds;
    private boolean multiJob;
    private boolean sharedAssignment;
}
