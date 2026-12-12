package com.arrowdatatech.adt_production_report.attendance.service;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;

class SalaryAmountsTest {
    @Test void fixed31DayRule() {
        var full = IntStream.rangeClosed(1,31).boxed().collect(Collectors.toMap(d->d,d->"P"));
        var amounts = SalaryAmounts.calculate(new BigDecimal("31000"),new BigDecimal("500"),new BigDecimal("1000"),full);
        assertEquals(new BigDecimal("30500.00"),amounts.totalSalary());
        assertEquals(new BigDecimal("31000.00"),amounts.netSalary());
    }
    @Test void allAttendanceStatuses() {
        var amounts = SalaryAmounts.calculate(new BigDecimal("31000"),new BigDecimal("100"),new BigDecimal("200"),
                Map.of(1,"P",2,"H",3,"PH",4,"WO",5,"A",6,"",7,"-"));
        assertEquals(new BigDecimal("3500.00"),amounts.netSalary());
        assertEquals(new BigDecimal("1000.00"),amounts.lossOfPay());
        assertEquals(new BigDecimal("3400.00"),amounts.totalSalary());
    }
    @Test void roundsOnlyFinalTotal() {
        var amounts = SalaryAmounts.calculate(new BigDecimal("25000"),new BigDecimal("5.25"),new BigDecimal("4.10"),Map.of(1,"H"));
        assertEquals(new BigDecimal("404.38"),amounts.totalSalary());
    }
    @Test void negativeAmountNotSilentlyClamped() {
        var amounts = SalaryAmounts.calculate(new BigDecimal("31000"),BigDecimal.ZERO,new BigDecimal("500"),Map.of());
        assertEquals(new BigDecimal("-500.00"),amounts.totalSalary());
    }
}
