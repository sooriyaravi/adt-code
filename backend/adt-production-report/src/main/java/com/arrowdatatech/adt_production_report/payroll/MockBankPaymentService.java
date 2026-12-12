package com.arrowdatatech.adt_production_report.payroll;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.stereotype.Service;
@Service
public class MockBankPaymentService implements BankPaymentService {
    @Override public TestResult simulate(UUID batch, UUID employee, BigDecimal amount, boolean fail) {
        if(amount==null || amount.signum()<=0) throw new IllegalArgumentException("Invalid test amount.");
        // Deterministic, local, no network, no banking credentials and no real money.
        return new TestResult(!fail,"TEST-"+UUID.nameUUIDFromBytes((batch+":"+employee).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
}
