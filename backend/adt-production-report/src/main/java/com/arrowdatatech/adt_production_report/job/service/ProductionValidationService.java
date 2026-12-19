package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.OffsetDateTime;
import java.util.*;

/** A closed Workwise session is evidence; only checklist approval completes Valid work. */
@Service
@RequiredArgsConstructor
public class ProductionValidationService {
    private final JdbcTemplate jdbc;
    private final ProductionDraftStore drafts;
    private final WorkDetailsAccess access;
    public static final List<String> ITEMS = List.of("XML structure verified", "Text and content verified", "Figures and tables verified", "References and footnotes verified", "Validation errors cleared");
    static final int ALL = (1 << ITEMS.size()) - 1;
    public record Template(long version, List<String> items) {
        public int mask() { return (1 << items.size()) - 1; }
    }
    public record TemplateChange(Long version, List<String> items) {}
    private Template readTemplate(String sql, Object... args) {
        return jdbc.queryForObject(sql, (rs,n)->new Template(rs.getLong("version"), List.of(rs.getString("items").split("\\n",-1))),args);
    }
    public Template template() {
        return readTemplate("SELECT version,items FROM production_validation_template ORDER BY version DESC LIMIT 1");
    }
    private Template template(UUID jobId) {
        return readTemplate("SELECT version,items FROM production_validation_template WHERE version=COALESCE((SELECT template_version FROM production_validation_job_template WHERE job_id=?),(SELECT max(version) FROM production_validation_template))",jobId);
    }
    private void pinTemplate(UUID jobId, Template template) {
        jdbc.update("INSERT INTO production_validation_job_template(job_id,template_version) VALUES (?,?) ON CONFLICT(job_id) DO NOTHING",jobId,template.version());
    }
    @Transactional
    public Template updateTemplate(TemplateChange change) {
        // Serialize catalog changes; versions are immutable and existing job snapshots are retained.
        jdbc.execute("LOCK TABLE production_validation_template IN SHARE ROW EXCLUSIVE MODE");
        var current=template();
        if(change==null||change.version()==null||change.version()!=current.version()) throw new BadRequestException("Checklist items changed. Close and reopen Manage Checklist.");
        if(change.items()==null||change.items().isEmpty()||change.items().size()>30) throw new BadRequestException("Keep between 1 and 30 checklist items.");
        var cleaned=new ArrayList<String>(); var unique=new HashSet<String>();
        for(String item:change.items()) {
            if(item==null) throw new BadRequestException("Checklist item is required.");
            String text=item.strip();
            if(text.isEmpty()||text.length()>200||text.chars().anyMatch(Character::isISOControl)||!unique.add(text.toLowerCase(Locale.ROOT))) throw new BadRequestException("Checklist items must be unique, single-line and 1–200 characters.");
            cleaned.add(text);
        }
        if(cleaned.equals(current.items())) return current;
        jdbc.update("INSERT INTO production_validation_template(items) VALUES (?)",String.join("\n",cleaned));
        return template();
    }
    public record Entry(UUID assignmentId, UUID employeeId, String employeeName, String fileName, String processName,
                        String workwiseStatus, UUID completionLogId, int checkedMask, OffsetDateTime approvedAt,
                        UUID approvedBy, boolean reopened, boolean multiJob, int requiredMask) {
        public boolean approved() { return approvedAt != null && checkedMask == requiredMask && "Completed".equals(workwiseStatus) && ready(); }
        public boolean ready() { return ("Completed".equals(workwiseStatus) || "In Progress".equals(workwiseStatus)) && completionLogId != null; }
        public boolean awaitingApproval() { return "In Progress".equals(workwiseStatus) && !multiJob && ready() && !approved(); }
        public String displayStatus() { return approved() ? "Completed" : "Completed".equals(workwiseStatus) ? (reopened ? "Pending" : "In Progress") : workwiseStatus; }
    }
    public record Item(UUID assignmentId, String employeeName, String fileName, String processName, int checkedMask,
                       boolean approved, boolean canEdit, boolean ready, OffsetDateTime approvedAt, UUID approvedBy) {}
    public record View(List<String> items, List<Item> entries, boolean visible, boolean canUpload, String qcStatus, long templateVersion, String clientName, String projectName) {
        public View(List<String> items, List<Item> entries, boolean visible, boolean canUpload, String qcStatus, long templateVersion) {
            this(items,entries,visible,canUpload,qcStatus,templateVersion,null,null);
        }
    }
    private record ChecklistContext(String clientName,String projectName) {}
    public record Change(UUID assignmentId, Integer checkedMask, boolean approve, Long templateVersion) {}
    public record StatusChange(String status, Boolean confirmed) {}

