package com.arrowdatatech.adt_production_report.attendance.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

public record SalaryCreditRow(UUID employeeId, String userCode, String name, String category, String gpayNumber,
        BigDecimal baseSalary, BigDecimal lossOfPay, BigDecimal netSalary, BigDecimal incentive, BigDecimal advance,
        BigDecimal totalSalary, String status, boolean hidden, String paymentMethod, LocalDate creditedDate,
        String transactionId, UUID recordedBy, OffsetDateTime recordedAt) {}
