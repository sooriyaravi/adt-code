package com.arrowdatatech.adt_production_report.payroll;

import com.arrowdatatech.adt_production_report.attendance.dto.SalaryCreditRow;
import com.arrowdatatech.adt_production_report.attendance.repository.SalaryPaymentStore;
import com.arrowdatatech.adt_production_report.attendance.service.AttendanceDuration;
import com.arrowdatatech.adt_production_report.attendance.service.SalaryCreditService;
import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class PayrollTestService {
    private final JdbcTemplate db;
    private final SalaryCreditService salaries;
    private final SalaryPaymentStore payments;
    private final PayrollBankService banks;
    private final BankPaymentService mock;
    private final PayrollAdminAccess adminAccess;
    public PayrollTestService(JdbcTemplate db,SalaryCreditService salaries,SalaryPaymentStore payments,PayrollBankService banks,BankPaymentService mock,PayrollAdminAccess adminAccess) {
        this.db=db;this.salaries=salaries;this.payments=payments;this.banks=banks;this.mock=mock;this.adminAccess=adminAccess;
    }
    public record Selection(UUID employeeId,BigDecimal expectedAmount,UUID bankVersion) {}
    public record Prepare(int year,int month,LocalDate scheduledDate,List<Selection> employees,boolean confirmed) {}
    public record Run(UUID failEmployeeId,boolean confirmed) {}
    public record Config(String provider,boolean autoTest,boolean encryptionReady,String mode,boolean liveEnabled) {}
    public record ChangeConfig(String provider,boolean autoTest) {}
    public record Item(UUID employeeId,String employeeName,BigDecimal amount,String bankName,String last4,UUID bankVersion,String status,String testReference) {}
    public record Batch(UUID id,int year,int month,String status,LocalDate scheduledDate,UUID createdBy,OffsetDateTime createdAt,UUID approvedBy,OffsetDateTime approvedAt,OffsetDateTime executedAt,List<Item> items) {}
    public record Event(String event,UUID actor,String detail,OffsetDateTime createdAt) {}
    public record MonthData(List<PayrollBankService.BankSummary> banks,List<Batch> batches,Config config) {}
    private static LocalDate today(){return LocalDate.now(AttendanceDuration.IST);}
    private static void check(boolean ok,String message){if(!ok)throw new BadRequestException(message);}
    private static void month(int y,int m){check(y>=2000&&y<=9999&&m>=0&&m<=11,"Invalid salary month.");}
    private static final RowMapper<Item> ITEM=(rs,n)->new Item(rs.getObject("employee_id",UUID.class),rs.getString("employee_name"),rs.getBigDecimal("amount"),rs.getString("bank_name"),rs.getString("account_last4"),rs.getObject("bank_version",UUID.class),rs.getString("status"),rs.getString("test_reference"));
    private static final RowMapper<Batch> HEADER=(rs,n)->new Batch(rs.getObject("id",UUID.class),rs.getInt("year"),rs.getInt("month"),rs.getString("status"),rs.getObject("scheduled_date",LocalDate.class),rs.getObject("created_by",UUID.class),rs.getObject("created_at",OffsetDateTime.class),rs.getObject("approved_by",UUID.class),rs.getObject("approved_at",OffsetDateTime.class),rs.getObject("executed_at",OffsetDateTime.class),List.of());
    private Batch items(Batch h){return new Batch(h.id(),h.year(),h.month(),h.status(),h.scheduledDate(),h.createdBy(),h.createdAt(),h.approvedBy(),h.approvedAt(),h.executedAt(),db.query("SELECT * FROM payroll_test_items WHERE batch_id=? ORDER BY employee_name,employee_id",ITEM,h.id()));}
    private Batch header(UUID id,boolean lock){return db.query("SELECT * FROM payroll_test_batches WHERE id=?"+(lock?" FOR UPDATE":""),HEADER,id).stream().findFirst().orElseThrow(()->new BadRequestException("Test batch not found."));}
    private Batch locked(UUID id){Batch h=header(id,false);payments.lockMonth(h.year(),h.month());return items(header(id,true));}
    public Config config(){return db.queryForObject("SELECT provider,auto_test FROM payroll_test_config WHERE id=1",(rs,n)->new Config(rs.getString(1),rs.getBoolean(2),banks.encryptionReady(),"TEST_ONLY",false));}
    @Transactional
    public Config configure(ChangeConfig r){check(r!=null&&r.provider()!=null&&Set.of("INDIAN_BANK","OTHER").contains(r.provider()),"Select a valid bank provider.");db.update("UPDATE payroll_test_config SET provider=?,auto_test=?,updated_by=?,updated_at=NOW() WHERE id=1",r.provider(),r.autoTest(),SecurityUtils.getCurrentUserId());return config();}
    @Transactional(readOnly=true)
    public MonthData list(int y,int m){month(y,m);return new MonthData(banks.summaries(),db.query("SELECT * FROM payroll_test_batches WHERE year=? AND month=? ORDER BY created_at DESC",HEADER,y,m).stream().map(this::items).toList(),config());}
    @Transactional(readOnly=true)
    public List<Event> events(UUID id){header(id,false);return db.query("SELECT event,actor,detail,created_at FROM payroll_test_events WHERE batch_id=? ORDER BY created_at,id",(rs,n)->new Event(rs.getString(1),rs.getObject(2,UUID.class),rs.getString(3),rs.getObject(4,OffsetDateTime.class)),id);}
    private void event(UUID id,String event,UUID actor,String detail){db.update("INSERT INTO payroll_test_events(batch_id,event,actor,detail) VALUES(?,?,?,?)",id,event,actor,detail);}
    private Map<UUID,SalaryCreditRow> salaryRows(int y,int m){return salaries.list(y,m).stream().collect(Collectors.toMap(SalaryCreditRow::employeeId,Function.identity()));}
    private PayrollBankService.BankSummary bank(UUID id){return db.query("SELECT employee_id,bank_name,account_last4,reviewed,version FROM payroll_employee_banks WHERE employee_id=? FOR SHARE",(rs,n)->new PayrollBankService.BankSummary(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getBoolean(4),rs.getObject(5,UUID.class)),id).stream().findFirst().orElseThrow(()->new BadRequestException("Employee bank details missing."));}
    private void validate(SalaryCreditRow row,BigDecimal amount,PayrollBankService.BankSummary bank,UUID version){
        check(row!=null&&!row.hidden()&&Set.of("PENDING","WIP").contains(row.status()),"Employee salary is not eligible for this test. Refresh salary records.");
        check(amount!=null&&amount.signum()>0&&amount.compareTo(new BigDecimal("9999999999.99"))<=0&&row.totalSalary().compareTo(amount)==0,"Salary changed or is invalid. Cancel and prepare a fresh batch.");
        check(bank.reviewed()&&Objects.equals(bank.version(),version),"Bank details are unreviewed or changed. Cancel and prepare a fresh batch.");
    }
    @Transactional
    public Batch prepare(Prepare r){
        check(r!=null&&r.confirmed(),"Confirm this is a test batch and review employee eligibility.");month(r.year(),r.month());
        YearMonth ym=YearMonth.of(r.year(),r.month()+1);
        check(!ym.isAfter(YearMonth.from(today()))&&r.scheduledDate()!=null&&!r.scheduledDate().isBefore(today())&&!r.scheduledDate().isBefore(ym.atDay(1))&&!r.scheduledDate().isAfter(today().plusYears(1)),"Choose a test date from today up to one year ahead, for a current or past salary month.");
        check(r.employees()!=null&&!r.employees().isEmpty()&&r.employees().size()<=500,"Select 1–500 employees.");
        payments.lockMonth(r.year(),r.month());
        Map<UUID,SalaryCreditRow> rows=salaryRows(r.year(),r.month());Set<UUID> seen=new HashSet<>();
        UUID id=UUID.randomUUID(),actor=SecurityUtils.getCurrentUserId();
        db.update("INSERT INTO payroll_test_batches(id,year,month,status,scheduled_date,created_by) VALUES(?,?,?,'DRAFT',?,?)",id,r.year(),r.month(),r.scheduledDate(),actor);
        for(Selection s:r.employees()){
            check(s!=null&&s.employeeId()!=null&&seen.add(s.employeeId()),"Duplicate or invalid employee selection.");
            SalaryCreditRow row=rows.get(s.employeeId());PayrollBankService.BankSummary b=bank(s.employeeId());validate(row,s.expectedAmount(),b,s.bankVersion());
            check(!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM payroll_test_items WHERE employee_id=? AND year=? AND month=? AND status IN ('DRAFT','APPROVED','TEST_SUCCESS'))",Boolean.class,s.employeeId(),r.year(),r.month())),"Employee already has a prepared, approved or successful test for this month.");
            db.update("INSERT INTO payroll_test_items(batch_id,employee_id,year,month,employee_name,amount,bank_name,account_last4,bank_version,status) VALUES(?,?,?,?,?,?,?,?,?,'DRAFT')",id,s.employeeId(),r.year(),r.month(),row.name(),row.totalSalary(),b.bankName(),b.last4(),b.version());
        }
        event(id,"PREPARED",actor,"Test batch created. No money transferred.");return items(header(id,false));
    }
    private void revalidate(Batch b){Map<UUID,SalaryCreditRow> rows=salaryRows(b.year(),b.month());for(Item i:b.items())validate(rows.get(i.employeeId()),i.amount(),bank(i.employeeId()),i.bankVersion());}
    @Transactional
    public Batch approve(UUID id){Batch b=locked(id);check("DRAFT".equals(b.status()),"Only draft batches can be approved.");revalidate(b);UUID actor=SecurityUtils.getCurrentUserId();db.update("UPDATE payroll_test_batches SET status='APPROVED',approved_by=?,approved_at=NOW() WHERE id=?",actor,id);db.update("UPDATE payroll_test_items SET status='APPROVED' WHERE batch_id=?",id);event(id,"APPROVED",actor,"Approved for simulation only.");return items(header(id,false));}
    @Transactional
    public Batch cancel(UUID id){Batch b=locked(id);check(Set.of("DRAFT","APPROVED").contains(b.status()),"Only unexecuted tests may be cancelled.");db.update("UPDATE payroll_test_batches SET status='CANCELLED' WHERE id=?",id);db.update("UPDATE payroll_test_items SET status='CANCELLED' WHERE batch_id=?",id);event(id,"CANCELLED",SecurityUtils.getCurrentUserId(),"Test batch cancelled.");return items(header(id,false));}
    @Transactional
    public Batch run(UUID id,Run r){check(r!=null&&r.confirmed(),"Confirm simulation only.");Batch b=locked(id);return execute(b,r.failEmployeeId(),SecurityUtils.getCurrentUserId(),false);}
    private Batch execute(Batch b,UUID fail,UUID actor,boolean automatic){
        check("APPROVED".equals(b.status()),"Only an approved unexecuted batch can run.");check(!b.scheduledDate().isAfter(today()),"The scheduled test date has not arrived.");check(fail==null||b.items().stream().anyMatch(i->i.employeeId().equals(fail)),"Invalid test failure selection.");
        try{revalidate(b);}catch(BadRequestException ex){if(!automatic)throw ex;db.update("UPDATE payroll_test_items SET status='TEST_FAILED' WHERE batch_id=?",b.id());db.update("UPDATE payroll_test_batches SET status='TEST_FAILED',executed_at=NOW() WHERE id=?",b.id());event(b.id(),"TEST_FAILED",actor,"Scheduled simulation rejected because salary or bank details changed; prepare a fresh batch.");return items(header(b.id(),false));}
        int ok=0;for(Item i:b.items()){BankPaymentService.TestResult result=mock.simulate(b.id(),i.employeeId(),i.amount(),i.employeeId().equals(fail));if(result.success())ok++;db.update("UPDATE payroll_test_items SET status=?,test_reference=? WHERE batch_id=? AND employee_id=?",result.success()?"TEST_SUCCESS":"TEST_FAILED",result.reference(),b.id(),i.employeeId());}
        String status=ok==b.items().size()?"TEST_SUCCESS":ok==0?"TEST_FAILED":"TEST_PARTIAL";
        db.update("UPDATE payroll_test_batches SET status=?,executed_at=NOW() WHERE id=?",status,b.id());event(b.id(),status,actor,(automatic?"Scheduled test: ":"Manual test: ")+ok+"/"+b.items().size()+" successful. No money transferred.");return items(header(b.id(),false));
    }
    public List<UUID> due(){if(!config().autoTest())return List.of();return db.query("SELECT id FROM payroll_test_batches WHERE status='APPROVED' AND scheduled_date<=? ORDER BY scheduled_date,created_at LIMIT 50",(rs,n)->rs.getObject(1,UUID.class),today());}
    @Transactional
    public void runScheduled(UUID id){Batch b=locked(id);if(!config().autoTest()||!"APPROVED".equals(b.status())||b.scheduledDate().isAfter(today()))return;if(!adminAccess.isActiveAdmin(b.approvedBy()))return;execute(b,null,b.approvedBy(),true);}
}
