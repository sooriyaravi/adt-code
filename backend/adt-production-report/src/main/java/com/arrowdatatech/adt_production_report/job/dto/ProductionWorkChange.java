package com.arrowdatatech.adt_production_report.job.dto;

import java.time.LocalDate;
import java.util.UUID;

/** A single change to an existing employee assignment, or a new allocation. */
public record ProductionWorkChange(UUID assignmentId, UUID employeeId, UUID processId,
        String chapterArticleBatch, String isbn, Integer startPage, Integer endPage,
        LocalDate assignedDate, LocalDate dueDate, String remarks, boolean delete, boolean draft, String clientKey, String status, boolean statusOnly, UUID taskCreatorId, Boolean taskCreatorSpecified,
        java.util.List<UUID> employeeIds, java.util.List<UUID> processIds, boolean grouped,
        String pdfName, boolean pdfNameOnly, UUID sourceFileId, Boolean importedFile, String startPageLabel, String endPageLabel, TaskOptions taskOptions) {
    public record TaskOptions(String title,String description,java.math.BigDecimal estimateHours,String serverPath,String complexity) {}
    public ProductionWorkChange(UUID assignmentId, UUID employeeId, UUID processId,
            String chapterArticleBatch, String isbn, Integer startPage, Integer endPage,
            LocalDate assignedDate, LocalDate dueDate, String remarks, boolean delete, boolean draft, String clientKey, String status, boolean statusOnly, UUID taskCreatorId, Boolean taskCreatorSpecified,
            java.util.List<UUID> employeeIds, java.util.List<UUID> processIds, boolean grouped,
            String pdfName, boolean pdfNameOnly, UUID sourceFileId, Boolean importedFile, String startPageLabel, String endPageLabel) {
        this(assignmentId,employeeId,processId,chapterArticleBatch,isbn,startPage,endPage,assignedDate,dueDate,remarks,delete,draft,clientKey,status,statusOnly,taskCreatorId,taskCreatorSpecified,employeeIds,processIds,grouped,pdfName,pdfNameOnly,sourceFileId,importedFile,startPageLabel,endPageLabel,null);
    }
    public ProductionWorkChange(UUID assignmentId, UUID employeeId, UUID processId, String chapterArticleBatch,
            String isbn, Integer startPage, Integer endPage, LocalDate assignedDate, LocalDate dueDate,
            String remarks, boolean delete, boolean draft, String clientKey, String status, boolean statusOnly,
            UUID taskCreatorId, Boolean taskCreatorSpecified, java.util.List<UUID> employeeIds, java.util.List<UUID> processIds,
            boolean grouped, String pdfName, boolean pdfNameOnly, UUID sourceFileId, Boolean importedFile) {
        this(assignmentId,employeeId,processId,chapterArticleBatch,isbn,startPage,endPage,assignedDate,dueDate,remarks,delete,draft,clientKey,status,statusOnly,taskCreatorId,taskCreatorSpecified,employeeIds,processIds,grouped,pdfName,pdfNameOnly,sourceFileId,importedFile,null,null);
    }
    public ProductionWorkChange withPageLabels(String start, String end) {
        return new ProductionWorkChange(assignmentId,employeeId,processId,chapterArticleBatch,isbn,startPage,endPage,assignedDate,dueDate,remarks,delete,draft,clientKey,status,statusOnly,taskCreatorId,taskCreatorSpecified,employeeIds,processIds,grouped,pdfName,pdfNameOnly,sourceFileId,importedFile,start,end,taskOptions);
    }
    public String startLabel() { return startPageLabel != null ? startPageLabel : startPage == null ? null : startPage.toString(); }
    public String endLabel() { return endPageLabel != null ? endPageLabel : endPage == null ? null : endPage.toString(); }
    public String pageRange() { return startLabel() + " - " + endLabel(); }
    public ProductionWorkChange(UUID assignmentId, UUID employeeId, UUID processId, String chapterArticleBatch,
            String isbn, Integer startPage, Integer endPage, LocalDate assignedDate, LocalDate dueDate,
            String remarks, boolean delete, boolean draft, String clientKey, String status, boolean statusOnly,
            UUID taskCreatorId, Boolean taskCreatorSpecified, java.util.List<UUID> employeeIds,
            java.util.List<UUID> processIds, boolean grouped, String pdfName, boolean pdfNameOnly) {
        this(assignmentId,employeeId,processId,chapterArticleBatch,isbn,startPage,endPage,assignedDate,dueDate,remarks,delete,draft,clientKey,status,statusOnly,taskCreatorId,taskCreatorSpecified,employeeIds,processIds,grouped,pdfName,pdfNameOnly,null,null);
    }
    public ProductionWorkChange(UUID assignmentId, UUID employeeId, UUID processId, String chapterArticleBatch,
            String isbn, Integer startPage, Integer endPage, LocalDate assignedDate, LocalDate dueDate,
            String remarks, boolean delete, boolean draft, String clientKey, String status, boolean statusOnly,
            UUID taskCreatorId, Boolean taskCreatorSpecified, java.util.List<UUID> employeeIds,
            java.util.List<UUID> processIds, boolean grouped) {
        this(assignmentId, employeeId, processId, chapterArticleBatch, isbn, startPage, endPage, assignedDate,
            dueDate, remarks, delete, draft, clientKey, status, statusOnly, taskCreatorId, taskCreatorSpecified,
            employeeIds, processIds, grouped, null, false);
    }
    public ProductionWorkChange(UUID assignmentId, UUID employeeId, UUID processId, String chapterArticleBatch,
            String isbn, Integer startPage, Integer endPage, LocalDate assignedDate, LocalDate dueDate,
            String remarks, boolean delete, boolean draft, String clientKey, String status, boolean statusOnly,
            UUID taskCreatorId, Boolean taskCreatorSpecified) {
        this(assignmentId, employeeId, processId, chapterArticleBatch, isbn, startPage, endPage, assignedDate,
            dueDate, remarks, delete, draft, clientKey, status, statusOnly, taskCreatorId, taskCreatorSpecified, null, null, false);
    }
}
