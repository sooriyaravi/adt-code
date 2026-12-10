package com.arrowdatatech.adt_production_report.workwise.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import static com.arrowdatatech.adt_production_report.workwise.service.TimeLogCorrectionRules.*;

@Service
public class TimeLogCorrectionService {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    public TimeLogCorrectionService(JdbcTemplate db, ObjectMapper json) { this.db = db; this.json = json; }

    public record Attendance(UUID id, OffsetDateTime checkIn, OffsetDateTime checkOut) {}
    public record Break(UUID id, String reason, OffsetDateTime start, OffsetDateTime end, Integer duration) {}
    public record Session(UUID id, UUID taskId, String title, String status, OffsetDateTime start, OffsetDateTime end,
                          int pages, int elapsed, int breakSeconds, int working, OffsetDateTime updated,
                          Integer assignedPages, Integer assignmentCompleted, boolean knownPageRange, List<Break> breaks) {}
    public record Day(Attendance attendance, List<Session> sessions, boolean editable, boolean attendanceEditable, String version) {}
    public record AttendanceChange(OffsetDateTime checkIn, OffsetDateTime checkOut) {}
    public record BreakChange(UUID id, OffsetDateTime start, OffsetDateTime end) {}
    public record SessionChange(UUID id, OffsetDateTime start, OffsetDateTime end, Integer pages, List<BreakChange> breaks) {}
    public record Request(String version, String reason, AttendanceChange attendance, List<SessionChange> sessions, boolean clearKnownRanges) {}
    private record Assignment(UUID id, int pages, Integer assigned, String status, String range, LocalDate completedDate) {}