    // Actual task/process membership is authoritative; the employee text in Production is not an access grant.
    public List<Entry> entries(UUID jobId) { return entries(jobId,template(jobId)); }
    private List<Entry> entries(UUID jobId, Template template) {
        return jdbc.query("""
            SELECT a.id,a.user_id,COALESCE(ep.full_name,u.user_code,CAST(a.user_id AS text)) employee_name,
                   COALESCE(NULLIF(ld.pdf_name,''),NULLIF(t.chapter_article_batch,''),t.task_title,'Task') file_name,
                   p.name,a.status,finish.id completion_id,
                   CASE WHEN c.completion_log_id=finish.id THEN COALESCE(c.checked_mask,0) ELSE 0 END mask,
                   CASE WHEN c.completion_log_id=finish.id THEN c.approved_at END approved_at,
                   CASE WHEN c.completion_log_id=finish.id THEN c.approved_by END approved_by,
                   COALESCE(c.reopened,false) reopened,
                   (SELECT count(*) FROM task_job_assignments x WHERE x.task_id=t.id)>1 multi_job
            FROM task_job_assignments j JOIN tasks t ON t.id=j.task_id
            JOIN processes p ON p.id=t.process_id JOIN task_employee_assignments a ON a.task_id=t.id
            LEFT JOIN users u ON u.id=a.user_id
            LEFT JOIN employee_profiles ep ON ep.user_id=a.user_id
            LEFT JOIN production_work_local_task_details ld ON ld.job_id=j.job_id AND ld.task_id=t.id AND ld.user_id=a.user_id
            LEFT JOIN production_validation_checklist c ON c.job_id=j.job_id AND c.assignment_id=a.id
            LEFT JOIN LATERAL (
                SELECT l.id FROM time_logs l WHERE l.task_id=t.id AND l.user_id=a.user_id AND l.end_time IS NOT NULL
                AND (a.assigned_pages IS NULL OR COALESCE(a.pages_completed,0)>=a.assigned_pages)
                AND ((l.mark_task_completed=true AND l.status='FINISH') OR
                     (c.completion_log_id=l.id AND l.status='WIP' AND NOT l.mark_task_completed))
                AND NOT EXISTS (SELECT 1 FROM time_logs newer WHERE newer.task_id=l.task_id AND newer.user_id=l.user_id AND newer.start_time>l.start_time)
                ORDER BY l.end_time DESC NULLS LAST,l.id DESC LIMIT 1
            ) finish ON true
            WHERE j.job_id=? AND t.deleted_at IS NULL AND lower(p.name) LIKE '%valid%' AND NOT a.transferred AND NOT COALESCE(ld.hidden,false)
            ORDER BY t.chapter_article_batch,a.user_id,a.id
            """,(rs,n)->new Entry(rs.getObject("id",UUID.class),rs.getObject("user_id",UUID.class),rs.getString("employee_name"),rs.getString("file_name"),rs.getString("name"),rs.getString("status"),rs.getObject("completion_id",UUID.class),rs.getInt("mask"),rs.getObject("approved_at",OffsetDateTime.class),rs.getObject("approved_by",UUID.class),rs.getBoolean("reopened"),rs.getBoolean("multi_job"),template.mask()),jobId);
    }
    public record Progress(int completed, boolean held, boolean finished) {}
    public Map<UUID,Progress> progress(UUID jobId) {
        return jdbc.query("""
            SELECT a.id,COALESCE(sum(l.pages_completed),0) completed,
                   COALESCE(bool_or(l.status='HOLD'),false) held,
                   COALESCE(bool_or(l.status='FINISH' AND l.mark_task_completed AND NOT EXISTS
                     (SELECT 1 FROM time_logs newer WHERE newer.task_id=l.task_id AND newer.user_id=l.user_id AND newer.start_time>l.start_time)),false) finished
            FROM task_job_assignments j JOIN task_employee_assignments a ON a.task_id=j.task_id
            LEFT JOIN time_logs l ON l.task_id=a.task_id AND l.user_id=a.user_id
            WHERE j.job_id=? GROUP BY a.id
            """,rs->{Map<UUID,Progress> result=new HashMap<>();while(rs.next())result.put(rs.getObject("id",UUID.class),new Progress(rs.getInt("completed"),rs.getBoolean("held"),rs.getBoolean("finished")));return result;},jobId);
    }
    /** Task-level progress uses the same Workwise evidence as the per-job view. */
    public Map<UUID,Progress> progressForTask(UUID taskId) {
        return jdbc.query("""
            SELECT a.id,COALESCE(sum(l.pages_completed),0) completed,
                   COALESCE(bool_or(l.status='HOLD'),false) held,
                   COALESCE(bool_or(l.status='FINISH' AND l.mark_task_completed AND NOT EXISTS
                     (SELECT 1 FROM time_logs newer WHERE newer.task_id=l.task_id AND newer.user_id=l.user_id AND newer.start_time>l.start_time)),false) finished
            FROM task_employee_assignments a
            LEFT JOIN time_logs l ON l.task_id=a.task_id AND l.user_id=a.user_id
            WHERE a.task_id=? GROUP BY a.id
            """,rs->{Map<UUID,Progress> result=new HashMap<>();while(rs.next())result.put(rs.getObject("id",UUID.class),new Progress(rs.getInt("completed"),rs.getBoolean("held"),rs.getBoolean("finished")));return result;},taskId);
    }
    public record Remaining(Integer pages,String color) {}
    /** Shared reviewers cover the same pages; only handover successors cover disjoint ranges. */
    public static Remaining taskRemaining(List<Remaining> active, boolean handover, Integer assigned) {
        if(active.isEmpty()) return new Remaining(null,"pending");
        String color=active.stream().allMatch(r->"finish".equals(r.color()))?"finish":active.stream().allMatch(r->"pending".equals(r.color()))?"pending":"hold";
        if(active.stream().anyMatch(r->r.pages()==null)) return new Remaining(null,color);
        long count=handover?active.stream().mapToLong(Remaining::pages).sum():active.stream().mapToInt(Remaining::pages).max().orElse(0);
        if(handover&&assigned!=null) count=Math.min(count,Math.max(0,assigned));
        return new Remaining(count>Integer.MAX_VALUE?null:(int)count,color);
    }
    public static Remaining remaining(Integer assigned,boolean multiJob,String rawStatus,Progress progress,boolean validationRequired,String liveStatus) {
        boolean finished="Completed".equals(rawStatus)&&progress.finished();
        if(validationRequired) finished=finished&&"Completed".equals(liveStatus);
        boolean pending="Pending".equals(liveStatus);
        String color=finished?"finish":pending?"pending":progress.held()||progress.completed()>0?"hold":"pending";
        if(multiJob||assigned==null)return new Remaining(null,color);
        int count=Math.max(0,assigned);
        if(finished)return new Remaining(0,"finish");
        if(validationRequired&&"Completed".equals(rawStatus))return new Remaining(count,pending?"pending":"hold");
        return new Remaining(pending?count:Math.max(0,count-Math.max(0,progress.completed())),color);
    }
    public void lockWorkWrites(UUID jobId) { drafts.lockJob(jobId); }
    public void lockStatus(UUID jobId) {
        drafts.lockJob(jobId);
        if(jdbc.query("SELECT id FROM jobs WHERE id=? AND deleted_at IS NULL FOR UPDATE",(rs,n)->rs.getObject(1,UUID.class),jobId).isEmpty()) throw new BadRequestException("Job not found.");
    }
    public String status(UUID jobId) {
        var found=jdbc.query("SELECT COALESCE(qc_status,'PENDING') FROM jobs WHERE id=? AND deleted_at IS NULL",(rs,n)->rs.getString(1),jobId);
        if(found.isEmpty()) throw new BadRequestException("Job not found.");
        return found.get(0);
    }
    public boolean assigned(UUID jobId) { UUID actor=SecurityUtils.getCurrentUserId(); return entries(jobId).stream().anyMatch(e->actor.equals(e.employeeId())); }
    public boolean canChangeStatus(UUID jobId,String next) { return SecurityUtils.isAdmin() || SecurityUtils.hasRole("Manager") || SecurityUtils.hasRole("Team Leader") || access.canManage() || (Set.of("UPLOADED","PENDING").contains(Objects.toString(next,""))&&assigned(jobId)); }
    @Transactional(readOnly=true)
    public View view(UUID jobId) {
        UUID actor=SecurityUtils.getCurrentUserId(); boolean admin=SecurityUtils.isAdmin(); String status=status(jobId);
        var template=template(jobId); var entries=entries(jobId,template); boolean assigned=entries.stream().anyMatch(e->actor.equals(e.employeeId()));
        if(!admin&&!assigned&&!access.canView()) throw new org.springframework.security.access.AccessDeniedException("No access to this Final Checklist.");
        // Keep historical approvals in the response for completion confirmation and Admin review.
        // Button visibility for an employee depends only on their own outstanding checklists.
        boolean visible=admin || entries.stream().anyMatch(e->actor.equals(e.employeeId())&&!e.approved());
        var items=(admin||assigned)?entries.stream().filter(e->admin||actor.equals(e.employeeId())).map(e->new Item(e.assignmentId(),e.employeeName(),e.fileName(),e.processName(),e.checkedMask(),e.approved(),actor.equals(e.employeeId())&&!"UPLOADED".equals(status)&&e.ready()&&!e.approved(),e.ready(),e.approvedAt(),e.approvedBy())).toList():List.<Item>of();
        // Fetch title metadata only after the existing checklist access check succeeds.
        var context=jdbc.query("SELECT c.company_name, p.name FROM jobs j LEFT JOIN projects p ON p.id=j.project_id LEFT JOIN clients c ON c.id=p.client_id WHERE j.id=? AND j.deleted_at IS NULL",(rs,n)->new ChecklistContext(rs.getString(1),rs.getString(2)),jobId);
        var title=context.isEmpty()?new ChecklistContext(null,null):context.get(0);
        return new View(template.items(),items,visible,assigned,status,template.version(),title.clientName(),title.projectName());
    }
    /** The reviewer can resume an already staged checklist without starting another timer. */
    public boolean awaitingChecklist(UUID jobId, UUID assignmentId) {
        if ("UPLOADED".equals(status(jobId))) return false;
        return entries(jobId).stream().anyMatch(e -> e.assignmentId().equals(assignmentId)
                && e.awaitingApproval());
    }

