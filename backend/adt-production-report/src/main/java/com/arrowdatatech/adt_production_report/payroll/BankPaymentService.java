package com.arrowdatatech.adt_production_report.payroll;
import java.math.BigDecimal;
import java.util.UUID;
/** Adapter contract for test transfers only. A real provider needs a separate reviewed integration. */
public interface BankPaymentService {
    record TestResult(boolean success, String reference) {}
    TestResult simulate(UUID batch, UUID employee, BigDecimal amount, boolean fail);
}
