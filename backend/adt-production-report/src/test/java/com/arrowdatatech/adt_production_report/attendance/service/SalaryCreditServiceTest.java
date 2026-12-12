package com.arrowdatatech.adt_production_report.attendance.service;

import com.arrowdatatech.adt_production_report.attendance.dto.*;
import com.arrowdatatech.adt_production_report.attendance.repository.SalaryPaymentStore;
import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SalaryCreditServiceTest {
    private final AttendanceService attendance = mock(AttendanceService.class);
    private final SalaryPaymentStore payments = mock(SalaryPaymentStore.class);
    private final SalaryCreditService service = new SalaryCreditService(attendance,payments);
    private final UUID employee = UUID.randomUUID();
    private final BigDecimal amount = new BigDecimal("1000.00");
    @BeforeEach void setup() {
        when(payments.findMonth(2025,0)).thenReturn(List.of());
        mockMonth("pending");
    }
    private void mockMonth(String status) {
        var emp = AttendanceEmployeeResponse.builder().id(employee).name("Test employee").baseSalary(new BigDecimal("31000")).build();
        var detail = SalaryDetailDto.builder().salaryStatus(status).build();
        when(attendance.getMonthlyAttendance(2025,0)).thenReturn(MonthlyAttendanceResponse.builder()
                .employees(List.of(emp)).attendance(Map.of(employee,Map.of(1,"P"))).salaryDetails(Map.of(employee,detail)).build());
    }
    private SalaryCreditService.RecordPayment request(BigDecimal value,String method,String reference,boolean confirmed) {
        return new SalaryCreditService.RecordPayment(employee,2025,0,value,method,LocalDate.of(2025,2,1),reference,confirmed);
    }
    @Test void calculatesPendingSalary() {
        var row=service.list(2025,0).get(0);
        assertEquals(amount,row.totalSalary()); assertEquals("PENDING",row.status());
    }
    @Test void rejectsMissingConfirmation() {
        assertThrows(BadRequestException.class,()->service.record(request(amount,"GPAY","REF-1",false)));
        verifyNoInteractions(payments);
    }
    @Test void rejectsMissingElectronicReference() {
        assertThrows(BadRequestException.class,()->service.record(request(amount,"GPAY"," ",true)));
        verifyNoInteractions(payments);
    }
    @Test void rejectsSimulationReferenceInRealLedger() {
        assertThrows(BadRequestException.class,()->service.record(request(amount,"BANK_TRANSFER","TEST-123",true)));
        verifyNoInteractions(payments);
    }
    @Test void rejectsChangedAmount() {
        assertThrows(BadRequestException.class,()->service.record(request(BigDecimal.ONE,"CASH",null,true)));
        verify(payments).lockMonth(2025,0);
        verify(payments,never()).insert(anyInt(),anyInt(),any(),any(),any(),any(),any());
    }
    @Test void legacyCreditedIsNotPayable() {
        mockMonth("credited");
        assertEquals("LEGACY_CREDITED",service.list(2025,0).get(0).status());
        assertThrows(BadRequestException.class,()->service.record(request(amount,"CASH",null,true)));
        verify(payments,never()).insert(anyInt(),anyInt(),any(),any(),any(),any(),any());
    }
    @Test void recordedSnapshotWinsOverRecalculationAndPreventsDuplicate() {
        var paid = new SalaryCreditRow(employee,null,"Former name",null,null,amount,BigDecimal.ZERO,amount,
                BigDecimal.ZERO,BigDecimal.ZERO,amount,"CREDITED",false,"CASH",LocalDate.of(2025,2,1),null,UUID.randomUUID(),null);
        when(payments.findMonth(2025,0)).thenReturn(List.of(paid));
        assertSame(paid,service.list(2025,0).get(0));
        assertThrows(BadRequestException.class,()->service.record(request(amount,"CASH",null,true)));
        verify(payments,never()).insert(anyInt(),anyInt(),any(),any(),any(),any(),any());
    }
}