    /** Called inside the Workwise stop transaction, with job/task locked first. */
    public void stageCompletion(UUID jobId, UUID assignmentId, UUID logId) {
        if ("UPLOADED".equals(status(jobId))) throw new BadRequestException("Reopen QC/Final Status before requesting another Valid approval.");
        var template=template(jobId);
        pinTemplate(jobId,template);
        jdbc.update("""
            INSERT INTO production_validation_checklist(job_id,assignment_id,completion_log_id,checked_mask,reopened)
            VALUES (?,?,?,0,false) ON CONFLICT(job_id,assignment_id) DO UPDATE SET
            completion_log_id=EXCLUDED.completion_log_id,checked_mask=0,approved_at=NULL,approved_by=NULL,reopened=false
            """,jobId,assignmentId,logId);
        jdbc.update("UPDATE jobs SET qc_status='PENDING',updated_at=now() WHERE id=? AND qc_status='FINISH'",jobId);
    }

    private UUID lockAssignmentTask(UUID jobId, UUID assignmentId, UUID actor) {
        return jdbc.query("""
            SELECT t.id FROM tasks t JOIN task_employee_assignments a ON a.task_id=t.id
            JOIN task_job_assignments j ON j.task_id=t.id
            WHERE j.job_id=? AND a.id=? AND a.user_id=? AND NOT a.transferred AND t.deleted_at IS NULL
            FOR UPDATE OF t
            """,(rs,n)->rs.getObject(1,UUID.class),jobId,assignmentId,actor).stream().findFirst()
            .orElseThrow(()->new BadRequestException("Only the assigned QC/Valid employee may change this checklist."));
    }

