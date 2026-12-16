package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.audit.service.ActivityLogService;
import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.common.exception.ResourceNotFoundException;
import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import com.arrowdatatech.adt_production_report.job.dto.*;
import com.arrowdatatech.adt_production_report.job.entity.ImportBatch;
import com.arrowdatatech.adt_production_report.job.entity.ImportFieldMapping;
import com.arrowdatatech.adt_production_report.job.entity.Job;
import com.arrowdatatech.adt_production_report.job.repository.ImportBatchRepository;
import com.arrowdatatech.adt_production_report.job.repository.ImportFieldMappingRepository;
import com.arrowdatatech.adt_production_report.job.repository.JobRepository;
import com.arrowdatatech.adt_production_report.project.entity.Project;
import com.arrowdatatech.adt_production_report.project.entity.Workflow;
import com.arrowdatatech.adt_production_report.project.repository.ProjectRepository;
import com.arrowdatatech.adt_production_report.project.repository.WorkflowRepository;
import com.arrowdatatech.adt_production_report.user.entity.User;
import com.arrowdatatech.adt_production_report.user.repository.UserRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.stream.Collectors;
import com.arrowdatatech.adt_production_report.task.repository.TaskJobAssignmentRepository;
import com.arrowdatatech.adt_production_report.task.repository.TaskRepository;
import com.arrowdatatech.adt_production_report.task.entity.TaskJobAssignment;
import com.arrowdatatech.adt_production_report.task.entity.Task;

@Slf4j
@Service
@RequiredArgsConstructor
public class JobService {

    private final JobRepository jobRepository;
    private final ProjectRepository projectRepository;
    private final ImportBatchRepository importBatchRepository;
    private final ImportFieldMappingRepository fieldMappingRepository;
    private final UserRepository userRepository;
    private final ActivityLogService activityLogService;
    private final ObjectMapper objectMapper;
    private final TaskJobAssignmentRepository taskJobAssignmentRepository;
    private final TaskRepository taskRepository;
    private final WorkflowRepository workflowRepository;
    private final ProductionDraftStore productionDraftStore;
    private final ProductionValidationService productionValidation;

    private List<String> toSafeList(List<String> list) {
        return (list == null || list.isEmpty()) ? List.of("__ALL__") : list;
    }

    // ─────────────────────────────────────────────
    // SEARCH JOBS
    // ─────────────────────────────────────────────
    @Transactional(readOnly = true)
    public Page<JobResponse> searchJobs(UUID projectId,
            UUID clientId,
            UUID workflowId,
            String jobIdCode,
            String xmlIsbn,
            LocalDate startMonthFrom,
            LocalDate startMonthTo,
            LocalDate uploadDateFrom,
            LocalDate uploadDateTo,
            List<String> status,
            List<String> billingStatus,
            List<String> complexity,
            List<String> fileStatus,
            int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        Page<Job> jobs = jobRepository.searchJobs(
                projectId,
                clientId,
                workflowId,
                emptyToNull(jobIdCode),
                emptyToNull(xmlIsbn),
                startMonthFrom,
                startMonthTo,
                uploadDateFrom,
                uploadDateTo,
                toSafeList(status),
                toSafeList(billingStatus),
                toSafeList(complexity),
                toSafeList(fileStatus),
                pageable);

        if (jobs.isEmpty()) {
            return Page.empty(pageable);
        }

        List<UUID> jobIds = jobs.getContent().stream().map(Job::getId).collect(Collectors.toList());
        List<TaskJobAssignment> assignments = taskJobAssignmentRepository.findAssignmentsByJobIds(jobIds);
        Map<UUID, List<TaskJobAssignment>> assignmentsByJobId = assignments.stream()
                .filter(tja -> tja != null && tja.getJob() != null)
                .collect(Collectors.groupingBy(tja -> tja.getJob().getId()));

        List<UUID> projectIds = jobs.getContent().stream()
                .map(j -> j.getProject() != null ? j.getProject().getId() : null)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        Map<UUID, List<String>> processesByProjectId = getProcessesByProjectIds(projectIds);

        return jobs.map(job -> {
            List<TaskJobAssignment> jobAssignments = assignmentsByJobId.getOrDefault(job.getId(), List.of());
            List<String> processes = processesByProjectId.getOrDefault(
                    job.getProject() != null ? job.getProject().getId() : null,
                    List.of());

            List<String> employees = jobAssignments.stream()
                    .map(TaskJobAssignment::getTask)
                    .flatMap(task -> task.getEmployeeAssignments().stream())
                    .filter(tea -> tea != null && tea.getUser() != null)
                    .map(tea -> tea.getUser().getEmployeeProfile() != null
                            ? tea.getUser().getEmployeeProfile().getFullName()
                            : tea.getUser().getUserCode())
                    .distinct()
                    .collect(Collectors.toList());

            LocalDate productionStartDate = jobAssignments.stream()
                    .map(TaskJobAssignment::getTask)
                    .map(Task::getAssignedDate)
                    .filter(Objects::nonNull)
                    .min(LocalDate::compareTo)
                    .orElse(null);

            return toResponse(job, getCombinedEmployees(job, employees), null, productionStartDate, processes);
        });
    }

    // ─────────────────────────────────────────────
    // GET BY ID
    // ─────────────────────────────────────────────
    @Transactional(readOnly = true)
    public JobResponse getJobById(UUID id) {
        Job job = findJob(id);
        List<TaskJobAssignment> assignments = taskJobAssignmentRepository.findAssignmentsByJobIds(List.of(job.getId()));
        List<String> processes = List.of();
        if (job.getProject() != null) {
            processes = taskRepository.findProcessNamesByProjectId(job.getProject().getId());
        }
        List<String> employees = assignments.stream()
                .map(TaskJobAssignment::getTask)
                .flatMap(task -> task.getEmployeeAssignments().stream())
                .filter(tea -> tea != null && tea.getUser() != null)
                .map(tea -> tea.getUser().getEmployeeProfile() != null
                        ? tea.getUser().getEmployeeProfile().getFullName()
                        : tea.getUser().getUserCode())
                .distinct()
                .collect(Collectors.toList());
        LocalDate productionStartDate = assignments.stream()
                .map(TaskJobAssignment::getTask)
                .map(Task::getAssignedDate)
                .filter(Objects::nonNull)
                .min(LocalDate::compareTo)
                .orElse(null);
        return toResponse(job, getCombinedEmployees(job, employees), null, productionStartDate, processes);
    }

