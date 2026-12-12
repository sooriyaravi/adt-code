package com.arrowdatatech.adt_production_report.payroll;
import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class PayrollBankService {
    private final JdbcTemplate db;
    private final String key;
    public PayrollBankService(JdbcTemplate db,@Value("${PAYROLL_BANK_ENCRYPTION_KEY:}") String key) {this.db=db;this.key=key;}
    public record BankDetails(UUID employeeId,String holderName,String bankName,String last4,String ifsc,String accountType,boolean reviewed,UUID version) {}
    public record BankSummary(UUID employeeId,String bankName,String last4,boolean reviewed,UUID version) {}
    public record SaveBank(String holderName,String bankName,String accountNumber,String confirmAccountNumber,String ifsc,String accountType,boolean reviewed,UUID expectedVersion) {}
    public boolean encryptionReady() {try {BankAccountCrypto.key(key);return true;}catch(IllegalArgumentException ex){return false;}}
    public UUID employeeForUser(UUID user) {
        return db.query("SELECT id FROM attendance_employees WHERE user_id=? AND is_active=TRUE",(rs,n)->rs.getObject(1,UUID.class),user).stream().findFirst().orElseThrow(()->new BadRequestException("No active Attendance record is linked to this user."));
    }
    public BankDetails details(UUID employee) {
        return db.query("SELECT employee_id,holder_name,bank_name,account_last4,ifsc,account_type,reviewed,version FROM payroll_employee_banks WHERE employee_id=?",(rs,n)->new BankDetails(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6),rs.getBoolean(7),rs.getObject(8,UUID.class)),employee).stream().findFirst().orElse(new BankDetails(employee,null,null,null,null,null,false,null));
    }
    public List<BankSummary> summaries() {
        return db.query("SELECT b.employee_id,b.bank_name,b.account_last4,b.reviewed,b.version FROM payroll_employee_banks b JOIN attendance_employees e ON e.id=b.employee_id WHERE e.is_active=TRUE",(rs,n)->new BankSummary(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getBoolean(4),rs.getObject(5,UUID.class)));
    }
    private static String required(String s,int max) {
        if(s==null || s.isBlank() || s.trim().length()>max || s.chars().anyMatch(Character::isISOControl)) throw new BadRequestException("Enter valid bank details.");
        return s.trim();
    }
    @Transactional
    public BankDetails save(UUID employee,SaveBank input) {
        if(input==null || !encryptionReady()) throw new BadRequestException("Configure PAYROLL_BANK_ENCRYPTION_KEY on the backend before saving bank details.");
        // Serialize edits even before the first bank record exists; do not expose account values in errors.
        if(db.query("SELECT id FROM attendance_employees WHERE id=? AND is_active=TRUE FOR UPDATE",(rs,n)->rs.getObject(1,UUID.class),employee).isEmpty()) throw new BadRequestException("Active Attendance employee not found.");
        BankDetails old=details(employee);
        if(!Objects.equals(old.version(),input.expectedVersion())) throw new BadRequestException("Bank details changed. Reopen the form before saving.");
        String holder=required(input.holderName(),150), bank=required(input.bankName(),100), ifsc=required(input.ifsc(),11).toUpperCase(Locale.ROOT);
        String account=required(input.accountNumber(),34);
        if(!account.matches("[0-9]{6,34}") || !account.equals(input.confirmAccountNumber()) || !ifsc.matches("[A-Z]{4}0[A-Z0-9]{6}") || input.accountType()==null || !Set.of("SAVINGS","CURRENT").contains(input.accountType())) throw new BadRequestException("Check account number, confirmation, IFSC and account type.");
        String encrypted=BankAccountCrypto.encrypt(account,BankAccountCrypto.key(key),employee);
        db.update("""
          INSERT INTO payroll_employee_banks(employee_id,holder_name,bank_name,account_cipher,account_last4,ifsc,account_type,reviewed,version,updated_by)
          VALUES(?,?,?,?,?,?,?,?,?,?) ON CONFLICT(employee_id) DO UPDATE SET holder_name=excluded.holder_name,bank_name=excluded.bank_name,account_cipher=excluded.account_cipher,account_last4=excluded.account_last4,ifsc=excluded.ifsc,account_type=excluded.account_type,reviewed=excluded.reviewed,version=excluded.version,updated_by=excluded.updated_by,updated_at=NOW()
          """,employee,holder,bank,encrypted,account.substring(account.length()-4),ifsc,input.accountType(),input.reviewed(),UUID.randomUUID(),SecurityUtils.getCurrentUserId());
        return details(employee);
    }
}