    /** Promote the staged WIP session and assignment only after all checks are approved. */
    private void finishApprovedAssignment(UUID jobId, UUID taskId, Entry e) {
        int updated=jdbc.update("""
            UPDATE time_logs SET status='FINISH',mark_task_completed=true,updated_at=now()
            WHERE id=? AND task_id=? AND user_id=? AND end_time IS NOT NULL
              AND (status='WIP' OR (status='FINISH' AND mark_task_completed))
            """,e.completionLogId(),taskId,e.employeeId());
        if(updated!=1) throw new BadRequestException("The Valid work session changed. Reload the checklist.");
        updated=jdbc.update("""
            UPDATE task_employee_assignments SET status='Completed',
              completed_date=COALESCE(completed_date,(now() AT TIME ZONE 'Asia/Kolkata')::date),updated_at=now()
            WHERE id=? AND task_id=? AND user_id=? AND NOT transferred
              AND (assigned_pages IS NULL OR COALESCE(pages_completed,0)>=assigned_pages)
            """,e.assignmentId(),taskId,e.employeeId());
        if(updated!=1) throw new BadRequestException("Complete all assigned pages before approving the checklist.");
        var approved=entries(jobId).stream().filter(Entry::approved).map(Entry::assignmentId).collect(java.util.stream.Collectors.toSet());
        var active=jdbc.query("SELECT id FROM task_employee_assignments WHERE task_id=? AND NOT transferred",(rs,n)->rs.getObject(1,UUID.class),taskId);
        boolean finished=!active.isEmpty()&&approved.containsAll(active);
        jdbc.update("UPDATE tasks SET status=?,updated_at=now() WHERE id=?",finished?"FINISH":"WIP",taskId);
    }

