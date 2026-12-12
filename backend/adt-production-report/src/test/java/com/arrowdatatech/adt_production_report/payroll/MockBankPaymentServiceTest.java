package com.arrowdatatech.adt_production_report.payroll;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;
class MockBankPaymentServiceTest {
    @Test void mockProducesOnlyTestReferences(){MockBankPaymentService service=new MockBankPaymentService();UUID batch=UUID.randomUUID(),employee=UUID.randomUUID();BigDecimal amount=new BigDecimal("1234.50");var ok=service.simulate(batch,employee,amount,false);var failed=service.simulate(batch,employee,amount,true);assertTrue(ok.success());assertFalse(failed.success());assertTrue(ok.reference().startsWith("TEST-"));assertEquals(ok.reference(),failed.reference());assertNotEquals(ok.reference(),service.simulate(batch,UUID.randomUUID(),amount,false).reference());assertThrows(IllegalArgumentException.class,()->service.simulate(batch,employee,BigDecimal.ZERO,false));}
}
