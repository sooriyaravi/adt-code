package com.arrowdatatech.adt_production_report.workwise.service;

import com.arrowdatatech.adt_production_report.attendance.entity.AttendanceEmployee;
import com.arrowdatatech.adt_production_report.attendance.repository.AttendanceEmployeeRepository;
import com.arrowdatatech.adt_production_report.attendance.repository.AttendanceRecordRepository;
import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.common.exception.ResourceNotFoundException;
import com.arrowdatatech.adt_production_report.process.entity.Process;
import com.arrowdatatech.adt_production_report.project.entity.Project;
import com.arrowdatatech.adt_production_report.shift.entity.Shift;
import com.arrowdatatech.adt_production_report.shift.repository.ShiftUserAssignmentRepository;
import com.arrowdatatech.adt_production_report.task.entity.Task;
import com.arrowdatatech.adt_production_report.task.entity.TaskEmployeeAssignment;
import com.arrowdatatech.adt_production_report.task.entity.TaskJobAssignment;
import com.arrowdatatech.adt_production_report.task.repository.TaskEmployeeAssignmentRepository;
import com.arrowdatatech.adt_production_report.task.repository.TaskJobAssignmentRepository;
import com.arrowdatatech.adt_production_report.task.repository.TaskRepository;
import com.arrowdatatech.adt_production_report.user.entity.User;
import com.arrowdatatech.adt_production_report.user.repository.UserRepository;
import com.arrowdatatech.adt_production_report.project.entity.DevProject;
import com.arrowdatatech.adt_production_report.task.entity.DevTask;
import com.arrowdatatech.adt_production_report.task.repository.DevTaskRepository;
import com.arrowdatatech.adt_production_report.workwise.dto.*;
import com.arrowdatatech.adt_production_report.workwise.entity.BreakLog;
import com.arrowdatatech.adt_production_report.workwise.entity.TimeLog;
import com.arrowdatatech.adt_production_report.workwise.repository.BreakLogRepository;
import com.arrowdatatech.adt_production_report.workwise.repository.TimeLogRepository;
import com.arrowdatatech.adt_production_report.job.repository.JobRepository;
import com.arrowdatatech.adt_production_report.job.service.ProductionValidationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class WorkwiseService {

        private final TimeLogRepository timeLogRepository;
        private final BreakLogRepository breakLogRepository;
        private final UserRepository userRepository;
        private final TaskRepository taskRepository;
        private final TaskEmployeeAssignmentRepository taskEmployeeRepository;
        private final TaskJobAssignmentRepository taskJobRepository;
        private final ShiftUserAssignmentRepository shiftAssignmentRepository;
        private final AttendanceEmployeeRepository attendanceEmployeeRepository;
        private final AttendanceRecordRepository attendanceRecordRepository;
        private final DevTaskRepository devTaskRepository;
        private final JobRepository jobRepository;
        private final ProductionValidationService productionValidation;

        // ─────────────────────────────────────────────
        // GET CURRENT RUNNING TASK
        // ─────────────────────────────────────────────
        @Transactional(readOnly = true)
        public WorkwiseContextResponse getCurrentTask(UUID userId) {
                return timeLogRepository
                                .findByUserIdAndStatus(userId, "Running")
                                .or(() -> timeLogRepository
                                                .findByUserIdAndStatus(userId, "On Break"))
                                .map(log -> buildContext(log, userId))
                                .orElse(null);
        }

        // ─────────────────────────────────────────────
        // GET MY TASK OPTIONS
        // Returns ALL tasks assigned to this user (active + completed).
        // Completed tasks shown in dropdown with isCompleted=true so
        // the frontend can display them greyed out for history reference.
        //
        // BUG FIX: Uses taskJobRepository.findByTaskId() instead of
        // t.getJobAssignments() to avoid LazyInitializationException.
        // BUG FIX: Only returns THIS user's tasks — filtered by userId in query.
        // ─────────────────────────────────────────────
        @Transactional(readOnly = true)
        public List<MyTaskOption> getMyTaskOptions(UUID userId) {
                List<Task> tasks = taskRepository.findAllByAssignedUserId(userId);

                return tasks.stream().map(t -> {
                        TaskEmployeeAssignment tea = taskEmployeeRepository
                                        .findByTaskIdAndUserId(t.getId(), userId)
                                        .orElse(null);

                        Integer assignedPages = tea != null ? tea.getAssignedPages() : null;
                        Integer pagesCompleted = tea != null && tea.getPagesCompleted() != null
                                        ? tea.getPagesCompleted()
                                        : 0;

                        if(tea!=null && tea.isTransferred()) return null;
                        boolean isCompleted = tea != null
                                        && "Completed".equalsIgnoreCase(tea.getStatus());

                        // BUG FIX: use repo method, not lazy collection
                        List<TaskJobAssignment> jobLinks = taskJobRepository.findByTaskId(t.getId());

                        List<MyTaskOption.JobInfo> jobs = jobLinks.stream()
                                        .filter(tja -> tja != null && tja.getJob() != null)
                                        .map(tja -> MyTaskOption.JobInfo.builder()
                                                        .jobId(tja.getJob().getId())
                                                        .jobIdCode(tja.getJob().getJobIdCode())
                                                        .titleName(tja.getJob().getTitleName())
                                                        .xmlIsbn(tja.getJob().getXmlIsbn())
                                                        .assignedPages(tja.getAssignedPages())
                                                        .pageCount(tja.getJob().getPageCount())
                                                        .build())
                                        .collect(Collectors.toList());

                        UUID clientId = null;
                        String clientName = null;
                        UUID workflowId = null;
                        String workflowName = null;

                        if (t.getProject() != null) {
                                if (t.getProject().getClient() != null) {
                                        clientId = t.getProject().getClient().getId();
                                        clientName = t.getProject().getClient().getCompanyName();
                                }
                                if (t.getProject().getWorkflow() != null) {
                                        workflowId = t.getProject().getWorkflow().getId();
                                        workflowName = t.getProject().getWorkflow().getName();
                                }
                        }

                        return MyTaskOption.builder()
                                        .taskId(t.getId())
                                        .taskTitle(t.getTaskTitle())
                                        .projectId(t.getProject() != null
                                                        ? t.getProject().getId()
                                                        : null)
                                        .projectName(t.getProject() != null
                                                        ? t.getProject().getName()
                                                        : null)
                                        .clientId(clientId)
                                        .clientName(clientName)
                                        .workflowId(workflowId)
                                        .workflowName(workflowName)
                                        .processId(t.getProcess() != null
                                                        ? t.getProcess().getId()
                                                        : null)
                                        .processName(t.getProcess() != null
                                                        ? t.getProcess().getName()
                                                        : null)
                                        .assignedPages(assignedPages)
                                        .assignedPagesStr(assignmentRange(t,tea))
                                        .priorWorkingSeconds(timeLogRepository.sumClosedWorkingSeconds(t.getId(),userId))
                                        .activeTimer(timeLogRepository.existsByTaskIdAndUserIdAndStatusIn(t.getId(),userId,List.of("Running","On Break")))
                                        .assignmentStatus(tea != null ? tea.getStatus() : null)
                                        .validationTarget(pendingValidationTarget(t, tea, jobLinks))
                                        .pagesCompleted(pagesCompleted)
                                        .dueDate(t.getDueDate() != null
                                                        ? t.getDueDate().toString()
                                                        : null)
                                        .complexity(t.getComplexity())
                                        .chapterArticleBatch(t.getChapterArticleBatch())
                                        .isCompleted(isCompleted)
                                        .serverPath(t.getServerPath())
                                        .jobs(jobs)
                                        .build();
                }).filter(java.util.Objects::nonNull).collect(Collectors.toList());
        }

        /** Only the actual assigned reviewer and its single linked job can resume a staged checklist. */
        private StopTaskResponse.ValidationTarget pendingValidationTarget(Task task, TaskEmployeeAssignment assignment,
                        List<TaskJobAssignment> links) {
                if (assignment == null || assignment.isTransferred() || !"In Progress".equals(assignment.getStatus())
                        || task.getProcess() == null
                        || !java.util.Objects.toString(task.getProcess().getName(), "").toLowerCase(java.util.Locale.ROOT).contains("valid")
                        || (assignment.getAssignedPages() != null && java.util.Objects.requireNonNullElse(assignment.getPagesCompleted(), 0) < assignment.getAssignedPages())
                        || links.size() != 1 || links.get(0).getJob() == null) return null;
                var job = links.get(0).getJob();
                if (!productionValidation.awaitingChecklist(job.getId(), assignment.getId())) return null;
                return new StopTaskResponse.ValidationTarget(job.getId(), job.getJobIdCode(), task.getId(), assignment.getId());
        }

        // ─────────────────────────────────────────────
        // GET NEXT TASK
        // ─────────────────────────────────────────────
        @Transactional(readOnly = true)
        public MyTaskOption getNextTask(UUID userId) {
                List<Task> next = taskRepository.findNextTaskForUser(
                                userId, PageRequest.of(0, 1));
                if (next.isEmpty())
                        return null;

                Task t = next.get(0);
                TaskEmployeeAssignment tea = taskEmployeeRepository
                                .findByTaskIdAndUserId(t.getId(), userId).orElse(null);

                List<TaskJobAssignment> jobLinks = taskJobRepository.findByTaskId(t.getId());

                List<MyTaskOption.JobInfo> jobs = jobLinks.stream()
                                .filter(tja -> tja != null && tja.getJob() != null)
                                .map(tja -> MyTaskOption.JobInfo.builder()
                                                .jobId(tja.getJob().getId())
                                                .jobIdCode(tja.getJob().getJobIdCode())
                                                .titleName(tja.getJob().getTitleName())
                                                .xmlIsbn(tja.getJob().getXmlIsbn())
                                                .assignedPages(tja.getAssignedPages())
                                                .pageCount(tja.getJob().getPageCount())
                                                .build())
                                .collect(Collectors.toList());

                UUID clientId = null;
                String clientName = null;
                UUID workflowId = null;
                String workflowName = null;

                if (t.getProject() != null) {
                        if (t.getProject().getClient() != null) {
                                clientId = t.getProject().getClient().getId();
                                clientName = t.getProject().getClient().getCompanyName();
                        }
                        if (t.getProject().getWorkflow() != null) {
                                workflowId = t.getProject().getWorkflow().getId();
                                workflowName = t.getProject().getWorkflow().getName();
                        }
                }

                return MyTaskOption.builder()
                                .taskId(t.getId())
                                .taskTitle(t.getTaskTitle())
                                .projectId(t.getProject() != null
                                                ? t.getProject().getId()
                                                : null)
                                .projectName(t.getProject() != null
                                                ? t.getProject().getName()
                                                : null)
                                .clientId(clientId)
                                .clientName(clientName)
                                .workflowId(workflowId)
                                .workflowName(workflowName)
                                .processId(t.getProcess() != null
                                                ? t.getProcess().getId()
                                                : null)
                                .processName(t.getProcess() != null
                                                ? t.getProcess().getName()
                                                : null)
                                .assignedPages(tea != null ? tea.getAssignedPages() : null)
                                .assignedPagesStr(assignmentRange(t,tea))
                                        .priorWorkingSeconds(timeLogRepository.sumClosedWorkingSeconds(t.getId(),userId))
                                        .activeTimer(timeLogRepository.existsByTaskIdAndUserIdAndStatusIn(t.getId(),userId,List.of("Running","On Break")))
                                        .assignmentStatus(tea != null ? tea.getStatus() : null)
                                        .validationTarget(pendingValidationTarget(t, tea, jobLinks))
                                .pagesCompleted(tea != null && tea.getPagesCompleted() != null
                                                ? tea.getPagesCompleted()
                                                : 0)
                                .dueDate(t.getDueDate() != null
                                                ? t.getDueDate().toString()
                                                : null)
                                .complexity(t.getComplexity())
                                .chapterArticleBatch(t.getChapterArticleBatch())
                                .isCompleted(false)
                                .serverPath(t.getServerPath())
                                .jobs(jobs)
                                .build();
        }

        // ─────────────────────────────────────────────
        // START TASK
        //
        // RULE: task is mandatory. Project/process/job auto-derived from task.
        // RULE: task must be assigned to this user.
        // RULE: must work on tasks in priority order (earliest-assigned first).
        // RULE: cannot start if already running.
        // ─────────────────────────────────────────────
        @Transactional
        public WorkwiseContextResponse startTask(UUID userId,
                        StartTaskRequest request) {

                // Block if already running or on break
                boolean alreadyRunning = timeLogRepository.existsByUserIdAndStatus(userId, "Running")
                                || timeLogRepository.existsByUserIdAndStatus(userId, "On Break");
                if (alreadyRunning) {
                        throw new BadRequestException(
                                        "You already have a running task. " +
                                                        "Stop or resume it before starting a new one.");
                }

                // ── CHECK-IN GUARD ──────────────────────────────────────────
                // Employee must have checked in today before starting any task.
                LocalDate today = LocalDate.now();
                boolean checkedInToday = attendanceEmployeeRepository
                                .findByUserId(userId)
                                .flatMap(emp -> attendanceRecordRepository
                                                .findByEmployeeIdAndAttendanceDate(emp.getId(), today))
                                .map(rec -> rec.getCheckInTime() != null)
                                .orElse(false);

                if (!checkedInToday) {
                        throw new BadRequestException(
                                        "You must check in first before starting work on a task. " +
                                                        "Please mark your attendance for today.");
                }
                // ── END CHECK-IN GUARD ──────────────────────────────────────

                if (request.getTaskId() == null) {
                        throw new BadRequestException(
                                        "Task ID is required. Please select a task to start.");
                }

                User user = userRepository.findByIdWithProfile(userId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "User", "id", userId));

                // Get shift
                Shift shift = shiftAssignmentRepository
                                .findByUserIdAndEffectiveToIsNull(userId)
                                .map(s -> s.getShift())
                                .orElse(null);

                // Check if task ID belongs to a DevTask
                boolean isDevTask = devTaskRepository.existsById(request.getTaskId());
                TimeLog timeLog;

                if (isDevTask) {
                        DevTask devTask = devTaskRepository.findById(request.getTaskId())
                                        .orElseThrow(() -> new ResourceNotFoundException(
                                                        "DevTask", "id", request.getTaskId()));

                        if (devTask.getAssignedTo() == null || !devTask.getAssignedTo().getId().equals(userId)) {
                                throw new BadRequestException("This task is not assigned to you.");
                        }

                        if ("Completed".equalsIgnoreCase(devTask.getStatus())) {
                                throw new BadRequestException("This task is already completed.");
                        }

                        DevProject devProject = devTask.getProject();
                        if (devProject == null) {
                                throw new BadRequestException("Task has no project assigned. Contact your admin.");
                        }

                        timeLog = TimeLog.builder()
                                        .user(user)
                                        .devProject(devProject)
                                        .devTask(devTask)
                                        .shift(shift)
                                        .startTime(OffsetDateTime.now())
                                        .status("Running")
                                        .logDate(LocalDate.now())
                                        .isOvertime(request.getIsOvertime() != null ? request.getIsOvertime() : false)
                                        .updatedAt(OffsetDateTime.now())
                                        .build();

                        timeLog = timeLogRepository.save(timeLog);
                        ensureAttendanceEmployeeExists(user);

                        // Update devTask status to "In Progress"
                        devTask.setStatus("In Progress");
                        devTask.setUpdatedAt(OffsetDateTime.now());
                        devTaskRepository.save(devTask);

                        log.info("Developer Task '{}' started for user {}", devTask.getTitle(), userId);
                } else {
                        taskRepository.lockActiveTask(request.getTaskId()).orElseThrow(() -> new BadRequestException("Task no longer available."));
                        Task task = taskRepository.findById(request.getTaskId())
                                        .orElseThrow(() -> new ResourceNotFoundException(
                                                        "Task", "id", request.getTaskId()));

                        // Verify this task is assigned to this user
                        TaskEmployeeAssignment tea = taskEmployeeRepository
                                        .findByTaskIdAndUserId(task.getId(), userId)
                                        .orElseThrow(() -> new BadRequestException(
                                                        "This task is not assigned to you."));

                        // Verify task is not already completed by this user
                        if (tea.isTransferred() || "Completed".equals(tea.getStatus())) {
                                throw new BadRequestException(
                                                "This task is already completed by you.");
                        }

                        // Auto-derive project and process from the task (read-only for employee)
                        Project project = task.getProject();
                        Process process = task.getProcess();

                        if (project == null) {
                                throw new BadRequestException(
                                                "Task has no project assigned. Contact your admin.");
                        }
                        if (process == null) {
                                throw new BadRequestException(
                                                "Task has no process assigned. Contact your admin.");
                        }

                        // Auto-derive first job from task (if any)
                        List<TaskJobAssignment> jobLinks = taskJobRepository.findByTaskId(task.getId());
                        if (pendingValidationTarget(task, tea, jobLinks) != null) {
                                throw new BadRequestException("This Valid task is awaiting checklist approval. Open the Final Checklist in Production instead of starting a new timer.");
                        }
                        var firstJob = jobLinks.isEmpty() ? null
                                        : jobLinks.get(0).getJob();

                        timeLog = TimeLog.builder()
                                        .user(user)
                                        .project(project)
                                        .process(process)
                                        .job(firstJob)
                                        .task(task)
                                        .shift(shift)
                                        .startTime(OffsetDateTime.now())
                                        .status("Running")
                                        .logDate(LocalDate.now())
                                        .isOvertime(request.getIsOvertime() != null ? request.getIsOvertime() : false)
                                        .updatedAt(OffsetDateTime.now())
                                        .build();

                        timeLog = timeLogRepository.save(timeLog);
                        ensureAttendanceEmployeeExists(user);

                        // Update tea status to "In Progress"
                        tea.setStatus("In Progress");
                        tea.setUpdatedAt(OffsetDateTime.now());
                        taskEmployeeRepository.save(tea);

                        // Update task status to WIP
                        task.setStatus("WIP");
                        task.setUpdatedAt(OffsetDateTime.now());
                        taskRepository.save(task);

                        boolean isQcProcess = process != null && process.getName() != null && 
                                              process.getName().matches("(?i).*(qc|valid).*");

                        // Update associated jobs to WIP
                        for (TaskJobAssignment tja : jobLinks) {
                                if (tja.getJob() != null) {
                                        tja.getJob().setStatus("WIP");
                                        if (isQcProcess) {
                                                tja.getJob().setQcStatus("WIP");
                                        } else {
                                                tja.getJob().setProcessStatus("WIP");
                                        }
                                        jobRepository.save(tja.getJob());
                                }
                        }

                        log.info("Task '{}' started for user {}",
                                        task.getTaskTitle(), userId);
                }

                return buildContext(timeLog, userId);
        }

        // ─────────────────────────────────────────────
        // STOP TASK
        //
        // RULE: "Completed" only if totalPages (previous + this session) >= assigned.
        // BUG FIX: canComplete uses >= not ==.
        // BUG FIX: syncTaskStatusFromAssignments() is now actually called.
        // BUG FIX: break_logs.break_reason stores the enum value ('Other'),
        // not the free-text custom reason — DB CHECK constraint.
        // ─────────────────────────────────────────────
        @Transactional
        public StopTaskResponse stopTask(UUID userId,
                        StopTaskRequest request) {

                TimeLog timeLog = timeLogRepository.findById(request.getTimeLogId())
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "TimeLog", "id", request.getTimeLogId()));

                if (!timeLog.getUser().getId().equals(userId)) {
                        throw new BadRequestException(
                                        "Cannot stop another user's timer.");
                }
                if (!"Running".equals(timeLog.getStatus())
                                && !"On Break".equals(timeLog.getStatus())) {
                        throw new BadRequestException(
                                        "This time log is not currently running.");
                }

                boolean validCompletion = "completed".equalsIgnoreCase(request.getStatus())
                        && timeLog.getTask()!=null && timeLog.getProcess()!=null
                        && java.util.Objects.toString(timeLog.getProcess().getName(), "").toLowerCase(java.util.Locale.ROOT).contains("valid");
                if (validCompletion) {
                        var links=taskJobRepository.findByTaskId(timeLog.getTask().getId());
                        if (links.size()!=1 || timeLog.getJob()==null || links.get(0).getJob()==null
                                || !timeLog.getJob().getId().equals(links.get(0).getJob().getId()))
                                throw new BadRequestException("Valid completion requires one linked job with a Final Checklist. Contact your admin.");
                        productionValidation.lockWorkWrites(timeLog.getJob().getId());
                }
                if (timeLog.getTask()!=null) {
                        taskRepository.lockActiveTask(timeLog.getTask().getId()).orElseThrow(()->new BadRequestException("Task no longer available."));
                }
                if (validCompletion) productionValidation.lockStatus(timeLog.getJob().getId());
                timeLogRepository.lockRunningLog(timeLog.getId()).orElseThrow(()->new BadRequestException("This time log is not currently running."));
                OffsetDateTime endTime = OffsetDateTime.now();
                long totalElapsed = ChronoUnit.SECONDS.between(
                                timeLog.getStartTime(), endTime);

                // Close any open break
                breakLogRepository
                                .findByTimeLogIdAndBreakEndIsNull(timeLog.getId())
                                .ifPresent(breakLog -> {
                                        breakLog.setBreakEnd(endTime);
                                        int dur = (int) ChronoUnit.SECONDS.between(
                                                        breakLog.getBreakStart(), endTime);
                                        breakLog.setDurationSeconds(dur);
                                        breakLogRepository.save(breakLog);
                                        timeLog.setBreakSeconds(
                                                        (timeLog.getBreakSeconds() != null
                                                                        ? timeLog.getBreakSeconds()
                                                                        : 0) + dur);
                                });

                int totalBreak = timeLog.getBreakSeconds() != null
                                ? timeLog.getBreakSeconds()
                                : 0;
                int workingSeconds = (int) Math.max(totalElapsed - totalBreak, 0);

                timeLog.setEndTime(endTime);
                timeLog.setElapsedSeconds((int) totalElapsed);
                timeLog.setWorkingSeconds(workingSeconds);
                timeLog.setSummary("on-hold".equalsIgnoreCase(request.getStatus()) && request.getOnHoldReason()!=null ?
                        (request.getSummary()==null || request.getSummary().isBlank()?"On hold: "+request.getOnHoldReason():request.getSummary()+" | On hold: "+request.getOnHoldReason()) : request.getSummary());

                String requestedStatus = request.getStatus();

                if (timeLog.getDevTask() != null) {
                        DevTask devTask = timeLog.getDevTask();
                        String devTaskStatus;

                        if ("completed".equalsIgnoreCase(requestedStatus)) {
                                devTaskStatus = "Completed";
                                devTask.setCompletedDate(LocalDate.now());
                                timeLog.setStatus("FINISH");
                        } else if ("on-hold".equalsIgnoreCase(requestedStatus)) {
                                devTaskStatus = "Review";
                                devTask.setCompletedDate(null);
                                timeLog.setStatus("HOLD");
                        } else {
                                devTaskStatus = "In Progress";
                                devTask.setCompletedDate(null);
                                timeLog.setStatus("WIP");
                        }

                        devTask.setStatus(devTaskStatus);
                        devTask.setUpdatedAt(OffsetDateTime.now());
                        devTaskRepository.save(devTask);

                        timeLog.setMarkTaskCompleted("FINISH".equals(timeLog.getStatus()));
                        timeLog.setUpdatedAt(OffsetDateTime.now());
                        timeLogRepository.save(timeLog);

                        MyTaskOption nextTask = getNextTask(userId);

                        log.info("Developer Task stopped for user {} — {}s worked, status: {}",
                                        userId, workingSeconds, devTaskStatus);

                        return StopTaskResponse.builder()
                                        .timeLog(toTimeLogResponse(timeLog))
                                        .taskCompleted("Completed".equals(devTaskStatus))
                                        .nextTask(nextTask)
                                        .message("Task " + devTaskStatus.toLowerCase() + ".")
                                        .build();
                } else {
                        // Resolve assignment info for page validation
                        Integer assignedPages = null;
                        Integer previousPagesCompleted = 0;
                        TaskEmployeeAssignment tea = null;

                        if (timeLog.getTask() != null) {
                                tea = taskEmployeeRepository
                                                .findByTaskIdAndUserId(
                                                                timeLog.getTask().getId(), userId)
                                                .orElse(null);
                                if (tea != null) {
                                        assignedPages = tea.getAssignedPages();
                                        previousPagesCompleted = tea.getPagesCompleted() != null
                                                        ? tea.getPagesCompleted()
                                                        : 0;
                                }
                        }

                        int pagesThisSession = request.getPagesCompleted() != null
                                        ? request.getPagesCompleted()
                                        : 0;

                        // Cumulative pages = saved total + this session's input
                        int totalPagesNow = CompletedPageRanges.totalAfterSession(
                                        assignedPages, previousPagesCompleted, pagesThisSession);

                        // BUG FIX: >= not ==
                        boolean canComplete = assignedPages == null
                                        || totalPagesNow >= assignedPages;

                        if ("completed".equalsIgnoreCase(requestedStatus) && !canComplete) {
                                throw new BadRequestException(
                                                "Cannot mark as Completed. You have completed "
                                                                + totalPagesNow + " of " + assignedPages
                                                                + " assigned pages. Complete all pages first.");
                        }

                        // Determine TimeLog.status — must match DB CHECK constraint on time_logs:
                        // ('Running','On Break','FINISH','WIP','YTS','RTU',
                        // 'UPLOADED','PENDING','HOLD','QUERY')
                        String timeLogStatus;
                        if (validCompletion && (tea==null || tea.isTransferred() || "Completed".equals(tea.getStatus())))
                                throw new BadRequestException("The Valid assignment is no longer active.");
                        if ("completed".equalsIgnoreCase(requestedStatus) && canComplete && !validCompletion) {
                                timeLogStatus = "FINISH";
                        } else if ("on-hold".equalsIgnoreCase(requestedStatus)) {
                                timeLogStatus = "HOLD";
                        } else {
                                timeLogStatus = "WIP";
                        }

                        timeLog.setPagesCompleted(pagesThisSession);
                        timeLog.setMarkTaskCompleted("FINISH".equals(timeLogStatus));
                        timeLog.setStatus(timeLogStatus);
                        timeLog.setUpdatedAt(OffsetDateTime.now());
                        timeLogRepository.save(timeLog);

                        // Update employee assignment
                        boolean taskFullyCompleted = false;
                        if (timeLog.getTask() != null && tea != null) {
                                final TaskEmployeeAssignment teaFinal = tea;

                                Task assignedTask = timeLog.getTask();
                                int[] bounds = assignedTask.getJobAssignments().size() == 1
                                        ? CompletedPageRanges.bounds(assignmentRange(assignedTask,teaFinal), assignedTask.getTotalPages()) : null;
                                if (request.getCompletedPageRange() != null && !request.getCompletedPageRange().isBlank()) {
                                        // Backward compatibility for clients supplying exact page ranges.
                                        teaFinal.setCompletedPageRange(CompletedPageRanges.append(teaFinal.getCompletedPageRange(),
                                                request.getCompletedPageRange(), pagesThisSession, bounds));
                                } else {
                                        // Count-only stops preserve known ranges until full completion is confirmed.
                                        teaFinal.setCompletedPageRange(CompletedPageRanges.completeAllocation(
                                                teaFinal.getCompletedPageRange(), assignedPages, totalPagesNow,
                                                bounds, "FINISH".equals(timeLogStatus) || validCompletion));
                                }
                                teaFinal.setPagesCompleted(totalPagesNow);
                                teaFinal.setCompletedDate("FINISH".equals(timeLogStatus) ? endTime.toLocalDate() : null);

                                // tea.status DB constraint: ('Pending','In Progress','Completed')
                                if ("FINISH".equals(timeLogStatus)) {
                                        teaFinal.setStatus("Completed");
                                } else {
                                        // HOLD or WIP: keep as In Progress so they can resume
                                        teaFinal.setStatus("In Progress");
                                }
                                teaFinal.setUpdatedAt(OffsetDateTime.now());
                                taskEmployeeRepository.save(teaFinal);

                                // BUG FIX: NOW actually call syncTaskStatus
                                Task t = taskRepository.findById(timeLog.getTask().getId())
                                                .orElse(null);
                                if (t != null) {
                                        taskFullyCompleted = syncTaskStatusFromAssignments(t);
                                }
                        }

                        if (validCompletion) {
                                // The stopped session is WIP, not FINISH, until the assigned reviewer approves.
                                timeLogRepository.flush();
                                taskEmployeeRepository.flush();
                                taskRepository.flush();
                                productionValidation.stageCompletion(timeLog.getJob().getId(),tea.getId(),timeLog.getId());
                        }
                        MyTaskOption nextTask = validCompletion ? null : getNextTask(userId);

                        log.info("Task stopped for user {} — {}s worked, {} pages this session "
                                        + "({} total), status: {}",
                                        userId, workingSeconds, pagesThisSession,
                                        totalPagesNow, timeLogStatus);

                        StopTaskResponse.ValidationTarget validationTarget = null;
                        if (validCompletion) {
                                validationTarget = new StopTaskResponse.ValidationTarget(timeLog.getJob().getId(),
                                        timeLog.getJob().getJobIdCode(), timeLog.getTask().getId(), tea.getId());
                        }
                        return StopTaskResponse.builder()
                                        .timeLog(toTimeLogResponse(timeLog))
                                        .validationTarget(validationTarget)
                                        .taskCompleted(taskFullyCompleted)
                                        .nextTask(nextTask)
                                        .message(validCompletion ? "Work saved. Task remains WIP until you approve every Final Checklist item."
                                                : buildStopMessage(timeLogStatus, pagesThisSession, totalPagesNow, assignedPages, nextTask))
                                        .build();
                }
        }

        // ─────────────────────────────────────────────
        // SYNC TASK STATUS FROM ALL EMPLOYEE ASSIGNMENTS
        //
        // RULE 4 — called after every stop:
        // All Completed → task.status = "FINISH"
        // Any In Progress or mixed → task.status = "WIP"
        // All Pending → preserve admin-set status or "HOLD"
        //
        // Returns true if task is now FINISH.
        // ─────────────────────────────────────────────
        private boolean syncTaskStatusFromAssignments(Task task) {
                List<TaskEmployeeAssignment> all = taskEmployeeRepository.findByTaskId(task.getId());

                if (all.isEmpty())
                        return false;

                boolean allCompleted = all.stream()
                                .allMatch(a -> "Completed".equals(a.getStatus()));
                boolean anyInProgress = all.stream()
                                .anyMatch(a -> "In Progress".equals(a.getStatus()));
                boolean anyCompleted = all.stream()
                                .anyMatch(a -> "Completed".equals(a.getStatus()));

                String newStatus;
                if (allCompleted) {
                        newStatus = "FINISH";
                } else if (anyInProgress || anyCompleted) {
                        newStatus = "WIP";
                } else {
                        // All still Pending
                        String existing = task.getStatus();
                        if ("WIP".equals(existing) || "FINISH".equals(existing)) {
                                newStatus = "HOLD";
                        } else {
                                newStatus = existing;
                        }
                }

                task.setStatus(newStatus);
                task.setUpdatedAt(OffsetDateTime.now());
                taskRepository.save(task);

                log.info("Task {} status synced → '{}'", task.getId(), newStatus);
                return "FINISH".equals(newStatus);
        }

        // ─────────────────────────────────────────────
        // START BREAK
        // BUG FIX: breakLog.breakReason stores the DB-enum value ('Other'),
        // NOT the free-text custom reason. The custom text goes into
        // breakLog.customReason and breakLog.description instead.
        // DB CHECK: ('Tea Break','Lunch Break','Restroom','Other')
        // ─────────────────────────────────────────────
        @Transactional
        public WorkwiseContextResponse startBreak(UUID userId,
                        StartBreakRequest request) {

                TimeLog timeLog;
                OffsetDateTime now = OffsetDateTime.now();

                if (request.getTimeLogId() == null) {
                        // General shift break (no active task running)
                        // BUG FIX: If user has a running task (including devTask), reject — they must
                        // pass timeLogId.
                        boolean alreadyRunning = timeLogRepository.existsByUserIdAndStatus(userId, "Running")
                                        || timeLogRepository.existsByUserIdAndStatus(userId, "On Break");
                        if (alreadyRunning) {
                                throw new BadRequestException(
                                                "You have an active task running. Use the Break button within the task to take a break.");
                        }

                        // 2. Check-in guard
                        LocalDate today = LocalDate.now();
                        boolean checkedInToday = attendanceEmployeeRepository
                                        .findByUserId(userId)
                                        .flatMap(emp -> attendanceRecordRepository
                                                        .findByEmployeeIdAndAttendanceDate(emp.getId(), today))
                                        .map(rec -> rec.getCheckInTime() != null)
                                        .orElse(false);

                        if (!checkedInToday) {
                                throw new BadRequestException(
                                                "You must check in first before taking a break. " +
                                                                "Please mark your attendance for today.");
                        }

                        User user = userRepository.findByIdWithProfile(userId)
                                        .orElseThrow(() -> new ResourceNotFoundException("User", "id", userId));

                        Shift shift = shiftAssignmentRepository
                                        .findByUserIdAndEffectiveToIsNull(userId)
                                        .map(s -> s.getShift())
                                        .orElse(null);

                        // Create a general taskless time log
                        timeLog = TimeLog.builder()
                                        .user(user)
                                        .shift(shift)
                                        .startTime(now)
                                        .status("On Break")
                                        .logDate(today)
                                        .updatedAt(now)
                                        .build();

                        timeLog = timeLogRepository.save(timeLog);
                        ensureAttendanceEmployeeExists(user);
                } else {
                        // Task break
                        timeLog = timeLogRepository.findById(request.getTimeLogId())
                                        .orElseThrow(() -> new ResourceNotFoundException(
                                                        "TimeLog", "id", request.getTimeLogId()));

                        if (!timeLog.getUser().getId().equals(userId)) {
                                throw new BadRequestException(
                                                "Cannot modify another user's timer.");
                        }
                        if (!"Running".equals(timeLog.getStatus())) {
                                throw new BadRequestException(
                                                "Can only take a break when the timer is running.");
                        }
                        if (breakLogRepository.existsByTimeLogIdAndBreakEndIsNull(
                                        timeLog.getId())) {
                                throw new BadRequestException(
                                                "Already on break. Resume first.");
                        }

                        timeLog.setStatus("On Break");
                        timeLog.setUpdatedAt(now);
                        timeLogRepository.save(timeLog);
                }

                // BUG FIX: breakReason MUST be the DB enum value.
                // Valid: 'Tea Break' | 'Lunch Break' | 'Restroom' | 'Other'
                // Custom text → customReason column only.
                String enumReason = request.getBreakReason(); // keep as-is

                BreakLog breakLog = BreakLog.builder()
                                .timeLog(timeLog)
                                .user(timeLog.getUser())
                                .breakReason(enumReason) // enum column
                                .customReason(request.getCustomReason()) // free text
                                .description(request.getDescription())
                                .breakStart(now)
                                .build();

                breakLogRepository.save(breakLog);

                log.info("Break started for user {} — reason: {}", userId, enumReason);

                return buildContext(timeLog, userId);
        }

        // ─────────────────────────────────────────────
        // END BREAK
        // ─────────────────────────────────────────────
        @Transactional
        public WorkwiseContextResponse endBreak(UUID userId, UUID timeLogId) {

                TimeLog timeLog = timeLogRepository.findById(timeLogId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "TimeLog", "id", timeLogId));

                if (!timeLog.getUser().getId().equals(userId)) {
                        throw new BadRequestException(
                                        "Cannot modify another user's timer.");
                }

                OffsetDateTime now = OffsetDateTime.now();

                breakLogRepository
                                .findByTimeLogIdAndBreakEndIsNull(timeLogId)
                                .ifPresent(b -> {
                                        b.setBreakEnd(now);
                                        int dur = (int) ChronoUnit.SECONDS.between(
                                                        b.getBreakStart(), now);
                                        b.setDurationSeconds(dur);
                                        breakLogRepository.save(b);
                                        timeLog.setBreakSeconds(
                                                        (timeLog.getBreakSeconds() != null
                                                                        ? timeLog.getBreakSeconds()
                                                                        : 0) + dur);
                                });

                // BUG FIX: check BOTH task and devTask — only close the log if it's a
                // truly taskless general shift break (no regular task, no dev task).
                boolean isTasklessBreak = (timeLog.getTask() == null && timeLog.getDevTask() == null);

                if (isTasklessBreak) {
                        // General taskless break is now finished — close the log
                        OffsetDateTime startTime = timeLog.getStartTime();
                        long totalElapsed = ChronoUnit.SECONDS.between(startTime, now);
                        int totalBreak = timeLog.getBreakSeconds() != null ? timeLog.getBreakSeconds() : 0;
                        int workingSeconds = (int) Math.max(totalElapsed - totalBreak, 0);

                        timeLog.setStatus("FINISH");
                        timeLog.setEndTime(now);
                        timeLog.setElapsedSeconds((int) totalElapsed);
                        timeLog.setWorkingSeconds(workingSeconds);
                        timeLog.setUpdatedAt(now);
                        timeLogRepository.save(timeLog);

                        log.info("General shift break ended for user {} — log closed as FINISH", userId);
                        return null; // Return null so frontend knows no active session exists
                } else {
                        // Task/DevTask break — resume the existing time log
                        timeLog.setStatus("Running");
                        timeLog.setUpdatedAt(now);
                        timeLogRepository.save(timeLog);
                        log.info("Task break ended for user {} — resuming time log {}", userId, timeLogId);
                        return buildContext(timeLog, userId);
                }
        }

        // ─────────────────────────────────────────────
        // GET MY TIME LOGS — scoped to this user only
        // ─────────────────────────────────────────────
        @Transactional(readOnly = true)
        public Page<TimeLogResponse> getMyTimeLogs(UUID userId,
                        UUID clientId,
                        UUID projectId,
                        UUID workflowId,
                        UUID processId,
                        String status,
                        LocalDate startDate,
                        LocalDate endDate,
                        int page, int size) {
                Pageable pageable = PageRequest.of(page, size);
                return timeLogRepository.searchTimeLogs(
                                userId, clientId, projectId, workflowId, processId,
                                status, startDate, endDate, pageable).map(this::toTimeLogResponse);
        }

        // ─────────────────────────────────────────────
        // GET ALL EMPLOYEES TIME LOGS — for Admin/Manager
        // ─────────────────────────────────────────────
        @Transactional(readOnly = true)
        public List<TimeLogResponse> getAdminTimeLogs(UUID userId,
                        UUID projectId,
                        UUID processId,
                        String status,
                        LocalDate startDate,
                        LocalDate endDate) {
                return timeLogRepository.searchAdminTimeLogs(
                                userId, projectId, processId, status, startDate, endDate).stream()
                                .map(this::toTimeLogResponse).collect(Collectors.toList());
        }

        // ─────────────────────────────────────────────
        // VALIDATE STOP
        // BUG FIX: canComplete = already saved pages >= assignedPages.
        // Frontend adds this session's input on top for live feedback.
        // ─────────────────────────────────────────────
        @Transactional(readOnly = true)
        public StopValidationResponse validateStop(UUID userId, UUID timeLogId) {
                TimeLog timeLog = timeLogRepository.findById(timeLogId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "TimeLog", "id", timeLogId));

                if (timeLog.getTask() == null && timeLog.getDevTask() == null) {
                        return StopValidationResponse.builder()
                                        .canComplete(true)
                                        .assignedPages(null)
                                        .pagesCompletedSoFar(0)
                                        .taskTitle(null)
                                        .build();
                }

                if (timeLog.getDevTask() != null) {
                        return StopValidationResponse.builder()
                                        .canComplete(true)
                                        .assignedPages(null)
                                        .pagesCompletedSoFar(0)
                                        .taskTitle(timeLog.getDevTask().getTitle())
                                        .build();
                }

                TaskEmployeeAssignment tea = taskEmployeeRepository
                                .findByTaskIdAndUserId(timeLog.getTask().getId(), userId)
                                .orElse(null);

                Integer assignedPages = tea != null ? tea.getAssignedPages() : null;
                Integer alreadyCompleted = tea != null
                                && tea.getPagesCompleted() != null
                                                ? tea.getPagesCompleted()
                                                : 0;

                // BUG FIX: >= not ==
                boolean canComplete = assignedPages == null
                                || alreadyCompleted >= assignedPages;

                return StopValidationResponse.builder()
                                .canComplete(canComplete)
                                .assignedPages(assignedPages)
                                .pagesCompletedSoFar(alreadyCompleted)
                                .taskTitle(timeLog.getTask().getTaskTitle())
                                .assignedPagesStr(assignmentRange(timeLog.getTask(),tea))
                                .pageRangeSupported(timeLog.getTask().getJobAssignments().size() == 1 && CompletedPageRanges.bounds(assignmentRange(timeLog.getTask(),tea), timeLog.getTask().getTotalPages()) != null)
                                .build();
        }

        // ─────────────────────────────────────────────
        // PRIVATE HELPERS
        // ─────────────────────────────────────────────

        private WorkwiseContextResponse buildContext(TimeLog log, UUID userId) {
                OffsetDateTime now = OffsetDateTime.now();
                int elapsed = (int) ChronoUnit.SECONDS.between(
                                log.getStartTime(), now);

                int breakSeconds = log.getBreakSeconds() != null
                                ? log.getBreakSeconds()
                                : 0;

                BreakLog activeBreak = breakLogRepository
                                .findByTimeLogIdAndBreakEndIsNull(log.getId())
                                .orElse(null);

                if (activeBreak != null) {
                        int curBreak = (int) ChronoUnit.SECONDS.between(
                                        activeBreak.getBreakStart(), now);
                        breakSeconds += curBreak;
                }

                int workingSeconds = Math.max(elapsed - breakSeconds, 0);

                String isbnTitle = null;
                String dueDate = null;
                String pages = null;
                String chapter = null;
                String complexity = null;
                Integer totalPages = null;
                Integer assignedPages = null;
                Integer pagesCompletedSoFar = 0;

                if (log.getJob() != null) {
                        isbnTitle = log.getJob().getXmlIsbn() != null
                                        ? log.getJob().getXmlIsbn()
                                        : log.getJob().getJobIdCode();
                        totalPages = log.getJob().getPageCount();
                }

                if (log.getTask() != null) {
                        Task task = log.getTask();
                        dueDate = task.getDueDate() != null
                                        ? task.getDueDate().toString()
                                        : null;
                        pages = task.getAssignedPagesStr() != null
                                        ? task.getAssignedPagesStr()
                                        : (task.getAssignedPages() != null
                                                        ? task.getAssignedPages().toString()
                                                        : null);
                        chapter = task.getChapterArticleBatch();
                        complexity = task.getComplexity();

                        TaskEmployeeAssignment tea = taskEmployeeRepository
                                        .findByTaskIdAndUserId(task.getId(), userId)
                                        .orElse(null);
                        if (tea != null) {
                                assignedPages = tea.getAssignedPages();
                                pages=assignmentRange(task,tea);
                                pagesCompletedSoFar = tea.getPagesCompleted() != null
                                                ? tea.getPagesCompleted()
                                                : 0;
                        }

                        if (totalPages == null && task.getTotalPages() != null) {
                                totalPages = task.getTotalPages();
                        }
                }

                // Dev-task specific fields: taskTitle, priority, assignedBy
                String devTaskTitle = null;
                String devPriority = null;
                String devAssignedBy = null;

                if (log.getDevTask() != null) {
                        DevTask devTask = log.getDevTask();
                        dueDate = devTask.getDueDate() != null ? devTask.getDueDate().toString() : null;
                        devTaskTitle = devTask.getTitle();
                        devPriority = devTask.getPriority();
                        if (devTask.getAssignedBy() != null) {
                                User assignedByUser = devTask.getAssignedBy();
                                devAssignedBy = assignedByUser.getEmployeeProfile() != null
                                                ? assignedByUser.getEmployeeProfile().getFullName()
                                                : assignedByUser.getEmail();
                        }
                }

                String shiftName = log.getShift() != null
                                ? log.getShift().getName()
                                : null;

                // Display break reason — if 'Other', show customReason instead
                String displayBreakReason = null;
                if (activeBreak != null) {
                        displayBreakReason = "Other".equals(activeBreak.getBreakReason())
                                        && activeBreak.getCustomReason() != null
                                        && !activeBreak.getCustomReason().isBlank()
                                                        ? activeBreak.getCustomReason()
                                                        : activeBreak.getBreakReason();
                }

                return WorkwiseContextResponse.builder()
                                .timeLogId(log.getId())
                                .status(log.getStatus())
                                .startedAt(log.getStartTime())
                                .elapsedSeconds(elapsed)
                                .breakSeconds(breakSeconds)
                                .workingSeconds(workingSeconds)
                                .priorWorkingSeconds(log.getTask()==null?0L:timeLogRepository.sumClosedWorkingSeconds(log.getTask().getId(),userId))
                                .projectName(log.getProject() != null ? log.getProject().getName()
                                                : (log.getDevProject() != null ? log.getDevProject().getName() : null))
                                .processName(log.getProcess() != null
                                                ? log.getProcess().getName()
                                                : null)
                                .isbnBookTitle(isbnTitle)
                                .dueDate(dueDate)
                                .assignedPagesAndChapter(buildPagesChapter(pages, chapter))
                                .shift(shiftName)
                                .complexity(complexity)
                                .totalPages(totalPages)
                                .assignedPages(assignedPages)
                                .pagesCompletedSoFar(pagesCompletedSoFar)
                                .taskDescription(log.getTask() != null ? log.getTask().getDescription()
                                                : (log.getDevTask() != null ? log.getDevTask().getDescription() : null))
                                .serverPath(log.getTask() != null ? log.getTask().getServerPath() : null)
                                // Dev-task specific
                                .taskTitle(devTaskTitle)
                                .priority(devPriority)
                                .assignedBy(devAssignedBy)
                                .isOvertime(log.getIsOvertime() != null ? log.getIsOvertime() : false)
                                .activeBreakLogId(activeBreak != null
                                                ? activeBreak.getId()
                                                : null)
                                .breakReason(displayBreakReason)
                                .breakStartedAt(activeBreak != null
                                                ? activeBreak.getBreakStart()
                                                : null)
                                .build();
        }

        private static String assignmentRange(Task task,TaskEmployeeAssignment assignment) {
                return assignment!=null && assignment.getHandoverRange()!=null ? assignment.getHandoverRange() : task.getAssignedPagesStr();
        }
        private String buildPagesChapter(String pages, String chapter) {
                if (pages == null && chapter == null)
                        return null;
                StringBuilder sb = new StringBuilder();
                if (pages != null)
                        sb.append(pages).append(" pages");
                if (chapter != null) {
                        if (sb.length() > 0)
                                sb.append(" / ");
                        sb.append(chapter);
                }
                return sb.toString();
        }

        private String buildStopMessage(String status,
                        int pagesThisSession,
                        int totalPages,
                        Integer assignedPages,
                        MyTaskOption nextTask) {
                StringBuilder msg = new StringBuilder();
                msg.append("Task ").append(status.toLowerCase()).append(". ");
                msg.append("Pages this session: ").append(pagesThisSession);
                if (assignedPages != null) {
                        msg.append(" | Total: ").append(totalPages)
                                        .append(" / ").append(assignedPages);
                }
                msg.append(". ");
                msg.append(nextTask != null
                                ? "Next: " + nextTask.getTaskTitle()
                                : "No more tasks assigned.");
                return msg.toString();
        }

        @Transactional(readOnly = true)
        public CalendarStatsResponse getCalendarStats(UUID userId, int year, int month) {
                LocalDate startDate = LocalDate.of(year, month, 1);
                LocalDate endDate = startDate.withDayOfMonth(startDate.lengthOfMonth());

                List<TimeLog> logs = timeLogRepository.findByUserIdAndLogDateBetween(userId, startDate, endDate);

                // Group by logDate to build dailyStats
                java.util.Map<LocalDate, List<TimeLog>> dailyMap = logs.stream()
                                .collect(Collectors.groupingBy(TimeLog::getLogDate));

                List<CalendarStatsResponse.DailyStat> dailyStats = new java.util.ArrayList<>();
                for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {
                        List<TimeLog> dayLogs = dailyMap.getOrDefault(date, List.of());
                        long workingSeconds = dayLogs.stream()
                                        .mapToLong(l -> l.getWorkingSeconds() != null ? l.getWorkingSeconds() : 0)
                                        .sum();
                        int pages = dayLogs.stream()
                                        .mapToInt(l -> l.getPagesCompleted() != null ? l.getPagesCompleted() : 0).sum();
                        java.util.Set<String> projectNames = dayLogs.stream()
                                        .filter(l -> l.getProject() != null)
                                        .map(l -> l.getProject().getName())
                                        .collect(Collectors.toSet());

                        dailyStats.add(CalendarStatsResponse.DailyStat.builder()
                                        .date(date)
                                        .workingSeconds(workingSeconds)
                                        .pagesCompleted(pages)
                                        .projectNames(projectNames)
                                        .build());
                }

                // Group by week (Monday to Sunday)
                List<CalendarStatsResponse.WeeklyStat> weeklyStats = new java.util.ArrayList<>();
                LocalDate current = startDate;
                int weekIndex = 1;
                while (!current.isAfter(endDate)) {
                        LocalDate weekStart = current;
                        LocalDate weekEnd = current;
                        while (weekEnd.getDayOfWeek() != java.time.DayOfWeek.SUNDAY && weekEnd.isBefore(endDate)) {
                                weekEnd = weekEnd.plusDays(1);
                        }

                        final LocalDate finalStart = weekStart;
                        final LocalDate finalEnd = weekEnd;

                        List<TimeLog> weekLogs = logs.stream()
                                        .filter(l -> !l.getLogDate().isBefore(finalStart)
                                                        && !l.getLogDate().isAfter(finalEnd))
                                        .collect(Collectors.toList());

                        long workingSeconds = weekLogs.stream()
                                        .mapToLong(l -> l.getWorkingSeconds() != null ? l.getWorkingSeconds() : 0)
                                        .sum();
                        int pages = weekLogs.stream()
                                        .mapToInt(l -> l.getPagesCompleted() != null ? l.getPagesCompleted() : 0).sum();
                        int projects = (int) weekLogs.stream()
                                        .filter(l -> l.getProject() != null)
                                        .map(l -> l.getProject().getId())
                                        .distinct()
                                        .count();

                        weeklyStats.add(CalendarStatsResponse.WeeklyStat.builder()
                                        .weekLabel("Week " + weekIndex)
                                        .startDate(weekStart)
                                        .endDate(weekEnd)
                                        .workingSeconds(workingSeconds)
                                        .pagesCompleted(pages)
                                        .projectCount(projects)
                                        .build());

                        weekIndex++;
                        current = weekEnd.plusDays(1);
                }

                // Group by project
                java.util.Map<String, List<TimeLog>> projectMap = logs.stream()
                                .filter(l -> l.getProject() != null)
                                .collect(Collectors.groupingBy(l -> l.getProject().getName()));

                List<CalendarStatsResponse.ProjectStat> projectBreakdown = new java.util.ArrayList<>();
                for (java.util.Map.Entry<String, List<TimeLog>> entry : projectMap.entrySet()) {
                        long workingSeconds = entry.getValue().stream()
                                        .mapToLong(l -> l.getWorkingSeconds() != null ? l.getWorkingSeconds() : 0)
                                        .sum();
                        int pages = entry.getValue().stream()
                                        .mapToInt(l -> l.getPagesCompleted() != null ? l.getPagesCompleted() : 0).sum();

                        projectBreakdown.add(CalendarStatsResponse.ProjectStat.builder()
                                        .projectName(entry.getKey())
                                        .workingSeconds(workingSeconds)
                                        .pagesCompleted(pages)
                                        .build());
                }

                // Monthly Summary
                long totalWorking = logs.stream()
                                .mapToLong(l -> l.getWorkingSeconds() != null ? l.getWorkingSeconds() : 0).sum();
                int totalPages = logs.stream().mapToInt(l -> l.getPagesCompleted() != null ? l.getPagesCompleted() : 0)
                                .sum();
                int totalProjects = (int) logs.stream()
                                .filter(l -> l.getProject() != null)
                                .map(l -> l.getProject().getId())
                                .distinct()
                                .count();

                CalendarStatsResponse.SummaryStat monthlySummary = CalendarStatsResponse.SummaryStat.builder()
                                .totalWorkingSeconds(totalWorking)
                                .totalPagesCompleted(totalPages)
                                .uniqueProjectsCount(totalProjects)
                                .build();

                return CalendarStatsResponse.builder()
                                .dailyStats(dailyStats)
                                .weeklyStats(weeklyStats)
                                .projectBreakdown(projectBreakdown)
                                .monthlySummary(monthlySummary)
                                .build();
        }

        private void ensureAttendanceEmployeeExists(User user) {
                try {
                        AttendanceEmployee emp = attendanceEmployeeRepository.findByUserId(user.getId())
                                        .orElseGet(() -> {
                                                String fullName = user.getEmployeeProfile() != null
                                                                ? user.getEmployeeProfile().getFullName()
                                                                : null;
                                                if (fullName != null) {
                                                        List<AttendanceEmployee> employees = attendanceEmployeeRepository
                                                                        .searchEmployees(null, fullName.trim());
                                                        if (!employees.isEmpty()) {
                                                                AttendanceEmployee existing = employees.get(0);
                                                                existing.setUserId(user.getId());
                                                                existing.setUpdatedAt(OffsetDateTime.now());
                                                                return attendanceEmployeeRepository.save(existing);
                                                        }
                                                }
                                                return null;
                                        });

                        if (emp == null) {
                                String fullName = user.getEmployeeProfile() != null
                                                ? user.getEmployeeProfile().getFullName()
                                                : user.getEmail();

                                int sortOrder = (int) attendanceEmployeeRepository.count() + 1;
                                emp = AttendanceEmployee.builder()
                                                .userId(user.getId())
                                                .name(fullName.trim())
                                                .category("Employee")
                                                .isActive(true)
                                                .sortOrder(sortOrder)
                                                .baseSalary(new java.math.BigDecimal("5000.00"))
                                                .updatedAt(OffsetDateTime.now())
                                                .build();
                                attendanceEmployeeRepository.save(emp);
                                log.info("Auto-created AttendanceEmployee '{}' for user during Workwise task start",
                                                emp.getName());
                        }
                } catch (Exception e) {
                        log.warn("Could not ensure attendance employee exists: {}", e.getMessage());
                }
        }

        private TimeLogResponse toTimeLogResponse(TimeLog log) {
                Integer elapsedSeconds = log.getElapsedSeconds();
                Integer workingSeconds = log.getWorkingSeconds();
                Integer breakSeconds = log.getBreakSeconds();

                if ("Running".equals(log.getStatus()) || "On Break".equals(log.getStatus())) {
                        OffsetDateTime now = OffsetDateTime.now();
                        long totalElapsed = java.time.temporal.ChronoUnit.SECONDS.between(log.getStartTime(), now);
                        elapsedSeconds = (int) totalElapsed;

                        int totalBreak = log.getBreakSeconds() != null ? log.getBreakSeconds() : 0;
                        java.util.Optional<BreakLog> activeBreakOpt = log.getBreakLogs() == null
                                        ? java.util.Optional.empty()
                                        : log.getBreakLogs().stream().filter(b -> b.getBreakEnd() == null).findFirst();
                        if (activeBreakOpt.isPresent()) {
                                long currentBreakDuration = java.time.temporal.ChronoUnit.SECONDS.between(
                                                activeBreakOpt.get().getBreakStart(), now);
                                totalBreak += (int) currentBreakDuration;
                        }
                        breakSeconds = totalBreak;
                        workingSeconds = (int) Math.max(totalElapsed - totalBreak, 0);
                        // IMPORTANT: preserve the actual status ("Running" or "On Break") — do NOT
                        // override it.
                        // The status field is read directly from log.getStatus() at line 1290.
                }

                String fullName = log.getUser().getEmployeeProfile() != null
                                ? log.getUser().getEmployeeProfile().getFullName()
                                : log.getUser().getEmail();
                String shiftName = log.getShift() != null
                                ? log.getShift().getName()
                                : null;
                String isbnTitle = log.getJob() != null
                                ? (log.getJob().getXmlIsbn() != null
                                                ? log.getJob().getXmlIsbn()
                                                : log.getJob().getJobIdCode())
                                : null;

                List<TimeLogResponse.BreakLogDto> breakLogs = log.getBreakLogs() == null
                                ? List.of()
                                : log.getBreakLogs().stream()
                                                .map(b -> TimeLogResponse.BreakLogDto.builder()
                                                                .id(b.getId())
                                                                .breakReason(b.getBreakReason())
                                                                .customReason(b.getCustomReason())
                                                                .description(b.getDescription())
                                                                .breakStart(b.getBreakStart())
                                                                .breakEnd(b.getBreakEnd())
                                                                .durationSeconds(b.getDurationSeconds() != null
                                                                                ? b.getDurationSeconds()
                                                                                : (b.getBreakEnd() != null
                                                                                                ? (int) java.time.temporal.ChronoUnit.SECONDS
                                                                                                                .between(b.getBreakStart(),
                                                                                                                                b.getBreakEnd())
                                                                                                : (int) java.time.temporal.ChronoUnit.SECONDS
                                                                                                                .between(b.getBreakStart(),
                                                                                                                                OffsetDateTime.now())))
                                                                .build())
                                                .sorted(java.util.Comparator
                                                                .comparing(TimeLogResponse.BreakLogDto::getBreakStart))
                                                .collect(Collectors.toList());

                OffsetDateTime[] manualTimes = new OffsetDateTime[2];
                try {
                        attendanceEmployeeRepository.findByUserId(log.getUser().getId()).ifPresent(emp -> {
                                attendanceRecordRepository
                                                .findByEmployeeIdAndAttendanceDate(emp.getId(), log.getLogDate())
                                                .ifPresent(rec -> {
                                                        manualTimes[0] = rec.getCheckInTime();
                                                        manualTimes[1] = rec.getCheckOutTime();
                                                });
                        });
                } catch (Exception e) {
                        org.slf4j.LoggerFactory.getLogger(WorkwiseService.class)
                                        .warn("Could not fetch manual check-in/out: {}", e.getMessage());
                }

                String taskTitle = log.getTask() != null ? log.getTask().getTaskTitle()
                                : (log.getDevTask() != null ? log.getDevTask().getTitle() : null);

                java.util.UUID clientId = null;
                String clientName = null;
                java.util.UUID workflowId = null;
                String workflowName = null;

                if (log.getProject() != null) {
                        if (log.getProject().getClient() != null) {
                                clientId = log.getProject().getClient().getId();
                                clientName = log.getProject().getClient().getCompanyName();
                        }
                        if (log.getProject().getWorkflow() != null) {
                                workflowId = log.getProject().getWorkflow().getId();
                                workflowName = log.getProject().getWorkflow().getName();
                        }
                }

                return TimeLogResponse.builder()
                                .id(log.getId())
                                .userId(log.getUser().getId())
                                .employeeName(fullName)
                                .projectId(log.getProject() != null ? log.getProject().getId()
                                                : (log.getDevProject() != null ? log.getDevProject().getId() : null))
                                .projectName(log.getProject() != null ? log.getProject().getName()
                                                : (log.getDevProject() != null ? log.getDevProject().getName() : null))
                                .clientId(clientId)
                                .clientName(clientName)
                                .workflowId(workflowId)
                                .workflowName(workflowName)
                                .processId(log.getProcess() != null ? log.getProcess().getId() : null)
                                .processName(log.getProcess() != null
                                                ? log.getProcess().getName()
                                                : null)
                                .isbnTitle(isbnTitle)
                                .taskTitle(taskTitle)
                                .startTime(log.getStartTime())
                                .endTime(log.getEndTime())
                                .elapsedSeconds(elapsedSeconds)
                                .workingSeconds(workingSeconds)
                                .breakSeconds(breakSeconds)
                                .pagesCompleted(log.getPagesCompleted())
                                .assignedPages(log.getTask() != null ? log.getTask().getAssignedPages() : null)
                                .assignedPagesStr(log.getTask() != null ? log.getTask().getAssignedPagesStr() : null)
                                .totalPages(
                                                log.getJob() != null && log.getJob().getPageCount() != null
                                                                ? log.getJob().getPageCount()
                                                                : log.getTask() != null && log.getTask()
                                                                                .getTotalPages() != null ? log.getTask()
                                                                                                .getTotalPages()
                                                                                                : null)
                                .status(log.getStatus())
                                .logDate(log.getLogDate())
                                .shift(shiftName)
                                .breakLogs(breakLogs)
                                .manualCheckIn(manualTimes[0])
                                .manualCheckOut(manualTimes[1])
                                .isOvertime(log.getIsOvertime() != null ? log.getIsOvertime() : false)
                                .summary(log.getSummary())
                                .build();
        }
}
