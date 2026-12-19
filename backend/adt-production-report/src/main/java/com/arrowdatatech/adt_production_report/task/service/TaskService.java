package com.arrowdatatech.adt_production_report.task.service;

import com.arrowdatatech.adt_production_report.common.audit.service.ActivityLogService;
import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.common.exception.ResourceNotFoundException;
import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import com.arrowdatatech.adt_production_report.job.entity.Job;
import com.arrowdatatech.adt_production_report.job.repository.JobRepository;
import com.arrowdatatech.adt_production_report.job.service.ProductionValidationService;
import com.arrowdatatech.adt_production_report.process.entity.Process;
import com.arrowdatatech.adt_production_report.process.repository.ProcessRepository;
import com.arrowdatatech.adt_production_report.project.entity.Project;
import com.arrowdatatech.adt_production_report.project.repository.ProjectRepository;
import com.arrowdatatech.adt_production_report.task.dto.*;
import com.arrowdatatech.adt_production_report.task.entity.Task;
import com.arrowdatatech.adt_production_report.task.entity.TaskEmployeeAssignment;
import com.arrowdatatech.adt_production_report.task.entity.TaskJobAssignment;
import com.arrowdatatech.adt_production_report.task.repository.TaskEmployeeAssignmentRepository;
import com.arrowdatatech.adt_production_report.task.repository.TaskJobAssignmentRepository;
import com.arrowdatatech.adt_production_report.task.repository.TaskRepository;
import com.arrowdatatech.adt_production_report.user.entity.User;
import com.arrowdatatech.adt_production_report.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class TaskService {

    private final TaskRepository taskRepository;
    private final TaskJobAssignmentRepository taskJobRepository;
    private final TaskEmployeeAssignmentRepository taskEmployeeRepository;
    private final ProjectRepository projectRepository;
    private final ProcessRepository processRepository;
    private final JobRepository jobRepository;
    private final UserRepository userRepository;
    private final ActivityLogService activityLogService;
    private final ProductionValidationService productionValidation;
    private final com.arrowdatatech.adt_production_report.workwise.repository.TimeLogRepository timeLogs;
    private final com.arrowdatatech.adt_production_report.notification.service.TaskAssignmentNotificationService assignmentNotifications;

    /** Called only when an employee receives a genuinely new allocation. */
    public void notifyNewAssignment(TaskEmployeeAssignment assignment, String jobCodes) {
        assignmentNotifications.assigned(assignment, jobCodes);
    }

    public void notifyHandover(UUID previousUser,TaskEmployeeAssignment assignment,String jobCodes) {
        assignmentNotifications.withdraw(previousUser,assignment.getTask().getId());
        notifyNewAssignment(assignment,jobCodes);
    }
    private String notificationJobCodes(Task task) {
        return taskJobRepository.findByTaskId(task.getId()).stream().filter(link -> link.getJob() != null)
            .map(link -> link.getJob().getJobIdCode()).filter(java.util.Objects::nonNull).distinct()
            .collect(Collectors.joining(", "));
    }

    // ─────────────────────────────────────────────
    // SEARCH TASKS
    // ─────────────────────────────────────────────
    @Transactional(readOnly = true)
    public Page<TaskResponse> searchTasks(
            UUID projectId,
            UUID clientId,
            UUID workflowId,
            UUID processId,
            UUID userId,
            String status,
            String search,
            LocalDate fromDate,
            int page, int size) {

        Pageable pageable = PageRequest.of(page, size);
        return taskRepository.searchTasks(
                projectId, clientId, workflowId, processId, userId, status, search, fromDate, pageable)
                .map(this::toResponse);
    }

    // ─────────────────────────────────────────────
    // GET TASK BY ID
    // ─────────────────────────────────────────────
    @Transactional(readOnly = true)
    public TaskResponse getTaskById(UUID id) {
        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Task", "id", id));
        return toResponse(task);
    }

    // ─────────────────────────────────────────────
    // GET TASKS FOR EMPLOYEE
    // ─────────────────────────────────────────────
    @Transactional(readOnly = true)
    public List<TaskResponse> getTasksForEmployee(UUID userId) {
        return taskRepository.findAllByAssignedUserId(userId)
                .stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    // ─────────────────────────────────────────────
    // CREATE TASK
    // ─────────────────────────────────────────────
    @Transactional
    public List<TaskResponse> createTask(CreateTaskRequest request) {

        Project project = null;
        if (request.getProjectId() != null) {
            project = projectRepository.findById(request.getProjectId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Project", "id", request.getProjectId()));
        }

        // Determine which process IDs to create tasks for
        List<UUID> processIds = (request.getProcessIds() != null && !request.getProcessIds().isEmpty())
                ? request.getProcessIds()
                : List.of(); // no process — create 1 task with null process

        User assignedBy = null;
        if (request.getAssignedBy() != null) {
            assignedBy = userRepository
                    .findByIdWithProfile(request.getAssignedBy())
                    .orElse(null);
        }

        String status = request.getStatus();
        if (status == null || status.isBlank()) {
            status = "PENDING";
        }

        List<TaskResponse> createdResponses = new java.util.ArrayList<>();

        // If no processes selected, create one task with null process
        List<UUID> effectiveProcessIds = processIds.isEmpty() ? List.of((UUID) null) : processIds;

        for (UUID processId : effectiveProcessIds) {
            Process process = null;
            if (processId != null) {
                process = processRepository.findById(processId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "Process", "id", processId));
            }

            Task task = createTaskRecord(request, project, process, assignedBy, status);

            UUID savedId = task.getId();
            createdResponses.add(toResponse(taskRepository.findById(savedId).orElseThrow()));
        }

        return createdResponses;
    }

    /** Original Add Task creation routine, shared by Production. Caller supplies resolved
     * entities and uses the same transaction as the enclosing allocation operation. */
    @Transactional
    public Task createTaskRecord(CreateTaskRequest request, Project project, Process process,
                                 User assignedBy, String status) {
        String title = request.getTaskTitle();
        if (title == null || title.isBlank()) {
            title = autoGenerateTitle(project, process, request);
        }

        Task task = Task.builder()
                .project(project)
                .process(process)
                .taskTitle(title)
                .description(request.getDescription())
                .status(status)
                .assignedDate(request.getAssignedDate() != null ? request.getAssignedDate() : LocalDate.now())
                .dueDate(request.getDueDate())
                .assignedPages(request.getAssignedPages())
                .assignedPagesStr(request.getAssignedPagesStr())
                .complexity(request.getComplexity())
                .chapterArticleBatch(request.getChapterArticleBatch())
                .estimateHours(request.getEstimateHours() != null
                        ? request.getEstimateHours()
                        : BigDecimal.ZERO)
                .serverPath(cleanServerPath(request.getServerPath()))
                .assignedBy(assignedBy)
                .totalPages(request.getTotalPages())
                .build();

        task = taskRepository.save(task);

        // Link jobs to task
        if (request.getJobAssignments() != null) {
            for (CreateTaskRequest.JobAssignment ja : request.getJobAssignments()) {
                Job job = jobRepository.findById(ja.getJobId())
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "Job", "id", ja.getJobId()));
                TaskJobAssignment tja = TaskJobAssignment.builder()
                        .task(task)
                        .job(job)
                        .assignedPages(ja.getAssignedPages())
                        .build();
                taskJobRepository.save(tja);
            }
        }

        // Link employees to task
        if (request.getEmployeeAssignments() != null) {
            for (CreateTaskRequest.EmployeeAssignment ea : request.getEmployeeAssignments()) {
                User user = userRepository
                        .findByIdWithProfile(ea.getUserId())
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "User", "id", ea.getUserId()));
                TaskEmployeeAssignment tea = newPendingAssignment(task, user, ea.getAssignedPages());
                taskEmployeeRepository.save(tea);
                notifyNewAssignment(tea, notificationJobCodes(task));
            }
        }

        logAction("CREATE", task);
        log.info("Task created: {} (process: {})", task.getTaskTitle(),
                process != null ? process.getName() : "none");
        return task;
    }

    /** Shared initial employee assignment defaults; Production may add split metadata before saving. */
    public TaskEmployeeAssignment newPendingAssignment(Task task, User user, Integer assignedPages) {
        return TaskEmployeeAssignment.builder()
                .task(task).user(user).assignedPages(assignedPages)
                .status("Pending").updatedAt(OffsetDateTime.now()).build();
    }

    // ─────────────────────────────────────────────
    // UPDATE TASK
    // ─────────────────────────────────────────────
    @Transactional
    public TaskResponse updateTask(UUID id, CreateTaskRequest request) {
        return updateTask(id, request, false);
    }

    /** Work Details links address assignment IDs; retain them when an employee is unchanged. */
    @Transactional
    public TaskResponse updateTask(UUID id, CreateTaskRequest request, boolean preserveAssignmentIds) {
        return updateTask(id, request, preserveAssignmentIds, null);
    }

    /** Bulk identity is historical metadata, never an editing restriction. */
    @Transactional
    public TaskResponse updateTask(UUID id, CreateTaskRequest request, boolean preserveAssignmentIds, UUID bulkGroupId) {

        taskRepository.lockActiveTask(id).orElseThrow(() -> new ResourceNotFoundException("Task", "id", id));
        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Task", "id", id));



        // Keep exact completion records and remarks when Tasks edits an allocation.
        List<TaskEmployeeAssignment> previous = taskEmployeeRepository.findByTaskId(id);
        java.util.Set<UUID> previousEmployeeIds = previous.stream().filter(a -> a.getUser() != null)
                .map(a -> a.getUser().getId()).collect(Collectors.toSet());
        if(request.getEmployeeAssignments()!=null&&(request.getEmployeeAssignments().isEmpty()||request.getEmployeeAssignments().stream().anyMatch(e->e==null||e.getUserId()==null)||request.getEmployeeAssignments().stream().map(CreateTaskRequest.EmployeeAssignment::getUserId).distinct().count()!=request.getEmployeeAssignments().size()))
            throw new BadRequestException("Select distinct valid employees.");
        if(request.getProcessIds()!=null&&request.getProcessIds().size()>1)throw new BadRequestException("An existing task has one process. Use Bulk Edit to change a record's process set.");
        if(!java.util.Objects.equals(request.getStatus(),task.getStatus()))requireApprovedValidation(task,request.getStatus());
        boolean hasTrackedHistory = previous.stream().anyMatch(a -> hasWorkHistory(id,a));
        if (hasTrackedHistory) {
            boolean processChanged = request.getProcessIds() != null && !request.getProcessIds().isEmpty()
                    && !java.util.Objects.equals(request.getProcessIds().get(0), task.getProcess().getId());
            boolean projectChanged = request.getProjectId() != null && !java.util.Objects.equals(request.getProjectId(), task.getProject().getId());
            boolean jobsChanged = request.getJobAssignments() != null && !request.getJobAssignments().stream()
                    .map(CreateTaskRequest.JobAssignment::getJobId).collect(Collectors.toSet()).equals(taskJobRepository.findByTaskId(id).stream()
                            .filter(j -> j.getJob() != null).map(j -> j.getJob().getId()).collect(Collectors.toSet()));
            boolean employeesChanged = request.getEmployeeAssignments() != null && (request.getEmployeeAssignments().size()!=previous.size() || previous.stream()
                    .anyMatch(a -> request.getEmployeeAssignments().stream().noneMatch(e -> a.getUser() != null
                            && java.util.Objects.equals(e.getUserId(), a.getUser().getId())
                            && java.util.Objects.equals(e.getAssignedPages(), a.getAssignedPages()))));
            boolean statusChanged = request.getStatus()!=null && !java.util.Objects.equals(request.getStatus(),task.getStatus());
            if (statusChanged || processChanged || projectChanged || jobsChanged || employeesChanged
                    || !java.util.Objects.equals(emptyToNull(request.getAssignedPagesStr()), emptyToNull(task.getAssignedPagesStr()))
                    || !java.util.Objects.equals(request.getAssignedPages(), task.getAssignedPages())
                    || !java.util.Objects.equals(request.getTotalPages(), task.getTotalPages())
                    || !java.util.Objects.equals(emptyToNull(request.getChapterArticleBatch()), emptyToNull(task.getChapterArticleBatch()))) {
                throw new BadRequestException("This task contains recorded work. Use Reassign Task to transfer unfinished work without changing its history.");
            }
        }

        if (request.getProjectId() != null) {
            Project project = projectRepository
                    .findById(request.getProjectId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Project", "id", request.getProjectId()));
            task.setProject(project);
        }

        if (request.getProcessIds() != null
                && !request.getProcessIds().isEmpty()) {
            processRepository.findById(request.getProcessIds().get(0))
                    .ifPresent(task::setProcess);
        }

        if (request.getAssignedBy() != null) {
            userRepository.findByIdWithProfile(request.getAssignedBy())
                    .ifPresentOrElse(task::setAssignedBy, () -> task.setAssignedBy(null));
        } else {
            task.setAssignedBy(null);
        }

        if (request.getTaskTitle() == null || request.getTaskTitle().trim().isBlank()) {
            throw new BadRequestException("Task title is required.");
        }
        task.setTaskTitle(request.getTaskTitle().trim());

        task.setDescription(emptyToNull(request.getDescription()));
        task.setStatus(
                request.getStatus() != null && !request.getStatus().isBlank() ? request.getStatus().trim() : "PENDING");
        task.setDueDate(request.getDueDate());
        if (request.getAssignedDate() != null) {
            task.setAssignedDate(request.getAssignedDate());
        }
        task.setAssignedPages(request.getAssignedPages());
        task.setAssignedPagesStr(emptyToNull(request.getAssignedPagesStr()));
        task.setComplexity(emptyToNull(request.getComplexity()));
        task.setChapterArticleBatch(emptyToNull(request.getChapterArticleBatch()));
        task.setEstimateHours(
                request.getEstimateHours() != null ? request.getEstimateHours() : java.math.BigDecimal.ZERO);
        task.setServerPath(cleanServerPath(request.getServerPath()));
        task.setTotalPages(request.getTotalPages());

        task.setUpdatedAt(OffsetDateTime.now());
        taskRepository.save(task);

        if (request.getJobAssignments() != null) {
            taskJobRepository.deleteByTaskId(id);
            for (CreateTaskRequest.JobAssignment ja : request.getJobAssignments()) {
                Job job = jobRepository.findById(ja.getJobId())
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "Job", "id", ja.getJobId()));
                TaskJobAssignment tja = TaskJobAssignment.builder()
                        .task(task)
                        .job(job)
                        .assignedPages(ja.getAssignedPages())
                        .build();
                taskJobRepository.save(tja);
            }
        }

        if (request.getEmployeeAssignments() != null) {
            for(UUID oldUser:previousEmployeeIds) if(request.getEmployeeAssignments().stream().noneMatch(e->oldUser.equals(e.getUserId()))) assignmentNotifications.withdraw(oldUser,id);
            // Retain assignment IDs for employees kept in the update, regardless of creation mode.
            previous.stream().filter(a -> a.getUser() == null || request.getEmployeeAssignments().stream()
                    .noneMatch(e -> java.util.Objects.equals(e.getUserId(), a.getUser().getId())))
                    .forEach(a -> { task.getEmployeeAssignments().remove(a); taskEmployeeRepository.delete(a); });
            taskEmployeeRepository.flush();
            for (CreateTaskRequest.EmployeeAssignment ea : request.getEmployeeAssignments()) {
                TaskEmployeeAssignment existing = previous.stream().filter(a -> a.getUser() != null
                        && java.util.Objects.equals(a.getUser().getId(), ea.getUserId())).findFirst().orElse(null);
                if (existing != null) {
                    existing.setAssignedPages(ea.getAssignedPages());
                    taskEmployeeRepository.save(existing);
                    continue;
                }
                User user = userRepository
                        .findByIdWithProfile(ea.getUserId())
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "User", "id", ea.getUserId()));
                if(!Boolean.TRUE.equals(user.getIsActive()))throw new BadRequestException("Select active employees.");
                TaskEmployeeAssignment tea = newPendingAssignment(task,user,ea.getAssignedPages());
                taskEmployeeRepository.save(tea);
                if (!previousEmployeeIds.contains(user.getId())) notifyNewAssignment(tea, notificationJobCodes(task));
            }
        }

        logAction("UPDATE", task);
        return toResponse(taskRepository.findById(id).orElseThrow());
    }

    private boolean hasWorkHistory(UUID taskId,TaskEmployeeAssignment assignment) {
        return assignment.getCompletedPageRange()!=null || assignment.getCompletedDate()!=null || assignment.isTransferred() || assignment.getHandoverRange()!=null
            || (assignment.getPagesCompleted()!=null && assignment.getPagesCompleted()>0)
            || (assignment.getUser()!=null && timeLogs.existsByTaskIdAndUserId(taskId,assignment.getUser().getId()));
    }

    private void requireApprovedValidation(Task task,String requested) {
        if(!"FINISH".equalsIgnoreCase(requested)||task.getProcess()==null||!java.util.Objects.toString(task.getProcess().getName(),"").toLowerCase(java.util.Locale.ROOT).contains("valid"))return;
        var assignments=taskEmployeeRepository.findByTaskId(task.getId()).stream().filter(a->!a.isTransferred()).toList();
        var jobLinks=taskJobRepository.findByTaskId(task.getId());
        if(assignments.isEmpty()||jobLinks.size()!=1)throw new BadRequestException("Complete Valid work and approve the Final Checklist before finishing.");
        var approved=productionValidation.entries(jobLinks.get(0).getJob().getId()).stream().filter(ProductionValidationService.Entry::approved).map(ProductionValidationService.Entry::assignmentId).collect(Collectors.toSet());
        if(assignments.stream().anyMatch(a->!approved.contains(a.getId())))throw new BadRequestException("Complete Valid work and approve the Final Checklist before finishing.");
    }

    // ─────────────────────────────────────────────
    // UPDATE TASK STATUS ONLY
    // ─────────────────────────────────────────────
    @Transactional
    public TaskResponse updateTaskStatus(UUID id, String status) {
        taskRepository.lockActiveTask(id).orElseThrow(() -> new ResourceNotFoundException("Task", "id", id));
        if(taskEmployeeRepository.existsByTaskIdAndTransferredTrue(id)) throw new BadRequestException("Handover status follows recorded completion.");
        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Task", "id", id));
        if(!java.util.Objects.equals(task.getStatus(),status))requireApprovedValidation(task,status);
        task.setStatus(status);
        task.setUpdatedAt(OffsetDateTime.now());
        taskRepository.save(task);
        return toResponse(task);
    }

    // ─────────────────────────────────────────────
    // DELETE TASK
    // ─────────────────────────────────────────────
    @Transactional
    public void deleteTask(UUID id) {
        taskRepository.lockActiveTask(id).orElseThrow(() -> new ResourceNotFoundException("Task", "id", id));
        if(taskEmployeeRepository.existsByTaskIdAndTransferredTrue(id)) throw new BadRequestException("Cannot delete a task with handover history.");
        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Task", "id", id));

        taskJobRepository.deleteByTaskId(id);
        taskEmployeeRepository.deleteByTaskId(id);

        // Soft-delete: set deletedAt so @SQLRestriction("deleted_at IS NULL") hides it.
        task.setDeletedAt(OffsetDateTime.now());
        taskRepository.save(task);

        logAction("DELETE", task);
        log.info("Task soft-deleted: {}", task.getTaskTitle());
    }

    // ─────────────────────────────────────────────
    // REMOVE DUPLICATE TASKS
    // ─────────────────────────────────────────────
    @Transactional
    public int removeDuplicates() {
        List<Task> all = taskRepository.findAll();
        int removed = 0;
        java.util.Set<String> seen = new java.util.HashSet<>();

        for (Task task : all) {
            String key = task.getTaskTitle() + "|"
                    + (task.getProject() != null
                            ? task.getProject().getId()
                            : "")
                    + "|" + (task.getProcess() != null
                            ? task.getProcess().getId()
                            : "");
            if (!seen.add(key) && !taskEmployeeRepository.existsByTaskIdAndTransferredTrue(task.getId())) {
                taskJobRepository.deleteByTaskId(task.getId());
                taskEmployeeRepository.deleteByTaskId(task.getId());
                taskRepository.deleteById(task.getId());
                removed++;
            }
        }
        log.info("Removed {} duplicate tasks", removed);
        return removed;
    }

    private String emptyToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    private String cleanServerPath(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        } else if (trimmed.startsWith("'") && trimmed.endsWith("'")) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        }
        return trimmed.trim();
    }

    // ─────────────────────────────────────────────
    // PRIVATE HELPERS
    // ─────────────────────────────────────────────

    private String autoGenerateTitle(Project project,
            Process process,
            CreateTaskRequest request) {
        StringBuilder sb = new StringBuilder();
        if (process != null)
            sb.append(process.getName());
        if (request.getJobAssignments() != null
                && !request.getJobAssignments().isEmpty()) {
            try {
                UUID firstJobId = request.getJobAssignments()
                        .get(0).getJobId();
                jobRepository.findById(firstJobId).ifPresent(job -> {
                    if (job.getXmlIsbn() != null) {
                        sb.append(" - ").append(job.getXmlIsbn());
                    } else {
                        sb.append(" - ").append(job.getJobIdCode());
                    }
                });
            } catch (Exception ignored) {
                /* skip */ }
        }
        if (project != null)
            sb.append(" - ").append(project.getName());
        return sb.toString().isBlank()
                ? "Task-" + System.currentTimeMillis()
                : sb.toString();
    }

    private void logAction(String action, Task task) {
        try {
            UUID currentUserId = SecurityUtils.getCurrentUserId();
            userRepository.findByIdWithProfile(currentUserId)
                    .ifPresent(user -> activityLogService.log(
                            user, action, "task",
                            task.getId(), task.getTaskTitle(), null));
        } catch (Exception e) {
            log.warn("Could not log activity: {}", e.getMessage());
        }
    }

    private ProductionValidationService.Remaining remainingForTask(Task task, List<TaskResponse.JobInfo> jobs,
                                                                  List<TaskEmployeeAssignment> assignments) {
        var active = assignments.stream().filter(a -> a != null && a.getUser() != null && !a.isTransferred()).toList();
        if (active.isEmpty()) {
            boolean pending = "Pending".equalsIgnoreCase(task.getStatus()) || "YTS".equalsIgnoreCase(task.getStatus());
            return new ProductionValidationService.Remaining(pending && assignments.isEmpty() ? task.getAssignedPages() : null, "pending");
        }
        boolean valid = task.getProcess() != null && task.getProcess().getName() != null
                && task.getProcess().getName().toLowerCase(java.util.Locale.ROOT).contains("valid");
        // A legacy Valid task spanning several jobs does not have one unambiguous checklist gate.
        if (valid && jobs.size() > 1) return new ProductionValidationService.Remaining(null, "pending");
        java.util.Map<UUID, ProductionValidationService.Entry> gates = java.util.Map.of();
        if (valid && jobs.size() == 1 && !"UPLOADED".equals(productionValidation.status(jobs.get(0).getJobId()))) {
            gates = productionValidation.entries(jobs.get(0).getJobId()).stream()
                    .collect(Collectors.toMap(ProductionValidationService.Entry::assignmentId, e -> e));
        }
        var progress = productionValidation.progressForTask(task.getId());
        var remaining = new java.util.ArrayList<ProductionValidationService.Remaining>();
        for (var a : active) {
            var gate = gates.get(a.getId());
            var evidence = progress.getOrDefault(a.getId(), new ProductionValidationService.Progress(0, false, false));
            remaining.add(ProductionValidationService.remaining(a.getAssignedPages(), false, a.getStatus(), evidence,
                    gate != null, gate == null ? a.getStatus() : gate.displayStatus()));
        }
        boolean handover = assignments.stream().anyMatch(a -> a != null && (a.isTransferred() || a.getHandoverRange() != null));
        return ProductionValidationService.taskRemaining(remaining, handover, task.getAssignedPages());
    }

    private TaskResponse toResponse(Task task) {
        List<TaskResponse.JobInfo> jobs = taskJobRepository
                .findByTaskId(task.getId())
                .stream()
                .filter(tja -> tja != null && tja.getJob() != null)
                .map(tja -> TaskResponse.JobInfo.builder()
                        .jobId(tja.getJob().getId())
                        .jobIdCode(tja.getJob().getJobIdCode())
                        .titleName(tja.getJob().getTitleName())
                        .xmlIsbn(tja.getJob().getXmlIsbn())
                        .assignedPages(tja.getAssignedPages())
                        .pageCount(tja.getJob().getPageCount())
                        .build())
                .collect(Collectors.toList());

        List<TaskEmployeeAssignment> assignments = taskEmployeeRepository.findByTaskId(task.getId());
        var remaining = remainingForTask(task, jobs, assignments);
        List<TaskResponse.EmployeeInfo> employees = assignments.stream()
                .filter(tea -> tea != null && tea.getUser() != null)
                .map(tea -> {
                    String fullName = tea.getUser().getEmployeeProfile() != null
                            ? tea.getUser().getEmployeeProfile().getFullName()
                            : tea.getUser().getEmail();
                    return TaskResponse.EmployeeInfo.builder()
                            .userId(tea.getUser().getId())
                            .fullName(fullName)
                            .assignedPages(tea.getAssignedPages())
                            .pagesCompleted(tea.getPagesCompleted())
                            .status(tea.isTransferred() ? "Transferred" : tea.getStatus())
                            .handoverRange(tea.getHandoverRange())
                            .build();
                })
                .collect(Collectors.toList());

        UUID assignedById = null;
        String assignedByName = null;
        if (task.getAssignedBy() != null) {
            assignedById = task.getAssignedBy().getId();
            assignedByName = task.getAssignedBy().getEmployeeProfile() != null
                    ? task.getAssignedBy().getEmployeeProfile().getFullName()
                    : task.getAssignedBy().getEmail();
        }

        UUID clientId = null;
        String clientName = null;
        UUID workflowId = null;
        String workflowName = null;
        if (task.getProject() != null) {
            if (task.getProject().getClient() != null) {
                clientId = task.getProject().getClient().getId();
                clientName = task.getProject().getClient().getCompanyName();
            }
            if (task.getProject().getWorkflow() != null) {
                workflowId = task.getProject().getWorkflow().getId();
                workflowName = task.getProject().getWorkflow().getName();
            }
        }

        String liveStatus=task.getStatus();
        if(task.getProcess()!=null&&java.util.Objects.toString(task.getProcess().getName(),"").toLowerCase(java.util.Locale.ROOT).contains("valid")
                &&"FINISH".equals(liveStatus)&&!"finish".equals(remaining.color()))liveStatus="WIP";
        return TaskResponse.builder()
                .id(task.getId())
                .bulkTaskGroupId(task.getBulkTaskGroupId())
                .projectId(task.getProject() != null
                        ? task.getProject().getId()
                        : null)
                .projectName(task.getProject() != null
                        ? task.getProject().getName()
                        : null)
                .processId(task.getProcess() != null
                        ? task.getProcess().getId()
                        : null)
                .processName(task.getProcess() != null
                        ? task.getProcess().getName()
                        : null)
                .taskTitle(task.getTaskTitle())
                .description(task.getDescription())
                .status(task.getStatus())
                .liveStatus(liveStatus)
                .assignedDate(task.getAssignedDate())
                .dueDate(task.getDueDate())
                .assignedPages(task.getAssignedPages())
                .remainingPages(remaining.pages())
                .progressColor(remaining.color())
                .assignedPagesStr(task.getAssignedPagesStr())
                .complexity(task.getComplexity())
                .chapterArticleBatch(task.getChapterArticleBatch())
                .estimateHours(task.getEstimateHours())
                .serverPath(task.getServerPath())
                .assignedById(assignedById)
                .assignedByName(assignedByName)
                .totalPages(task.getTotalPages())
                .createdAt(task.getCreatedAt())
                .clientId(clientId)
                .clientName(clientName)
                .workflowId(workflowId)
                .workflowName(workflowName)
                .jobs(jobs)
                .employees(employees)
                .build();
    }
}