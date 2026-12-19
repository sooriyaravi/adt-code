package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkChange;
import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkNote;
import com.arrowdatatech.adt_production_report.job.dto.ProductionSourceFile;
import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkDetailResponse;
import com.arrowdatatech.adt_production_report.job.dto.ProductionLinkedTaskEdit;
import com.arrowdatatech.adt_production_report.job.dto.ProductionBulkTaskEdit;
import com.arrowdatatech.adt_production_report.job.entity.Job;
import com.arrowdatatech.adt_production_report.job.repository.JobRepository;
import com.arrowdatatech.adt_production_report.process.entity.Process;
import com.arrowdatatech.adt_production_report.process.repository.ProcessRepository;
import com.arrowdatatech.adt_production_report.task.entity.*;
import com.arrowdatatech.adt_production_report.task.dto.CreateTaskRequest;
import com.arrowdatatech.adt_production_report.task.service.TaskService;
import com.arrowdatatech.adt_production_report.task.repository.*;
import com.arrowdatatech.adt_production_report.user.entity.User;
import com.arrowdatatech.adt_production_report.user.repository.UserRepository;
import com.arrowdatatech.adt_production_report.workwise.repository.TimeLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ProductionAllocationService {
    private final JobRepository jobs;
    private final TaskRepository tasks;
    private final TaskJobAssignmentRepository links;
    private final TaskEmployeeAssignmentRepository employees;
    private final ProcessRepository processes;
    private final UserRepository users;
    private final TimeLogRepository logs;
    private final JobService jobService;
    private final ProductionDraftStore drafts;
    private final ProductionGroupStore groups;
    private final com.arrowdatatech.adt_production_report.common.audit.service.ActivityLogService activityLogService;

    @Transactional(readOnly = true)
    public String getDefaultPdfName(UUID jobId) {
        if(!jobs.existsById(jobId)) throw new BadRequestException("Job not found.");
        return Objects.toString(cleanArticleDefault(drafts.defaultPdfName(jobId)), "");
    }

    @Transactional(readOnly = true)
    public List<ProductionSourceFile> getSourceFiles(UUID jobId) {
        if(!jobs.existsById(jobId)) throw new BadRequestException("Job not found.");
        return drafts.sourceFiles(jobId);
    }

    @Transactional
    public List<ProductionSourceFile> registerSourceFiles(UUID jobId,List<ProductionSourceFile> files) {
        if(files==null||files.isEmpty()||files.size()>1000) throw new BadRequestException("Enter 1 to 1000 source filenames.");
        drafts.lockJob(jobId);
        if(!jobs.existsById(jobId)) throw new BadRequestException("Job not found.");
        List<ProductionSourceFile> result=new ArrayList<>();
        Set<String> names=new HashSet<>();
        for(var file:files) {
            if(file==null) throw new BadRequestException("Invalid source file.");
            String name=normalizePdfName(file.filename());
            if(name==null||name.contains("/")||name.contains("\\")) throw new BadRequestException("Enter a filename, not a path.");
            if(file.pageCount()!=null&&file.pageCount()<1) throw new BadRequestException("Source page count must be positive.");
            if(!names.add(name.toLowerCase(Locale.ROOT))) throw new BadRequestException("Duplicate source filename: "+name);
            result.add(drafts.registerSource(jobId,name,file.pageCount()));
        }
        return result;
    }

    /** Remove registered sources and local splits atomically, never executable tasks. */
    @Transactional
    public List<ProductionWorkDetailResponse> deleteSourceFiles(UUID jobId,List<UUID> sourceIds) {
        if(sourceIds==null||sourceIds.isEmpty()||sourceIds.stream().anyMatch(Objects::isNull))
            throw new BadRequestException("Select at least one source file.");
        Set<UUID> selected=new HashSet<>(sourceIds);
        drafts.lockJob(jobId);
        Job job=jobs.findById(jobId).orElseThrow(()->new BadRequestException("Job not found."));
        Set<UUID> registered=new HashSet<>();
        drafts.sourceFiles(jobId).forEach(f->registered.add(f.id()));
        if(!registered.containsAll(selected)) throw new BadRequestException("Source files changed. Reload Work Details and try again.");
        var sourceLinks=drafts.sourceLinks(jobId);
        for(var row:liveWorkDetails(jobId)) {
            var link=sourceLinks.get(row.getAssignmentId());
            if(link!=null && selected.contains(link.sourceFileId())) removeLocal(jobId,row);
        }
        // Foreign key cascades remove source links, not tasks or work history.
        for(UUID id:selected) drafts.deleteSource(jobId,id);
        User actor=users.findById(SecurityUtils.getCurrentUserId()).orElse(null);
        if(actor!=null) activityLogService.log(actor,"UPDATE","job",jobId,job.getJobIdCode(),null);
        entityManager.flush();
        entityManager.clear();
        return getWorkDetails(jobId);
    }

    @Transactional(readOnly = true)
    public List<ProductionWorkDetailResponse> getWorkDetails(UUID jobId) {
        var notes = drafts.workNotes(jobId);
        var names = drafts.pdfNames(jobId);
        var sourceLinks=drafts.sourceLinks(jobId);
        Map<UUID,ProductionSourceFile> sourceFiles=new HashMap<>();
        drafts.sourceFiles(jobId).forEach(f->sourceFiles.put(f.id(),f));
        Map<UUID,Integer> rowOrder=new HashMap<>(); int order=0;
        for(UUID id:sourceLinks.keySet()) rowOrder.put(id,order++);
        var customOrder=drafts.displayOrder(jobId);
        return liveWorkDetails(jobId,true).stream().sorted(Comparator
            .comparingInt((ProductionWorkDetailResponse r)->customOrder.getOrDefault(r.getAssignmentId(),Integer.MAX_VALUE))
            .thenComparingInt(r->rowOrder.getOrDefault(r.getAssignmentId(),-1))).map(row -> {
            var visible = overlayPending(jobId,row);
            visible.setDisplayOrder(customOrder.get(visible.getAssignmentId()));
            visible.setPdfName(names.get(visible.getAssignmentId()));
            visible.setNote(notes.getOrDefault(ProductionDraftStore.noteKey(row),ProductionWorkNote.empty()));
            var link=sourceLinks.get(visible.getAssignmentId());
            if(link!=null) {
                var source=sourceFiles.get(link.sourceFileId());
                if(source!=null) { visible.setSourceFileId(source.id()); visible.setSourceFileName(source.filename());
                    visible.setSourcePageCount(source.pageCount()); visible.setImportedFile(link.importedFile()); }
            }
            return visible;
        }).toList();
    }

    /** Display order only. Reject stale or foreign record IDs; never save allocation fields. */
    @Transactional
    public List<ProductionWorkDetailResponse> saveDisplayOrder(UUID jobId,List<UUID> orderedIds) {
        drafts.lockJob(jobId);
        if(!jobs.existsById(jobId))throw new BadRequestException("Job not found.");
        var actual=liveWorkDetails(jobId).stream().map(ProductionWorkDetailResponse::getAssignmentId).toList();
        validateDisplayOrder(orderedIds,actual);
        drafts.replaceDisplayOrder(jobId,orderedIds);
        return getWorkDetails(jobId);
    }

    static void validateDisplayOrder(List<UUID> orderedIds,List<UUID> actual) {
        if(orderedIds==null||orderedIds.stream().anyMatch(Objects::isNull)||orderedIds.size()!=actual.size()
                ||new HashSet<>(orderedIds).size()!=orderedIds.size()||!new HashSet<>(orderedIds).equals(new HashSet<>(actual)))
            throw new BadRequestException("Work Details records changed. Refresh before saving the row order.");
    }

    /** Read saved allocations and live Workwise progress, without pending task edits or timer history. */
    @Transactional(readOnly = true)
    public List<ProductionWorkDetailResponse> getTargetWorkDetails(UUID jobId) {
        var sourceLinks = drafts.sourceLinks(jobId);
        return liveWorkDetails(jobId, false, true).stream().peek(row -> {
            var link = sourceLinks.get(row.getAssignmentId());
            if (link != null) row.setSourceFileId(link.sourceFileId());
        }).toList();
    }

    private ProductionWorkDetailResponse noteRecord(UUID jobId,UUID recordId) {
        return liveWorkDetails(jobId).stream().filter(r->recordId.equals(r.getAssignmentId())).findFirst()
            .orElseThrow(()->new BadRequestException("Work Details record no longer exists. Reload the details."));
    }

    @Transactional(readOnly=true)
    public ProductionWorkNote getNote(UUID jobId,UUID recordId) {
        var row=noteRecord(jobId,recordId);
        return drafts.workNotes(jobId).getOrDefault(ProductionDraftStore.noteKey(row),ProductionWorkNote.empty());
    }

    static void validateNote(ProductionWorkNote.Change change,long revision) {
        if(change==null||change.content()==null||change.revision()==null||change.content().length()>ProductionWorkNote.MAX_LENGTH||change.content().indexOf('\0')>=0)
            throw new BadRequestException("Enter a valid note of at most 10000 characters.");
        if(change.revision()!=revision)
            throw new BadRequestException("Another user has changed this note. Copy your text, then reload the saved note before editing again.");
    }

    @Transactional
    public ProductionWorkNote saveNote(UUID jobId,UUID recordId,ProductionWorkNote.Change change) {
        drafts.lockJob(jobId);
        var row=noteRecord(jobId,recordId);
        String key=ProductionDraftStore.noteKey(row);
        var old=drafts.workNotes(jobId).getOrDefault(key,ProductionWorkNote.empty());
        validateNote(change,old.revision());
        if(old.content().equals(change.content())) return old;
        var actor=users.findById(SecurityUtils.getCurrentUserId()).orElseThrow(()->new BadRequestException("Current user not found."));
        String name=actor.getEmployeeProfile()!=null?actor.getEmployeeProfile().getFullName():null;
        if(name==null||name.isBlank())name=Objects.toString(actor.getUserCode(),"Unknown user");
        if(name.length()>255)name=name.substring(0,255);
        var note=new ProductionWorkNote(change.content(),old.revision()+1,name,OffsetDateTime.now(java.time.ZoneOffset.UTC));
        drafts.saveWorkNote(jobId,key,note);
        return note;
    }

    private List<ProductionWorkDetailResponse> liveWorkDetails(UUID jobId) {
        return liveWorkDetails(jobId,false);
    }

    private List<ProductionWorkDetailResponse> liveWorkDetails(UUID jobId, boolean includeTimerTimes) {
        return liveWorkDetails(jobId, includeTimerTimes, false);
    }

    private List<ProductionWorkDetailResponse> liveWorkDetails(UUID jobId, boolean includeTimerTimes, boolean targetReport) {
        return liveWorkDetails(jobId,includeTimerTimes,targetReport,false);
    }

    public record WorkProgress(UUID assignmentId,OffsetDateTime workwiseStartedAt,OffsetDateTime workwiseEndedAt,
                               Long processSeconds,String liveStatus,Integer remainingPages,String progressColor,boolean validationRequired) {
        static WorkProgress from(ProductionWorkDetailResponse row) {
            return new WorkProgress(row.getAssignmentId(),row.getWorkwiseStartedAt(),row.getWorkwiseEndedAt(),row.getProcessSeconds(),row.getLiveStatus(),row.getRemainingPages(),row.getProgressColor(),row.isValidationRequired());
        }
    }

    /** Same live status/range/timer calculations as Work Details, without editing metadata. */
    @Transactional(readOnly=true)
    public List<WorkProgress> getWorkProgress(UUID jobId) {
        return liveWorkDetails(jobId,true,false,true).stream().map(WorkProgress::from).toList();
    }

    private List<ProductionWorkDetailResponse> liveWorkDetails(UUID jobId, boolean includeTimerTimes, boolean targetReport,boolean progressOnly) {
        List<ProductionWorkDetailResponse> actual = jobService.getProductionWorkDetails(jobId);
        if (targetReport) {
            var ids = actual.stream().filter(r -> !r.isTransferred() && !r.isMultiJob()).map(ProductionWorkDetailResponse::getTaskId).filter(Objects::nonNull).distinct().toList();
            if (!ids.isEmpty()) {
                Map<ProductionWorkTimerTimes.Key,Object[]> latest = new HashMap<>();
                for (Object[] log : logs.findProductionSessionTimes(ids, jobId)) {
                    if (log[2] == null) continue;
                    var key = new ProductionWorkTimerTimes.Key((UUID)log[0], (UUID)log[1]);
                    latest.merge(key,log,(a,b)->((OffsetDateTime)b[2]).isAfter((OffsetDateTime)a[2])?b:a);
                }
                for (var row : actual) {
                    var log = latest.get(new ProductionWorkTimerTimes.Key(row.getTaskId(), row.getEmployeeId()));
                    if (!row.isTransferred() && !row.isMultiJob() && "In Progress".equals(row.getLiveStatus()) && log!=null && "HOLD".equals(log[5])) row.setLiveStatus("Hold");
                }
            }
        }
        if (includeTimerTimes) {
            // Multi-job allocations cannot be reliably attributed to one Work Details record.
            var eligible = actual.stream().filter(r -> !r.isMultiJob() && r.getTaskId()!=null && r.getEmployeeId()!=null).toList();
            var ids = eligible.stream().map(ProductionWorkDetailResponse::getTaskId).distinct().toList();
            if (!ids.isEmpty()) {
                var retired=eligible.stream().filter(ProductionWorkDetailResponse::isTransferred).map(r->new ProductionWorkTimerTimes.Key(r.getTaskId(),r.getEmployeeId())).collect(java.util.stream.Collectors.toSet());
                var timerTimes = ProductionWorkTimerTimes.index(logs.findProductionSessionTimes(ids,jobId),retired);
                for (var r : eligible) {
                    var times = timerTimes.get(new ProductionWorkTimerTimes.Key(r.getTaskId(),r.getEmployeeId()));
                    if (times != null) { r.setWorkwiseStartedAt(times.start()); r.setWorkwiseEndedAt("Completed".equals(r.getStatus()) ? times.end() : null); r.setProcessSeconds(times.working()); }
                }
            }
        }
        // The read-only polling path does not need any edit/history protection flags.
        if(!progressOnly) {
            var candidates=actual.stream().filter(r->!r.isMultiJob()&&"Pending".equalsIgnoreCase(r.getStatus())
                && (r.getPagesCompleted()==null||r.getPagesCompleted()<=0)).toList();
            var taskIds=candidates.stream().map(ProductionWorkDetailResponse::getTaskId).filter(Objects::nonNull).distinct().toList();
            Set<ProductionWorkTimerTimes.Key> history=new HashSet<>();
            if(!taskIds.isEmpty())for(Object[] pair:logs.findWorkHistoryPairs(taskIds))
                history.add(new ProductionWorkTimerTimes.Key((UUID)pair[0],(UUID)pair[1]));
            actual.forEach(r->{
                r.setTaskCreated(true);
                r.setTaskUpdateProtected(r.isMultiJob() || !"Pending".equalsIgnoreCase(r.getStatus())
                    || (r.getPagesCompleted()!=null&&r.getPagesCompleted()>0)
                    || history.contains(new ProductionWorkTimerTimes.Key(r.getTaskId(),r.getEmployeeId())));
            });
        }
        List<ProductionWorkDetailResponse> draftRows = drafts.list(jobId);
        Map<UUID,ProductionWorkDetailResponse> byId = new HashMap<>();
        actual.forEach(r -> byId.put(r.getAssignmentId(),r));
        Map<UUID,ProductionWorkDetailResponse> byDraft = new HashMap<>();
        draftRows.forEach(r -> byDraft.put(r.getAssignmentId(),r));
        Set<UUID> hidden = new HashSet<>(drafts.hiddenAssignments(jobId));
        var groupList=groups.list(jobId);
        Map<UUID,String> employeeNames=progressOnly?Map.of():groups.employeeNames(groupList.stream().flatMap(g->g.employees().stream()).distinct().toList());
        Map<UUID,String> processNames=progressOnly?Map.of():groups.processNames(groupList.stream().flatMap(g->g.processes().stream()).distinct().toList());
        for (var g : groupList) {
            var d = byDraft.get(g.id());
            if (d == null) continue;
            List<ProductionWorkDetailResponse> members = g.members().stream().map(byId::get).filter(Objects::nonNull).toList();
            hidden.addAll(g.members());
            d.setHandoverProtected(members.stream().anyMatch(ProductionWorkDetailResponse::isHandoverProtected));
            if(!progressOnly){
                d.setTaskCreated(g.materialized());
                d.setLinkedTasks(linkedTaskChoices(members));
                var bulkIds=members.stream().map(ProductionWorkDetailResponse::getBulkTaskGroupId).filter(Objects::nonNull).distinct().toList();
                if(!bulkIds.isEmpty()) d.setBulkTaskGroupId(bulkIds.get(0));
                d.setGrouped(true); d.setEmployeeIds(g.employees()); d.setProcessIds(g.processes());
                d.setEmployeeNames(ProductionGroupStore.selectNames(g.employees(),employeeNames)); d.setProcessNames(ProductionGroupStore.selectNames(g.processes(),processNames));
                if(!members.isEmpty())d.setProcessEmployeeIds(members.stream().filter(m->!m.isTransferred()&&m.getProcessId()!=null&&m.getEmployeeId()!=null).collect(java.util.stream.Collectors.groupingBy(ProductionWorkDetailResponse::getProcessId,java.util.stream.Collectors.mapping(ProductionWorkDetailResponse::getEmployeeId,java.util.stream.Collectors.toList()))));
                d.setGroupConflict(groups.conflictWithHistory(d,g,members));
                if(d.isHandoverProtected()) d.setTransferredEmployeeIds(members.stream().filter(ProductionWorkDetailResponse::isTransferred).map(ProductionWorkDetailResponse::getEmployeeId).distinct().toList());
                d.setGroupProtected(members.stream().anyMatch(ProductionWorkDetailResponse::isTaskUpdateProtected));
                d.setTaskUpdateProtected(d.isGroupProtected() || d.isGroupConflict());
                boolean wholeTask = d.getLinkedTasks().size()==1 && !members.isEmpty()
                    && members.stream().noneMatch(ProductionWorkDetailResponse::isMultiJob)
                    && actual.stream().filter(m->Objects.equals(m.getTaskId(),d.getLinkedTasks().get(0).id())).allMatch(m->g.members().contains(m.getAssignmentId()));
                d.setLinkedScheduleEditable(wholeTask && !d.isGroupConflict());
                d.setLinkedAllocationEditable(d.isLinkedScheduleEditable() && !d.isTaskUpdateProtected()
                    && members.stream().allMatch(m->"Pending".equalsIgnoreCase(m.getStatus()) && m.getCompletedDate()==null && m.getCompletedPageRange()==null));
            }
            if (!members.isEmpty()) {
                // Task Management shows task creation time alongside the assigned date.
                // For legacy grouped tasks use the earliest actual linked task creation.
                d.setAssignedAt(members.stream().map(ProductionWorkDetailResponse::getAssignedAt)
                    .filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null));
                Set<String> statuses = new HashSet<>(); members.forEach(m->statuses.add(m.getStatus()));
                d.setStatus(statuses.size()==1?statuses.iterator().next():"Mixed");
                var active=members.stream().filter(m->!m.isTransferred()).toList();
                d.setValidationRequired(active.stream().anyMatch(ProductionWorkDetailResponse::isValidationRequired));
                var live=active.stream().map(m->Objects.toString(m.getLiveStatus(),m.getStatus())).collect(java.util.stream.Collectors.toSet());
                d.setLiveStatus(live.size()==1?live.iterator().next():live.equals(Set.of("Pending","Completed"))&&active.stream().anyMatch(m->m.isValidationRequired()&&"Pending".equals(m.getLiveStatus()))?"Pending":"In Progress");
                if(targetReport && live.contains("Hold") && !live.contains("In Progress") && !live.contains("WIP")) d.setLiveStatus("Hold");
                if(!active.isEmpty()&&active.stream().allMatch(m->m.getRemainingPages()!=null)) {
                    int remaining=active.stream().mapToInt(ProductionWorkDetailResponse::getRemainingPages).max().orElse(0);
                    if(d.isHandoverProtected()) {
                        // Successors split the unfinished original allocation; count each successor once per task.
                        remaining=active.stream().collect(java.util.stream.Collectors.groupingBy(ProductionWorkDetailResponse::getTaskId)).values().stream().mapToInt(perTask->perTask.stream().anyMatch(ProductionWorkDetailResponse::isHandoverProtected)?perTask.stream().mapToInt(ProductionWorkDetailResponse::getRemainingPages).sum():perTask.stream().mapToInt(ProductionWorkDetailResponse::getRemainingPages).max().orElse(0)).max().orElse(0);
                        if(d.getDraftStartPage()!=null&&d.getDraftEndPage()!=null)remaining=Math.min(remaining,d.getDraftEndPage()-d.getDraftStartPage()+1);
                    }
                    d.setRemainingPages(remaining);
                }
                d.setProgressColor(active.stream().allMatch(m->"finish".equals(m.getProgressColor()))?"finish":active.stream().allMatch(m->"pending".equals(m.getProgressColor()))?"pending":"hold");
                if (includeTimerTimes && g.materialized()) {
                    var combined = ProductionWorkTimerTimes.combine(members.stream().map(m -> m.getWorkwiseStartedAt()==null ? null : new ProductionWorkTimerTimes.Times(m.getWorkwiseStartedAt(),m.getWorkwiseEndedAt(),m.getProcessSeconds())).toList());
                    if (combined!=null) {
                        d.setWorkwiseStartedAt(combined.start()); d.setProcessSeconds(combined.working());
                        // Retired members contribute historical work but their hold time is never the final FINISH time.
                        d.setWorkwiseEndedAt(members.size()==g.members().size() && "Completed".equals(d.getStatus()) && combined.end()!=null
                            ? members.stream().filter(m->!m.isTransferred()).map(ProductionWorkDetailResponse::getWorkwiseEndedAt).filter(Objects::nonNull)
                                .max(Comparator.comparing(OffsetDateTime::toInstant)).orElse(null) : null);
                    }
                }
            }
        }
        List<ProductionWorkDetailResponse> result = new ArrayList<>(actual.stream().filter(r->!hidden.contains(r.getAssignmentId())).toList());
        result.addAll(draftRows);
        if(progressOnly)return result;
        var times=drafts.workTimes(jobId,false);
        for(var row:result) {
            var saved=times.get(row.getAssignmentId());
            if(saved!=null) {
                if(saved.assignedAt()!=null) row.setAssignedAt(saved.assignedAt());
                row.setCompletedAt("Completed".equals(row.getStatus())?saved.completedAt():null);
            }
        }
        return result;
    }

    static List<ProductionWorkDetailResponse.LinkedTask> linkedTaskChoices(List<ProductionWorkDetailResponse> members) {
        Map<UUID,List<ProductionWorkDetailResponse>> byTask=new TreeMap<>();
        for(var member:members) if(member.getTaskId()!=null)
            byTask.computeIfAbsent(member.getTaskId(),id->new ArrayList<>()).add(member);
        return byTask.entrySet().stream().map(entry->{
            var first=entry.getValue().get(0);
            String names=entry.getValue().stream().map(ProductionWorkDetailResponse::getEmployeeName)
                    .filter(Objects::nonNull).distinct().sorted().collect(java.util.stream.Collectors.joining(" | "));
            return new ProductionWorkDetailResponse.LinkedTask(entry.getKey(),Objects.toString(first.getProcessName(),"Task")+(names.isBlank()?"":" — "+names));
        }).toList();
    }

    static boolean linkedTaskBelongsTo(ProductionWorkDetailResponse row, UUID taskId) {
        if(!row.isTaskCreated() || taskId==null) return false;
        if(row.isGrouped()) return row.getLinkedTasks()!=null && row.getLinkedTasks().stream().anyMatch(t->taskId.equals(t.id()));
        return taskId.equals(row.getTaskId());
    }

    static boolean canEditLinkedSchedule(ProductionWorkDetailResponse row, boolean hasPending) {
        if(hasPending || row.isMultiJob() || row.isGroupConflict() || row.isPendingTaskConflict()) return false;
        if(row.isGrouped()) return row.isLinkedScheduleEditable() && row.getLinkedTasks()!=null && row.getLinkedTasks().size()==1;
        return !row.isSharedAssignment();
    }

    public record Handover(UUID fromUserId,UUID toUserId,Integer expectedCompletedPages,Integer remainingStart,Integer remainingEnd,String reason,List<UUID> toUserIds,Boolean recheck,String shareMode,Integer sharePages) {}

    /** Keep previous assignments and timers; split a confirmed contiguous remainder or add full-file Valid reviewers. */
    @Transactional
    public List<ProductionWorkDetailResponse> reassign(UUID jobId,UUID recordId,UUID taskId,Handover request) {
        if(request==null||request.fromUserId()==null||request.expectedCompletedPages()==null
            ||request.reason()==null||request.reason().isBlank()||request.reason().length()>2000)
            throw new BadRequestException("Select employees, confirm the work scope and enter a reason.");
        List<UUID> destinations=request.toUserIds()!=null?request.toUserIds():request.toUserId()==null?List.of():List.of(request.toUserId());
        if(destinations.isEmpty()||destinations.size()>200||destinations.stream().anyMatch(Objects::isNull)
            ||new HashSet<>(destinations).size()!=destinations.size()||destinations.contains(request.fromUserId()))
            throw new BadRequestException("Select distinct new employees.");
        boolean recheck=Boolean.TRUE.equals(request.recheck());
        String shareMode=Objects.toString(request.shareMode(), "");
        boolean shareSplit="split".equals(shareMode), shareFull="full".equals(shareMode), sharing=shareSplit||shareFull;
        if ((!shareMode.isEmpty()&&!sharing)||(sharing&&recheck)) throw new BadRequestException("Invalid task sharing mode.");
        drafts.lockJob(jobId);
        tasks.lockActiveTask(taskId).orElseThrow(()->new BadRequestException("Task no longer exists."));
        entityManager.clear();
        var row=linkedEditRow(jobId,recordId,taskId);
        if(!row.isGrouped()||row.isGroupConflict()||drafts.pending(jobId,recordId)!=null)
            throw new BadRequestException("Reassignment requires a saved, unambiguous grouped Work Details record with no pending edits.");
        var group=groups.require(jobId,recordId);
        var task=tasks.findById(taskId).orElseThrow(()->new BadRequestException("Task no longer exists."));
        var all=employees.findByTaskId(taskId);
        var taskLinks=links.findByTaskId(taskId);
        if(taskLinks.size()!=1||!jobId.equals(taskLinks.get(0).getJob().getId())
            ||!group.members().containsAll(all.stream().map(TaskEmployeeAssignment::getId).toList())
            ||all.size()+destinations.size()>200)
            throw new BadRequestException("This operation requires an unambiguous task belonging to this Work Details record and one job.");
        var old=all.stream().filter(a->a.getUser()!=null&&request.fromUserId().equals(a.getUser().getId())).findFirst()
            .orElseThrow(()->new BadRequestException("The original employee is no longer assigned."));
        if(old.isTransferred()||!Objects.equals(old.getPagesCompleted(),request.expectedCompletedPages()))
            throw new BadRequestException("The task has changed. Reload before reassigning.");
        if(!sharing&&(all.stream().anyMatch(a->a.getUser()==null||logs.existsByTaskIdAndUserIdAndStatusIn(taskId,a.getUser().getId(),List.of("Running","On Break")))
            ||logs.findProductionSessionTimes(List.of(taskId),jobId).stream().anyMatch(r->r[3]==null)))
            throw new BadRequestException("Stop all active timers on this task before reassignment.");
        if(all.stream().anyMatch(a->a.getUser()!=null&&destinations.contains(a.getUser().getId())))
            throw new BadRequestException("Select employees who have not previously held this task.");
        var nextUsers=new ArrayList<User>();
        for(UUID id:destinations)nextUsers.add(users.findById(id).filter(u->Boolean.TRUE.equals(u.getIsActive()))
            .orElseThrow(()->new BadRequestException("Select active employees.")));
        var memberIds=new ArrayList<>(group.members());
        var employeeIds=new ArrayList<>(group.employees());
        var now=OffsetDateTime.now();
        String jobCode=taskLinks.get(0).getJob().getJobIdCode();
        if(shareFull) {
            String process=task.getProcess()==null?"":Objects.toString(task.getProcess().getName(),"").toLowerCase(Locale.ROOT);
            if(!(process.contains("valid")||process.matches(".*\\bqc\\b.*")||process.contains("quality control"))
                ||!Set.of("Pending","In Progress").contains(old.getStatus())||task.getAssignedPages()==null||task.getAssignedPages()<1
                ||!Objects.equals(old.getAssignedPages(),task.getAssignedPages())||all.stream().anyMatch(a->a.isTransferred()||a.getHandoverRange()!=null))
                throw new BadRequestException("Full-file sharing requires an active, unsplit QC or Valid allocation.");
            for(User nextUser:nextUsers) {
                var next=taskService.newPendingAssignment(task,nextUser,task.getAssignedPages());
                next.setProductionIsbn(old.getProductionIsbn());next.setProductionRemarks(old.getProductionRemarks());
                next=employees.saveAndFlush(next);memberIds.add(next.getId());if(!employeeIds.contains(nextUser.getId()))employeeIds.add(nextUser.getId());
                groups.recordRecheck(jobId,recordId,taskId,old.getId(),next.getId(),"Share full file: "+request.reason().strip(),SecurityUtils.getCurrentUserId());
                taskService.notifyNewAssignment(next,jobCode);
            }
            var job=jobs.findById(jobId).orElseThrow(()->new BadRequestException("Job not found."));
            if("UPLOADED".equals(job.getQcStatus())||"UPLOADED".equals(job.getFileStatus())) {
                job.setStatus("PENDING");job.setFileStatus(null);job.setEndDate(null);job.setUploadDate(null);
            }
            job.setQcStatus("PENDING");jobs.save(job);
            task.setStatus(all.stream().allMatch(a->"Pending".equals(a.getStatus()))?"PENDING":"WIP");
        } else if(recheck) {
            if(task.getProcess()==null||!Objects.toString(task.getProcess().getName(),"").toLowerCase(Locale.ROOT).contains("valid")
                ||!"Completed".equals(old.getStatus())||old.getCompletedDate()==null||!logs.existsByTaskIdAndUserIdAndStatusIn(taskId,request.fromUserId(),List.of("FINISH"))||task.getAssignedPages()==null||task.getAssignedPages()<1
                ||all.stream().anyMatch(a->a.isTransferred()||a.getHandoverRange()!=null))
                throw new BadRequestException("Recheck requires completed Valid work with a full-file allocation and no split handover history.");
            for(User nextUser:nextUsers) {
                var next=taskService.newPendingAssignment(task,nextUser,task.getAssignedPages());
                next.setProductionIsbn(old.getProductionIsbn());next.setProductionRemarks(old.getProductionRemarks());
                next=employees.saveAndFlush(next);memberIds.add(next.getId());if(!employeeIds.contains(nextUser.getId()))employeeIds.add(nextUser.getId());
                groups.recordRecheck(jobId,recordId,taskId,old.getId(),next.getId(),request.reason().strip(),SecurityUtils.getCurrentUserId());
                taskService.notifyNewAssignment(next,jobCode);
            }
            // Reset only job-level approval. Existing checklist rows remain tied to the original completion logs.
            var job=jobs.findById(jobId).orElseThrow(()->new BadRequestException("Job not found."));
            if("UPLOADED".equals(job.getQcStatus())||"UPLOADED".equals(job.getFileStatus())) {
                job.setStatus("PENDING");job.setFileStatus(null);job.setEndDate(null);job.setUploadDate(null);
            }
            job.setQcStatus("PENDING");jobs.save(job);
            task.setStatus("PENDING");
        } else {
            if(request.remainingStart()==null||request.remainingEnd()==null||!Set.of("Pending","In Progress").contains(old.getStatus()))
                throw new BadRequestException("Only pending or unfinished work can be transferred.");
            var active=all.stream().filter(a->!a.isTransferred()).toList();
            if(active.size()>1&&active.stream().anyMatch(a->a.getHandoverRange()==null))
                throw new BadRequestException("Overlapping reviewer allocations cannot be split as a handover.");
            if("Pending".equals(old.getStatus())&&(old.getPagesCompleted()!=0||logs.existsByTaskIdAndUserId(taskId,request.fromUserId())))
                throw new BadRequestException("Pending allocation has recorded work. Review its status before transferring.");
            var pages=ProductionHandoverPages.validate(old.getHandoverRange()!=null?old.getHandoverRange():task.getAssignedPagesStr(),task.getTotalPages(),
                old.getAssignedPages(),old.getPagesCompleted(),old.getCompletedPageRange(),request.remainingStart(),request.remainingEnd());
            int transferStart=request.remainingStart();
            if(shareSplit) {
                int count=request.sharePages()==null?0:request.sharePages();
                var shared=ProductionHandoverPages.share(pages,count,request.remainingStart(),request.remainingEnd());
                transferStart=shared.transferStart();
                old.setAssignedPages(shared.retained());old.setHandoverRange(shared.retainedRange());
                pages=shared.transferred();
            } else {
                old.setAssignedPages(pages.completed());old.setTransferred(true);old.setStatus("Completed");
                old.setHandoverRange(pages.completedRange());
            }
            var partitions=ProductionHandoverPages.split(pages,nextUsers.size(),transferStart);
            old.setUpdatedAt(now);employees.save(old);
            for(int i=0;i<nextUsers.size();i++) {
                var nextUser=nextUsers.get(i);var part=partitions.get(i);
                var next=taskService.newPendingAssignment(task,nextUser,part.remaining());
                next.setHandoverRange(part.remainingRange());next.setProductionIsbn(old.getProductionIsbn());next.setProductionRemarks(old.getProductionRemarks());
                next=employees.saveAndFlush(next);memberIds.add(next.getId());if(!employeeIds.contains(nextUser.getId()))employeeIds.add(nextUser.getId());
                groups.recordHandover(jobId,recordId,taskId,old.getId(),next.getId(),request.fromUserId(),nextUser.getId(),part,(shareSplit?"Share remaining pages: ":"")+request.reason().strip(),SecurityUtils.getCurrentUserId());
                if(shareSplit)taskService.notifyNewAssignment(next,jobCode);else taskService.notifyHandover(request.fromUserId(),next,jobCode);
            }
            task.setStatus(shareSplit?(all.stream().allMatch(a->"Pending".equals(a.getStatus()))?"PENDING":"WIP"):(pages.completed()==0&&active.size()==1?"PENDING":"WIP"));
        }
        groups.save(recordId,employeeIds,group.processes(),memberIds);
        groups.setTaskScope(recordId,task.getChapterArticleBatch());
        task.setUpdatedAt(now);tasks.save(task);
        entityManager.flush();entityManager.clear();
        return getWorkDetails(jobId);
    }

    private static final Set<String> BULK_EDIT_FIELDS=Set.of("employeeIds","processIds","assignedDate","dueDate","taskCreatorId","description","status","title","estimateHours","complexity","serverPath");

    static void validateBulkTaskEdit(ProductionBulkTaskEdit edit) {
        if(edit==null||edit.records()==null||edit.records().isEmpty()||edit.records().size()>1000
            ||edit.fields()==null||edit.fields().isEmpty()||!BULK_EDIT_FIELDS.containsAll(edit.fields()))
            throw new BadRequestException("Select 1 to 1000 records and valid fields to update.");
        var f=edit.fields();
        if(f.contains("title")&&trim(edit.title(),300)==null) throw new BadRequestException("Enter a task title.");
        if(f.contains("estimateHours")&&(edit.estimateHours()==null||edit.estimateHours().signum()<0||edit.estimateHours().compareTo(new java.math.BigDecimal("9999.99"))>0)) throw new BadRequestException("Enter estimate hours between 0 and 9999.99.");
        if(f.contains("complexity"))trim(edit.complexity(),30);
        if(f.contains("serverPath"))trim(edit.serverPath(),1000);
        if(f.contains("employeeIds")&&(edit.employeeIds()==null||edit.employeeIds().isEmpty()||edit.employeeIds().size()>200
            ||edit.employeeIds().stream().anyMatch(Objects::isNull)||new HashSet<>(edit.employeeIds()).size()!=edit.employeeIds().size())
            ||f.contains("processIds")&&(edit.processIds()==null||edit.processIds().isEmpty()||edit.processIds().size()>200
            ||edit.processIds().stream().anyMatch(Objects::isNull)||new HashSet<>(edit.processIds()).size()!=edit.processIds().size())||f.contains("assignedDate")&&edit.assignedDate()==null
            ||f.contains("dueDate")&&edit.dueDate()==null||f.contains("taskCreatorId")&&edit.taskCreatorId()==null
            ||f.contains("status")&&(edit.status()==null||!Set.of("PENDING","WIP","FINISH").contains(edit.status())))
            throw new BadRequestException("Enter a valid value for every selected field.");
    }

    @Transactional(readOnly=true)
    public List<com.arrowdatatech.adt_production_report.task.dto.TaskResponse> bulkEditContext(UUID jobId,List<ProductionBulkTaskEdit.RecordSelection> selection) {
        if(selection==null||selection.isEmpty()||selection.size()>1000) throw new BadRequestException("Select 1 to 1000 records.");
        var live=liveWorkDetails(jobId).stream().collect(java.util.stream.Collectors.toMap(ProductionWorkDetailResponse::getAssignmentId,r->r));
        var ids=new LinkedHashSet<UUID>();
        for(var selected:selection) {
            if(selected==null||selected.recordId()==null||selected.taskIds()==null||selected.taskIds().isEmpty()) throw new BadRequestException("Invalid selection.");
            var row=live.get(selected.recordId());
            if(row==null||!linkedTaskBelongsTo(row,selected.taskIds().get(0))||!new HashSet<>(linkedEditTaskIds(row,selected.taskIds().get(0))).equals(new HashSet<>(selected.taskIds()))) throw new BadRequestException("Task linkage changed. Refresh Work Details.");
            for(UUID id:selected.taskIds()) if(!ids.add(id)) throw new BadRequestException("A task is shared by multiple selections.");
        }
        return ids.stream().map(taskService::getTaskById).toList();
    }

    /** One transaction for the entire selection. Reconcile processes without copying another file's scope. */
    @Transactional
    public List<ProductionWorkDetailResponse> bulkEditLinkedTasks(UUID jobId, ProductionBulkTaskEdit edit) {
        return bulkEditLinkedTasks(jobId,edit,null);
    }
    @Transactional
    public List<ProductionWorkDetailResponse> bulkEditLinkedTasks(UUID jobId, ProductionBulkTaskEdit edit,UUID operationId) {
        validateBulkTaskEdit(edit);
        drafts.lockJob(jobId);
        UUID actor=operationId==null?null:SecurityUtils.getCurrentUserId();
        String digest=operationId==null?null:drafts.bulkRequestDigest(edit);
        if(operationId!=null&&drafts.bulkOperationRecorded(jobId,operationId,actor,"EDIT",digest))return getWorkDetails(jobId);
        var selectedIds=new HashSet<UUID>();
        var allTasks=new TreeSet<UUID>();
        for(var selected:edit.records()) {
            if(selected==null||selected.recordId()==null||!selectedIds.add(selected.recordId())||selected.taskIds()==null
                ||selected.taskIds().isEmpty()||selected.taskIds().stream().anyMatch(Objects::isNull))
                throw new BadRequestException("Invalid or duplicate selected record.");
            for(UUID id:selected.taskIds()) if(!allTasks.add(id)) throw new BadRequestException("A task is shared by multiple selections. Review the shared allocation.");
        }
        // Acquire every task lock before reading current values. Existing single-edit validation runs again below.
        for(UUID id:allTasks) tasks.lockActiveTask(id).orElseThrow(()->new BadRequestException("A selected task no longer exists."));
        entityManager.clear();
        var live=liveWorkDetails(jobId).stream().collect(java.util.stream.Collectors.toMap(ProductionWorkDetailResponse::getAssignmentId,r->r));
        var f=edit.fields();
        for(var selected:edit.records()) {
            var row=live.get(selected.recordId());
            if(row==null||!linkedTaskBelongsTo(row,selected.taskIds().get(0))||row.isMultiJob()||row.isGroupConflict()||row.isHandoverProtected()
                ||(!row.isGrouped()&&row.isSharedAssignment())||drafts.pending(jobId,selected.recordId())!=null
                ||!new HashSet<>(linkedEditTaskIds(row,selected.taskIds().get(0))).equals(new HashSet<>(selected.taskIds())))
                throw new BadRequestException("A selected record has changed or has protected/shared allocations. Refresh and review the allocation.");
            if(f.contains("processIds")&&!row.isGrouped()&&edit.processIds().size()!=1)
                throw new BadRequestException("Legacy records support one process. Select a single process or update grouped records separately.");
            if((f.contains("employeeIds")||f.contains("processIds")||f.contains("status"))&&row.isTaskUpdateProtected())
                throw new BadRequestException("Employee, process and status changes require unstarted records. Use the existing reassignment workflow for recorded work.");
            // Group edits propagate shared fields. Reject inconsistent legacy scopes rather than
            // allowing that propagation to overwrite any unchecked page counts or employee allocations.
            if(selected.taskIds().size()>1 && (f.contains("processIds")||f.contains("employeeIds")||f.contains("assignedDate")||f.contains("dueDate")||f.contains("taskCreatorId"))) {
                var first=tasks.findById(selected.taskIds().get(0)).orElseThrow();
                var firstMembers=employees.findByTaskId(first.getId());
                for(UUID id:selected.taskIds()) {
                    var peer=tasks.findById(id).orElseThrow();
                    var peerMembers=employees.findByTaskId(id);
                    if(!Objects.equals(first.getAssignedPages(),peer.getAssignedPages())||!Objects.equals(first.getTotalPages(),peer.getTotalPages())
                        ||!Objects.equals(first.getAssignedPagesStr(),peer.getAssignedPagesStr())||firstMembers.size()!=peerMembers.size()
                        ||!Objects.equals(first.getChapterArticleBatch(),peer.getChapterArticleBatch())
                        ||(!f.contains("assignedDate")&&!Objects.equals(first.getAssignedDate(),peer.getAssignedDate()))
                        ||(!f.contains("dueDate")&&!Objects.equals(first.getDueDate(),peer.getDueDate()))
                        ||(!f.contains("taskCreatorId")&&!Objects.equals(first.getAssignedBy()==null?null:first.getAssignedBy().getId(),peer.getAssignedBy()==null?null:peer.getAssignedBy().getId()))
                        ||firstMembers.stream().anyMatch(a->peerMembers.stream().noneMatch(m->Objects.equals(a.getUser().getId(),m.getUser().getId())&&Objects.equals(a.getAssignedPages(),m.getAssignedPages()))))
                        throw new BadRequestException("Linked processes have different page allocations. Resolve the conflicting allocations before bulk editing.");
                }
            }
            // Prevent editing a task that also belongs to an unselected row or job.
            for(UUID id:selected.taskIds()) {
                if(employees.existsByTaskIdAndTransferredTrue(id)) throw new BadRequestException("Handover history is protected.");
                var jobLinks=links.findByTaskId(id);
                if(jobLinks.size()!=1||!jobId.equals(jobLinks.get(0).getJob().getId())) throw new BadRequestException("Multi-job tasks cannot be bulk edited.");
                if(row.isGrouped()) {
                    var group=groups.require(jobId,selected.recordId());
                    if(employees.findByTaskId(id).stream().anyMatch(a->!group.members().contains(a.getId())))
                        throw new BadRequestException("A task is shared outside the selected record.");
                }
            }
        }
        for(var selected:edit.records()) {
            if(f.contains("processIds")&&live.get(selected.recordId()).isGrouped()) {
                reconcileBulkProcesses(jobId,live.get(selected.recordId()),selected.taskIds(),edit,live.get(selected.recordId()).getBulkTaskGroupId());
                continue;
            }
            for(UUID id:selected.taskIds()) {
                var task=tasks.findById(id).orElseThrow();
                var request=bulkTaskRequest(task,employees.findByTaskId(id),links.findByTaskId(id),edit);
                if(f.contains("processIds"))request.setProcessIds(edit.processIds());
                if(f.contains("description")) {
                    var row=live.get(selected.recordId());
                    var identity=taskDescription(drafts.pdfNames(jobId).get(selected.recordId()),row.getChapterArticleBatch(),drafts.sourceLinks(jobId).containsKey(selected.recordId()));
                    request.setDescription(bulkDescription(identity==null?task.getChapterArticleBatch():identity,edit.description()));
                }
                // Shared allocation fields propagate through the existing grouped edit path.
                updateLinkedTaskInternal(jobId,selected.recordId(),id,new ProductionLinkedTaskEdit(request,true),null,false,live.get(selected.recordId()));
                if(f.contains("status")) {
                    var current=tasks.findById(id).orElseThrow();
                    for(var member:employees.findByTaskId(id)) applyStatus(current,member,normalizeStatus(edit.status()));
                    sync(current);
                    entityManager.flush();entityManager.clear();
                }
            }
        }
        drafts.recordBulkOperation(jobId,operationId,actor,"EDIT",digest);
        return getWorkDetails(jobId);
    }

    /** Reconcile the requested process set, preserving retained task and assignment IDs.
     * Called only after the batch locks and ownership checks. All writes share the outer transaction. */
    private void reconcileBulkProcesses(UUID jobId, ProductionWorkDetailResponse row, List<UUID> taskIds,
            ProductionBulkTaskEdit edit, UUID bulkGroupId) {
        UUID recordId=row.getAssignmentId();
        var group=groups.require(jobId,recordId);
        var f=edit.fields();
        List<UUID> desiredProcesses=edit.processIds();
        List<UUID> desiredEmployees=f.contains("employeeIds")?edit.employeeIds():group.employees();
        if(desiredEmployees.isEmpty()||(long)desiredEmployees.size()*desiredProcesses.size()>200)
            throw new BadRequestException("Select at most 200 employee/process combinations per record.");
        var existing=new LinkedHashMap<UUID,UUID>();
        for(UUID id:taskIds) {
            var task=tasks.findById(id).orElseThrow();
            if(task.getProcess()==null||existing.putIfAbsent(task.getProcess().getId(),id)!=null)
                throw new BadRequestException("Conflicting process tasks. Reload Work Details.");
            var members=employees.findByTaskId(id);
            if(members.isEmpty()||!"PENDING".equalsIgnoreCase(task.getStatus())||members.stream().anyMatch(a->a.getUser()==null
                ||!"Pending".equalsIgnoreCase(a.getStatus())||a.isTransferred()||a.getCompletedDate()!=null
                ||a.getCompletedPageRange()!=null||(a.getPagesCompleted()!=null&&a.getPagesCompleted()>0)
                ||logs.existsByTaskIdAndUserId(id,a.getUser().getId())))
                throw new BadRequestException("Process changes require unstarted tasks without recorded work.");
            if(!new HashSet<>(group.employees()).equals(members.stream().map(a->a.getUser().getId()).collect(java.util.stream.Collectors.toSet())))
                throw new BadRequestException("Employee allocation changed. Reload Work Details.");
        }
        if(!existing.keySet().equals(new HashSet<>(group.processes())))
            throw new BadRequestException("Process allocation changed. Reload Work Details.");
        for(UUID id:desiredProcesses) if(!processes.findById(id).map(p->Boolean.TRUE.equals(p.getIsActive())||existing.containsKey(id)).orElse(false))
            throw new BadRequestException("Select active processes.");
        for(UUID id:desiredEmployees) if(!users.findById(id).map(u->Boolean.TRUE.equals(u.getIsActive())||group.employees().contains(id)).orElse(false))
            throw new BadRequestException("Select active employees.");
        if(f.contains("taskCreatorId")&&!users.existsById(edit.taskCreatorId())) throw new BadRequestException("Task creator no longer exists.");
        // Use the original first process as the template only for newly added processes.
        // Retained processes keep their own metadata unless that field was explicitly changed.
        UUID templateId=existing.get(group.processes().get(0));
        var template=tasks.findById(templateId).orElseThrow();
        var templateRequest=bulkTaskRequest(template,employees.findByTaskId(templateId),links.findByTaskId(templateId),edit);
        var job=jobs.findById(jobId).orElseThrow(()->new BadRequestException("Job not found."));
        if(job.getProject()==null)throw new BadRequestException("Job project no longer exists.");
        String identity=taskDescription(drafts.pdfNames(jobId).get(recordId),row.getChapterArticleBatch(),drafts.sourceLinks(jobId).containsKey(recordId));
        if(identity==null)identity=template.getChapterArticleBatch();
        if(templateRequest.getAssignedDate()==null||templateRequest.getDueDate()!=null&&templateRequest.getDueDate().isBefore(templateRequest.getAssignedDate()))
            throw new BadRequestException("Due date cannot precede assigned date.");
        if(trim(templateRequest.getChapterArticleBatch(),200)==null||trim(templateRequest.getTaskTitle(),300)==null
            ||row.getDraftStartPage()==null||row.getDraftEndPage()==null)
            throw new BadRequestException("Invalid existing file allocation. Reload Work Details.");
        List<UUID> finalTaskIds=new ArrayList<>();
        for(UUID processId:desiredProcesses) {
            UUID id=existing.get(processId);
            if(id!=null) {
                var task=tasks.findById(id).orElseThrow();
                var members=employees.findByTaskId(id);
                var request=bulkTaskRequest(task,members,links.findByTaskId(id),edit);
                if(f.contains("description"))request.setDescription(bulkDescription(identity,edit.description()));
                if(request.getAssignedDate()==null||request.getDueDate()!=null&&request.getDueDate().isBefore(request.getAssignedDate()))
                    throw new BadRequestException("Due date cannot precede assigned date.");
                if(!linkedEmployeesChanged(members,request.getEmployeeAssignments()))request.setEmployeeAssignments(null);
                request.setJobAssignments(null);
                // Keep the existing process and task ID; never repurpose it for another process.
                taskService.updateTask(id,request,true,bulkGroupId);
            } else {
                // A new process inherits this file's exact page range and common values, not another file's.
                // The template may already have been edited above; use the pre-edit snapshot.
                var request=templateRequest;
                request.setProcessIds(List.of(processId));
                if(f.contains("description"))request.setDescription(bulkDescription(identity,edit.description()));
                var process=processes.findById(processId).orElseThrow();
                User creator=request.getAssignedBy()==null?null:users.findById(request.getAssignedBy()).orElseThrow(()->new BadRequestException("Task creator no longer exists."));
                var created=taskService.createTaskRecord(request,jobs.findById(jobId).orElseThrow().getProject(),process,creator,"PENDING");
                id=created.getId();
            }
            finalTaskIds.add(id);
            entityManager.flush();entityManager.clear();
        }
        // Retire only removed processes. All old tasks were checked for history under lock.
        for(var entry:existing.entrySet()) if(!desiredProcesses.contains(entry.getKey())) {
            var old=tasks.findById(entry.getValue()).orElseThrow();
            for(var member:new ArrayList<>(employees.findByTaskId(old.getId())))detach(old,member);
            entityManager.flush();entityManager.clear();
        }
        List<UUID> memberIds=new ArrayList<>();
        for(UUID id:finalTaskIds) {
            var task=tasks.findById(id).orElseThrow();
            for(var member:employees.findByTaskId(id)) {
                member.setProductionIsbn(row.getIsbn());member.setProductionRemarks(row.getRemarks());
                employees.save(member);memberIds.add(member.getId());
                if(f.contains("status"))applyStatus(task,member,normalizeStatus(edit.status()));
            }
            sync(task);
        }
        employees.flush();entityManager.flush();
        groups.save(recordId,desiredEmployees,desiredProcesses,memberIds);
        groups.setTaskScope(recordId,templateRequest.getChapterArticleBatch());
        drafts.updateLinkedTaskAllocation(jobId,recordId,desiredEmployees.get(0),desiredProcesses.get(0),
            row.getDraftStartPage(),row.getDraftEndPage(),row.getDraftStartPageLabel(),row.getDraftEndPageLabel());
        drafts.updateLinkedTaskSchedule(jobId,recordId,templateRequest.getAssignedDate(),templateRequest.getDueDate(),templateRequest.getAssignedBy());
        entityManager.flush();entityManager.clear();
    }

    /** Merge only checked fields into the latest persisted task, retaining its exact range and associations. */
    static CreateTaskRequest bulkTaskRequest(Task task,List<TaskEmployeeAssignment> members,List<TaskJobAssignment> jobLinks,ProductionBulkTaskEdit edit) {
        var f=edit.fields();
        var r=new CreateTaskRequest();
        r.setTaskTitle(f.contains("title")?edit.title():task.getTaskTitle());r.setDescription(f.contains("description")?bulkDescription(task.getChapterArticleBatch(),edit.description()):task.getDescription());
        r.setStatus(f.contains("status")?edit.status():task.getStatus());
        r.setProcessIds(List.of(task.getProcess().getId()));
        r.setAssignedDate(f.contains("assignedDate")?edit.assignedDate():task.getAssignedDate());
        r.setDueDate(f.contains("dueDate")?edit.dueDate():task.getDueDate());
        r.setAssignedBy(f.contains("taskCreatorId")?edit.taskCreatorId():task.getAssignedBy()==null?null:task.getAssignedBy().getId());
        r.setAssignedPages(task.getAssignedPages());r.setAssignedPagesStr(task.getAssignedPagesStr());r.setTotalPages(task.getTotalPages());
        r.setChapterArticleBatch(task.getChapterArticleBatch());r.setComplexity(f.contains("complexity")?edit.complexity():task.getComplexity());r.setEstimateHours(f.contains("estimateHours")?edit.estimateHours():task.getEstimateHours());r.setServerPath(f.contains("serverPath")?edit.serverPath():task.getServerPath());
        r.setJobAssignments(jobLinks.stream().map(link->{var j=new CreateTaskRequest.JobAssignment();j.setJobId(link.getJob().getId());j.setAssignedPages(link.getAssignedPages());return j;}).toList());
        var ids=f.contains("employeeIds")?edit.employeeIds():members.stream().map(a->a.getUser().getId()).toList();
        r.setEmployeeAssignments(ids.stream().map(id->{var a=new CreateTaskRequest.EmployeeAssignment();a.setUserId(id);
            var existing=members.stream().filter(m->id.equals(m.getUser().getId())).findFirst().orElse(null);a.setAssignedPages(existing==null?task.getAssignedPages():existing.getAssignedPages());return a;}).toList());
        return r;
    }

    static String bulkDescription(String identity,String instructions) {
        String prefix=Objects.toString(identity,"");
        String text=Objects.toString(instructions,"").strip();
        return trim(text.isEmpty()?prefix:prefix+"\n"+text,2000);
    }

    public record ProcessSetEditContext(UUID jobId, UUID recordId, List<UUID> taskIds, List<UUID> processIds, String descriptionIdentity) {}
    public record TaskEditContext(UUID jobId,UUID recordId,boolean shared,boolean handoverAvailable,ProcessSetEditContext processSet) {}

    @Transactional(readOnly=true)
    public TaskEditContext taskEditContext(UUID taskId,boolean canManage) {
        var locations=groups.taskLocations(taskId);
        if(locations.isEmpty()) return new TaskEditContext(null,null,false,false,null);
        if(locations.size()!=1) return new TaskEditContext(null,null,true,false,null);
        var location=locations.get(0);
        var row=linkedEditRow(location.jobId(),location.recordId(),taskId);
        boolean shared=row.getLinkedTasks().size()>1;
        boolean clean=canManage&&!row.isGroupConflict()&&!row.isMultiJob()&&drafts.pending(location.jobId(),location.recordId())==null;
        ProcessSetEditContext processSet=null;
        if(clean&&row.isGrouped()&&!row.isHandoverProtected()&&!row.isTaskUpdateProtected()) {
            var group=groups.require(location.jobId(),location.recordId());
            String identity=taskDescription(drafts.pdfNames(location.jobId()).get(location.recordId()),row.getChapterArticleBatch(),drafts.sourceLinks(location.jobId()).containsKey(location.recordId()));
            processSet=new ProcessSetEditContext(location.jobId(),location.recordId(),linkedEditTaskIds(row,taskId),group.processes(),identity);
        }
        return new TaskEditContext(location.jobId(),location.recordId(),shared,clean,processSet);
    }

    /** Route Task Management edits of grouped production tasks through the same reconciliation engine. */
    @Transactional
    public com.arrowdatatech.adt_production_report.task.dto.TaskResponse updateFromTaskManagement(UUID taskId,CreateTaskRequest request,boolean confirmShared,boolean canManage) {
        var locations=groups.taskLocations(taskId);
        if(locations.isEmpty()) return taskService.updateTask(taskId,request,true);
        if(locations.size()!=1) throw new BadRequestException("This task belongs to multiple Work Details records. Review the shared allocation.");
        var location=locations.get(0);
        updateLinkedTaskInternal(location.jobId(),location.recordId(),taskId,new ProductionLinkedTaskEdit(request,confirmShared&&canManage),null,false,null);
        return taskService.getTaskById(taskId);
    }

    /** Standard task edit, with atomic reconciliation of the Work Details row. */
    @Transactional
    public List<ProductionWorkDetailResponse> updateLinkedTask(UUID jobId, UUID recordId, UUID taskId, ProductionLinkedTaskEdit edit) {
        return updateLinkedTaskInternal(jobId,recordId,taskId,edit,null,true,null);
    }

    private List<ProductionWorkDetailResponse> updateLinkedTaskInternal(UUID jobId, UUID recordId, UUID taskId, ProductionLinkedTaskEdit edit, UUID bulkGroupId, boolean returnRows,ProductionWorkDetailResponse prevalidatedRow) {
        if(edit==null || edit.task()==null) throw new BadRequestException("Task details are required.");
        var request=edit.task();
        if(trim(request.getTaskTitle(),300)==null) throw new BadRequestException("Enter a task title.");
        if(request.getEstimateHours()!=null && (request.getEstimateHours().signum()<0 || request.getEstimateHours().compareTo(new java.math.BigDecimal("9999.99"))>0))
            throw new BadRequestException("Estimate hours must be between 0 and 9999.99.");
        if(request.getComplexity()!=null) trim(request.getComplexity(),30);
        if(request.getChapterArticleBatch()!=null) trim(request.getChapterArticleBatch(),200);
        if(request.getAssignedPages()!=null && request.getAssignedPages()<1 || request.getTotalPages()!=null && request.getTotalPages()<1)
            throw new BadRequestException("Page counts must be positive.");
        var processIds=selection(request.getProcessIds(),null);
        if(processIds.size()!=1) throw new BadRequestException("A single-task update requires one process. Reload the Edit Task form to change the linked record’s process set.");
        // Task Management stores one primary process on an existing task.
        UUID processId=processIds.get(0);
        var desiredEmployees=request.getEmployeeAssignments();
        if(desiredEmployees==null||desiredEmployees.isEmpty()||desiredEmployees.stream().anyMatch(e->e==null||e.getUserId()==null))
            throw new BadRequestException("Select at least one employee.");
        List<UUID> employeeIds=selection(desiredEmployees.stream().map(CreateTaskRequest.EmployeeAssignment::getUserId).toList(),null);
        if(employeeIds.size()!=desiredEmployees.size()||employeeIds.size()>200) throw new BadRequestException("Invalid employee selection.");
        drafts.lockJob(jobId);
        // Bulk callers already locked every selected task and validated the immutable linkage
        // under the job lock. Process-set changes use the separate reconciliation path.
        var row=prevalidatedRow==null?linkedEditRow(jobId,recordId,taskId):prevalidatedRow;
        var taskIds=linkedEditTaskIds(row,taskId);
        if(prevalidatedRow==null)for(UUID id:taskIds) tasks.lockActiveTask(id).orElseThrow(()->new BadRequestException("A linked task no longer exists."));
        entityManager.clear();
        if(prevalidatedRow==null)row=linkedEditRow(jobId,recordId,taskId);
        if(!taskIds.equals(linkedEditTaskIds(row,taskId))) throw new BadRequestException("Task linkage changed. Reload Work Details.");
        var task=tasks.findById(taskId).orElseThrow(()->new BadRequestException("Task no longer available."));
        var previous=employees.findByTaskId(taskId);
        var oldJobs=links.findByTaskId(taskId).stream().map(l->l.getJob().getId()).collect(java.util.stream.Collectors.toSet());
        if(request.getJobAssignments()==null||request.getJobAssignments().stream().anyMatch(j->j==null||j.getJobId()==null)) throw new BadRequestException("Select a valid Book/Job.");
        var newJobs=request.getJobAssignments().stream().map(CreateTaskRequest.JobAssignment::getJobId).collect(java.util.stream.Collectors.toSet());
        if(newJobs.isEmpty()) throw new BadRequestException("Select at least one Book/Job.");
        boolean jobChanged=!oldJobs.equals(newJobs);
        UUID oldProject=task.getProject()==null?null:task.getProject().getId();
        UUID newProject=request.getProjectId()==null?oldProject:request.getProjectId();
        boolean projectChanged=!Objects.equals(oldProject,newProject);
        UUID oldProcess=task.getProcess().getId();
        boolean processChanged=!Objects.equals(processId,oldProcess);
        if(request.getAssignedDate()==null) request.setAssignedDate(task.getAssignedDate());
        if(request.getDueDate()!=null && request.getDueDate().isBefore(request.getAssignedDate())) throw new BadRequestException("Due date cannot be before assigned date.");
        boolean chapterChanged=!Objects.equals(trim(task.getChapterArticleBatch(),200),trim(request.getChapterArticleBatch(),200));
        boolean commonChanged=linkedCommonChanged(task,previous,request);
        boolean allocationChanged=jobChanged||projectChanged||processChanged||commonChanged;
        if(row.isGrouped()&&taskIds.size()>1&&allocationChanged&&!groups.extraAssignments(recordId).isEmpty())
            throw new BadRequestException("This record has independent process assignments. Use Reassign Task for employee changes; shared allocation changes require review.");
        var group=row.isGrouped()?groups.require(jobId,recordId):null;
        var sourceLink=drafts.sourceLinks(jobId).get(recordId);
        // A grouped draft and its registered PDF belong to this job. Do not silently move them.
        boolean hasSourceLink=sourceLink!=null||oldJobs.stream().anyMatch(j->{var registered=drafts.sourceLinks(j);return previous.stream().anyMatch(a->registered.containsKey(a.getId()));});
        if((group!=null||hasSourceLink) && (jobChanged||projectChanged))
            throw new BadRequestException("This Work Details record belongs to its current Book/Job and project. Moving it requires moving its source allocation separately.");
        if(group==null && hasSourceLink && previous.stream().anyMatch(a->a.getUser()!=null&&!employeeIds.contains(a.getUser().getId())))
            throw new BadRequestException("This older source-linked assignment must retain its employee to preserve the record linkage.");
        if(group==null && previous.stream().anyMatch(a->groups.isMember(a.getId())) && allocationChanged)
            throw new BadRequestException("This task belongs to a grouped record in another job. Edit that record to change its allocation.");
        if(jobChanged||projectChanged) {
            if(newProject==null) throw new BadRequestException("Select a project.");
            for(UUID id:newJobs) {
                var selectedJob=jobs.findById(id).orElseThrow(()->new BadRequestException("Book/Job no longer exists."));
                if(selectedJob.getProject()==null||!newProject.equals(selectedJob.getProject().getId())) throw new BadRequestException("Book/Job must belong to the selected project.");
            }
        }
        if(allocationChanged && drafts.pending(jobId,recordId)!=null) throw new BadRequestException("Resolve the saved pending Work Details changes before changing this task allocation.");
        if(commonChanged&&taskIds.size()>1&&!edit.confirmSharedChanges()) throw new BadRequestException("Confirm changes to shared allocation fields for all linked tasks in this record.");
        if(processChanged && !processes.existsById(processId)) throw new BadRequestException("Process no longer exists.");
        for(UUID id:employeeIds) if(previous.stream().noneMatch(a->a.getUser()!=null&&id.equals(a.getUser().getId())) && !users.findById(id).map(u->Boolean.TRUE.equals(u.getIsActive())).orElse(false)) throw new BadRequestException("Select active employees.");
        if(request.getAssignedBy()!=null && !users.existsById(request.getAssignedBy())) throw new BadRequestException("Task creator no longer exists.");
        String[] labels=null; Integer[] ordinals=null;
        if(group!=null && allocationChanged) {
            if(row.isGroupConflict()||row.isMultiJob()) throw new BadRequestException("This record has conflicting linked allocations. Resolve the existing conflict before changing shared fields.");
            var processSet=new HashSet<UUID>();
            for(UUID id:taskIds) {
                var peer=tasks.findById(id).orElseThrow();
                var members=employees.findByTaskId(id);
                var jobLinks=links.findByTaskId(id);
                if(members.isEmpty()||members.stream().anyMatch(a->!group.members().contains(a.getId()))||jobLinks.size()!=1||!jobId.equals(jobLinks.get(0).getJob().getId()))
                    throw new BadRequestException("A linked task is shared with another record. Its allocation cannot be changed from this row.");
                UUID nextProcess=id.equals(taskId)?processId:peer.getProcess().getId();
                if(!processSet.add(nextProcess)) throw new BadRequestException("This edit would duplicate a process in the same Work Details record. Select a different process.");
            }
            if((long)employeeIds.size()*taskIds.size()>200) throw new BadRequestException("Select at most 200 employee/process combinations per record.");
            labels="All Pages".equalsIgnoreCase(request.getAssignedPagesStr())&&request.getAssignedPages()!=null
                ?new String[]{"1",request.getAssignedPages().toString()}:ProductionPageLabels.splitRange(request.getAssignedPagesStr());
            ordinals=ProductionPageLabels.ordinals(labels[0],labels[1]);
            var source=sourceLink==null?null:drafts.sourceFiles(jobId).stream().filter(f->sourceLink.sourceFileId().equals(f.id())).findFirst().orElseThrow(()->new BadRequestException("Source file no longer exists."));
            var job=jobs.findById(jobId).orElseThrow(()->new BadRequestException("Job not found."));
            if(ordinals==null||ordinals[0]==null||ordinals[1]==null||!ProductionPageLabels.valid(labels[0],labels[1],ordinals[0],ordinals[1],source==null?job.getPageCount():source.pageCount(),source!=null)
                ||!Objects.equals(request.getAssignedPages(),ordinals[1]-ordinals[0]+1)) throw new BadRequestException("Enter a valid assigned page range within the source file or book total.");
            if(trim(request.getChapterArticleBatch(),200)==null) throw new BadRequestException("Enter Chapter / Article / Book for this linked record.");
        }
        // Validate every affected task before updating any of them. Preserve existing Workwise history.
        List<UUID> affected=group!=null&&commonChanged?taskIds:List.of(taskId);
        for(UUID id:affected) {
            var current=tasks.findById(id).orElseThrow();
            var currentMembers=employees.findByTaskId(id);
            boolean scopeChanged=jobChanged||projectChanged||(id.equals(taskId)&&processChanged)
                ||!Objects.equals(request.getAssignedPages(),current.getAssignedPages())
                ||!normalize(request.getAssignedPagesStr(),request.getAssignedPages()).equals(normalize(current.getAssignedPagesStr(),current.getAssignedPages()))
                ||!Objects.equals(trim(request.getChapterArticleBatch(),200),trim(current.getChapterArticleBatch(),200));
            for(var member:currentMembers) {
                if(member.getUser()==null) throw new BadRequestException("A linked employee no longer exists.");
                UUID userId=member.getUser().getId();
                boolean hasHistory=member.isTransferred()||member.getHandoverRange()!=null||logs.existsByTaskIdAndUserId(id,userId)||member.getCompletedDate()!=null||member.getCompletedPageRange()!=null||(member.getPagesCompleted()!=null&&member.getPagesCompleted()>0);
                boolean employeeChanged=desiredEmployees.stream().noneMatch(e->userId.equals(e.getUserId())&&Objects.equals(e.getAssignedPages(),member.getAssignedPages()));
                if(hasHistory&&(scopeChanged||employeeChanged)) throw new BadRequestException("This change would modify recorded work. Existing task history must be retained.");
                if(id.equals(taskId)&&!Objects.equals(request.getStatus(),current.getStatus())&&logs.existsByTaskIdAndUserIdAndStatusIn(id,userId,List.of("Running","On Break")))
                    throw new BadRequestException("Stop the active timer before changing task status.");
            }
        }
        // Standard update service; preserve assignment IDs and existing job links when unchanged.
        for(UUID id:affected) {
            var current=tasks.findById(id).orElseThrow();
            var currentMembers=employees.findByTaskId(id);
            boolean pageCountChanged=!Objects.equals(current.getAssignedPages(),request.getAssignedPages());
            var update=id.equals(taskId)?request:linkedSharedRequest(current,request);
            // The selected request may have been temporarily stripped of unchanged associations.
            update.setEmployeeAssignments(desiredEmployees);
            boolean memberChanged=linkedEmployeesChanged(currentMembers,update.getEmployeeAssignments());
            if(!memberChanged) update.setEmployeeAssignments(null);
            if(!jobChanged) update.setJobAssignments(null);
            taskService.updateTask(id,update,true,bulkGroupId);
            request.setEmployeeAssignments(desiredEmployees);
            entityManager.flush(); entityManager.clear();
            if(!jobChanged && (group!=null&&commonChanged || pageCountChanged)) for(var link:links.findByTaskId(id)) {
                if(!Objects.equals(link.getAssignedPages(),request.getAssignedPages())) {link.setAssignedPages(request.getAssignedPages());links.save(link);}
            }
        }
        entityManager.flush(); entityManager.clear();
        if(group!=null && allocationChanged) {
            List<UUID> memberIds=new ArrayList<>(), finalProcesses=new ArrayList<>();
            for(UUID id:taskIds) {
                var current=tasks.findById(id).orElseThrow(); finalProcesses.add(current.getProcess().getId());
                for(var member:employees.findByTaskId(id)) {
                    member.setProductionIsbn(row.getIsbn());member.setProductionRemarks(row.getRemarks());employees.save(member);memberIds.add(member.getId());
                }
            }
            employees.flush();
            var orderedProcesses=new ArrayList<>(group.processes());
            if(processChanged) {int index=orderedProcesses.indexOf(oldProcess); if(index>=0) orderedProcesses.set(index,processId);}
            if(new HashSet<>(orderedProcesses).equals(new HashSet<>(finalProcesses))) finalProcesses=orderedProcesses;
            groups.save(recordId,employeeIds,finalProcesses,memberIds);
            groups.setTaskScope(recordId,request.getChapterArticleBatch());
            drafts.updateLinkedTaskAllocation(jobId,recordId,employeeIds.get(0),finalProcesses.get(0),ordinals[0],ordinals[1],labels[0],labels[1]);
            drafts.updateLinkedTaskSchedule(jobId,recordId,request.getAssignedDate(),request.getDueDate(),request.getAssignedBy());
            // Synchronize the editable article label when explicitly changed, not the registered physical source.
            if(chapterChanged) drafts.savePdfName(jobId,recordId,true,normalizePdfName(request.getChapterArticleBatch()));
        }
        // A one-to-one legacy employee replacement is unambiguous; retain the file note.
        if(group==null&&!jobChanged&&previous.size()==1&&employeeIds.size()==1&&row.getEmployeeId()!=null&&!employeeIds.contains(row.getEmployeeId())) {
            drafts.moveWorkNote(jobId,ProductionDraftStore.noteKey(row),"task:"+taskId+":"+employeeIds.get(0));
        }
        entityManager.flush(); entityManager.clear();
        return returnRows?getWorkDetails(jobId):List.of();
    }

    private ProductionWorkDetailResponse linkedEditRow(UUID jobId,UUID recordId,UUID taskId) {
        var row=liveWorkDetails(jobId).stream().filter(r->recordId.equals(r.getAssignmentId())).findFirst()
            .orElseThrow(()->new BadRequestException("Work Details record no longer exists. Reload the details."));
        if(!linkedTaskBelongsTo(row,taskId)) throw new BadRequestException("Task is not linked to this Work Details record.");
        return row;
    }
    private static List<UUID> linkedEditTaskIds(ProductionWorkDetailResponse row,UUID taskId) {
        return row.isGrouped()?row.getLinkedTasks().stream().map(ProductionWorkDetailResponse.LinkedTask::id).distinct().sorted().toList():List.of(taskId);
    }
    static boolean linkedEmployeesChanged(List<TaskEmployeeAssignment> current,List<CreateTaskRequest.EmployeeAssignment> requested) {
        return current.size()!=requested.size()||current.stream().anyMatch(a->a.getUser()==null||requested.stream().noneMatch(e->a.getUser().getId().equals(e.getUserId())&&Objects.equals(a.getAssignedPages(),e.getAssignedPages())));
    }
    private static boolean linkedCommonChanged(Task task,List<TaskEmployeeAssignment> current,CreateTaskRequest r) {
        return linkedEmployeesChanged(current,r.getEmployeeAssignments())||!Objects.equals(task.getAssignedPages(),r.getAssignedPages())
            ||!normalize(task.getAssignedPagesStr(),task.getAssignedPages()).equals(normalize(r.getAssignedPagesStr(),r.getAssignedPages()))
            ||!Objects.equals(task.getTotalPages(),r.getTotalPages())||!Objects.equals(trim(task.getChapterArticleBatch(),200),trim(r.getChapterArticleBatch(),200))
            ||!Objects.equals(task.getAssignedDate(),r.getAssignedDate())||!Objects.equals(task.getDueDate(),r.getDueDate())
            ||!Objects.equals(task.getAssignedBy()==null?null:task.getAssignedBy().getId(),r.getAssignedBy());
    }
    /** Copy only fields shared by this Work Details row; preserve the peer task's identity, status and individual metadata. */
    static CreateTaskRequest linkedSharedRequest(Task peer,CreateTaskRequest r) {
        var update=new CreateTaskRequest();
        update.setTaskTitle(peer.getTaskTitle());update.setDescription(peer.getDescription());update.setComplexity(peer.getComplexity());
        update.setEstimateHours(peer.getEstimateHours());update.setServerPath(peer.getServerPath());update.setStatus(peer.getStatus());
        update.setAssignedPages(r.getAssignedPages());update.setAssignedPagesStr(r.getAssignedPagesStr());update.setTotalPages(r.getTotalPages());
        update.setChapterArticleBatch(r.getChapterArticleBatch());update.setAssignedDate(r.getAssignedDate());update.setDueDate(r.getDueDate());
        update.setAssignedBy(r.getAssignedBy());update.setEmployeeAssignments(r.getEmployeeAssignments());
        return update;
    }

    private ProductionWorkDetailResponse overlayPending(UUID jobId, ProductionWorkDetailResponse row) {
        if (!row.isTaskCreated()) return row;
        var pending=drafts.pending(jobId,row.getAssignmentId());
        if (pending==null) return row;
        var c=pending.change();
        var es=selection(c.employeeIds(),c.employeeId()); var ps=selection(c.processIds(),c.processId());
        UUID creator=c.taskCreatorId();
        var times=drafts.pendingTimes(jobId,row.getAssignmentId());
        return row.toBuilder().pendingTaskChanges(true).pendingTaskStatusOnly(c.statusOnly())
                .pendingTaskConflict(!Objects.equals(pending.baseline(),drafts.snapshot(row)))
                .employeeIds(es).processIds(ps).employeeNames(groups.employeeNames(es)).processNames(groups.processNames(ps))
                .employeeId(es.isEmpty()?null:es.get(0)).processId(ps.isEmpty()?null:ps.get(0))
                .employeeName(null).processName(null).taskCreatorId(creator)
                .taskCreatorName(creator==null?null:groups.employeeNames(List.of(creator)).get(creator))
                .chapterArticleBatch(c.chapterArticleBatch()).isbn(c.isbn()).remarks(c.remarks())
                .draftStartPage(c.startPage()).draftEndPage(c.endPage()).draftStartPageLabel(c.startPageLabel()).draftEndPageLabel(c.endPageLabel()).assignedPagesStr(null)
                .assignedDate(c.assignedDate()).dueDate(c.dueDate()).status(c.status())
                .assignedAt(times==null?row.getAssignedAt():times.assignedAt())
                .completedAt(!"Completed".equals(c.status())?null:times!=null?times.completedAt():"Completed".equals(row.getStatus())?row.getCompletedAt():null).build();
    }

    @Transactional
    public List<ProductionWorkDetailResponse> save(UUID jobId, List<ProductionWorkChange> changes) {
        return persist(jobId,changes,false);
    }

    /** Create a batch atomically and persist the same identity on every generated process task. */
    @Transactional
    public List<ProductionWorkDetailResponse> bulkCreateTasks(UUID jobId,List<ProductionWorkChange> allocations) {
        return bulkCreateTasks(jobId,allocations,null);
    }
    @Transactional
    public List<ProductionWorkDetailResponse> bulkCreateTasks(UUID jobId,List<ProductionWorkChange> allocations,UUID operationId) {
        if(allocations==null||allocations.isEmpty()||allocations.size()>1000) throw new BadRequestException("Select 1 to 1000 records.");
        drafts.lockJob(jobId);
        UUID actor=operationId==null?null:SecurityUtils.getCurrentUserId();
        String digest=operationId==null?null:drafts.bulkRequestDigest(allocations);
        if(operationId!=null&&drafts.bulkOperationRecorded(jobId,operationId,actor,"CREATE",digest))return getWorkDetails(jobId);
        var existing=liveWorkDetails(jobId).stream().collect(java.util.stream.Collectors.toMap(ProductionWorkDetailResponse::getAssignmentId,row->row));
        var selected=new HashSet<UUID>();
        var first=allocations.get(0);
        for(var c:allocations) {
            if(c==null||c.assignmentId()==null||!selected.add(c.assignmentId())||c.taskOptions()==null||c.delete()||c.pdfNameOnly()||c.statusOnly()) throw new BadRequestException("Invalid or duplicate bulk allocation.");
            var row=existing.get(c.assignmentId());
            if(row==null||row.isTaskCreated()) throw new BadRequestException("A selected record already has tasks or no longer exists. Refresh Work Details.");
            if(!Objects.equals(selection(c.employeeIds(),c.employeeId()),selection(first.employeeIds(),first.employeeId()))
                ||!Objects.equals(selection(c.processIds(),c.processId()),selection(first.processIds(),first.processId()))
                ||!Objects.equals(c.assignedDate(),first.assignedDate())||!Objects.equals(c.dueDate(),first.dueDate())
                ||!Objects.equals(c.taskCreatorId(),first.taskCreatorId())||!Objects.equals(c.status(),first.status())||!Objects.equals(c.taskOptions(),first.taskOptions()))
                throw new BadRequestException("All bulk records must use the same task details.");
        }
        var job=jobs.findById(jobId).orElseThrow(()->new BadRequestException("Job not found."));
        var names=drafts.pdfNames(jobId);
        var sourceLinks=drafts.sourceLinks(jobId);
        var sources=drafts.sourceFiles(jobId).stream().collect(java.util.stream.Collectors.toMap(ProductionSourceFile::id,x->x));
        for(var c:allocations) {
            validatePreparedScope(existing.get(c.assignmentId()),c,names.get(c.assignmentId()));
            var opt=c.taskOptions();
            if(opt.estimateHours()!=null&&(opt.estimateHours().signum()<0||opt.estimateHours().compareTo(new java.math.BigDecimal("9999.99"))>0))
                throw new BadRequestException("Estimate hours must be between 0 and 9999.99.");
            var link=sourceLinks.get(c.assignmentId());
            requireTaskReady(job,c,link==null?null:sources.get(link.sourceFileId()));
        }
        persist(jobId,allocations,false,false);
        var result=persist(jobId,allocations,true);
        var published=result.stream().collect(java.util.stream.Collectors.toMap(ProductionWorkDetailResponse::getAssignmentId,r->r));
        UUID groupId=UUID.randomUUID();
        for(var c:allocations) {
            var row=published.get(c.assignmentId());
            if(row==null||!row.isTaskCreated()||row.getLinkedTasks()==null||row.getLinkedTasks().isEmpty())
                throw new BadRequestException("Created tasks could not be verified.");
            for(var linked:row.getLinkedTasks()) {
                var task=tasks.findById(linked.id()).orElseThrow();
                if(task.getBulkTaskGroupId()!=null) throw new BadRequestException("Task already belongs to a bulk group.");
                task.setBulkTaskGroupId(groupId);tasks.save(task);
            }
        }
        entityManager.flush();entityManager.clear();
        drafts.recordBulkOperation(jobId,operationId,actor,"CREATE",digest);
        return getWorkDetails(jobId);
    }

    @Transactional(readOnly=true)
    public Map<String,String> bulkOperationStatus(UUID jobId,UUID operationId) {
        return Map.of("status",drafts.bulkOperationCommitted(jobId,operationId,SecurityUtils.getCurrentUserId())?"COMPLETED":"UNKNOWN");
    }

    /** Allocate a previously prepared row and publish it in the same transaction. */
    @Transactional
    public List<ProductionWorkDetailResponse> createTasksWithAllocation(UUID jobId, UUID recordId, ProductionWorkChange change) {
        if(change==null||change.delete()||change.pdfNameOnly()||!recordId.equals(change.assignmentId()))
            throw new BadRequestException("Invalid task allocation for this Work Details record.");
        drafts.lockJob(jobId);
        jobs.findById(jobId).orElseThrow(()->new BadRequestException("Job not found."));
        var row=liveWorkDetails(jobId).stream().filter(r->recordId.equals(r.getAssignmentId())).findFirst()
                .orElseThrow(()->new BadRequestException("Work Details record no longer exists."));
        if(row.isTaskCreated()) return getWorkDetails(jobId); // retry must never overwrite an already-created task
        validatePreparedScope(row,change,drafts.pdfNames(jobId).get(recordId));
        if(change.taskOptions()!=null) {
            var opt=change.taskOptions();
            if(opt.estimateHours()!=null && (opt.estimateHours().signum()<0||opt.estimateHours().compareTo(new java.math.BigDecimal("9999.99"))>0)) throw new BadRequestException("Estimate hours must be between 0 and 9999.99.");
            requireTaskReadyForRecord(jobs.findById(jobId).orElseThrow(),change,recordId);
            persist(jobId,List.of(change),false);
            return persist(jobId,List.of(change),true);
        }
        persist(jobId,List.of(change),false);
        return createTasks(jobId,recordId);
    }

    private void validatePreparedScope(ProductionWorkDetailResponse row,ProductionWorkChange change,String savedName) {
        if(!Objects.equals(row.getChapterArticleBatch(),change.chapterArticleBatch())
                || !Objects.equals(row.getDraftStartPage(),change.startPage()) || !Objects.equals(row.getDraftEndPage(),change.endPage())
                || !Objects.equals(row.getDraftStartPageLabel(),change.startPageLabel()) || !Objects.equals(row.getDraftEndPageLabel(),change.endPageLabel())
                || !Objects.equals(Objects.toString(row.getIsbn(),""),Objects.toString(change.isbn(),""))
                || !Objects.equals(normalizePdfName(savedName),normalizePdfName(change.pdfName())))
            throw new BadRequestException("Prepared file details changed. Reload Work Details before assigning tasks.");
    }

    @Transactional
    public List<ProductionWorkDetailResponse> createTasks(UUID jobId, UUID recordId) {
        drafts.lockJob(jobId);
        Job job=jobs.findById(jobId).orElseThrow(() -> new BadRequestException("Job not found."));
        var row=liveWorkDetails(jobId).stream().filter(r->recordId.equals(r.getAssignmentId())).findFirst()
                .orElseThrow(()->new BadRequestException("Work Details record no longer exists."));
        var pending=drafts.pending(jobId,recordId);
        if (row.isTaskCreated() && pending==null) return getWorkDetails(jobId); // idempotent retry
        if (row.isGroupConflict() || row.isMultiJob()) throw new BadRequestException("Review the existing tasks before sending this record.");
        ProductionWorkChange c;
        if (pending!=null) {
            c=pending.change();
        } else {
            c=new ProductionWorkChange(recordId,row.getEmployeeId(),row.getProcessId(),row.getChapterArticleBatch(),row.getIsbn(),
                    row.getDraftStartPage(),row.getDraftEndPage(),row.getAssignedDate(),row.getDueDate(),row.getRemarks(),false,true,
                    null,row.getStatus(),false,row.getTaskCreatorId(),true,row.getEmployeeIds(),row.getProcessIds(),row.isGrouped()).withPageLabels(row.getDraftStartPageLabel(),row.getDraftEndPageLabel());
        }
        if (row.isTaskCreated() && row.isTaskUpdateProtected() && !c.statusOnly())
            throw new BadRequestException("Work Details is saved, but linked tasks have work history. Allocation updates must be managed in Tasks.");
        if (!(row.isTaskCreated() && c.statusOnly())) requireTaskReadyForRecord(job,c,recordId);
        return persist(jobId,List.of(c),true);
    }

    @Transactional
    public List<ProductionWorkDetailResponse> discardPending(UUID jobId, UUID recordId) {
        drafts.lockJob(jobId);
        jobs.findById(jobId).orElseThrow(()->new BadRequestException("Job not found."));
        drafts.clearPending(jobId,recordId);
        return getWorkDetails(jobId);
    }

    private void requireTaskReadyForRecord(Job job, ProductionWorkChange c, UUID recordId) {
        var link=drafts.sourceLinks(job.getId()).get(recordId);
        var source=link==null?null:drafts.sourceFiles(job.getId()).stream().filter(f->f.id().equals(link.sourceFileId())).findFirst().orElse(null);
        requireTaskReady(job,c,source);
    }
    static void requireTaskReady(Job job, ProductionWorkChange c) { requireTaskReady(job,c,null); }
    static void requireTaskReady(Job job, ProductionWorkChange c, ProductionSourceFile source) {
        List<String> missing=new ArrayList<>();
        if(trim(c.chapterArticleBatch(),200)==null) missing.add("File Split");
        if(c.startPage()==null || c.endPage()==null) missing.add("Start and End Page");
        if(selection(c.employeeIds(),c.employeeId()).isEmpty()) missing.add("Employee Assigned");
        if(selection(c.processIds(),c.processId()).isEmpty()) missing.add("Process");
        if(c.assignedDate()==null) missing.add("Assign Date");
        if(normalizeStatus(c.status())==null) missing.add("Status");
        if(job.getProject()==null) missing.add("Project");
        if(!missing.isEmpty()) throw new BadRequestException("Complete before creating tasks: "+String.join(", ",missing)+".");
        validateOptionalFields(c,source!=null?source.pageCount():job.getPageCount(),source!=null);
    }

    private List<ProductionWorkDetailResponse> persist(UUID jobId, List<ProductionWorkChange> changes, boolean publish) {
        return persist(jobId,changes,publish,true);
    }
    private List<ProductionWorkDetailResponse> persist(UUID jobId, List<ProductionWorkChange> changes, boolean publish, boolean returnRows) {
        Job job = jobs.findById(jobId).orElseThrow(() -> new BadRequestException("Job not found."));
        if (changes == null || changes.isEmpty() || changes.size() > 1000)
            throw new BadRequestException("Select 1 to 1000 changes to save.");
        drafts.lockJob(jobId);
        // Lock affected tasks in a stable order before inspecting their assignments.
        Set<UUID> ids = new HashSet<>();
        Set<UUID> taskIds = new TreeSet<>();
        for (ProductionWorkChange c : changes) {
            if (c == null || (c.grouped() && (c.assignmentId()==null || !c.draft()))) throw new BadRequestException("Invalid allocation.");
            if (c.assignmentId() != null) {
                if (!ids.add(c.assignmentId())) throw new BadRequestException("Duplicate assignment change.");
                if (c.grouped()) {
                    var g=groups.require(jobId,c.assignmentId());
                    if(publish) for(UUID member:g.members()) taskIds.add(find(member).getTask().getId());
                } else if (c.draft()) {
                    drafts.require(jobId,c.assignmentId());
                    if(groups.isGroup(c.assignmentId()))throw new BadRequestException("Reload the combined Work Details record.");
                }
                else {
                    if(groups.isMember(c.assignmentId()))throw new BadRequestException("Edit the combined Work Details record instead.");
                    if(publish) taskIds.add(find(c.assignmentId()).getTask().getId());
                }
            }
        }
        for (UUID id : taskIds) tasks.lockActiveTask(id).orElseThrow(() -> new BadRequestException("Task no longer available."));
        // Clear pre-lock snapshots so status and membership are read after acquiring locks.
        entityManager.clear();
        job = jobs.findById(jobId).orElseThrow(() -> new BadRequestException("Job not found."));
        Map<UUID,ProductionWorkDetailResponse> current = new HashMap<>();
        liveWorkDetails(jobId).forEach(r->current.put(r.getAssignmentId(),r));
        Map<UUID,String> correlation = new HashMap<>();
        var pdfNames = new HashMap<>(drafts.pdfNames(jobId));
        var sourceLinks=drafts.sourceLinks(jobId);
        Map<UUID,ProductionSourceFile> sourceFiles=new HashMap<>();
        drafts.sourceFiles(jobId).forEach(f->sourceFiles.put(f.id(),f));
        // Recover defaults written by earlier versions, without renaming saved allocations.
        if (!publish) {
            String storedDefault=drafts.defaultPdfName(jobId);
            String cleanDefault=cleanArticleDefault(storedDefault);
            if (!Objects.equals(storedDefault,cleanDefault)) drafts.saveDefaultPdfName(jobId,cleanDefault);
        }
        // Hidden assignments are not visible Work Details records and do not reserve names.
        pdfNames.keySet().retainAll(current.keySet());
        for (ProductionWorkChange input : changes) {
            ProductionWorkChange c=input;
            if (publish && c.assignmentId() != null && !c.draft() && !taskIds.contains(find(c.assignmentId()).getTask().getId()))
                throw new BadRequestException("Assignment changed. Reload work details and try again.");
            var base=current.get(c.assignmentId());
            if(c.assignmentId()!=null && base==null) throw new BadRequestException("Work Details record changed. Reload the details.");
            var oldSource=c.assignmentId()==null?null:sourceLinks.get(c.assignmentId());
            UUID sourceId=c.sourceFileId()!=null?c.sourceFileId():oldSource==null?null:oldSource.sourceFileId();
            boolean imported=c.importedFile()!=null?c.importedFile():oldSource!=null&&oldSource.importedFile();
            if(oldSource!=null && !Objects.equals(oldSource.sourceFileId(),sourceId)) throw new BadRequestException("A saved split cannot change its source PDF.");
            var source=sourceId==null?null:sourceFiles.get(sourceId);
            if(sourceId!=null && source==null) throw new BadRequestException("Source file does not belong to this book.");
            if(source!=null&&!c.delete()) {
                if(publish && !validSourceSplit(c.chapterArticleBatch())) throw new BadRequestException("Select a valid File Split before creating tasks.");
                if(!publish && c.chapterArticleBatch()!=null && !c.chapterArticleBatch().isBlank() && !validPreparationSplit(c.chapterArticleBatch())) throw new BadRequestException("Select a valid File Split.");
                if(!c.pdfNameOnly()&&!c.statusOnly()) validateOptionalFields(c,source.pageCount(),true);
            }
            if(source==null&&!c.delete()&&!c.pdfNameOnly()&&!c.statusOnly()) validateOptionalFields(c,job.getPageCount());
            UUID savedId;
            var previous=base==null?null:overlayPending(jobId,base);
            String previousSplit=previous==null?null:previous.getChapterArticleBatch();
            if(!publish && !c.delete() && !Objects.equals(previousSplit,c.chapterArticleBatch())) {
                String split=c.chapterArticleBatch();
                var parsed=ARTICLE_SPLIT.matcher(Objects.toString(split, ""));
                if(parsed.matches()) {
                    String category=parsed.group(1), code=Objects.toString(parsed.group(2), "").replaceFirst("[0-9]+$", "");
                    // Bare FM is the built-in category, independent of the historical catalogue entry.
                    if(drafts.inactivePrefix(category)) throw new BadRequestException("This split prefix is inactive or unknown. Reload Work Details and select an active prefix.");
                    if(!code.isEmpty() && drafts.inactiveSuffix(category,code))
                        throw new BadRequestException("This split suffix is inactive. Reload Work Details and select an active suffix.");
                }
            }

            // A filename-only edit must not create or update a task, or replace pending allocation edits.
            if (!publish && !c.delete() && c.pdfNameOnly() && (source==null || oldSource!=null)) {
                if (base==null || c.pdfName()==null)
                    throw new BadRequestException("Select a saved allocation to edit its File/Article name.");
                String name=source==null?canonicalArticleName(c.pdfName(),c.chapterArticleBatch()):normalizePdfName(c.pdfName());
                if(source==null) validateArticleName(c.chapterArticleBatch(),name,base.getAssignmentId(),pdfNames);
                else validateSourceName(name,base.getAssignmentId(),pdfNames);
                drafts.savePdfName(jobId,base.getAssignmentId(),base.isDraft(),name);
                String nextDefault=cleanArticleDefault(articleBase(name,c.chapterArticleBatch()));
                if(source==null&&!Objects.equals(nextDefault,cleanArticleDefault(articleBase(pdfNames.get(base.getAssignmentId()),previousSplit)))) drafts.saveDefaultPdfName(jobId,nextDefault);
                pdfNames.put(base.getAssignmentId(),name);
                if(c.clientKey()!=null) correlation.put(base.getAssignmentId(),c.clientKey());
                continue;
            }
            String pdfName = c.pdfName()==null ? (c.assignmentId()==null?null:pdfNames.get(c.assignmentId())) : normalizePdfName(c.pdfName());
            if(!publish && !c.delete() && c.pdfName()!=null
                    && (base==null || !Objects.equals(pdfName,pdfNames.get(c.assignmentId())) || !Objects.equals(c.chapterArticleBatch(),previousSplit))) {
                pdfName=source==null?canonicalArticleName(pdfName,c.chapterArticleBatch()):normalizePdfName(pdfName);
                if(source==null) validateArticleName(c.chapterArticleBatch(),pdfName,c.assignmentId(),pdfNames);
                else validateSourceName(pdfName,c.assignmentId(),pdfNames);
            }
            if (publish) {
                if(!c.statusOnly()&&!c.delete()) taskScope(pdfName,c.chapterArticleBatch());
                if(source!=null && pdfName==null) throw new BadRequestException("Enter File/Article before creating tasks.");
                // Filename is saved separately from allocation changes; use the current saved value at dispatch.
                c = new ProductionWorkChange(c.assignmentId(),c.employeeId(),c.processId(),c.chapterArticleBatch(),c.isbn(),c.startPage(),c.endPage(),c.assignedDate(),c.dueDate(),c.remarks(),c.delete(),c.draft(),c.clientKey(),c.status(),c.statusOnly(),c.taskCreatorId(),c.taskCreatorSpecified(),c.employeeIds(),c.processIds(),c.grouped(),pdfName,false,sourceId,imported,c.startPageLabel(),c.endPageLabel(),base!=null&&!base.isTaskCreated()?c.taskOptions():null);
                if(base!=null && base.isTaskCreated()) {
                    var pending=drafts.pending(jobId,c.assignmentId());
                    if(pending==null) continue;
                    if(!Objects.equals(pending.baseline(),drafts.snapshot(base))) throw new BadRequestException("Linked tasks changed. Discard the saved task changes and review the current allocation.");
                    drafts.clearPending(jobId,c.assignmentId());
                }
                // Even a single selection is materialized as a group, retaining its visible record ID.
                savedId = c.grouped() || wantsGroup(c) || (base!=null && !base.isTaskCreated()) ? applyGroup(job,c,taskIds) : apply(job,c);
            } else if(c.delete()) {
                removeLocal(jobId,base);
                drafts.deleteSourceLink(jobId,c.assignmentId());
                pdfNames.remove(c.assignmentId());
                savedId = null;
            } else {
                savedId = storeOnly(job,c,base);
            }
            if (savedId != null) {
                if(base!=null&&!savedId.equals(base.getAssignmentId())) {
                    boolean targetDraft=publish ? c.grouped() || wantsGroup(c) || !base.isTaskCreated() : base.isDraft();
                    if(targetDraft) drafts.moveWorkNote(jobId,ProductionDraftStore.noteKey(base),"record:"+savedId);
                    drafts.moveDisplayOrder(jobId,base.getAssignmentId(),savedId);
                }
                // On ordinary Save/Save All the effective local status is authoritative.
                // Publishing already-saved changes transfers their timestamps rather than resetting them.
                if(!c.pdfNameOnly()) {
                    var times=nextWorkTimes(previous,c.assignedDate(),c.status(),OffsetDateTime.now(java.time.ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.MICROS));
                    boolean staged=!publish && base!=null && base.isTaskCreated();
                    drafts.saveWorkTimes(jobId,savedId,staged,times);
                    if(publish && c.assignmentId()!=null && !savedId.equals(c.assignmentId())) {
                        drafts.deleteWorkTimes(jobId,c.assignmentId(),false);
                        drafts.deleteWorkTimes(jobId,c.assignmentId(),true);
                    }
                }
                if(source!=null) {
                    drafts.saveSourceLink(jobId,savedId,source.id(),imported);
                    if(c.assignmentId()!=null&&!savedId.equals(c.assignmentId())) drafts.deleteSourceLink(jobId,c.assignmentId());
                }
                // Publishing a legacy allocation can produce a new record ID. Preserve its filename.
                if (c.pdfName()!=null || (pdfName!=null && !Objects.equals(savedId,c.assignmentId()))) {
                    boolean targetDraft = publish ? c.grouped() || wantsGroup(c) || (base!=null && !base.isTaskCreated()) : base==null || base.isDraft();
                    drafts.savePdfName(jobId,savedId,targetDraft,pdfName);
                    String nextDefault=cleanArticleDefault(articleBase(pdfName,c.chapterArticleBatch()));
                    if (source==null && !publish && c.pdfName()!=null && (base==null ? nextDefault!=null : !Objects.equals(nextDefault,cleanArticleDefault(articleBase(pdfNames.get(c.assignmentId()),previousSplit)))))
                        drafts.saveDefaultPdfName(jobId,nextDefault);
                    pdfNames.put(savedId,pdfName);
                }
                if (c.clientKey() != null) correlation.put(savedId, c.clientKey());
            }
        }
        User actor = users.findById(SecurityUtils.getCurrentUserId()).orElse(null);
        if (actor != null) activityLogService.log(actor, "UPDATE", "job", job.getId(), job.getJobIdCode(), null);
        entityManager.flush();
        entityManager.clear();
        if(!returnRows)return List.of();
        List<ProductionWorkDetailResponse> result = getWorkDetails(jobId);
        result.forEach(r -> r.setClientKey(correlation.get(r.getAssignmentId())));
        return result;
    }

    static ProductionDraftStore.WorkTimes nextWorkTimes(ProductionWorkDetailResponse previous, LocalDate assignedDate,
            String status, OffsetDateTime now) {
        OffsetDateTime assigned=previous==null?null:previous.getAssignedAt();
        // A date already present on a historical draft is not evidence of a precise time.
        if(assigned==null && assignedDate!=null && (previous==null || previous.getAssignedDate()==null)) assigned=now;
        String nextStatus=Objects.toString(status, "").trim();
        boolean finished="Completed".equalsIgnoreCase(nextStatus) || "FINISH".equalsIgnoreCase(nextStatus);
        OffsetDateTime completed=finished?(previous!=null && "Completed".equals(previous.getStatus())?previous.getCompletedAt():now):null;
        return new ProductionDraftStore.WorkTimes(assigned,completed);
    }

    /** Removal is scoped to this book's Production view, never the executable task. */
    void removeLocal(UUID jobId, ProductionWorkDetailResponse base) {
        if(base==null) throw new BadRequestException("Select a saved Work Details record.");
        if(base.isHandoverProtected()) throw new BadRequestException("A record with handover history cannot be removed from Work Details.");
        UUID id=base.getAssignmentId();
        drafts.removeDisplayOrder(jobId,id);
        drafts.deleteWorkNote(jobId,ProductionDraftStore.noteKey(base));
        drafts.clearPending(jobId,id);
        drafts.deleteWorkTimes(jobId,id,false);
        if(base.isGrouped()) {
            for(UUID member:groups.require(jobId,id).members()) {
                drafts.hideAssignment(jobId,member);
                drafts.clearPending(jobId,member);
            }
        } else if(!base.isDraft()) {
            drafts.hideAssignment(jobId,id);
        }
        if(base.isDraft()) drafts.delete(jobId,id); // cascades group metadata only
    }

    static String normalizePdfName(String value) {
        if(value==null) return null;
        String name=value.strip().replaceFirst("(?i)(?:\\.pdf)+$", "").strip();
        if(name.length()>255) throw new BadRequestException("File/Article must be 255 characters or fewer.");
        return name.isEmpty()?null:name;
    }

    private static final java.util.regex.Pattern ARTICLE_SPLIT = java.util.regex.Pattern.compile(
            "^([A-Z]{1,12})(?:-([a-z]{1,30}(?:[1-9]\\d*)?|[2-9]|[1-9]\\d+))?$");

    private static final java.util.regex.Pattern ARTICLE_PREFIX = java.util.regex.Pattern.compile("(?i)^(FM|BDM|BKM)_(.*)$");

    /** Recover old full/nested defaults, preserving suffix-like text in an unprefixed base. */
    static String cleanArticleDefault(String value) {
        String name=normalizePdfName(value);
        while(name!=null) {
            var m=ARTICLE_PREFIX.matcher(name);
            if(!m.matches()) break;
            String suffix="FM".equalsIgnoreCase(m.group(1))
                ? "(?i)-(?:(?:copy|toc|ack|forw|dedi)(?:-?[1-9]\\d*)?|[2-9]|[1-9]\\d+)$"
                : "(?i)-(?:(?:ch|chap|part|ref|app|index|con)(?:-?[1-9]\\d*)?|[2-9]|[1-9]\\d+)$";
            name=normalizePdfName(m.group(2).replaceFirst(suffix,""));
        }
        return name;
    }

    /** Exact labels disambiguate suffix-like text in the original filename. */
    static String articleBase(String name, String split) {
        name=normalizePdfName(name);
        if(name==null || split==null) return name;
        var m=ARTICLE_SPLIT.matcher(split.strip());
        if(!m.matches()) return name;
        String head=m.group(1)+"_", tail=m.group(2)==null?"":"-"+m.group(2);
        String formatted=m.group(2)==null?"":"-"+displaySuffix(m.group(2));
        for(String candidate : new String[]{formatted,tail}) {
            if(name.startsWith(head) && name.length()>=head.length()+candidate.length() && name.regionMatches(true,name.length()-candidate.length(),candidate,0,candidate.length())) {
                name=name.substring(head.length(),name.length()-candidate.length());
                break;
            }
        }
        return cleanArticleDefault(name);
    }

    private static String displaySuffix(String suffix) {
        return suffix.replaceFirst("^([a-z]+)([0-9]+)$", "$1-$2").toUpperCase(Locale.ROOT);
    }

    /** New or explicitly edited names are canonicalized; legacy labels stay unchanged. */
    static String canonicalArticleName(String name,String split) {
        name=normalizePdfName(name);
        if(name==null || split==null) return name;
        var m=ARTICLE_SPLIT.matcher(split.strip());
        if(!m.matches()) return name;
        String base=articleBase(name,split);
        return base==null?null:normalizePdfName(m.group(1)+"_"+base+(m.group(2)==null?"":"-"+displaySuffix(m.group(2))));
    }

    static boolean generatedArticle(String name,String split) {
        return name!=null && !Objects.equals(normalizePdfName(name),articleBase(name,split));
    }

    // Prefix-only and suffix-qualified classifications are both valid for preparation and publication.
    static boolean validPreparationSplit(String split) {
        return split!=null && ARTICLE_SPLIT.matcher(split.strip()).matches();
    }

    static boolean validSourceSplit(String split) {
        return validPreparationSplit(split);
    }

    static void validateSourceName(String name,UUID self,Map<UUID,String> names) {
        if(name!=null&&names.entrySet().stream().anyMatch(e->!Objects.equals(e.getKey(),self)&&name.equalsIgnoreCase(e.getValue())))
            throw new BadRequestException("File/Article already exists in this book: "+name);
    }

    /** Called under the book's existing transaction lock; a second browser cannot save a duplicate. */
    static void validateArticleName(String split,String name,UUID self,Map<UUID,String> names) {
        if(!generatedArticle(name,split)) return;
        if(names.entrySet().stream().anyMatch(e->!Objects.equals(e.getKey(),self) && name.equalsIgnoreCase(e.getValue())))
            throw new BadRequestException("File/Article already exists in this book: "+name+". Reload and choose another split.");
    }

    /** Save planning data only. No task or employee assignment is created or updated here. */
    private UUID storeOnly(Job job, ProductionWorkChange c, ProductionWorkDetailResponse base) {
        UUID jobId=job.getId();
        List<UUID> es=selection(c.employeeIds(),c.employeeId()), ps=selection(c.processIds(),c.processId());
        if(es.size()>200||ps.size()>200||(long)es.size()*ps.size()>200) throw new BadRequestException("Select at most 200 employee/process combinations per split.");
        String chapter=trim(c.chapterArticleBatch(),200),isbn=trim(c.isbn(),100),remarks=trim(c.remarks(),2000),status=base!=null && base.isTaskCreated() && "Mixed".equals(c.status()) ? "Mixed" : normalizeStatus(c.status());
        for(UUID e:es) if(!users.findById(e).map(u->Boolean.TRUE.equals(u.getIsActive()) || (base!=null && selection(base.getEmployeeIds(),base.getEmployeeId()).contains(e))).orElse(false)) throw new BadRequestException("Select active employees.");
        for(UUID p:ps) if(!processes.findById(p).map(x->Boolean.TRUE.equals(x.getIsActive()) || (base!=null && selection(base.getProcessIds(),base.getProcessId()).contains(p))).orElse(false)) throw new BadRequestException("Select active processes.");
        UUID creator=Boolean.TRUE.equals(c.taskCreatorSpecified())?c.taskCreatorId():base!=null?base.getTaskCreatorId():null;
        if(creator!=null&&!users.findById(creator).map(u->Boolean.TRUE.equals(u.getIsActive())||(base!=null&&Objects.equals(creator,base.getTaskCreatorId()))).orElse(false)) throw new BadRequestException("Select an active task creator.");
        if(base!=null && base.isTaskCreated()) {
            if(base.isHandoverProtected()) throw new BadRequestException("Handover allocation and status follow recorded task completion.");
            var pending=drafts.pending(jobId,base.getAssignmentId());
            // Even if tasks changed after the original edit, local planning can be saved.
            // Keep the original baseline; publishing still detects stale or protected tasks.
            boolean statusOnly=c.statusOnly()&&(pending==null||pending.change().statusOnly());
            var planned=new ProductionWorkChange(base.getAssignmentId(),es.isEmpty()?null:es.get(0),ps.isEmpty()?null:ps.get(0),chapter,isbn,c.startPage(),c.endPage(),c.assignedDate(),c.dueDate(),remarks,false,base.isDraft(),c.clientKey(),status,statusOnly,creator,true,es,ps,base.isGrouped()).withPageLabels(c.startPageLabel(),c.endPageLabel());
            drafts.savePending(jobId,base.getAssignmentId(),planned,pending==null?drafts.snapshot(base):pending.baseline());
            return base.getAssignmentId();
        }
        var meta=child(c,null,es.isEmpty()?null:es.get(0),ps.isEmpty()?null:ps.get(0),false,false);
        UUID id=drafts.save(jobId,base==null?null:base.getAssignmentId(),meta,chapter,isbn,remarks,status,creator);
        groups.save(id,es,ps,List.of());
        return id;
    }

    static boolean wantsGroup(ProductionWorkChange c) {
        return (c.employeeIds()!=null && c.employeeIds().size()>1) || (c.processIds()!=null && c.processIds().size()>1);
    }
    static List<UUID> selection(List<UUID> ids,UUID fallback) {
        if(ids==null)return fallback==null?List.of():List.of(fallback);
        if(ids.stream().anyMatch(Objects::isNull))throw new BadRequestException("Invalid employee or process selection.");
        return List.copyOf(new LinkedHashSet<>(ids));
    }
    private ProductionWorkChange child(ProductionWorkChange c,UUID id,UUID employee,UUID process,boolean delete,boolean statusOnly) {
        return new ProductionWorkChange(id,employee,process,c.chapterArticleBatch(),c.isbn(),c.startPage(),c.endPage(),c.assignedDate(),c.dueDate(),c.remarks(),delete,false,null,c.status(),statusOnly,c.taskCreatorId(),c.taskCreatorSpecified()).withPageLabels(c.startPageLabel(),c.endPageLabel());
    }
    private UUID applyGroup(Job job,ProductionWorkChange c,Set<UUID> lockedTasks) {
        UUID jobId=job.getId();
        var existing=c.grouped()?groups.require(jobId,c.assignmentId()):null;
        List<UUID> oldIds=existing!=null?existing.members():c.assignmentId()!=null&&!c.draft()?List.of(c.assignmentId()):List.of();
        Map<String,UUID> oldPairs=new LinkedHashMap<>();
        for(UUID id:oldIds) {
            var a=find(id);
            if(!lockedTasks.contains(a.getTask().getId()))throw new BadRequestException("Assignment changed. Reload work details.");
            var jobLinks=links.findByTaskId(a.getTask().getId());
            if(jobLinks.size()!=1 || jobLinks.get(0).getJob()==null || !jobId.equals(jobLinks.get(0).getJob().getId()))
                throw new BadRequestException("Multi-job or unrelated tasks must be managed in Tasks.");
            if(a.getUser()==null||a.getTask().getProcess()==null)throw new BadRequestException("Assignment employee or process is missing.");
            if(oldPairs.put(ProductionGroupStore.pair(a.getUser().getId(),a.getTask().getProcess().getId()),id)!=null)throw new BadRequestException("Duplicate linked allocation. Review Tasks.");
        }
        if(existing!=null) {
            if(oldIds.isEmpty()) {
                if(existing.materialized()||existing.scopeConflict())throw new BadRequestException("This split has conflicting published allocation data. Reload and review the linked tasks.");
            } else {
                var d=drafts.list(jobId).stream().filter(r->r.getAssignmentId().equals(existing.id())).findFirst().orElseThrow();
                var members=jobService.getProductionWorkDetails(jobId).stream().filter(r->oldIds.contains(r.getAssignmentId())).toList();
                if(groups.conflictWithHistory(d,existing,members))throw new BadRequestException("This split has changed in Tasks. Its combined allocation is protected; reload and review the linked tasks.");
            }
        }
        boolean protectedGroup=oldIds.stream().map(this::find).anyMatch(a->!"Pending".equalsIgnoreCase(a.getStatus()) || (a.getPagesCompleted()!=null&&a.getPagesCompleted()>0) || logs.existsByTaskIdAndUserId(a.getTask().getId(),a.getUser().getId()));
        if(protectedGroup&&(c.delete()||!c.statusOnly()||existing==null))throw new BadRequestException("Combined allocation has work history. Only status can be changed.");
        if(c.delete()) {
            for(UUID id:oldIds)apply(job,child(c,id,null,null,true,false));
            if(existing!=null)drafts.delete(jobId,existing.id());
            return null;
        }
        List<UUID> es=selection(c.employeeIds(),c.employeeId()), ps=selection(c.processIds(),c.processId());
        if(es.size()>200||ps.size()>200||(long)es.size()*ps.size()>200)throw new BadRequestException("Select at most 200 employee/process combinations per split.");
        String chapter=trim(c.chapterArticleBatch(),200),isbn=trim(c.isbn(),100),remarks=trim(c.remarks(),2000),status=normalizeStatus(c.status());
        if(c.statusOnly() && existing!=null && !oldIds.isEmpty()) {
            if(status==null||!es.equals(existing.employees())||!ps.equals(existing.processes()))throw new BadRequestException("Invalid grouped status change.");
            for(UUID id:oldIds)apply(job,child(c,id,null,null,false,true));
            return existing.id(); // status is derived live from member tasks.
        }
        for(UUID e:es)if(!users.findById(e).map(u->Boolean.TRUE.equals(u.getIsActive())).orElse(false))throw new BadRequestException("Select active employees.");
        for(UUID p:ps)if(!processes.findById(p).map(x->Boolean.TRUE.equals(x.getIsActive())).orElse(false))throw new BadRequestException("Select active processes.");
        UUID creator=c.taskCreatorId();
        if(creator!=null&&!users.findById(creator).map(u->Boolean.TRUE.equals(u.getIsActive()) || (existing!=null && Objects.equals(creator,drafts.creatorId(jobId,existing.id())))).orElse(false))throw new BadRequestException("Select an active task creator.");
        boolean complete=!es.isEmpty()&&!ps.isEmpty()&&chapter!=null&&c.assignedDate()!=null&&c.startPage()!=null&&c.endPage()!=null&&status!=null&&job.getProject()!=null;
        Set<String> desired=new HashSet<>();
        if(complete)for(UUID e:es)for(UUID p:ps)desired.add(ProductionGroupStore.pair(e,p));
        for(var entry:oldPairs.entrySet())if(!desired.contains(entry.getKey()))apply(job,child(c,entry.getValue(),null,null,true,false));
        List<UUID> members=new ArrayList<>();
        if(complete) {
            // Match Add Task: a single task/job link per process, with one assignment per employee.
            // Old unstarted groups may contain one task per pair. Reuse a task owned by this split
            // and move its retained assignment IDs rather than deleting/recreating them.
            Set<UUID> owned = new HashSet<>(oldIds);
            for(UUID p:ps) members.addAll(reconcileProcess(job,c,p,es,oldPairs,owned,chapter,isbn,remarks,status,creator));
        }
        UUID parent=existing!=null?existing.id():c.draft()?c.assignmentId():null;
        var meta=child(c,null,es.isEmpty()?null:es.get(0),ps.isEmpty()?null:ps.get(0),false,false);
        parent=drafts.save(jobId,parent,meta,chapter,isbn,remarks,status,creator);
        groups.save(parent,es,ps,members);
        if (!members.isEmpty()) groups.setTaskScope(parent,taskScope(c.pdfName(),chapter));
        return parent;
    }

    /** Only called for complete allocations after locks, ownership and history checks. */
    private List<UUID> reconcileProcess(Job job, ProductionWorkChange c, UUID processId,
            List<UUID> selectedEmployees, Map<String,UUID> oldPairs, Set<UUID> owned,
            String chapter, String isbn, String remarks, String status, UUID creatorId) {
        Map<UUID,TaskEmployeeAssignment> retained = new LinkedHashMap<>();
        Map<UUID,Task> sources = new TreeMap<>();
        for(UUID employeeId:selectedEmployees) {
            UUID id=oldPairs.get(ProductionGroupStore.pair(employeeId,processId));
            if(id!=null) {
                TaskEmployeeAssignment a=find(id);
                retained.put(employeeId,a);
                sources.put(a.getTask().getId(),a.getTask());
            }
        }
        // Never change a shared task that also belongs to another visible allocation.
        Task target=sources.values().stream().filter(t -> employees.findByTaskId(t.getId()).stream()
                .allMatch(a -> owned.contains(a.getId()))).findFirst().orElse(null);
        boolean create=target==null;
        Process process=processes.findById(processId).orElseThrow();
        User creator=creatorId==null?null:users.findById(creatorId).orElseThrow();
        int count=c.endPage()-c.startPage()+1;
        if(create) {
            Task template=sources.values().stream().findFirst().orElse(null);
            target=createThroughTaskManagement(job,c,process,creator,chapter,taskScope(c.pdfName(),chapter),template);
        } else {
            target.setAssignedDate(c.assignedDate()); target.setDueDate(c.dueDate());
            target.setAssignedBy(creator); target.setChapterArticleBatch(taskScope(c.pdfName(),chapter));
            target.setAssignedPages(count); target.setAssignedPagesStr(c.pageRange());
            target.setTotalPages(count);
            if(c.sourceFileId()!=null||generatedArticle(c.pdfName(),chapter)) target.setDescription(taskDescription(c.pdfName(),chapter,c.sourceFileId()!=null));
            if(target.getEstimateHours()==null)target.setEstimateHours(java.math.BigDecimal.ZERO);
            target=tasks.save(target);
            TaskJobAssignment link=links.findByTaskId(target.getId()).get(0);
            link.setAssignedPages(count); links.save(link);
        }
        List<UUID> members=new ArrayList<>();
        for(UUID employeeId:selectedEmployees) {
            TaskEmployeeAssignment a=retained.get(employeeId);
            boolean newRecipient = a == null;
            if(a==null) {
                a=taskService.newPendingAssignment(target,users.findById(employeeId).orElseThrow(),count);
            } else if(!a.getTask().getId().equals(target.getId())) {
                // The conflict check may have initialized the inverse collection. Keep it consistent
                // so cascading a save cannot accidentally restore the former task association.
                a.getTask().getEmployeeAssignments().remove(a);
                a.setTask(target);
            }
            a.setAssignedPages(count); a.setProductionIsbn(isbn); a.setProductionRemarks(remarks);
            a.setUpdatedAt(OffsetDateTime.now());
            a=employees.saveAndFlush(a);
            target.getEmployeeAssignments().add(a);
            applyStatus(target,a,status);
            if (newRecipient) taskService.notifyNewAssignment(a, job.getJobIdCode());
            members.add(a.getId());
        }
        for(Task source:sources.values()) {
            if(source.getId().equals(target.getId()))continue;
            retireIfEmpty(source);
        }
        // Also recalculate when a pending employee was added to a reused task.
        sync(target);
        return members;
    }

    /** Map the split to the original Add Task request. The common routine creates the task
     * and its job link. Employee membership is reconciled separately to retain existing IDs. */
    // The published task scope is separate from the planning row's File Split.
    static String taskScope(String pdfName, String chapter) {
        String name=normalizePdfName(pdfName);
        if(name!=null && name.length()>200) throw new BadRequestException("File/Article must be 200 characters or fewer to create a task.");
        return name==null?trim(chapter,200):name;
    }

    static String taskDescription(String pdfName, String chapter) {
        String name=normalizePdfName(pdfName);
        String split=trim(chapter,200);
        return name==null ? split : split==null || generatedArticle(name,split) ? name : name+"_"+split;
    }

    static String taskDescription(String pdfName,String chapter,boolean sourceLinked) {
        String name=normalizePdfName(pdfName);
        return sourceLinked&&name!=null?name:taskDescription(pdfName,chapter);
    }

    private Task createThroughTaskManagement(Job job, ProductionWorkChange c, Process process,
                                              User creator, String chapter, String scope, Task template) {
        int count=c.endPage()-c.startPage()+1;
        CreateTaskRequest request=new CreateTaskRequest();
        request.setProjectId(job.getProject().getId());
        request.setProcessIds(List.of(process.getId()));
        request.setAssignedBy(creator==null?null:creator.getId());
        request.setAssignedDate(c.assignedDate());
        request.setDueDate(c.dueDate());
        request.setChapterArticleBatch(scope);
        request.setAssignedPages(count);
        request.setAssignedPagesStr(c.pageRange());
        request.setTotalPages(count);
        request.setStatus("PENDING");
        request.setDescription(taskDescription(c.pdfName(),chapter,c.sourceFileId()!=null));
        if(c.taskOptions()!=null){
            var opt=c.taskOptions();
            request.setTaskTitle(trim(opt.title(),300));
            String description=trim(opt.description(),2000);
            // Preserve the file identity even when the user adds custom instructions.
            String fileDescription=request.getDescription();
            if(description!=null && fileDescription!=null && !description.contains(fileDescription))description=trim(fileDescription+"\n"+description,2000);
            if(description!=null)request.setDescription(description);
            request.setEstimateHours(opt.estimateHours());request.setServerPath(trim(opt.serverPath(),1000));request.setComplexity(trim(opt.complexity(),30));
        } else if(template==null)request.setComplexity(job.getComplexity());
        if(template!=null) {
            request.setComplexity(template.getComplexity());
            request.setServerPath(template.getServerPath());
            request.setEstimateHours(template.getEstimateHours());
        }
        CreateTaskRequest.JobAssignment link=new CreateTaskRequest.JobAssignment();
        link.setJobId(job.getId()); link.setAssignedPages(count);
        request.setJobAssignments(List.of(link));
        return taskService.createTaskRecord(request,job.getProject(),process,creator,"PENDING");
    }

    private final jakarta.persistence.EntityManager entityManager;
    private final TaskService taskService;

    private TaskEmployeeAssignment find(UUID id) {
        return employees.findById(id).orElseThrow(() -> new BadRequestException("Assignment no longer exists. Reload the details."));
    }

    private UUID apply(Job job, ProductionWorkChange c) {
        String remarks = trim(c.remarks(), 2000);
        TaskEmployeeAssignment a = c.assignmentId() == null || c.draft() ? null : find(c.assignmentId());
        Task old = a == null ? null : a.getTask();
        List<TaskJobAssignment> jobLinks = old == null ? List.of() : links.findByTaskId(old.getId());
        if (old != null && jobLinks.stream().noneMatch(l -> l.getJob() != null && job.getId().equals(l.getJob().getId())))
            throw new BadRequestException("Assignment does not belong to this job.");
        if (a != null && a.getUser() == null) throw new BadRequestException("Assignment employee is missing.");
        if (jobLinks.size() > 1) throw new BadRequestException("Multi-job tasks must be managed in Tasks.");
        boolean hasHistory = a != null && (!"Pending".equalsIgnoreCase(a.getStatus())
                || (a.getPagesCompleted() != null && a.getPagesCompleted() > 0)
                || logs.existsByTaskIdAndUserId(old.getId(), a.getUser().getId()));
        if (c.delete()) {
            if (c.draft()) { drafts.delete(job.getId(),c.assignmentId()); return null; }
            if (a == null || hasHistory) throw new BadRequestException("An assignment with work history cannot be removed.");
            detach(old, a);
            return null;
        }
        String status = c.status() == null && a != null ? a.getStatus() : normalizeStatus(c.status());
        if (c.statusOnly() && a != null && status != null) {
            applyStatus(old,a,status);
            return a.getId();
        }
        LocalDate assignedDate = c.assignedDate();
        String chapter = trim(c.chapterArticleBatch(), 200);
        String isbn = c.isbn() == null && a != null ? a.getProductionIsbn() : trim(c.isbn(), 100);
        Process process = c.processId() == null ? null : processes.findById(c.processId()).orElse(null);
        if (c.processId()!=null && (process == null || !Boolean.TRUE.equals(process.getIsActive()))) throw new BadRequestException("Select an active process.");
        User user = c.employeeId() == null ? null : users.findById(c.employeeId()).orElse(null);
        if (c.employeeId()!=null && (user == null || !Boolean.TRUE.equals(user.getIsActive()))) throw new BadRequestException("Select an active employee.");
        UUID existingCreator = old != null && old.getAssignedBy() != null ? old.getAssignedBy().getId() : c.draft() ? drafts.creatorId(job.getId(),c.assignmentId()) : null;
        UUID creatorId = Boolean.TRUE.equals(c.taskCreatorSpecified()) ? c.taskCreatorId() : old != null || c.draft() ? existingCreator : SecurityUtils.getCurrentUserId();
        User creator = creatorId == null ? null : users.findById(creatorId).orElse(null);
        if (creatorId != null && (creator == null || (!Objects.equals(existingCreator,creatorId) && !Boolean.TRUE.equals(creator.getIsActive())))) throw new BadRequestException("Select an active task creator.");
        boolean complete = chapter != null && process != null && user != null && assignedDate != null
                && c.startPage()!=null && c.endPage()!=null && status!=null && job.getProject()!=null;
        if (!complete) {
            if (hasHistory) throw new BadRequestException("Existing work history is protected; required allocation fields cannot be cleared after work starts.");
            UUID draftId = c.draft() ? c.assignmentId() : a == null ? null : a.getId();
            if (a != null) detach(old,a);
            return drafts.save(job.getId(),draftId,c,chapter,isbn,remarks,status,creatorId);
        }
        String range = c.pageRange();
        String scope=taskScope(c.pdfName(),chapter);
        boolean unchanged = old != null && Objects.equals(a.getUser().getId(), c.employeeId())
                && Objects.equals(existingCreator, creatorId)
                && Objects.equals(old.getAssignedDate(), assignedDate)
                && Objects.equals(old.getProcess().getId(), c.processId())
                && Objects.equals(normalize(old.getAssignedPagesStr(),job.getPageCount()), normalize(range,job.getPageCount()))
                && Objects.equals(old.getChapterArticleBatch(), scope)
                && Objects.equals(old.getDueDate(), c.dueDate());
        if (unchanged) {
            if (hasHistory && !Objects.equals(a.getProductionIsbn(), isbn)) throw new BadRequestException("ISBN is locked after work starts.");
            a.setProductionIsbn(isbn); a.setProductionRemarks(remarks);
            applyStatus(old,a,status);
            return a.getId();
        }
        if (hasHistory) throw new BadRequestException("Employee, process, dates and allocation are locked after work starts.");
        int count = c.endPage() - c.startPage() + 1;
        boolean shared = old != null && employees.findByTaskId(old.getId()).size() > 1;
        Task target = old;
        if (old == null || shared) {
            target = createThroughTaskManagement(job,c,process,creator,chapter,scope,old);
            if (shared) { // Preserve the assignment UUID; only unstarted work can move.
                old.getEmployeeAssignments().remove(a);
                a.setTask(target);
            } else {
                a = taskService.newPendingAssignment(target,user,count);
            }
        } else {
            if (!Objects.equals(old.getProcess().getId(), process.getId()))
                target.setTaskTitle(job.getJobIdCode() + " - " + process.getName());
            if (Set.of("FINISH", "WIP", "Completed").contains(target.getStatus())) target.setStatus("PENDING");
            if (target.getEstimateHours() == null) target.setEstimateHours(java.math.BigDecimal.ZERO);
            target.setProcess(process); target.setAssignedPages(count); target.setAssignedPagesStr(range);
            target.setAssignedBy(creator); target.setAssignedDate(assignedDate); target.setTotalPages(count);
            target.setChapterArticleBatch(scope); target.setDueDate(c.dueDate());
            target = tasks.save(target);
            TaskJobAssignment link = jobLinks.get(0);
            link.setAssignedPages(count); links.save(link);
        }
        boolean newRecipient = old == null || a.getUser() == null || !Objects.equals(a.getUser().getId(), user.getId());
        a.setUser(user); a.setAssignedPages(count); a.setProductionRemarks(remarks); a.setProductionIsbn(isbn); a.setUpdatedAt(OffsetDateTime.now());
        employees.saveAndFlush(a);
        if (old == null || shared) target.getEmployeeAssignments().add(a);
        if (shared) sync(old);
        applyStatus(target,a,status);
        if (newRecipient) taskService.notifyNewAssignment(a, job.getJobIdCode());
        if (c.draft()) drafts.delete(job.getId(),c.assignmentId());
        return a.getId();
    }

    static String normalizeStatus(String value) {
        if (value == null || value.isBlank()) return null;
        return switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "PENDING" -> "Pending";
            case "WIP", "IN PROGRESS" -> "In Progress";
            case "FINISH", "COMPLETED" -> "Completed";
            default -> throw new BadRequestException("Invalid employee work status.");
        };
    }

    static void validateOptionalFields(ProductionWorkChange c, Integer total) { validateOptionalFields(c,total,false); }
    static void validateOptionalFields(ProductionWorkChange c, Integer total, boolean printedOffset) {
        Integer start=c.startPage(),end=c.endPage();
        if (!ProductionPageLabels.valid(c.startLabel(),c.endLabel(),start,end,total,printedOffset))
            throw new BadRequestException("Enter a valid page range within the book's total pages.");
        if (c.dueDate()!=null && c.assignedDate()!=null && c.dueDate().isBefore(c.assignedDate()))
            throw new BadRequestException("Due date cannot precede assigned date.");
    }

    private void applyStatus(Task task, TaskEmployeeAssignment a, String status) {
        boolean changed = !Objects.equals(a.getStatus(),status);
        if (changed) {
            if (employees.existsByTaskIdAndTransferredTrue(task.getId())) throw new BadRequestException("Handover status follows recorded task completion.");
            if (logs.existsByTaskIdAndUserIdAndStatusIn(task.getId(),a.getUser().getId(),List.of("Running","On Break")))
                throw new BadRequestException("Stop the active Workwise timer before changing status.");
            boolean valid=task.getProcess()!=null&&Objects.toString(task.getProcess().getName(),"").toLowerCase(Locale.ROOT).contains("valid");
            if(valid&&"Completed".equals(status)) throw new BadRequestException("Complete Valid work in Workwise and approve the Final Checklist before finishing.");
            if("Completed".equals(a.getStatus())&&(a.getCompletedDate()!=null||logs.existsByTaskIdAndUserId(task.getId(),a.getUser().getId())))
                throw new BadRequestException("Completed work is protected. Use Reassign Task to create a recheck assignment.");
            a.setStatus(status);
            // Status is administrative; never infer completed page counts or ranges.
            a.setCompletedDate("Completed".equals(status) ? LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")) : null);
        }
        a.setUpdatedAt(OffsetDateTime.now());
        employees.saveAndFlush(a);
        if (changed) sync(task);
    }

    private void detach(Task task, TaskEmployeeAssignment a) {
        task.getEmployeeAssignments().remove(a);
        employees.delete(a); employees.flush();
        retireIfEmpty(task);
    }

    private void retireIfEmpty(Task task) {
        if (employees.findByTaskId(task.getId()).isEmpty()) {
            task.setDeletedAt(OffsetDateTime.now()); tasks.save(task);
        } else sync(task);
    }

    private void sync(Task task) {
        List<TaskEmployeeAssignment> remaining = employees.findByTaskId(task.getId());
        if (remaining.isEmpty()) return;
        boolean allDone = remaining.stream().allMatch(x -> "Completed".equals(x.getStatus()));
        boolean started = remaining.stream().anyMatch(x -> !"Pending".equals(x.getStatus()));
        if (allDone) task.setStatus("FINISH");
        else if (started) task.setStatus("WIP");
        else if (Set.of("FINISH", "WIP", "Completed").contains(task.getStatus())) task.setStatus("PENDING");
        tasks.save(task);
    }

    private static String normalize(String range, Integer total) {
        if (range == null) return "";
        if ("All Pages".equalsIgnoreCase(range) && total != null) return "1-" + total;
        return range.replaceAll("\\s+", "").replace('–', '-');
    }
    private static String trim(String value, int max) {
        if (value == null || value.isBlank()) return null;
        if (value.trim().length() > max) throw new BadRequestException("Text exceeds " + max + " characters.");
        return value.trim();
    }
}
