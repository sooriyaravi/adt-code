package com.arrowdatatech.adt_production_report.attendance.repository;

import com.arrowdatatech.adt_production_report.attendance.dto.SalaryCreditRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class SalaryPaymentStore {
    private final JdbcTemplate db;

    /** Serialize manual payment recording, attendance salary edits and month clearing across instances. */
    public void lockMonth(int year, int month) {
        db.query("SELECT pg_advisory_xact_lock(194203, ?)", rs -> { rs.next(); return null; }, year * 12 + month);
    }

    public List<SalaryCreditRow> findMonth(int year, int month) {
        return db.query("SELECT * FROM salary_payments WHERE year=? AND month=? ORDER BY employee_name, employee_id", (rs,n) ->
                new SalaryCreditRow(rs.getObject("employee_id", UUID.class), rs.getString("employee_code"),
                        rs.getString("employee_name"), rs.getString("employee_role"), rs.getString("gpay_number"),
                        rs.getBigDecimal("base_salary"), rs.getBigDecimal("loss_of_pay"), rs.getBigDecimal("net_salary"),
                        rs.getBigDecimal("incentive"), rs.getBigDecimal("advance"), rs.getBigDecimal("paid_amount"),
                        "CREDITED", false, rs.getString("payment_method"), rs.getObject("credited_date", LocalDate.class),
                        rs.getString("transaction_id"), rs.getObject("recorded_by", UUID.class),
                        rs.getObject("recorded_at", OffsetDateTime.class)), year, month);
    }

    public boolean exists(UUID employee, int year, int month) {
        return Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM salary_payments WHERE employee_id=? AND year=? AND month=?)", Boolean.class, employee, year, month));
    }

    public boolean hasCredited(int year, int month) {
        return Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM salary_payments WHERE year=? AND month=?) OR EXISTS(SELECT 1 FROM attendance_salary_details WHERE year=? AND month=? AND salary_status='credited')", Boolean.class, year, month, year, month));
    }

    public void insert(int year, int month, SalaryCreditRow row, String method, LocalDate date, String reference, UUID actor) {
        db.update("""
                INSERT INTO salary_payments(employee_id,year,month,employee_code,employee_name,employee_role,gpay_number,
                  base_salary,loss_of_pay,net_salary,incentive,advance,paid_amount,payment_method,credited_date,transaction_id,recorded_by)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """, row.employeeId(),year,month,row.userCode(),row.name(),row.category(),row.gpayNumber(),row.baseSalary(),
                row.lossOfPay(),row.netSalary(),row.incentive(),row.advance(),row.totalSalary(),method,date,reference,actor);
        db.update("""
                INSERT INTO attendance_salary_details(employee_id,year,month,base_salary,incentive,advance,salary_status,is_hidden,updated_at)
                VALUES (?,?,?,?,?,?,'credited',?,NOW())
                ON CONFLICT (employee_id,year,month) DO UPDATE SET base_salary=EXCLUDED.base_salary,
                   incentive=EXCLUDED.incentive,advance=EXCLUDED.advance,salary_status='credited',updated_at=NOW()
                """, row.employeeId(),year,month,row.baseSalary(),row.incentive(),row.advance(),row.hidden());
    }
}
