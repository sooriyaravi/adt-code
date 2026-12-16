package com.arrowdatatech.adt_production_report.leave.service;

import com.arrowdatatech.adt_production_report.attendance.entity.AttendanceEmployee;
import com.arrowdatatech.adt_production_report.attendance.entity.AttendanceRecord;
import com.arrowdatatech.adt_production_report.attendance.repository.*;
import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import com.arrowdatatech.adt_production_report.leave.dto.CreateLeaveRequestRequest;
import com.arrowdatatech.adt_production_report.leave.entity.*;
import com.arrowdatatech.adt_production_report.leave.repository.*;
import com.arrowdatatech.adt_production_report.user.entity.User;
import com.arrowdatatech.adt_production_report.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Records absence history only; attendance remains the source of truth for payroll. */
@Service
@RequiredArgsConstructor
public class UninformedLeaveService {
    public static final String CODE = "UL";
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final String REASON = "Absent without submitting a leave request.";
    private final JdbcTemplate db;
    private final LeaveRequestRepository requests;
    private final LeaveTypeRepository types;
    private final AttendanceEmployeeRepository employees;
    private final AttendanceRecordRepository attendance;
    private final HolidayCalendarRepository holidays;
    private final UserRepository users;

    public static boolean isType(LeaveType type) { return type != null && CODE.equals(type.getCode()); }
    public static void requireAdmin() {
        if (!SecurityUtils.isAdmin()) throw new BadRequestException("Only an Admin can manage Uninformed Leave.");
    }
    // Called within the caller's write transaction, before reading or changing leave records.
    public void lock() {
        db.queryForObject("SELECT id FROM uninformed_leave_control WHERE id=1 FOR UPDATE", Integer.class);
    }
    private LocalDate today() { return LocalDate.now(IST); }
    private boolean working(LocalDate date) {
        return UninformedLeavePolicy.isWorkingDay(date,
                holidays.findByHolidayDate(date).filter(h -> !Boolean.TRUE.equals(h.getIsOptional())).isPresent());
    }
    public List<LocalDate> workingDates(LocalDate start, LocalDate end) {
        if (start == null || end == null || end.isBefore(start)) throw new BadRequestException("Invalid date range.");
        if (java.time.temporal.ChronoUnit.DAYS.between(start, end) > 3660) throw new BadRequestException("Date range is too large.");
        return UninformedLeavePolicy.workingDates(start, end, this::working);
    }
    @Transactional(readOnly = true)
    public long preview(LocalDate start, LocalDate end) {
        requireAdmin();
        return workingDates(start, end).size();
    }
    private boolean covers(LeaveRequest r, LocalDate date) {
        return !date.isBefore(r.getStartDate()) && !date.isAfter(r.getEndDate());
    }
    private List<LeaveRequest> entries(User user) {
        return requests.findByUserIdAndLeaveTypeCodeOrderByStartDateAsc(user.getId(), CODE);
    }
    private boolean eligible(User user, AttendanceEmployee emp, LocalDate date) {
        if (!Boolean.TRUE.equals(user.getIsActive()) || !Boolean.TRUE.equals(emp.getIsActive())) return false;
        // Do not infer absence before the account or linked attendance roster existed.
        if (user.getCreatedAt() != null && date.isBefore(user.getCreatedAt().atZoneSameInstant(IST).toLocalDate())) return false;
        if (emp.getCreatedAt() != null && date.isBefore(emp.getCreatedAt().atZoneSameInstant(IST).toLocalDate())) return false;
        if (user.getEmployeeProfile() != null) {
            if (!"Active".equalsIgnoreCase(user.getEmployeeProfile().getEmployeeStatus())) return false;
            LocalDate joining = user.getEmployeeProfile().getJoiningDate();
            if (joining != null && date.isBefore(joining)) return false;
        }
        return true;
    }
    private boolean absent(User user, AttendanceEmployee emp, LocalDate date) {
        AttendanceRecord r = attendance.findByEmployeeIdAndAttendanceDate(emp.getId(), date).orElse(null);
        if (r != null) {
            // A is temporary for short shifts. Never treat actual attendance as uninformed leave.
            if (!UninformedLeavePolicy.isAbsenceCandidate(r.getStatus(),
                    r.getCheckInTime() != null || r.getCheckOutTime() != null,
                    r.isDurationBased(), r.getMarkedBy() != null)) return false;
        }
        OffsetDateTime from = date.atStartOfDay(IST).toOffsetDateTime();
        OffsetDateTime to = date.plusDays(1).atStartOfDay(IST).toOffsetDateTime();
        // Login/work evidence protects staff who worked without checking in.
        Boolean worked = db.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM time_logs WHERE user_id=? AND start_time < ? AND
                (end_time > ? OR (end_time IS NULL AND log_date=?)))
                OR EXISTS (SELECT 1 FROM user_sessions WHERE user_id=? AND impersonated_by IS NULL
                    AND created_at>=? AND created_at<?)
            """, Boolean.class, user.getId(), to, from, date, user.getId(), from, to);
        return !Boolean.TRUE.equals(worked);
    }
    private String state(UUID userId, LocalDate date) {
        return db.query("SELECT state FROM uninformed_leave_day_state WHERE user_id=? AND absence_date=?",
                (rs,n)->rs.getString(1), userId, date).stream().findFirst().orElse(null);
    }
    private void setState(UUID userId, LocalDate date, String state) {
        db.update(""" 
            INSERT INTO uninformed_leave_day_state(user_id,absence_date,state) VALUES (?,?,?)
            ON CONFLICT(user_id,absence_date) DO UPDATE SET state=EXCLUDED.state
            """, userId, date, state);
    }
    private void clearDeferred(UUID id, LocalDate date) {
        db.update("DELETE FROM uninformed_leave_day_state WHERE user_id=? AND absence_date=? AND state='DEFERRED'", id,date);
    }
    private boolean adjacent(LocalDate earlierEnd, LocalDate laterStart) {
        return UninformedLeavePolicy.adjacent(earlierEnd, laterStart, this::working);
    }
    private LeaveRequest merge(User user, LeaveType type, LocalDate start, LocalDate end,
                               String source, String reason, String note, User reviewer, LeaveRequest preferred) {
        List<LeaveRequest> candidates = entries(user).stream().filter(r -> "Approved".equals(r.getStatus())).toList();
        List<LeaveRequest> joined = new ArrayList<>();
        // Expand repeatedly, so manually bridging two existing intervals also merges both.
        boolean expanded;
        do {
            expanded = false;
            for (LeaveRequest r : candidates) {
                if (joined.contains(r) || r == preferred) continue;
                if (adjacent(r.getEndDate(), start) && adjacent(end, r.getStartDate())) {
                    joined.add(r);
                    if (r.getStartDate().isBefore(start)) start = r.getStartDate();
                    if (r.getEndDate().isAfter(end)) end = r.getEndDate();
                    if (!source.equals(r.getRecordSource())) source = "MIXED";
                    if (reviewer == null && r.getReviewedBy() != null) reviewer = r.getReviewedBy();
                    if (REASON.equals(reason) && r.getReason() != null && !REASON.equals(r.getReason())) reason = r.getReason();
                    if (note == null) note = r.getAdminNote();
                    expanded = true;
                }
            }
        } while (expanded);
        LeaveRequest target = preferred != null ? preferred : joined.stream().findFirst().orElseGet(() -> LeaveRequest.builder().user(user).leaveType(type).build());
        target.setStartDate(start); target.setEndDate(end);
        target.setDays(BigDecimal.valueOf(workingDates(start, end).size()));
        target.setRecordSource(source); target.setStatus("Approved");
        target.setReason(reason == null || reason.isBlank() ? REASON : reason);
        target.setAdminNote(note); target.setReviewedBy(reviewer); target.setApprover(reviewer);
        target.setReviewedAt(OffsetDateTime.now()); target.setUpdatedAt(OffsetDateTime.now());
        for (LeaveRequest r : joined) if (r != target) requests.delete(r);
        return requests.save(target);
    }
    public LeaveRequest manual(User user, LeaveType type, CreateLeaveRequestRequest req, LeaveRequest existing) {
        requireAdmin();
        LocalDate start = req.getStartDate(), end = req.getEndDate();
        List<LocalDate> dates = workingDates(start, end);
        if (dates.isEmpty()) throw new BadRequestException("Select at least one working day.");
        AttendanceEmployee emp = employees.findByUserId(user.getId()).orElseThrow(() -> new BadRequestException("Employee is not linked to Attendance."));
        if (requests.hasOverlap(user.getId(), start, end)) throw new BadRequestException("An existing regular leave request overlaps this range.");
        for (LocalDate d : dates) {
            // Manual historical entry may precede the attendance roster's creation, but not joining.
            LocalDate joining = user.getEmployeeProfile() == null ? null : user.getEmployeeProfile().getJoiningDate();
            if ((joining != null && d.isBefore(joining)) || !absent(user, emp, d)) throw new BadRequestException("Attendance or work evidence exists, or date precedes joining: " + d);
        }
        if (existing != null) {
            for (LocalDate d : workingDates(existing.getStartDate(), existing.getEndDate()))
                if (!dates.contains(d)) setState(user.getId(), d, "SUPPRESSED");
        }
        for (LocalDate d : dates) db.update("DELETE FROM uninformed_leave_day_state WHERE user_id=? AND absence_date=?", user.getId(), d);
        User reviewer = users.findById(SecurityUtils.getCurrentUserId()).orElseThrow();
        return merge(user,type,dates.get(0),dates.get(dates.size()-1),"MANUAL",req.getReason(),req.getAdminNote(),reviewer,existing);
    }
    public void suppress(LeaveRequest r) {
        for (LocalDate d : workingDates(r.getStartDate(),r.getEndDate())) setState(r.getUser().getId(),d,"SUPPRESSED");
    }
    // Remove covered dates; retain remaining portions as separate ranges with their original provenance.
    public void removeApprovedOverlap(LeaveRequest approved) {
        if (isType(approved.getLeaveType())) return;
        for (LeaveRequest r : entries(approved.getUser())) {
            if (r.getStartDate().isAfter(approved.getEndDate()) || r.getEndDate().isBefore(approved.getStartDate())) continue;
            removeRange(r,approved.getStartDate(),approved.getEndDate());
        }
    }
    private void removeRange(LeaveRequest r, LocalDate from, LocalDate to) {
        List<LocalDate> original = workingDates(r.getStartDate(),r.getEndDate());
        if (original.stream().noneMatch(d -> !d.isBefore(from) && !d.isAfter(to))) return;
        List<LocalDate> left = original.stream().filter(d -> d.isBefore(from)).toList();
        List<LocalDate> right = original.stream().filter(d -> d.isAfter(to)).toList();
        if (left.isEmpty() && right.isEmpty()) { requests.delete(r); return; }
        if (!left.isEmpty() && !right.isEmpty()) {
            LeaveRequest tail = LeaveRequest.builder().user(r.getUser()).leaveType(r.getLeaveType())
                    .recordSource(r.getRecordSource()).status(r.getStatus()).reason(r.getReason()).adminNote(r.getAdminNote())
                    .approver(r.getApprover()).reviewedBy(r.getReviewedBy()).reviewedAt(r.getReviewedAt()).appliedAt(r.getAppliedAt()).build();
            setRange(tail,right);
        }
        setRange(r,left.isEmpty()?right:left);
    }
    private void setRange(LeaveRequest r,List<LocalDate> dates) {
        r.setStartDate(dates.get(0)); r.setEndDate(dates.get(dates.size()-1));
        r.setDays(BigDecimal.valueOf(dates.size())); r.setUpdatedAt(OffsetDateTime.now()); requests.save(r);
    }
    private void evaluate(User user, AttendanceEmployee emp, LocalDate date, LeaveType type) {
        UUID id = user.getId();
        if ("SUPPRESSED".equals(state(id,date))) return;
        if (!working(date) || !eligible(user,emp,date) || !absent(user,emp,date)) { clearDeferred(id,date); return; }
        List<LeaveRequest> regular = requests.findByUserIdOrderByAppliedAtDesc(id).stream().filter(r -> !isType(r.getLeaveType()) && covers(r,date)).toList();
        if (regular.stream().anyMatch(r -> "Approved".equals(r.getStatus()))) { clearDeferred(id,date); return; }
        if (regular.stream().anyMatch(r -> "Pending".equals(r.getStatus()))) { setState(id,date,"DEFERRED"); return; }
        if (entries(user).stream().noneMatch(r -> covers(r,date))) merge(user,type,date,date,"AUTO",REASON,null,null,null);
        clearDeferred(id,date);
    }
    public void deferForReview(LeaveRequest r) {
        LocalDate start = db.queryForObject("SELECT start_date FROM uninformed_leave_control WHERE id=1",LocalDate.class);
        LocalDate from = r.getStartDate().isBefore(start) ? start : r.getStartDate();
        LocalDate to = r.getEndDate().isBefore(today()) ? r.getEndDate() : today().minusDays(1);
        if (to.isBefore(from)) return;
        for (LocalDate d : workingDates(from,to)) if (!"SUPPRESSED".equals(state(r.getUser().getId(),d)))
            setState(r.getUser().getId(),d,"DEFERRED");
    }
    // Run under the same DB lock as admin and employee leave writes; checkpoint advances atomically.
    @Transactional
    public void scanCompletedDays() {
        lock();
        LeaveType type = types.findByCode(CODE).orElseThrow();
        LocalDate next = db.queryForObject("SELECT next_date FROM uninformed_leave_control WHERE id=1",LocalDate.class);
        LocalDate today = today();
        List<AttendanceEmployee> roster = employees.findByIsActiveTrueOrderBySortOrderAscNameAsc();
        Map<UUID,AttendanceEmployee> linked = new HashMap<>();
        for (AttendanceEmployee emp : roster) if (emp.getUserId()!=null) linked.put(emp.getUserId(),emp);
        // Reconcile historical entries when attendance is corrected, without changing attendance itself.
        for (LeaveRequest r : requests.findByLeaveTypeCode(CODE)) {
            AttendanceEmployee emp = employees.findByUserId(r.getUser().getId()).orElse(null);
            if (emp == null) continue;
            List<LocalDate> dates = workingDates(r.getStartDate(),r.getEndDate());
            if (dates.isEmpty()) { requests.delete(r); continue; }
            if (r.getDays().compareTo(BigDecimal.valueOf(dates.size())) != 0 ||
                    !r.getStartDate().equals(dates.get(0)) || !r.getEndDate().equals(dates.get(dates.size()-1))) setRange(r, dates);
            // Re-fetch current intervals after each split, avoiding stale entities.
            // Manual records may cover today or future days; reconcile attendance only after each day ends.
            for (LocalDate d : dates) if (d.isBefore(today) && !absent(r.getUser(),emp,d)) {
                for (LeaveRequest current : entries(r.getUser())) if (covers(current,d)) removeRange(current,d,d);
            }
        }
        // Bounded catch-up per run avoids an unbounded transaction after extended downtime.
        int processed=0;
        while (next.isBefore(today) && processed++ < 31) {
            if (working(next)) for (AttendanceEmployee emp : linked.values()) {
                User user = users.findById(emp.getUserId()).orElse(null);
                if (user != null) evaluate(user,emp,next,type);
            }
            next=next.plusDays(1);
        }
        db.update("UPDATE uninformed_leave_control SET next_date=? WHERE id=1",next);
        record Deferred(UUID id, LocalDate date) {}
        List<Deferred> deferred = db.query("SELECT user_id,absence_date FROM uninformed_leave_day_state WHERE state='DEFERRED' AND absence_date<?",
                (rs,n)->new Deferred(rs.getObject(1,UUID.class),rs.getObject(2,LocalDate.class)),today);
        for (Deferred item : deferred) {
            AttendanceEmployee emp=linked.get(item.id()); User user=users.findById(item.id()).orElse(null);
            if (emp!=null && user!=null) evaluate(user,emp,item.date(),type); else clearDeferred(item.id(),item.date());
        }
    }
}