    @Transactional
    public View save(UUID jobId,Change change) {
        lockWorkWrites(jobId);
        var template=template(jobId);
        if(change==null||change.assignmentId()==null||change.checkedMask()==null||change.checkedMask()<0||change.checkedMask()>template.mask()) throw new BadRequestException("Invalid checklist.");
        if(change.templateVersion()==null||change.templateVersion()!=template.version()) throw new BadRequestException("Checklist items changed. Close and reopen the checklist.");
        UUID actor=SecurityUtils.getCurrentUserId();
        UUID taskId=lockAssignmentTask(jobId,change.assignmentId(),actor);
        lockStatus(jobId);
        var e=entries(jobId,template).stream().filter(x->x.assignmentId().equals(change.assignmentId())&&actor.equals(x.employeeId())).findFirst().orElseThrow(()->new BadRequestException("Only the assigned QC/Valid employee may change this checklist."));
        if("UPLOADED".equals(status(jobId))||!e.ready()||e.approved()) throw new BadRequestException("Stop the Valid work in Workwise after completing all assigned pages, or reopen the checklist for corrections.");
        if(change.approve()&&e.multiJob()) throw new BadRequestException("This Valid task spans multiple jobs. Contact your admin to resolve the checklist allocation.");
        if(change.approve()&&change.checkedMask()!=template.mask()) throw new BadRequestException("Complete every checklist item before approval.");
        pinTemplate(jobId,template);
        jdbc.update("""
            INSERT INTO production_validation_checklist(job_id,assignment_id,completion_log_id,checked_mask,approved_at,approved_by,reopened)
            VALUES (?,?,?,?,?,?,false)
            ON CONFLICT(job_id,assignment_id) DO UPDATE SET completion_log_id=EXCLUDED.completion_log_id,checked_mask=EXCLUDED.checked_mask,
              approved_at=EXCLUDED.approved_at,approved_by=EXCLUDED.approved_by,reopened=CASE WHEN EXCLUDED.approved_at IS NULL THEN production_validation_checklist.reopened ELSE false END
            """,jobId,e.assignmentId(),e.completionLogId(),change.checkedMask(),change.approve()?OffsetDateTime.now():null,change.approve()?actor:null);
        if(change.approve()) finishApprovedAssignment(jobId,taskId,e);
        if(change.approve()&&!hasUncreatedValid(jobId)&&entries(jobId).stream().allMatch(Entry::approved)) {
            jdbc.update("UPDATE jobs SET qc_status='FINISH',updated_at=now() WHERE id=? AND qc_status IS DISTINCT FROM 'UPLOADED'",jobId);
        }
        return view(jobId);
    }
    public void reopen(UUID jobId) {
        var template=template(jobId);
        var entries=entries(jobId,template);
        if(!entries.isEmpty()) pinTemplate(jobId,template);
        for(var e:entries) jdbc.update("""
            INSERT INTO production_validation_checklist(job_id,assignment_id,completion_log_id,checked_mask,reopened)
            VALUES (?,?,?,0,true) ON CONFLICT(job_id,assignment_id) DO UPDATE SET
            completion_log_id=EXCLUDED.completion_log_id,checked_mask=0,approved_at=NULL,approved_by=NULL,reopened=true
            """,jobId,e.assignmentId(),e.completionLogId());
    }
    boolean hasUncreatedValid(UUID jobId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM production_work_drafts d
              LEFT JOIN production_work_groups g ON g.id=d.id
              JOIN processes p ON (p.id=d.process_id OR p.id=ANY(g.process_ids))
              WHERE d.job_id=? AND lower(p.name) LIKE '%valid%' AND NOT COALESCE(g.materialized,false))
            """,Boolean.class,jobId));
    }
    public void beforeStatus(UUID jobId,String oldStatus,String next,Boolean confirmed) {
        if(next==null) return;
        var entries=entries(jobId);
        if("UPLOADED".equals(next)&&!"UPLOADED".equals(oldStatus)) {
            if(!Boolean.TRUE.equals(confirmed)) throw new BadRequestException("Confirm that all checklist items are completed before uploading.");
            if(hasUncreatedValid(jobId)||entries.stream().anyMatch(e->!e.approved())) throw new BadRequestException("Create all Valid tasks and approve every assigned QC/Valid checklist before uploading.");
        }
        if("FINISH".equals(next)&&!Objects.equals(oldStatus,next)&&(hasUncreatedValid(jobId)||(!entries.isEmpty()&&("UPLOADED".equals(oldStatus)||entries.stream().anyMatch(e->!e.approved()))))) throw new BadRequestException("All assigned QC/Valid checklists must be approved before finishing.");
        if(!entries.isEmpty() && ((Boolean.FALSE.equals(confirmed)&&"PENDING".equals(next)) || (!Objects.equals(oldStatus,next)&&!Set.of("FINISH","UPLOADED").contains(next)) || ("UPLOADED".equals(oldStatus)&&!"UPLOADED".equals(next)))) reopen(jobId);
    }
}