    // ─────────────────────────────────────────────
    // GET BY PROJECT
    // ─────────────────────────────────────────────
    @Transactional(readOnly = true)
    public List<JobResponse> getJobsByProject(UUID projectId) {
        List<String> processes = taskRepository.findProcessNamesByProjectId(projectId);
        return jobRepository.findByProjectIdOrderByReceiveDateDesc(projectId)
                .stream()
                .map(job -> toResponse(job, null, null, null, processes))
                .collect(Collectors.toList());
    }

    // ─────────────────────────────────────────────
    // GET AVAILABLE FOR TASK
    // ─────────────────────────────────────────────
    @Transactional(readOnly = true)
    public List<JobResponse> getAvailableJobsForTask(UUID projectId) {
        List<String> processes = taskRepository.findProcessNamesByProjectId(projectId);
        return jobRepository.findAvailableJobsForTask(projectId)
                .stream()
                .map(job -> toResponse(job, null, null, null, processes))
                .collect(Collectors.toList());
    }

    // ─────────────────────────────────────────────
    // CREATE JOB
    // ─────────────────────────────────────────────
    @Transactional
    public JobResponse createJob(CreateJobRequest request) {

        if (request.getProjectId() == null) {
            throw new BadRequestException("Project is required.");
        }

        Project project = projectRepository.findById(request.getProjectId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Project", "id", request.getProjectId()));

        if (request.getJobIdCode() == null || request.getJobIdCode().trim().isBlank()) {
            throw new BadRequestException("Job ID is required.");
        }

        // Per-project uniqueness (matches DB constraint)
        if (jobRepository.existsByProjectIdAndJobIdCode(
                project.getId(), request.getJobIdCode().trim())) {
            throw new BadRequestException(
                    "Job ID '" + request.getJobIdCode().trim()
                            + "' already exists for project '"
                            + project.getName() + "'.");
        }

        User currentUser = getCurrentUserOrNull();

        Workflow workflow = null;
        if (request.getWorkflowId() != null) {
            workflow = workflowRepository.findById(request.getWorkflowId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Workflow", "id", request.getWorkflowId()));
        }

        Job job = Job.builder()
                .project(project)
                .workflow(workflow)
                .jobIdCode(request.getJobIdCode() != null && !request.getJobIdCode().isBlank()
                        ? request.getJobIdCode().trim()
                        : null)
                .xmlIsbn(request.getXmlIsbn())
                .batch(request.getBatch())
                .titleName(request.getTitleName().trim())
                .pageCount(request.getPageCount())
                .numberOfChapters(request.getNumberOfChapters())
                .pdfInputType(emptyToNull(request.getPdfInputType()))
                .complexity(emptyToNull(request.getComplexity()))
                .referenceType(emptyToNull(request.getReferenceType()))
                .status(emptyToNull(request.getStatus()) != null ? emptyToNull(request.getStatus()) : "PENDING")
                .fileStatus(emptyToNull(request.getFileStatus()))
                .uploadDate(request.getUploadDate())
                .billingStatus(emptyToNull(request.getBillingStatus()) != null ? emptyToNull(request.getBillingStatus())
                        : "PENDING")
                .receiveDate(request.getReceiveDate())
                .startMonth(request.getStartMonth())
                .endMonth(request.getEndMonth())
                .language(request.getLanguage() != null ? request.getLanguage().trim() : null)
                .createdBy(currentUser)
                .build();

        job = jobRepository.save(job);
        logAction("CREATE", job);
        List<String> processes = taskRepository.findProcessNamesByProjectId(project.getId());
        return toResponse(job, null, null, null, processes);
    }

    // ─────────────────────────────────────────────
    // UPDATE JOB
    // ─────────────────────────────────────────────
    @Transactional
    public JobResponse updateJob(UUID id, CreateJobRequest request) {

        Job job = findJob(id);

        if (request.getJobIdCode() == null || request.getJobIdCode().trim().isBlank()) {
            throw new BadRequestException("Job ID is required.");
        }

        String requestJobId = request.getJobIdCode().trim();
        if ((job.getJobIdCode() == null || !job.getJobIdCode().equals(requestJobId))
                && jobRepository.existsByProjectIdAndJobIdCode(job.getProject().getId(), requestJobId)) {
            throw new BadRequestException("Job ID '" + requestJobId + "' already exists.");
        }

        if (request.getProjectId() != null
                && !job.getProject().getId().equals(request.getProjectId())) {
            Project project = projectRepository.findById(
                    request.getProjectId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Project", "id", request.getProjectId()));
            job.setProject(project);
        }

        if (request.getJobIdCode() != null) {
            job.setJobIdCode(request.getJobIdCode().trim().isBlank() ? null : request.getJobIdCode().trim());
        }

        if (request.getTitleName() == null || request.getTitleName().trim().isBlank()) {
            throw new BadRequestException("Title name is required.");
        }
        job.setTitleName(request.getTitleName().trim());

        job.setXmlIsbn(emptyToNull(request.getXmlIsbn()));
        job.setBatch(emptyToNull(request.getBatch()));
        job.setPageCount(request.getPageCount());
        job.setNumberOfChapters(request.getNumberOfChapters());
        job.setPdfInputType(emptyToNull(request.getPdfInputType()));
        job.setComplexity(emptyToNull(request.getComplexity()));
        job.setReferenceType(emptyToNull(request.getReferenceType()));
        String status = emptyToNull(request.getStatus());
        job.setStatus(status != null ? status : "PENDING");
        job.setFileStatus(emptyToNull(request.getFileStatus()));
        job.setUploadDate(request.getUploadDate());
        String billing = emptyToNull(request.getBillingStatus());
        job.setBillingStatus(billing != null ? billing : "PENDING");
        job.setReceiveDate(request.getReceiveDate());
        job.setStartMonth(request.getStartMonth());
        job.setEndMonth(request.getEndMonth());
        job.setLanguage(emptyToNull(request.getLanguage()));

        if (request.getWorkflowId() != null) {
            Workflow workflow = workflowRepository.findById(request.getWorkflowId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Workflow", "id", request.getWorkflowId()));
            job.setWorkflow(workflow);
        } else {
            job.setWorkflow(null);
        }

        job.setUpdatedAt(OffsetDateTime.now());
        job = jobRepository.save(job);

        logAction("UPDATE", job);
        List<String> processes = taskRepository.findProcessNamesByProjectId(job.getProject().getId());
        return toResponse(job, null, null, null, processes);
    }

    // ─────────────────────────────────────────────
    // DELETE JOB (Clean Soft Delete)
    // ─────────────────────────────────────────────
    @Transactional
    public void deleteJob(UUID id) {
        Job job = findJob(id);

        // No suffixing needed! The database's Partial Index handles the collision
        // natively.
        job.setDeletedAt(OffsetDateTime.now());
        job.setUpdatedAt(OffsetDateTime.now());

        jobRepository.save(job);

        logAction("DELETE", job);
        log.info("Job soft-deleted: {}", job.getJobIdCode());
    }

    // ─────────────────────────────────────────────
    // BULK DELETE
    // ─────────────────────────────────────────────
    @Transactional
    public int bulkDelete(List<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new BadRequestException("No job IDs provided.");
        }
        List<Job> jobs = jobRepository.findAllById(ids);
        if (jobs.isEmpty()) {
            throw new ResourceNotFoundException("Jobs", "ids", ids);
        }
        OffsetDateTime now = OffsetDateTime.now();
        for (Job job : jobs) {
            job.setDeletedAt(now);
            job.setUpdatedAt(now);
        }
        jobRepository.saveAll(jobs);
        User currentUser = getCurrentUserOrNull();
        if (currentUser != null) {
            activityLogService.log(currentUser, "DELETE", "jobs",
                    null,
                    "Bulk delete: " + jobs.size() + " jobs deleted",
                    null);
        }
        log.info("Bulk deleted {} jobs", jobs.size());
        return jobs.size();
    }

    // ─────────────────────────────────────────────
    // BULK UPDATE
    // ─────────────────────────────────────────────
    @Transactional
    public int bulkUpdate(BulkUpdateRequest request) {
        if (request.getIds() == null || request.getIds().isEmpty()) {
            throw new BadRequestException("No job IDs provided.");
        }
        if (request.getUpdates() == null || request.getUpdates().isEmpty()) {
            throw new BadRequestException("No update fields provided.");
        }

        List<Job> jobs = jobRepository.findAllById(request.getIds());
        if (jobs.isEmpty()) {
            throw new ResourceNotFoundException("Jobs", "ids", request.getIds());
        }

        Map<String, String> upd = request.getUpdates();
        OffsetDateTime now = OffsetDateTime.now();

        for (Job job : jobs) {
            if (upd.containsKey("pdfInputType"))
                job.setPdfInputType(emptyToNull(upd.get("pdfInputType")));
            if (upd.containsKey("complexity"))
                job.setComplexity(emptyToNull(upd.get("complexity")));
            if (upd.containsKey("referenceType"))
                job.setReferenceType(emptyToNull(upd.get("referenceType")));
            if (upd.containsKey("status")) {
                String status = emptyToNull(upd.get("status"));
                job.setStatus(status != null ? status : "PENDING");
            }
            if (upd.containsKey("receiveDate"))
                job.setReceiveDate(parseDateOrNull(upd.get("receiveDate")));
            if (upd.containsKey("fileStatus"))
                job.setFileStatus(emptyToNull(upd.get("fileStatus")));
            if (upd.containsKey("uploadDate"))
                job.setUploadDate(parseDateOrNull(upd.get("uploadDate")));
            if (upd.containsKey("billingStatus")) {
                String billing = emptyToNull(upd.get("billingStatus"));
                job.setBillingStatus(billing != null ? billing : "PENDING");
            }
            job.setUpdatedAt(now);
        }

        jobRepository.saveAll(jobs);

        User currentUser = getCurrentUserOrNull();
        if (currentUser != null) {
            activityLogService.log(currentUser, "UPDATE", "jobs",
                    null,
                    "Bulk update: " + jobs.size() + " jobs, fields: " + upd.keySet(),
                    null);
        }

        log.info("Bulk updated {} jobs with fields {}", jobs.size(), upd.keySet());
        return jobs.size();
    }

    // ─────────────────────────────────────────────
    // SAVE FIELD MAPPING (JSONB — single row per project)
    // ─────────────────────────────────────────────
    @Transactional
    public void saveFieldMapping(UUID projectId, List<String> fieldOrder) {

        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Project", "id", projectId));

        String fieldOrderJson;
        try {
            fieldOrderJson = objectMapper.writeValueAsString(fieldOrder);
        } catch (Exception e) {
            throw new BadRequestException(
                    "Could not serialize field order: " + e.getMessage());
        }

        ImportFieldMapping mapping = fieldMappingRepository
                .findByProjectId(projectId)
                .orElse(ImportFieldMapping.builder()
                        .project(project)
                        .createdBy(getCurrentUserOrNull())
                        .build());

        mapping.setFieldOrder(fieldOrderJson);
        mapping.setUpdatedAt(OffsetDateTime.now());
        fieldMappingRepository.save(mapping);

        log.info("Field mapping saved for project {} ({} fields)",
                project.getName(), fieldOrder.size());
    }

    // ─────────────────────────────────────────────
    // GET FIELD MAPPING
    // ─────────────────────────────────────────────
    @Transactional(readOnly = true)
    public List<String> getFieldMapping(UUID projectId) {
        return fieldMappingRepository.findByProjectId(projectId)
                .map(m -> {
                    try {
                        return objectMapper.<List<String>>readValue(
                                m.getFieldOrder(),
                                new TypeReference<>() {
                                });
                    } catch (Exception e) {
                        log.warn("Could not parse field mapping for {}: {}",
                                projectId, e.getMessage());
                        return defaultFieldOrder();
                    }
                })
                .orElse(defaultFieldOrder());
    }

    // ─────────────────────────────────────────────
    // BULK IMPORT
    // ─────────────────────────────────────────────
    @Transactional
    public BulkImportResponse bulkImport(BulkImportRequest request) {

        if (request.getRows() == null || request.getRows().isEmpty()) {
            throw new BadRequestException("No rows to import.");
        }
        if (request.getProjectId() == null) {
            throw new BadRequestException("Project is required.");
        }

        Project project = projectRepository.findById(request.getProjectId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Project", "id", request.getProjectId()));

        List<String> fieldOrder = request.getFieldOrder();
        if (fieldOrder == null || fieldOrder.isEmpty()) {
            fieldOrder = getFieldMapping(request.getProjectId());
        }

        User currentUser = getCurrentUserOrNull();

        String fieldOrderJson;
        try {
            fieldOrderJson = objectMapper.writeValueAsString(fieldOrder);
        } catch (Exception e) {
            fieldOrderJson = "[]";
        }

        ImportBatch batch = ImportBatch.builder()
                .project(project)
                .importedBy(currentUser)
                .totalRows(request.getRows().size())
                .status("Processing")
                .fieldMappingUsed(fieldOrderJson)
                .build();
        batch = importBatchRepository.save(batch);

        List<BulkImportResponse.RowError> errors = new ArrayList<>();
        int successCount = 0;

        Workflow selectedWorkflow = null;
        if (request.getWorkflowId() != null) {
            selectedWorkflow = workflowRepository.findById(request.getWorkflowId())
                    .orElseThrow(() -> new ResourceNotFoundException("Workflow", "id", request.getWorkflowId()));
        }

        // HIGH-PERFORMANCE FIX: Load existing Job IDs into memory to prevent
        // transaction death
        Set<String> existingJobIds = jobRepository.findByProjectIdOrderByReceiveDateDesc(project.getId())
                .stream()
                .map(Job::getJobIdCode)
                .filter(id -> id != null && !id.isBlank())
                .collect(Collectors.toSet());

        for (int i = 0; i < request.getRows().size(); i++) {
            List<String> row = request.getRows().get(i);
            int rowNum = i + 1;

            try {
                Job job = mapRowToJob(row, fieldOrder, project);

                // 1. Safe In-Memory Validation (Prevents Postgres 25P02 error)
                if (job.getJobIdCode() != null && !job.getJobIdCode().isBlank()
                        && existingJobIds.contains(job.getJobIdCode())) {
                    errors.add(BulkImportResponse.RowError.builder()
                            .rowNumber(rowNum)
                            .field("jobId")
                            .message("Job ID '" + job.getJobIdCode() + "' already exists in this project - skipped.")
                            .build());
                    continue; // Skip safely without throwing an exception
                }

                if (selectedWorkflow != null) {
                    job.setWorkflow(selectedWorkflow);
                }

                // 2. Safe Database Save
                job.setImportBatch(batch);
                job.setCreatedBy(currentUser);
                job.setUpdatedAt(OffsetDateTime.now());
                jobRepository.save(job);

                // 3. Add to local set to catch duplicates within the pasted data itself
                if (job.getJobIdCode() != null && !job.getJobIdCode().isBlank()) {
                    existingJobIds.add(job.getJobIdCode());
                }
                successCount++;

            } catch (Exception e) {
                errors.add(BulkImportResponse.RowError.builder()
                        .rowNumber(rowNum)
                        .field("row")
                        .message(e.getMessage())
                        .build());
                log.warn("Row {} import failed: {}", rowNum, e.getMessage());
            }
        }

        String errorJson = null;
        if (!errors.isEmpty()) {
            try {
                errorJson = objectMapper.writeValueAsString(errors);
            } catch (Exception ignored) {
            }
        }

        batch.setSuccessfulRows(successCount);
        batch.setFailedRows(errors.size());

        // BOUNDARY LIMIT FIX: Fits exactly within VARCHAR(20)
        batch.setStatus(errors.isEmpty() ? "Completed" : "Partial Success");

        batch.setErrorDetails(errorJson);
        batch.setUpdatedAt(OffsetDateTime.now());
        importBatchRepository.save(batch);

        if (currentUser != null) {
            activityLogService.log(currentUser, "BULK_IMPORT", "jobs",
                    batch.getId(),
                    successCount + "/" + request.getRows().size()
                            + " rows for " + project.getName(),
                    null);
        }

        log.info("Bulk import: {}/{} rows for project {}",
                successCount, request.getRows().size(), project.getName());

        return BulkImportResponse.builder()
                .batchId(batch.getId())
                .totalRows(request.getRows().size())
                .successfulRows(successCount)
                .failedRows(errors.size())
                .status(batch.getStatus())
                .errors(errors)
                .build();
    }

    // ─────────────────────────────────────────────
    // ROLLBACK BATCH
    // ─────────────────────────────────────────────
    @Transactional
    public void rollbackBatch(UUID batchId) {
        ImportBatch batch = importBatchRepository.findById(batchId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "ImportBatch", "id", batchId));

        if (Boolean.TRUE.equals(batch.getIsRolledBack())) {
            throw new BadRequestException(
                    "This batch has already been rolled back.");
        }

        // Soft delete all jobs from this batch
        List<Job> batchJobs = jobRepository.findByImportBatchId(batchId);
        OffsetDateTime now = OffsetDateTime.now();
        for (Job job : batchJobs) {
            job.setDeletedAt(now);
            job.setUpdatedAt(now);
        }
        jobRepository.saveAll(batchJobs);

        User currentUser = getCurrentUserOrNull();
        batch.setIsRolledBack(true);
        batch.setRolledBackBy(currentUser);
        batch.setRolledBackAt(now);
        batch.setStatus("Rolled Back");
        batch.setUpdatedAt(now);
        importBatchRepository.save(batch);

        log.info("Rolled back batch {}: {} jobs soft-deleted",
                batchId, batchJobs.size());
    }

    // ─────────────────────────────────────────────
    // SEARCH PRODUCTION JOBS
    // ─────────────────────────────────────────────
    @Transactional(readOnly = true)
    public Page<JobResponse> searchProductionJobs(UUID projectId,
            UUID clientId,
            UUID workflowId,
            String jobIdCode,
            List<String> complexity,
            List<String> processStatus,
            List<String> qcStatus,
            LocalDate startDate,
            LocalDate endDate,
            int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        Page<Job> jobs = jobRepository.searchProductionJobs(
                projectId,
                clientId,
                workflowId,
                emptyToNull(jobIdCode),
                toSafeList(complexity),
                toSafeList(processStatus),
                toSafeList(qcStatus),
                startDate,
                endDate,
                pageable);

        if (jobs.isEmpty()) {
            return Page.empty(pageable);
        }

        List<UUID> jobIds = jobs.getContent().stream().map(Job::getId).collect(Collectors.toList());

        // Fetch task-job assignments for these jobs to find employees and start date
        List<TaskJobAssignment> assignments = taskJobAssignmentRepository.findAssignmentsByJobIds(jobIds);

        // Group assignments by Job ID
        Map<UUID, List<TaskJobAssignment>> assignmentsByJobId = assignments.stream()
                .filter(tja -> tja != null && tja.getJob() != null)
                .collect(Collectors.groupingBy(tja -> tja.getJob().getId()));

        Map<UUID, List<ProductionDraftStore.EmployeeSelection>> selectionsByJob =
                productionDraftStore.listEmployeeSelections(jobIds).stream()
                        .collect(Collectors.groupingBy(ProductionDraftStore.EmployeeSelection::jobId));

        List<UUID> projectIds = jobs.getContent().stream()
                .map(j -> j.getProject() != null ? j.getProject().getId() : null)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        Map<UUID, List<String>> processesByProjectId = getProcessesByProjectIds(projectIds);

        return jobs.map(job -> {
            List<TaskJobAssignment> jobAssignments = assignmentsByJobId.getOrDefault(job.getId(), List.of());

            EmployeeSummary summary = summarizeProductionEmployees(job, jobAssignments,
                    selectionsByJob.getOrDefault(job.getId(), List.of()));

            // Earliest assigned date of tasks
            LocalDate productionStartDate = jobAssignments.stream()
                    .map(TaskJobAssignment::getTask)
                    .map(Task::getAssignedDate)
                    .filter(Objects::nonNull)
                    .min(LocalDate::compareTo)
                    .orElse(null);

            List<String> processes = processesByProjectId.getOrDefault(
                    job.getProject() != null ? job.getProject().getId() : null,
                    List.of());

            return toResponse(job, summary.employees(), summary.qcEmployees(),
                    productionStartDate, processes);
        });
    }

    // ─────────────────────────────────────────────
    // READ PRODUCTION WORK DETAILS
    // ─────────────────────────────────────────────
    @Transactional(readOnly = true)
    public List<ProductionWorkDetailResponse> getProductionWorkDetails(UUID id) {
        Job job = findJob(id);
        var progress=productionValidation.progress(id);
        var validation = productionValidation.entries(id).stream().collect(Collectors.toMap(ProductionValidationService.Entry::assignmentId, e -> e));
        return taskJobAssignmentRepository.findAssignmentsByJobIds(List.of(id)).stream()
                .filter(link -> link != null && link.getTask() != null)
                .flatMap(link -> {
                    Task task = link.getTask();
                    // Page ranges and progress are stored at task/employee level, not job level.
                    boolean multiJob = task.getJobAssignments().size() > 1;
                    boolean sharedAssignment = task.getEmployeeAssignments().size() > 1;
                    return task.getEmployeeAssignments().stream()
                            .filter(assignment -> assignment != null && assignment.getUser() != null)
                            .map(assignment -> {
                                User user = assignment.getUser();
                                String name = user.getEmployeeProfile() != null
                                        ? user.getEmployeeProfile().getFullName() : user.getUserCode();
                                var gate=validation.get(assignment.getId());
                                String liveStatus=gate!=null && !"UPLOADED".equals(job.getQcStatus())?gate.displayStatus():assignment.getStatus();
                                var remaining=ProductionValidationService.remaining(assignment.getAssignedPages(),multiJob,assignment.getStatus(),progress.getOrDefault(assignment.getId(),new ProductionValidationService.Progress(0,false,false)),gate!=null&&!"UPLOADED".equals(job.getQcStatus()),liveStatus);
                                return ProductionWorkDetailResponse.builder()
                                        .taskId(task.getId())
                                        .bulkTaskGroupId(task.getBulkTaskGroupId())
                                        .assignmentId(assignment.getId())
                                        .employeeId(user.getId())
                                        .taskCreatorId(task.getAssignedBy() == null ? null : task.getAssignedBy().getId())
                                        .taskCreatorName(task.getAssignedBy() == null ? null : (task.getAssignedBy().getEmployeeProfile() != null && task.getAssignedBy().getEmployeeProfile().getFullName() != null ? task.getAssignedBy().getEmployeeProfile().getFullName() : task.getAssignedBy().getUserCode()))
                                        .processId(task.getProcess() != null ? task.getProcess().getId() : null)
                                        .dueDate(task.getDueDate())
                                        .completedDate(assignment.getCompletedDate())
                                        .completedPageRange(assignment.getCompletedPageRange())
                                        .remarks(assignment.getProductionRemarks())
                                        .employeeName(name != null && !name.isBlank() ? name : user.getUserCode())
                                        .processName(task.getProcess() != null ? task.getProcess().getName() : null)
                                        .chapterArticleBatch(task.getChapterArticleBatch())
                                        .isbn(assignment.getProductionIsbn())
                                        .assignedPagesStr(task.getAssignedPagesStr())
                                        .assignedPages(assignment.getAssignedPages())
                                        .pagesCompleted(assignment.getPagesCompleted())
                                        .status(assignment.getStatus())
                                        .liveStatus(liveStatus).remainingPages(remaining.pages()).progressColor(remaining.color()).validationRequired(gate!=null)
                                        .transferred(assignment.isTransferred())
                                        .handoverProtected(assignment.isTransferred() || assignment.getHandoverRange()!=null)
                                        .assignedDate(task.getAssignedDate())
                                        .assignedAt(task.getCreatedAt())
                                        .multiJob(multiJob)
                                        .sharedAssignment(sharedAssignment)
                                        .build();
                            });
                })
                .sorted(Comparator.comparing(ProductionWorkDetailResponse::getAssignedDate,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(ProductionWorkDetailResponse::getProcessName,
                                Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                        .thenComparing(ProductionWorkDetailResponse::getEmployeeName,
                                Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                        .thenComparing(ProductionWorkDetailResponse::getAssignmentId))
                .collect(Collectors.toList());
    }

    // ─────────────────────────────────────────────
    // UPDATE PRODUCTION STATUS
    // ─────────────────────────────────────────────
    /** Limited Work Details status action; do not expose arbitrary Production updates through this grant. */
    @Transactional
    public JobResponse updateWorkDetailsFileStatus(UUID id, String qcStatus) {
        return updateWorkDetailsFileStatus(id,qcStatus,null);
    }

    @Transactional
    public JobResponse updateWorkDetailsFileStatus(UUID id, String qcStatus, Boolean confirmed) {
        if (qcStatus == null || !java.util.Set.of("FINISH", "WIP", "YTS", "RTU", "UPLOADED", "PENDING", "HOLD", "QUERY", "REVERT").contains(qcStatus)) {
            throw new com.arrowdatatech.adt_production_report.common.exception.BadRequestException("Invalid File Status.");
        }
        productionValidation.lockStatus(id);
        Job job = findJob(id);
        UpdateProductionRequest request = new UpdateProductionRequest();
        request.setQcStatus(qcStatus);
        request.setUploadConfirmed(confirmed);
        request.setProcessStatus("UPLOADED".equals(qcStatus) ? "FINISH" : job.getProcessStatus());
        request.setEndDate("UPLOADED".equals(qcStatus) ? job.getEndDate() : null);
        request.setStartMonth(job.getStartMonth());
        request.setRefType(job.getReferenceType());
        return updateProductionStatus(id, request);
    }

    @Transactional
    public JobResponse updateProductionStatus(UUID id, UpdateProductionRequest request) {
        productionValidation.lockStatus(id);
        Job job = findJob(id);
        String previousQc=job.getQcStatus();
        productionValidation.beforeStatus(id,job.getQcStatus(),request.getQcStatus(),request.getUploadConfirmed());

        if (request.getProcessStatus() != null) {
            job.setProcessStatus(request.getProcessStatus());
        }
        if (request.getQcStatus() != null) {
            job.setQcStatus(request.getQcStatus());
        }
        if("UPLOADED".equals(previousQc)&&request.getQcStatus()!=null&&!"UPLOADED".equals(request.getQcStatus())) job.setStatus("PENDING");
        // Always copy, since endDate can be set to null or cleared
        job.setEndDate(request.getEndDate());
        // Always copy, since startMonth can be set to null or cleared
        job.setStartMonth(request.getStartMonth());
        
        if (request.getRefType() != null) {
            job.setReferenceType(emptyToNull(request.getRefType()));
        }

        if ("UPLOADED".equalsIgnoreCase(job.getQcStatus())) {
            job.setFileStatus("UPLOADED");
            job.setProcessStatus("FINISH");
            job.setStatus("FINISH");
            if (job.getEndDate() != null) {
                job.setUploadDate(job.getEndDate());
            } else if (job.getUploadDate() == null) {
                job.setUploadDate(LocalDate.now());
            }
        } else if ("REVERT".equalsIgnoreCase(job.getQcStatus())) {
            job.setFileStatus("REVERT");
            job.setEndDate(null);
            job.setUploadDate(null);
        } else {
            job.setEndDate(null);
            if ("UPLOADED".equalsIgnoreCase(job.getFileStatus()) || "REVERT".equalsIgnoreCase(job.getFileStatus())) {
                job.setFileStatus(null);
                job.setUploadDate(null);
            }
        }

        if (request.getEmployees() != null) {
            String joined = request.getEmployees().stream()
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .distinct()
                    .collect(Collectors.joining(","));
            job.setEmployeeNames(joined.isEmpty() ? null : joined);
        }

        if (request.getQcEmployees() != null) {
            String joined = request.getQcEmployees().stream()
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .distinct()
                    .collect(Collectors.joining(","));
            job.setQcEmployeeNames(joined.isEmpty() ? null : joined);
        }

        job.setUpdatedAt(OffsetDateTime.now());
        job = jobRepository.save(job);

        logAction("UPDATE", job);

        // Fetch task-job assignments for this job to compute employees and start date
        List<TaskJobAssignment> assignments = taskJobAssignmentRepository.findAssignmentsByJobIds(List.of(job.getId()));

        EmployeeSummary summary = summarizeProductionEmployees(job, assignments,
                productionDraftStore.listEmployeeSelections(List.of(job.getId())));

        LocalDate productionStartDate = assignments.stream()
                .map(TaskJobAssignment::getTask)
                .map(Task::getAssignedDate)
                .filter(Objects::nonNull)
                .min(LocalDate::compareTo)
                .orElse(null);

        List<String> processes = List.of();
        if (job.getProject() != null) {
            processes = taskRepository.findProcessNamesByProjectId(job.getProject().getId());
        }

        return toResponse(job, summary.employees(), summary.qcEmployees(),
                productionStartDate, processes);
    }

    // ─────────────────────────────────────────────
    // PRIVATE HELPERS
    // ─────────────────────────────────────────────

    private Job mapRowToJob(List<String> row, List<String> fieldOrder,
            Project project) {
        Job.JobBuilder builder = Job.builder()
                .project(project)
                .status("PENDING")
                .billingStatus("PENDING");

        for (int i = 0; i < fieldOrder.size() && i < row.size(); i++) {
            String field = fieldOrder.get(i);
            String value = row.get(i) != null ? row.get(i).trim() : "";
            if (value.isEmpty())
                continue;

            switch (field) {
                case "jobId" -> builder.jobIdCode(value);
                case "title" -> builder.titleName(value);
                case "isbn" -> builder.xmlIsbn(value);
                case "batch" -> builder.batch(value);
                case "pageCount" -> {
                    try {
                        builder.pageCount(Integer.parseInt(
                                value.replace(",", "")));
                    } catch (NumberFormatException ignored) {
                    }
                }
                case "chapters" -> {
                    try {
                        builder.numberOfChapters(Integer.parseInt(
                                value.replace(",", "")));
                    } catch (NumberFormatException ignored) {
                    }
                }
                case "pdfType" -> builder.pdfInputType(value);
                case "complexity" -> builder.complexity(value);
                case "refType" -> builder.referenceType(value);
                case "status" -> builder.status(value);
                case "fileStatus" -> builder.fileStatus(value);
                case "billing" -> builder.billingStatus(value);
                case "receiveDate" -> builder.receiveDate(parseDateOrNull(value));
                case "uploadDate" -> builder.uploadDate(parseDateOrNull(value));
                case "startMonth" -> builder.startMonth(parseDateOrNull(value));
                case "endMonth" -> builder.endMonth(parseDateOrNull(value));
                case "language" -> builder.language(value);
            }
        }

        Job job = builder.build();

        // Validate mandatory fields
        if (job.getJobIdCode() == null || job.getJobIdCode().isBlank()) {
            throw new BadRequestException("Job ID is required");
        }
        if (job.getTitleName() == null || job.getTitleName().isBlank()) {
            throw new BadRequestException("Title name is required");
        }

        // Note: Duplicate checking is now handled safely inside bulkImport()
        // to prevent Postgres 25P02 Transaction Abort errors.

        return job;
    }

    private LocalDate parseDateOrNull(String value) {
        if (value == null || value.isBlank())
            return null;
        String cleaned = value.trim();

        // 1. Try standard numeric formats first
        String[] numericFormats = {
                "yyyy-MM-dd", "dd/MM/yyyy", "MM/dd/yyyy",
                "dd-MM-yyyy", "d/M/yyyy", "yyyy/MM/dd"
        };
        for (String fmt : numericFormats) {
            try {
                return LocalDate.parse(cleaned, DateTimeFormatter.ofPattern(fmt));
            } catch (DateTimeParseException ignored) {
            }
        }

        // 2. Try text/month-name formats case-insensitively (e.g. 08-Jul-2026,
        // 08-july-2026)
        String[] monthNameFormats = {
                "dd-MMM-yyyy", "dd-MMMM-yyyy",
                "dd/MMM/yyyy", "dd/MMMM/yyyy",
                "d-MMM-yyyy", "d-MMMM-yyyy",
                "d/MMM/yyyy", "d/MMMM/yyyy"
        };
        for (String fmt : monthNameFormats) {
            try {
                DateTimeFormatter formatter = new java.time.format.DateTimeFormatterBuilder()
                        .parseCaseInsensitive()
                        .appendPattern(fmt)
                        .toFormatter(Locale.ENGLISH);
                return LocalDate.parse(cleaned, formatter);
            } catch (DateTimeParseException ignored) {
            }
        }

        log.warn("Could not parse date '{}' — skipping", value);
        return null;
    }

    private List<String> defaultFieldOrder() {
        return List.of("receiveDate", "jobId", "title", "pageCount");
    }

    private String emptyToNull(String value) {
        return (value == null || value.isBlank() || "-".equals(value.trim())) ? null : value.trim();
    }

    private void logAction(String action, Job job) {
        try {
            UUID uid = SecurityUtils.getCurrentUserId();
            userRepository.findByIdWithProfile(uid)
                    .ifPresent(user -> activityLogService.log(
                            user, action, "job",
                            job.getId(), job.getJobIdCode(), null));
        } catch (Exception e) {
            log.warn("Could not log activity: {}", e.getMessage());
        }
    }

    private User getCurrentUserOrNull() {
        try {
            return userRepository
                    .findByIdWithProfile(SecurityUtils.getCurrentUserId())
                    .orElse(null);
        } catch (Exception e) {
            return null;
        }
    }

    private Job findJob(UUID id) {
        return jobRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Job", "id", id));
    }

    public record EmployeeSummary(List<String> employees, List<String> qcEmployees) {}

    /** Same employee derivation used by Production, for read-only reporting. */
    @Transactional(readOnly = true)
    public Map<UUID, EmployeeSummary> targetEmployeeSummaries(List<Job> jobs) {
        if (jobs.isEmpty()) return Map.of();
        var ids = jobs.stream().map(Job::getId).distinct().toList();
        var assignments = taskJobAssignmentRepository.findAssignmentsByJobIds(ids).stream()
                .filter(a -> a != null && a.getJob() != null)
                .collect(Collectors.groupingBy(a -> a.getJob().getId()));
        var selections = productionDraftStore.listEmployeeSelections(ids).stream()
                .collect(Collectors.groupingBy(ProductionDraftStore.EmployeeSelection::jobId));
        Map<UUID, EmployeeSummary> result = new HashMap<>();
        for (Job j : jobs) result.put(j.getId(), summarizeProductionEmployees(j,
                assignments.getOrDefault(j.getId(), List.of()), selections.getOrDefault(j.getId(), List.of())));
        return result;
    }

    static boolean isQcProductionProcess(String name) {
        return name != null && name.matches("(?i).*(qc|valid|\\bprocess\\b).*");
    }

    private static void addEmployeeName(Map<String, String> names, String name) {
        if (name != null && !name.isBlank()) {
            String clean = name.trim();
            names.putIfAbsent(clean.toLowerCase(Locale.ROOT), clean);
        }
    }

    private EmployeeSummary summarizeProductionEmployees(Job job, List<TaskJobAssignment> assignments,
            List<ProductionDraftStore.EmployeeSelection> selections) {
        Map<String, String> employees = new LinkedHashMap<>();
        Map<String, String> qcEmployees = new LinkedHashMap<>();
        // Include all live assignments, including tasks created outside Production.
        for (TaskJobAssignment link : assignments) {
            Task task = link.getTask();
            if (task == null || task.getEmployeeAssignments() == null) continue;
            boolean qc = task.getProcess() != null && isQcProductionProcess(task.getProcess().getName());
            for (var assignment : task.getEmployeeAssignments()) {
                if (assignment == null || assignment.getUser() == null) continue;
                User user = assignment.getUser();
                String name = user.getEmployeeProfile() == null ? null : user.getEmployeeProfile().getFullName();
                if (name == null || name.isBlank()) name = user.getUserCode();
                addEmployeeName(employees, name);
                if (qc) addEmployeeName(qcEmployees, name);
            }
        }
        // Also include saved, not-yet-executable split selections for this book only.
        for (var selection : selections) {
            if (!Objects.equals(job.getId(), selection.jobId())) continue;
            addEmployeeName(employees, selection.employeeName());
            if (isQcProductionProcess(selection.processName())) addEmployeeName(qcEmployees, selection.employeeName());
        }
        // Keep the original manually entered names without persisting derived names.
        getCombinedEmployees(job, List.of()).forEach(name -> addEmployeeName(employees, name));
        getCombinedQcEmployees(job, List.of()).forEach(name -> addEmployeeName(qcEmployees, name));
        return new EmployeeSummary(new ArrayList<>(employees.values()), new ArrayList<>(qcEmployees.values()));
    }

    private List<String> getCombinedEmployees(Job job, List<String> taskEmployees) {
        Set<String> allEmps = new LinkedHashSet<>();
        if (taskEmployees != null) {
            allEmps.addAll(taskEmployees);
        }
        if (job.getEmployeeNames() != null && !job.getEmployeeNames().isBlank()) {
            Arrays.stream(job.getEmployeeNames().split("[,|]"))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .forEach(allEmps::add);
        }
        return new ArrayList<>(allEmps);
    }

    private List<String> getCombinedQcEmployees(Job job, List<String> qcTaskEmployees) {
        Set<String> allQcEmps = new LinkedHashSet<>();
        if (qcTaskEmployees != null) {
            allQcEmps.addAll(qcTaskEmployees);
        }
        if (job.getQcEmployeeNames() != null && !job.getQcEmployeeNames().isBlank()) {
            Arrays.stream(job.getQcEmployeeNames().split("[,|]"))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .forEach(allQcEmps::add);
        }
        return new ArrayList<>(allQcEmps);
    }

    private JobResponse toResponse(Job job, List<String> employees, List<String> qcEmployees,
            LocalDate productionStartDate, List<String> processes) {
        return JobResponse.builder()
                .id(job.getId())
                .projectId(job.getProject() != null
                        ? job.getProject().getId()
                        : null)
                .projectName(job.getProject() != null
                        ? job.getProject().getName()
                        : null)
                .jobIdCode(job.getJobIdCode())
                .xmlIsbn(job.getXmlIsbn())
                .batch(job.getBatch())
                .titleName(job.getTitleName())
                .pageCount(job.getPageCount())
                .numberOfChapters(job.getNumberOfChapters())
                .pdfInputType(job.getPdfInputType())
                .complexity(job.getComplexity())
                .referenceType(job.getReferenceType())
                .status(job.getStatus())
                .fileStatus(job.getFileStatus())
                .uploadDate(job.getUploadDate())
                .billingStatus(job.getBillingStatus())
                .receiveDate(job.getReceiveDate())
                .startMonth(job.getStartMonth())
                .endMonth(job.getEndMonth())
                .importBatchId(job.getImportBatch() != null
                        ? job.getImportBatch().getId()
                        : null)
                .createdAt(job.getCreatedAt())
                .processStatus(job.getProcessStatus())
                .qcStatus(job.getQcStatus())
                .endDate(job.getEndDate())
                .employees(employees)
                .qcEmployees(qcEmployees)
                .productionStartDate(productionStartDate)
                .processes(processes)
                .language(job.getLanguage())
                .workflowId(job.getWorkflow() != null ? job.getWorkflow().getId() : null)
                .workflowName(job.getWorkflow() != null ? job.getWorkflow().getName() : null)
                .clientName(job.getProject() != null && job.getProject().getClient() != null
                        ? job.getProject().getClient().getCompanyName()
                        : null)
                .clientId(job.getProject() != null && job.getProject().getClient() != null
                        ? job.getProject().getClient().getId()
                        : null)
                .build();
    }

    private Map<UUID, List<String>> getProcessesByProjectIds(List<UUID> projectIds) {
        Map<UUID, List<String>> processesByProjectId = new HashMap<>();
        if (projectIds == null || projectIds.isEmpty())
            return processesByProjectId;
        List<Object[]> rows = taskRepository.findProcessNamesByProjectIds(projectIds);
        for (Object[] r : rows) {
            UUID pid = (UUID) r[0];
            String procName = (String) r[1];
            processesByProjectId.computeIfAbsent(pid, k -> new ArrayList<>()).add(procName);
        }
        return processesByProjectId;
    }
}