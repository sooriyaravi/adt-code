package com.arrowdatatech.adt_production_report.attendance.service;

import com.arrowdatatech.adt_production_report.attendance.dto.*;
import com.arrowdatatech.adt_production_report.attendance.entity.AttendanceEmployee;
import com.arrowdatatech.adt_production_report.attendance.entity.AttendanceRecord;
import com.arrowdatatech.adt_production_report.attendance.entity.AttendanceSalaryDetail;
import com.arrowdatatech.adt_production_report.attendance.repository.*;
import com.arrowdatatech.adt_production_report.role.repository.UserRoleAssignmentRepository;
import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.common.exception.ResourceNotFoundException;
import com.arrowdatatech.adt_production_report.user.repository.UserRepository;
import com.arrowdatatech.adt_production_report.user.entity.User;
import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AttendanceService {

    private final AttendanceEmployeeRepository employeeRepository;
    private final AttendanceRecordRepository   recordRepository;
    private final AttendanceSalaryDetailRepository salaryRepository;
    private final UserRoleAssignmentRepository roleAssignmentRepository;
    private final UserRepository userRepository;
    private final SalaryPaymentStore salaryPayments;
    private final com.arrowdatatech.adt_production_report.common.audit.repository.ActivityLogRepository activityLogRepository;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    // ─────────────────────────────────────────────
    // GET ALL EMPLOYEES (active)
    // ─────────────────────────────────────────────
    @Transactional(readOnly = true)
    public List<AttendanceEmployeeResponse> getEmployees(
            String category, String name) {
        return employeeRepository
                .searchEmployees(
                        (category != null && !category.isBlank())
                                ? category : null,
                        (name != null && !name.isBlank())
                                ? name : null)
                .stream()
                .map(this::toEmployeeResponse)
                .sorted((e1, e2) -> {
                    int p1 = getRolePriority(e1.getCategory());
                    int p2 = getRolePriority(e2.getCategory());
                    if (p1 != p2) {
                        return Integer.compare(p1, p2);
                    }
                    String name1 = e1.getName() != null ? e1.getName() : "";
                    String name2 = e2.getName() != null ? e2.getName() : "";
                    return name1.compareToIgnoreCase(name2);
                })
                .collect(Collectors.toList());
    }

    // ─────────────────────────────────────────────
    // CREATE EMPLOYEE
    // ─────────────────────────────────────────────
    @Transactional
    public AttendanceEmployeeResponse createEmployee(
            CreateAttendanceEmployeeRequest request) {

        if (request.getName() == null || request.getName().isBlank()) {
            throw new BadRequestException("Employee name is required.");
        }

        int sortOrder = (int) employeeRepository.count() + 1;

        AttendanceEmployee emp = AttendanceEmployee.builder()
                .name(request.getName().trim())
                .category(request.getCategory() != null
                        ? request.getCategory() : "Operator")
                .gpayNumber(request.getGpayNumber())
                .baseSalary(request.getBaseSalary() != null
                        ? request.getBaseSalary()
                        : new BigDecimal("5000.00"))
                .isActive(true)
                .sortOrder(sortOrder)
                .updatedAt(OffsetDateTime.now())
                .build();

        emp = employeeRepository.save(emp);
        log.info("Attendance employee created: {}", emp.getName());
        return toEmployeeResponse(emp);
    }

    // ─────────────────────────────────────────────
    // UPDATE EMPLOYEE
    // ─────────────────────────────────────────────
    @Transactional
    public AttendanceEmployeeResponse updateEmployee(
            UUID id, CreateAttendanceEmployeeRequest request) {

        AttendanceEmployee emp = employeeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "AttendanceEmployee", "id", id));

        if (request.getName() != null && !request.getName().isBlank()) {
            emp.setName(request.getName().trim());
        }
        if (request.getCategory() != null) {
            emp.setCategory(request.getCategory());
        }
        if (request.getGpayNumber() != null) {
            emp.setGpayNumber(request.getGpayNumber());
        }
        if (request.getBaseSalary() != null) {
            emp.setBaseSalary(request.getBaseSalary());
        }
        emp.setUpdatedAt(OffsetDateTime.now());
        employeeRepository.save(emp);
        return toEmployeeResponse(emp);
    }

    // ─────────────────────────────────────────────
    // DELETE EMPLOYEE (soft delete)
    // ─────────────────────────────────────────────
    @Transactional
    public void deleteEmployee(UUID id) {
        AttendanceEmployee emp = employeeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "AttendanceEmployee", "id", id));
        emp.setIsActive(false);
        emp.setUpdatedAt(OffsetDateTime.now());
        employeeRepository.save(emp);
        log.info("Attendance employee soft-deleted: {}", emp.getName());
    }

    // ─────────────────────────────────────────────
    // GET MONTHLY ATTENDANCE
    // Returns all employees + their attendance records
    // for the requested month + salary details
    // ─────────────────────────────────────────────
    @Transactional(readOnly = true)
    public MonthlyAttendanceResponse getMonthlyAttendance(
            int year, int month) {

        List<AttendanceEmployee> employees =
                employeeRepository
                        .findByIsActiveTrueOrderBySortOrderAscNameAsc();

        // Date range for the month
        LocalDate start = LocalDate.of(year, month + 1, 1);
        LocalDate end   = start.withDayOfMonth(
                start.lengthOfMonth());

        // All records for this month
        List<AttendanceRecord> records =
                recordRepository.findByAttendanceDateBetween(start, end);

        // Build map: employeeId -> (day -> status)
        Map<UUID, Map<Integer, String>> attendanceMap = new HashMap<>();
        employees.forEach(e -> attendanceMap.put(e.getId(), new HashMap<>()));

        Map<UUID, Map<Integer, AttendanceRecordResponse>> attendanceTimes = new HashMap<>();
        Map<UUID, Set<Integer>> explicitDays = new HashMap<>();
        OffsetDateTime now = OffsetDateTime.now();
        records.forEach(r -> {
            UUID empId = r.getEmployee().getId();
            int  day   = r.getAttendanceDate().getDayOfMonth();
            if (attendanceMap.containsKey(empId)) {
                attendanceMap.get(empId).put(day, effectiveStatus(r, now));
                if (r.isDurationBased() || r.getMarkedBy() != null) explicitDays.computeIfAbsent(empId, ignored -> new HashSet<>()).add(day);
                attendanceTimes.computeIfAbsent(empId, ignored -> new HashMap<>())
                        .put(day, toRecordResponse(r.getEmployee(), r));
            }
        });

        // Auto-fill Sundays as PH, and past days as 'A' if not explicitly marked
        LocalDate today = LocalDate.now(AttendanceDuration.IST);
        int daysInMonth = start.lengthOfMonth();
        for (int d = 1; d <= daysInMonth; d++) {
            LocalDate date = LocalDate.of(year, month + 1, d);
            boolean isSunday = date.getDayOfWeek().getValue() == 7;
            int finalD = d;

            if (isSunday) {
                attendanceMap.forEach((empId, dayMap) -> {
                    String status = dayMap.get(finalD);
                    if (status == null || ((status.isBlank() || "A".equals(status))
                            && !explicitDays.getOrDefault(empId, Set.of()).contains(finalD))) {
                        dayMap.put(finalD, "PH");
                    }
                });
            } else if (!date.isAfter(today)) {
                attendanceMap.forEach((empId, dayMap) -> {
                    String status = dayMap.get(finalD);
                    if (status == null || (status.isBlank() && !explicitDays.getOrDefault(empId, Set.of()).contains(finalD))) {
                        dayMap.put(finalD, "A");
                    }
                });
            }
        }

        // Load salary details
        List<AttendanceSalaryDetail> salaries = salaryRepository
                .findByYearAndMonth((short) year, (short) month);

        Map<UUID, SalaryDetailDto> salaryMap = new HashMap<>();
        salaries.forEach(s -> salaryMap.put(
                s.getEmployee().getId(),
                SalaryDetailDto.builder()
                        .baseSalary(s.getBaseSalary())
                        .incentive(s.getIncentive())
                        .advance(s.getAdvance())
                        .salaryStatus(s.getSalaryStatus())
                        .isHidden(s.getIsHidden())
                        .build()
        ));

        // Preserve recorded salary amounts even when attendance is corrected later.
        for (SalaryCreditRow payment : salaryPayments.findMonth(year, month)) {
            SalaryDetailDto detail = salaryMap.getOrDefault(payment.employeeId(), new SalaryDetailDto());
            detail.setBaseSalary(payment.baseSalary());
            detail.setIncentive(payment.incentive());
            detail.setAdvance(payment.advance());
            detail.setSalaryStatus("credited");
            detail.setPaymentAmount(payment.totalSalary());
            detail.setPaymentLossOfPay(payment.lossOfPay());
            detail.setPaymentNetSalary(payment.netSalary());
            salaryMap.put(payment.employeeId(), detail);
        }

        List<AttendanceEmployeeResponse> empResponses = employees.stream()
                .map(this::toEmployeeResponse)
                .sorted((e1, e2) -> {
                    int p1 = getRolePriority(e1.getCategory());
                    int p2 = getRolePriority(e2.getCategory());
                    if (p1 != p2) {
                        return Integer.compare(p1, p2);
                    }
                    String name1 = e1.getName() != null ? e1.getName() : "";
                    String name2 = e2.getName() != null ? e2.getName() : "";
                    return name1.compareToIgnoreCase(name2);
                })
                .collect(Collectors.toList());

        return MonthlyAttendanceResponse.builder()
                .year(year)
                .month(month)
                .employees(empResponses)
                .attendance(attendanceMap)
                .attendanceTimes(attendanceTimes)
                .salaryDetails(salaryMap)
                .build();
    }

    // ─────────────────────────────────────────────
    // CLEAR MONTHLY ATTENDANCE (delete records & salary details)
    // ─────────────────────────────────────────────
    @Transactional
    public void clearMonthlyAttendance(int year, int month) {
        salaryPayments.lockMonth(year, month);
        if (salaryPayments.hasCredited(year, month)) throw new BadRequestException("Cannot clear a month with credited salaries. Payment history must be preserved.");
        log.info("Admin clearing all attendance records and salary details for year: {}, month: {}", year, month);

        LocalDate start = LocalDate.of(year, month + 1, 1);
        LocalDate end   = start.withDayOfMonth(start.lengthOfMonth());

        // 1. Delete all AttendanceRecord records for this month
        recordRepository.deleteByAttendanceDateBetween(start, end);

        // 2. Delete all AttendanceSalaryDetail records for this month
        salaryRepository.deleteByYearAndMonth((short) year, (short) month);
    }

    // ─────────────────────────────────────────────
    // SAVE MONTHLY ATTENDANCE (bulk upsert)
    // Called when user navigates away or clicks Save
    // ─────────────────────────────────────────────
    @Transactional
    public void saveMonthlyAttendance(BulkAttendanceRequest request) {
        int year  = request.getYear();
        int month = request.getMonth();

        LocalDate start = LocalDate.of(year, month + 1, 1);
        LocalDate end   = start.withDayOfMonth(start.lengthOfMonth());

        // Load all existing records for this month
        List<AttendanceRecord> existing =
                recordRepository.findByAttendanceDateBetween(start, end);

        Map<String, AttendanceRecord> existingMap = existing.stream()
                .filter(r -> r != null && r.getEmployee() != null)
                .collect(Collectors.toMap(
                        r -> r.getEmployee().getId() + "_" + r.getAttendanceDate(),
                        r -> r
                ));

        if (request.getAttendance() == null) return;

        request.getAttendance().forEach((empId, dayMap) -> {
            AttendanceEmployee emp = employeeRepository
                    .findById(empId).orElse(null);
            if (emp == null) return;

            dayMap.forEach((day, status) -> {
                LocalDate date = LocalDate.of(year, month + 1, day);
                String key = empId + "_" + date;

                AttendanceRecord record = existingMap.get(key);
                if (record == null) {
                    record = AttendanceRecord.builder()
                            .employee(emp)
                            .attendanceDate(date)
                            .status(status != null ? status : "")
                            .updatedAt(OffsetDateTime.now())
                            .build();
                } else {
                    record.setStatus(status != null ? status : "");
                    record.setUpdatedAt(OffsetDateTime.now());
                }
                record.setDurationBased(false);
                record.setMarkedBy(userRepository.getReferenceById(SecurityUtils.getCurrentUserId()));
                recordRepository.save(record);
            });
        });

        log.info("Bulk attendance saved for {}/{}, {} employees",
                month + 1, year,
                request.getAttendance().size());
    }

    // ─────────────────────────────────────────────
    // UPDATE SINGLE CELL — real-time cell update
    // Called on every cell click for instant persistence
    // ─────────────────────────────────────────────
    @Transactional
    public void updateSingleCell(UUID employeeId,
                                 LocalDate date,
                                 String status) {

        AttendanceEmployee emp = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "AttendanceEmployee", "id", employeeId));

        AttendanceRecord record = recordRepository
                .findByEmployeeIdAndAttendanceDate(employeeId, date)
                .orElse(null);

        if (record == null) {
            record = AttendanceRecord.builder()
                    .employee(emp)
                    .attendanceDate(date)
                    .status(status != null ? status : "")
                    .updatedAt(OffsetDateTime.now())
                    .build();
        } else {
            record.setStatus(status != null ? status : "");
            record.setUpdatedAt(OffsetDateTime.now());
        }
        record.setDurationBased(false);
        record.setMarkedBy(userRepository.getReferenceById(SecurityUtils.getCurrentUserId()));
        recordRepository.save(record);
    }

    // ─────────────────────────────────────────────
    // QUICK MARK DAY — mark all employees for one day
    // ─────────────────────────────────────────────
    @Transactional
    public void quickMarkDay(int year, int month,
                             int day, String status) {

        LocalDate date = LocalDate.of(year, month + 1, day);
        List<AttendanceEmployee> employees =
                employeeRepository
                        .findByIsActiveTrueOrderBySortOrderAscNameAsc();

        employees.forEach(emp -> {
            AttendanceRecord record = recordRepository
                    .findByEmployeeIdAndAttendanceDate(emp.getId(), date)
                    .orElse(null);

            if (record == null) {
                record = AttendanceRecord.builder()
                        .employee(emp)
                        .attendanceDate(date)
                        .status(status)
                        .updatedAt(OffsetDateTime.now())
                        .build();
            } else {
                record.setStatus(status);
                record.setUpdatedAt(OffsetDateTime.now());
            }
            record.setDurationBased(false);
            record.setMarkedBy(userRepository.getReferenceById(SecurityUtils.getCurrentUserId()));
            recordRepository.save(record);
        });

        log.info("Quick mark: {} employees marked '{}' for {}",
                employees.size(), status, date);
    }

    // ─────────────────────────────────────────────
    // UPDATE SALARY DETAIL (upsert)
    // ─────────────────────────────────────────────
    @Transactional
    public SalaryDetailDto updateSalaryDetail(
            UpdateSalaryDetailRequest request) {

        AttendanceEmployee emp = employeeRepository
                .findById(request.getEmployeeId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "AttendanceEmployee", "id",
                        request.getEmployeeId()));

        if (request.getYear()==null || request.getMonth()==null) throw new BadRequestException("Salary month is required.");
        SalaryCreditService.validateMonth(request.getYear(), request.getMonth());
        short year  = request.getYear().shortValue();
        short month = request.getMonth().shortValue();
        salaryPayments.lockMonth(year, month);

        AttendanceSalaryDetail detail = salaryRepository
                .findByEmployeeIdAndYearAndMonth(emp.getId(), year, month)
                .orElse(null);

        boolean recorded = salaryPayments.exists(emp.getId(), year, month);
        boolean legacyCredited = detail != null && "credited".equals(detail.getSalaryStatus());
        if (recorded || legacyCredited) {
            if (detail == null || (request.getSalaryStatus()!=null && !"credited".equals(request.getSalaryStatus())) ||
                (request.getBaseSalary()!=null && (detail.getBaseSalary()==null || request.getBaseSalary().compareTo(detail.getBaseSalary())!=0)) ||
                (request.getIncentive()!=null && request.getIncentive().compareTo(detail.getIncentive())!=0) ||
                (request.getAdvance()!=null && request.getAdvance().compareTo(detail.getAdvance())!=0))
                throw new BadRequestException("Credited salary is locked. Contact payroll administration for reconciliation.");
        } else if ("credited".equals(request.getSalaryStatus())) {
            throw new BadRequestException("Record completed payments on the Salary Credit page.");
        }
        if (detail == null) {
            detail = AttendanceSalaryDetail.builder()
                    .employee(emp)
                    .year(year)
                    .month(month)
                    .incentive(BigDecimal.ZERO)
                    .advance(BigDecimal.ZERO)
                    .salaryStatus("pending")
                    .isHidden(false)
                    .updatedAt(OffsetDateTime.now())
                    .build();
        }

        if (request.getBaseSalary() != null) {
            detail.setBaseSalary(request.getBaseSalary());
        }
        if (request.getIncentive() != null) {
            detail.setIncentive(request.getIncentive());
        }
        if (request.getAdvance() != null) {
            detail.setAdvance(request.getAdvance());
        }
        if (request.getSalaryStatus() != null) {
            detail.setSalaryStatus(request.getSalaryStatus());
        }
        if (request.getIsHidden() != null) {
            detail.setIsHidden(request.getIsHidden());
        }
        detail.setUpdatedAt(OffsetDateTime.now());
        detail = salaryRepository.save(detail);

        return SalaryDetailDto.builder()
                .baseSalary(detail.getBaseSalary())
                .incentive(detail.getIncentive())
                .advance(detail.getAdvance())
                .salaryStatus(detail.getSalaryStatus())
                .isHidden(detail.getIsHidden())
                .build();
    }

    // ─────────────────────────────────────────────
    // MANUAL CHECK-IN / CHECK-OUT METHODS
    // ─────────────────────────────────────────────

    @Transactional(readOnly = true)
    public AttendanceRecordResponse getTodayRecord(UUID userId) {
        AttendanceEmployee emp = employeeRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("AttendanceEmployee", "userId", userId));

        AttendanceRecord record = recordRepository
                .findByEmployeeIdAndAttendanceDate(emp.getId(), LocalDate.now(AttendanceDuration.IST))
                .orElse(null);

        return toRecordResponse(emp, record);
    }

    @Transactional
    public AttendanceRecordResponse checkIn(UUID userId) {
        AttendanceEmployee emp = employeeRepository.lockByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("AttendanceEmployee", "userId", userId));

        LocalDate today = LocalDate.now(AttendanceDuration.IST);
        AttendanceRecord record = recordRepository
                .lockForCorrection(emp.getId(), today)
                .orElse(null);

        if (record == null) {
            record = AttendanceRecord.builder()
                    .employee(emp)
                    .attendanceDate(today)
                    .status("A")
                    .durationBased(true)
                    .checkInTime(OffsetDateTime.now())
                    .updatedAt(OffsetDateTime.now())
                    .build();
        } else {
            if (record.getCheckInTime() != null) {
                throw new BadRequestException("You have already checked in today at " + record.getCheckInTime());
            }
            record.setCheckInTime(OffsetDateTime.now());
            if (record.getMarkedBy() == null && ("A".equals(record.getStatus()) || record.getStatus().isBlank())) {
                record.setDurationBased(true);
                record.setStatus("A");
            }
            record.setUpdatedAt(OffsetDateTime.now());
        }

        record = recordRepository.save(record);
        return toRecordResponse(emp, record);
    }

    @Transactional
    public AttendanceRecordResponse checkOut(UUID userId) {
        AttendanceEmployee emp = employeeRepository.lockByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("AttendanceEmployee", "userId", userId));

        LocalDate today = LocalDate.now(AttendanceDuration.IST);
        AttendanceRecord record = recordRepository
                .lockForCorrection(emp.getId(), today)
                .orElseThrow(() -> new BadRequestException("You must check in first before checking out."));

        if (record.getCheckInTime() == null) {
            throw new BadRequestException("You must check in first before checking out.");
        }
        if (record.getCheckOutTime() != null) {
            throw new BadRequestException("You have already checked out today at " + record.getCheckOutTime());
        }

        record.setCheckOutTime(OffsetDateTime.now());
        if (record.isDurationBased()) record.setStatus(effectiveStatus(record, OffsetDateTime.now()));
        record.setUpdatedAt(OffsetDateTime.now());
        record = recordRepository.save(record);
        return toRecordResponse(emp, record);
    }

    @Transactional(readOnly = true)
    public List<AttendanceRecordResponse> getDailyCheckIns(LocalDate date) {
        List<AttendanceEmployee> employees = employeeRepository.findByIsActiveTrueOrderBySortOrderAscNameAsc();
        List<AttendanceRecord> records = recordRepository.findByAttendanceDateBetween(date, date);

        Map<UUID, AttendanceRecord> recordMap = records.stream()
                .filter(r -> r != null && r.getEmployee() != null)
                .collect(Collectors.toMap(r -> r.getEmployee().getId(), r -> r));

        return employees.stream()
                .map(emp -> toRecordResponse(emp, recordMap.get(emp.getId())))
                .collect(Collectors.toList());
    }

    @Transactional
    public AttendanceRecordResponse adminRecheckIn(UUID userId) {
        AttendanceEmployee emp = employeeRepository.lockByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("AttendanceEmployee", "userId", userId));

        LocalDate today = LocalDate.now(AttendanceDuration.IST);
        AttendanceRecord record = recordRepository
                .lockForCorrection(emp.getId(), today)
                .orElseThrow(() -> new BadRequestException("No attendance record found for today."));

        record.setCheckOutTime(null);
        if (record.isDurationBased()) record.setStatus(effectiveStatus(record, OffsetDateTime.now()));
        record.setUpdatedAt(OffsetDateTime.now());
        record = recordRepository.save(record);

        return toRecordResponse(emp, record);
    }

    /** Attendance only: never changes Workwise sessions or salary payment records. */
    @Transactional
    public AttendanceRecordResponse correctAttendance(UUID employeeId, LocalDate date,
            AttendanceTimeCorrectionRequest request) {
        if (!SecurityUtils.isAdmin()) throw new org.springframework.security.access.AccessDeniedException("Admin only");
        if (date == null || date.isAfter(LocalDate.now(AttendanceDuration.IST)))
            throw new BadRequestException("Select today or a previous date.");
        if (request == null || request.reason() == null || request.reason().isBlank() || request.reason().length() > 500)
            throw new BadRequestException("Enter a correction reason (maximum 500 characters).");
        AttendanceEmployee emp = employeeRepository.lockById(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException("AttendanceEmployee", "id", employeeId));
        AttendanceRecord record = recordRepository.lockForCorrection(employeeId, date).orElse(null);
        OffsetDateTime oldIn = record == null ? null : record.getCheckInTime();
        OffsetDateTime oldOut = record == null ? null : record.getCheckOutTime();
        if (!sameTime(oldIn, request.expectedCheckIn()) || !sameTime(oldOut, request.expectedCheckOut()))
            throw new BadRequestException("Attendance changed. Close and reopen the correction to get the latest times.");
        OffsetDateTime now = OffsetDateTime.now();
        var corrected = AttendanceTimeCorrectionPolicy.apply(request.action(), date, now,
                oldIn, oldOut, request.checkIn(), request.checkOut());
        OffsetDateTime in = corrected.in(), out = corrected.out();
        if (record == null && in == null) throw new BadRequestException("No attendance time to reset.");
        String beforeStatus = record == null ? null : effectiveStatus(record, now);
        boolean beforeDuration = record != null && record.isDurationBased();
        if (record == null) record = AttendanceRecord.builder().employee(emp).attendanceDate(date).build();
        record.setCheckInTime(in);
        record.setCheckOutTime(out);
        record.setDurationBased(true);
        record.setMarkedBy(null);
        record.setStatus(AttendanceDuration.status(date, in, out, now));
        record.setUpdatedAt(now);
        record = recordRepository.save(record);
        var changes = objectMapper.createObjectNode();
        changes.put("action", request.action()); changes.put("date", date.toString()); changes.put("reason", request.reason().trim());
        changes.put("oldCheckIn", oldIn == null ? null : oldIn.toString()); changes.put("oldCheckOut", oldOut == null ? null : oldOut.toString());
        changes.put("newCheckIn", in == null ? null : in.toString()); changes.put("newCheckOut", out == null ? null : out.toString());
        changes.put("oldStatus", beforeStatus); changes.put("newStatus", record.getStatus()); changes.put("oldDurationBased", beforeDuration);
        // Save the audit entry in the same transaction so a correction cannot succeed without its history.
        activityLogRepository.save(com.arrowdatatech.adt_production_report.common.audit.entity.ActivityLog.builder()
                .user(userRepository.getReferenceById(SecurityUtils.getCurrentUserId()))
                .action("UPDATE").entityType("attendance").entityId(record.getId())
                .entityLabel(emp.getName() + " / " + date).changes(changes.toString()).build());
        return toRecordResponse(emp, record);
    }

    private static boolean sameTime(OffsetDateTime left, OffsetDateTime right) {
        return left == null ? right == null : right != null && left.isEqual(right);
    }

    private String effectiveStatus(AttendanceRecord record, OffsetDateTime now) {
        return record.isDurationBased()
                ? AttendanceDuration.status(record.getAttendanceDate(), record.getCheckInTime(), record.getCheckOutTime(), now)
                : record.getStatus();
    }

    private AttendanceRecordResponse toRecordResponse(AttendanceEmployee emp, AttendanceRecord record) {
        if (record == null) {
            return AttendanceRecordResponse.builder()
                    .employeeId(emp.getId())
                    .userId(emp.getUserId())
                    .employeeName(emp.getName())
                    .attendanceDate(LocalDate.now(AttendanceDuration.IST))
                    .status("")
                    .build();
        }
        return AttendanceRecordResponse.builder()
                .id(record.getId())
                .employeeId(emp.getId())
                .userId(emp.getUserId())
                .employeeName(emp.getName())
                .attendanceDate(record.getAttendanceDate())
                .status(effectiveStatus(record, OffsetDateTime.now()))
                .checkInTime(record.getCheckInTime())
                .checkOutTime(record.getCheckOutTime())
                .build();
    }

    // ─────────────────────────────────────────────
    // PRIVATE HELPERS
    // ─────────────────────────────────────────────

    private String getEmployeeRoleName(AttendanceEmployee e) {
        if (e.getUserId() != null) {
            List<String> roles = roleAssignmentRepository.findRoleNamesByUserId(e.getUserId());
            if (!roles.isEmpty()) {
                return roles.get(0);
            }
        }
        return e.getCategory();
    }

    private String getEmployeeUserCode(AttendanceEmployee e) {
        if (e.getUserId() != null) {
            return userRepository.findById(e.getUserId())
                    .map(User::getUserCode)
                    .orElse("—");
        }
        return "—";
    }

    private AttendanceEmployeeResponse toEmployeeResponse(
            AttendanceEmployee e) {
        return AttendanceEmployeeResponse.builder()
                .id(e.getId())
                .userCode(getEmployeeUserCode(e))
                .name(e.getName())
                .category(getEmployeeRoleName(e))
                .gpayNumber(e.getGpayNumber())
                .baseSalary(e.getBaseSalary())
                .sortOrder(e.getSortOrder())
                .build();
    }

    private int getRolePriority(String role) {
        if (role == null) return 99;
        String r = role.toLowerCase().trim();
        if (r.contains("admin")) return 1;
        if (r.contains("team leader")) return 2;
        if (r.contains("manager") || r.contains("management")) return 3;
        if (r.contains("employee")) return 4;
        return 5;
    }
}