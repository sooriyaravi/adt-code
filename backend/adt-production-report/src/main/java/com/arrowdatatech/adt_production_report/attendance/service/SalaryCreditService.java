package com.arrowdatatech.adt_production_report.attendance.service;

import com.arrowdatatech.adt_production_report.attendance.dto.*;
import com.arrowdatatech.adt_production_report.attendance.repository.SalaryPaymentStore;
import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

@Service
@RequiredArgsConstructor
public class SalaryCreditService {
    private final AttendanceService attendance;
    private final SalaryPaymentStore payments;
    public record RecordPayment(UUID employeeId, int year, int month, BigDecimal expectedAmount,
                                String paymentMethod, LocalDate creditedDate, String transactionId,
                                boolean confirmed) {}

    static void validateMonth(int year, int month) {
        if (year < 2000 || year > 9999 || month < 0 || month > 11)
            throw new BadRequestException("Invalid salary month.");
    }
    private static BigDecimal value(BigDecimal preferred, BigDecimal fallback) {
        return preferred == null ? fallback : preferred;
    }
    @Transactional(readOnly = true)
    public List<SalaryCreditRow> list(int year, int month) {
        validateMonth(year, month);
        return rows(year, month);
    }
    private List<SalaryCreditRow> rows(int year, int month) {
        MonthlyAttendanceResponse data = attendance.getMonthlyAttendance(year, month);
        Map<UUID,SalaryCreditRow> saved = new LinkedHashMap<>();
        for (SalaryCreditRow row : payments.findMonth(year, month)) saved.put(row.employeeId(), row);
        List<SalaryCreditRow> result = new ArrayList<>();
        for (AttendanceEmployeeResponse employee : data.getEmployees()) {
            UUID id = employee.getId();
            SalaryCreditRow paid = saved.remove(id);
            if (paid != null) { result.add(paid); continue; }
            SalaryDetailDto detail = data.getSalaryDetails().getOrDefault(id, new SalaryDetailDto());
            SalaryAmounts amounts = SalaryAmounts.calculate(value(detail.getBaseSalary(), value(employee.getBaseSalary(), new BigDecimal("5000"))),
                    value(detail.getIncentive(), BigDecimal.ZERO), value(detail.getAdvance(), BigDecimal.ZERO),
                    data.getAttendance().getOrDefault(id, Map.of()));
            String status = "credited".equalsIgnoreCase(detail.getSalaryStatus()) ? "LEGACY_CREDITED" :
                    "wip".equalsIgnoreCase(detail.getSalaryStatus()) ? "WIP" : "PENDING";
            result.add(new SalaryCreditRow(id,employee.getUserCode(),employee.getName(),employee.getCategory(),employee.getGpayNumber(),
                    amounts.baseSalary(),amounts.lossOfPay(),amounts.netSalary(),amounts.incentive(),amounts.advance(),amounts.totalSalary(),
                    status,Boolean.TRUE.equals(detail.getIsHidden()),null,null,null,null,null));
        }
        // Keep saved payment history visible even if the employee is no longer active.
        result.addAll(saved.values());
        return result;
    }
    @Transactional
    public SalaryCreditRow record(RecordPayment request) {
        validateMonth(request.year(), request.month());
        LocalDate today = LocalDate.now(AttendanceDuration.IST);
        YearMonth period = YearMonth.of(request.year(), request.month()+1);
        if (period.isAfter(YearMonth.from(today)) || request.creditedDate()==null || request.creditedDate().isBefore(period.atDay(1)) || request.creditedDate().isAfter(today))
            throw new BadRequestException("Enter an actual payment date within or after the salary month, not in the future.");
        if (request.employeeId()==null || !request.confirmed()) throw new BadRequestException("Confirm the payment was already made externally.");
        String method = request.paymentMethod();
        if (method==null || !Set.of("GPAY","BANK_TRANSFER","CASH").contains(method)) throw new BadRequestException("Select a valid payment method.");
        String reference = request.transactionId()==null ? null : request.transactionId().trim();
        if (reference!=null && reference.isEmpty()) reference=null;
        if (reference!=null && reference.toUpperCase(Locale.ROOT).startsWith("TEST-"))
            throw new BadRequestException("Test references cannot be used to record real salary payments.");
        if ((reference==null && !"CASH".equals(method)) || (reference!=null && reference.length()>150))
            throw new BadRequestException("Enter a valid transaction reference (required for GPay and bank transfer, maximum 150 characters).");
        payments.lockMonth(request.year(), request.month());
        SalaryCreditRow row = rows(request.year(),request.month()).stream().filter(x -> x.employeeId().equals(request.employeeId())).findFirst()
                .orElseThrow(() -> new BadRequestException("Employee not available for this salary month."));
        if (!Set.of("PENDING","WIP").contains(row.status())) throw new BadRequestException("Salary already marked credited. Verify payment history; do not pay again.");
        if (row.totalSalary().signum()<=0 || row.totalSalary().compareTo(new BigDecimal("9999999999.99"))>0 || request.expectedAmount()==null || row.totalSalary().compareTo(request.expectedAmount())!=0)
            throw new BadRequestException("Salary is invalid or changed. Refresh and reconcile the actual payment before recording.");
        payments.insert(request.year(),request.month(),row,method,request.creditedDate(),reference,SecurityUtils.getCurrentUserId());
        return payments.findMonth(request.year(),request.month()).stream().filter(x -> x.employeeId().equals(request.employeeId())).findFirst().orElseThrow();
    }
}