    private static boolean active(Session s) { return s.end() == null || "Running".equals(s.status()) || "On Break".equals(s.status()); }
    private static void require(boolean valid, String message) { if (!valid) throw new BadRequestException(message); }
    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (Exception e) { throw new IllegalStateException("Could not serialize correction history", e); }
    }
    private String version(Object... state) {
        try { return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(encode(state).getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private List<Break> breaks(UUID id, boolean lock) {
        return db.query("SELECT id, break_reason, break_start, break_end, duration_seconds FROM break_logs WHERE time_log_id=? ORDER BY break_start,id" + (lock ? " FOR UPDATE" : ""),
                (r,i) -> new Break(r.getObject(1,UUID.class),r.getString(2),r.getObject(3,OffsetDateTime.class),r.getObject(4,OffsetDateTime.class),r.getObject(5,Integer.class)),id);
    }
    private Day read(UUID user, LocalDate date, boolean lock) {
        var attendance = db.query("SELECT a.id,a.check_in_time,a.check_out_time FROM attendance_records a JOIN attendance_employees e ON e.id=a.employee_id WHERE e.user_id=? AND a.attendance_date=?" + (lock ? " FOR UPDATE OF a" : ""),
                (r,i) -> new Attendance(r.getObject(1,UUID.class),r.getObject(2,OffsetDateTime.class),r.getObject(3,OffsetDateTime.class)),user,date).stream().findFirst().orElse(null);
        var sessions = db.query("""
                SELECT l.id,l.task_id,COALESCE(t.task_title,d.title,l.summary,'Work session'),l.status,l.start_time,l.end_time,
                       l.pages_completed,l.elapsed_seconds,l.break_seconds,l.working_seconds,l.updated_at,
                       a.assigned_pages,a.pages_completed,COALESCE(length(trim(a.completed_page_range))>0,false)
                FROM time_logs l LEFT JOIN tasks t ON t.id=l.task_id LEFT JOIN dev_tasks d ON d.id=l.dev_task_id
                LEFT JOIN task_employee_assignments a ON a.task_id=l.task_id AND a.user_id=l.user_id
                WHERE l.user_id=? AND l.log_date=? ORDER BY l.start_time,l.id
                """ + (lock ? " FOR UPDATE OF l" : ""), (r,i) -> new Session(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getString(3),r.getString(4),r.getObject(5,OffsetDateTime.class),r.getObject(6,OffsetDateTime.class),r.getInt(7),r.getInt(8),r.getInt(9),r.getInt(10),r.getObject(11,OffsetDateTime.class),r.getObject(12,Integer.class),r.getObject(13,Integer.class),r.getBoolean(14),List.of()),user,date);
        sessions = sessions.stream().map(s -> new Session(s.id(),s.taskId(),s.title(),s.status(),s.start(),s.end(),s.pages(),s.elapsed(),s.breakSeconds(),s.working(),s.updated(),s.assignedPages(),s.assignmentCompleted(),s.knownPageRange(),breaks(s.id(),lock))).toList();
        boolean editable = !date.isAfter(LocalDate.now(IST)) && (attendance != null || !sessions.isEmpty()) && sessions.stream().noneMatch(TimeLogCorrectionService::active)
                && sessions.stream().flatMap(s -> s.breaks().stream()).noneMatch(b -> b.end()==null);
        // An open current-day attendance record remains owned by the live check-in/out workflow.
        boolean attendanceEditable = editable && attendance != null && (attendance.checkOut()!=null || date.isBefore(LocalDate.now(IST)));
        return new Day(attendance,sessions,editable,attendanceEditable,version(attendance,sessions));
    }
    @Transactional(readOnly=true)
    public Day get(UUID user, LocalDate date) { return read(user,date,false); }

    private Map<String,Object> taskSnapshot(UUID task, UUID user) {
        Map<String,Object> snapshot = new LinkedHashMap<>();
        snapshot.put("task", db.queryForList("SELECT id,status,updated_at FROM tasks WHERE id=?",task));
        snapshot.put("assignment", db.queryForList("SELECT id,pages_completed,assigned_pages,status,completed_page_range,completed_date,updated_at FROM task_employee_assignments WHERE task_id=? AND user_id=?",task,user));
        snapshot.put("sessionProgress", db.queryForList("SELECT id,log_date,pages_completed,status,mark_task_completed,updated_at FROM time_logs WHERE task_id=? AND user_id=? ORDER BY id",task,user));
        return snapshot;
    }
    @Transactional(readOnly=true)
    public List<Map<String,Object>> history(UUID user, LocalDate date) {
        return db.queryForList("SELECT id,corrected_by,corrected_at,reason,before_values::text AS before_values,after_values::text AS after_values FROM time_log_corrections WHERE user_id=? AND log_date=? ORDER BY corrected_at DESC,id",user,date);
    }
    @Transactional
    public Day save(UUID user, LocalDate date, Request req) {
        require(req != null && req.version()!=null && req.reason()!=null && !req.reason().isBlank() && req.reason().length()<=2000,"Enter a correction reason (maximum 2000 characters).");
        List<SessionChange> changes = req.sessions()==null ? List.of() : req.sessions();
        require(changes.size()<=500,"Too many sessions in one correction.");
        Day initial = read(user,date,false);
        require(initial.editable() && initial.version().equals(req.version()),"Records changed or are active. Reload before editing.");
        Map<UUID,Session> originals = initial.sessions().stream().collect(Collectors.toMap(Session::id,Function.identity()));
        Set<UUID> ids = new HashSet<>();
        SortedSet<UUID> tasks = new TreeSet<>();
        for (SessionChange c : changes) {
            require(c!=null && c.id()!=null && ids.add(c.id()) && originals.containsKey(c.id()),"Invalid or duplicate session.");
            Session old = originals.get(c.id());
            require(c.pages()!=null && c.pages()>=0,"Completed pages must be a non-negative integer.");
            if (c.pages()!=old.pages()) {
                require(old.taskId()!=null,"Page correction requires a linked production task.");
                tasks.add(old.taskId());
            }
        }
        // Same task row lock used by the existing Workwise start flow. Keep live APIs unchanged.
        for (UUID task : tasks) {
            require(!db.queryForList("SELECT id FROM tasks WHERE id=? AND deleted_at IS NULL FOR UPDATE",task).isEmpty(),"Linked task is unavailable.");
            require(Boolean.FALSE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM task_employee_assignments WHERE task_id=? AND transferred)",Boolean.class,task)),"Page corrections for a handed-over task require review of its confirmed allocation. Timing corrections remain available.");
            require(Boolean.FALSE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM time_logs WHERE task_id=? AND (end_time IS NULL OR status IN ('Running','On Break')))",Boolean.class,task)),"A linked task has an active timer. Stop it before correcting pages.");
        }
        Day before = read(user,date,true);
        require(before.editable() && before.version().equals(req.version()),"Records changed. Reload before editing.");
        // Reject active timers for this employee even if they belong to another date.
        require(Boolean.FALSE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM time_logs WHERE user_id=? AND (end_time IS NULL OR status IN ('Running','On Break')))",Boolean.class,user)),"Employee has an active timer. Stop it before correcting history.");
        Map<String,Object> beforeTasks = new LinkedHashMap<>(), afterTasks = new LinkedHashMap<>();
        for(UUID task:tasks) beforeTasks.put(task.toString(),taskSnapshot(task,user));
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        boolean changed = false;
        Map<UUID,Interval> newIntervals = new LinkedHashMap<>();
        Map<UUID,Long> deltas = new LinkedHashMap<>();
        for (SessionChange c : changes) {
            Session old = originals.get(c.id());
            require(c.start()!=null && c.end()!=null,"Both session timestamps are required.");
            Map<UUID,Break> oldBreaks = old.breaks().stream().collect(Collectors.toMap(Break::id,Function.identity()));
            List<BreakChange> bc = c.breaks()==null ? List.of() : c.breaks();
            require(bc.size()==oldBreaks.size(),"Every existing break must be retained.");
            Set<UUID> breakIds = new HashSet<>();
            boolean timeChanged = !same(c.start(),old.start()) || !same(c.end(),old.end());
            List<Interval> intervals = new ArrayList<>();
            for (BreakChange b : bc) {
                require(b!=null && oldBreaks.containsKey(b.id()) && breakIds.add(b.id()),"Invalid or duplicate break record.");
                require(b.start()!=null && b.end()!=null,"Both break timestamps are required.");
                intervals.add(new Interval(b.start(),b.end()));
                Break previous = oldBreaks.get(b.id());
                timeChanged |= !same(b.start(),previous.start()) || !same(b.end(),previous.end());
            }
            Interval range = new Interval(c.start(),c.end());
            if (timeChanged) {
                validateCorrectedInterval(range,old.start(),date,now);
                DurationTotals totals = totals(range,intervals);
                for (BreakChange b : bc) {
                    Break prev = oldBreaks.get(b.id());
                    if (!same(b.start(),prev.start()) || !same(b.end(),prev.end()))
                        db.update("UPDATE break_logs SET break_start=?,break_end=?,duration_seconds=? WHERE id=?",b.start(),b.end(),seconds(new Interval(b.start(),b.end())),b.id());
                    else if (!Objects.equals(prev.duration(),seconds(new Interval(b.start(),b.end()))))
                        db.update("UPDATE break_logs SET duration_seconds=? WHERE id=?",seconds(new Interval(b.start(),b.end())),b.id());
                }
                db.update("UPDATE time_logs SET start_time=?,end_time=?,elapsed_seconds=?,break_seconds=?,working_seconds=?,updated_at=? WHERE id=?",c.start(),c.end(),totals.elapsed(),totals.breaks(),totals.working(),now,c.id());
                if (!same(c.start(),old.start()) || !same(c.end(),old.end())) newIntervals.put(c.id(),range);
                changed = true;
            }
            if (c.pages()!=old.pages()) {
                deltas.merge(old.taskId(),(long)c.pages()-old.pages(),Long::sum);
                db.update("UPDATE time_logs SET pages_completed=?,updated_at=? WHERE id=?",c.pages(),now,c.id());
                changed = true;
            }
        }
        // Check final, not intermediate, intervals; allow adjacent sessions and overnight shifts.
        for (var entry:newIntervals.entrySet()) {
            Interval r=entry.getValue();
            require(Boolean.FALSE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM time_logs WHERE user_id=? AND id<>? AND start_time<? AND (end_time IS NULL OR end_time>?))",Boolean.class,user,entry.getKey(),r.end(),r.start())),"Corrected session overlaps another task session.");
        }
        if(req.attendance()!=null) {
            require(before.attendanceEditable(),"Attendance is unavailable or still open today.");
            Attendance old=before.attendance(); AttendanceChange c=req.attendance();
            if(!same(old.checkIn(),c.checkIn()) || !same(old.checkOut(),c.checkOut())) {
                validateCorrectedInterval(new Interval(c.checkIn(),c.checkOut()),old.checkIn(),date,now);
                require(Boolean.FALSE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM time_logs WHERE user_id=? AND log_date=? AND (start_time<? OR end_time>?))",Boolean.class,user,date,c.checkIn(),c.checkOut())),"Attendance must contain the day's recorded sessions.");
                db.update("UPDATE attendance_records SET check_in_time=?,check_out_time=?,updated_at=? WHERE id=?",c.checkIn(),c.checkOut(),now,old.id());
                changed=true;
            }
        }
        // If only a session changes, respect existing closed attendance when present.
        Attendance current = read(user,date,false).attendance();
        if(current!=null && current.checkIn()!=null && current.checkOut()!=null) for(Interval r:newIntervals.values())
            require(!r.start().isBefore(current.checkIn()) && !r.end().isAfter(current.checkOut()),"Session must be within attendance times; correct attendance too if necessary.");
        for(var delta:deltas.entrySet()) {
            UUID task=delta.getKey();
            if(delta.getValue()==0) { afterTasks.put(task.toString(),taskSnapshot(task,user)); continue; }
            List<Assignment> matches=db.query("SELECT id,pages_completed,assigned_pages,status,completed_page_range,completed_date FROM task_employee_assignments WHERE task_id=? AND user_id=? FOR UPDATE",
                    (r,i)->new Assignment(r.getObject(1,UUID.class),r.getInt(2),r.getObject(3,Integer.class),r.getString(4),r.getString(5),r.getObject(6,LocalDate.class)),task,user);
            require(matches.size()==1,"The original task assignment no longer exists.");
            Assignment a=matches.get(0);
            int next=correctedTotal(a.pages(),delta.getValue(),a.assigned());
            boolean reopened=reopen(a.status(),a.assigned(),next);
            String range=a.range();
            // Never guess the exact removed pages. Preserve the old range in the audit before clearing.
            if(delta.getValue()<0 && range!=null && !range.isBlank()) {
                require(req.clearKnownRanges(),"This correction reduces a count with known page ranges. Confirm clearing the active range; the old value remains in history.");
                range=null;
            }
            if(delta.getValue()>0 && !reopened && "Completed".equals(a.status())) {
                List<int[]> bounds=db.query("SELECT assigned_pages_str,total_pages FROM tasks WHERE id=? AND (SELECT count(*) FROM task_job_assignments WHERE task_id=?)=1", (r,i)->CompletedPageRanges.bounds(r.getString(1),r.getObject(2,Integer.class)),task,task);
                range=CompletedPageRanges.completeAllocation(range,a.assigned(),next,bounds.isEmpty()?null:bounds.get(0),true);
            }
            db.update("UPDATE task_employee_assignments SET pages_completed=?,completed_page_range=?,status=?,completed_date=?,updated_at=? WHERE id=?",next,range,reopened?"In Progress":a.status(),reopened?null:a.completedDate(),now,a.id());
            if(reopened) {
                // The most recent completion marker represents the now-reopened assignment.
                db.update("UPDATE time_logs SET status='WIP',mark_task_completed=false,updated_at=? WHERE id=(SELECT id FROM time_logs WHERE task_id=? AND user_id=? AND (mark_task_completed OR status='FINISH') ORDER BY end_time DESC NULLS LAST,id DESC LIMIT 1)",now,task,user);
                db.update("""
                        UPDATE tasks SET status=CASE WHEN NOT EXISTS (SELECT 1 FROM task_employee_assignments WHERE task_id=? AND status<>'Completed') THEN 'FINISH'
                          WHEN EXISTS (SELECT 1 FROM task_employee_assignments WHERE task_id=? AND status IN ('In Progress','Completed')) THEN 'WIP'
                          WHEN status IN ('WIP','FINISH') THEN 'HOLD' ELSE status END,updated_at=? WHERE id=?
                        """,task,task,now,task);
            }
            afterTasks.put(task.toString(),taskSnapshot(task,user));
        }
        require(changed,"No changes to save.");
        Day after=read(user,date,false);
        db.update("INSERT INTO time_log_corrections(user_id,log_date,corrected_by,reason,before_values,after_values) VALUES (?,?,?,?,CAST(? AS jsonb),CAST(? AS jsonb))",user,date,SecurityUtils.getCurrentUserId(),req.reason().trim(),encode(Map.of("day",before,"tasks",beforeTasks)),encode(Map.of("day",after,"tasks",afterTasks)));
        return after;
    }
}
