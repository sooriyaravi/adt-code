package com.arrowdatatech.adt_production_report.attendance.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/** Same wage-day rule as Attendance Summary; round money only for display/recording. */
public record SalaryAmounts(BigDecimal baseSalary, BigDecimal lossOfPay, BigDecimal netSalary,
                            BigDecimal incentive, BigDecimal advance, BigDecimal totalSalary) {
    public static SalaryAmounts calculate(BigDecimal base, BigDecimal incentive, BigDecimal advance,
                                          Map<Integer,String> days) {
        int halfUnits = 0, absent = 0;
        for (String status : days.values()) {
            if ("P".equals(status) || "PH".equals(status) || "WO".equals(status)) halfUnits += 2;
            else if ("H".equals(status)) halfUnits++;
            else if ("A".equals(status)) absent++;
        }
        BigDecimal denominator = BigDecimal.valueOf(62);
        BigDecimal numerator = base.multiply(BigDecimal.valueOf(halfUnits));
        BigDecimal net = numerator.divide(denominator, 2, RoundingMode.HALF_UP);
        BigDecimal lop = base.multiply(BigDecimal.valueOf(absent)).divide(BigDecimal.valueOf(31), 2, RoundingMode.HALF_UP);
        BigDecimal total = numerator.add(incentive.subtract(advance).multiply(denominator))
                .divide(denominator, 2, RoundingMode.HALF_UP);
        return new SalaryAmounts(base, lop, net, incentive, advance, total);
    }
}
