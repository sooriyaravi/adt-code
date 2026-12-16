package com.arrowdatatech.adt_production_report.leave.service;

import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Predicate;
import static org.junit.jupiter.api.Assertions.*;

class UninformedLeavePolicyTest {
    private final LocalDate saturday = LocalDate.of(2026, 12, 12);
    private final LocalDate monday = saturday.plusDays(2);
    private final Predicate<LocalDate> working = d -> UninformedLeavePolicy.isWorkingDay(d, d.equals(monday));

    @Test void consecutiveAbsenceBridgesSundayAndMandatoryHoliday() {
        assertTrue(UninformedLeavePolicy.adjacent(saturday, monday.plusDays(1), working));
        assertFalse(UninformedLeavePolicy.adjacent(saturday, monday.plusDays(2), working));
        assertEquals(List.of(saturday, monday.plusDays(1), monday.plusDays(2)),
                UninformedLeavePolicy.workingDates(saturday, monday.plusDays(2), working));
    }
    @Test void temporaryAbsentStatusDoesNotCountAsUninformedLeave() {
        assertFalse(UninformedLeavePolicy.isAbsenceCandidate("A", true, true, false));
        assertFalse(UninformedLeavePolicy.isAbsenceCandidate("A", false, true, false));
        assertFalse(UninformedLeavePolicy.isAbsenceCandidate("P", false, false, true));
        assertFalse(UninformedLeavePolicy.isAbsenceCandidate("H", false, false, true));
        assertFalse(UninformedLeavePolicy.isAbsenceCandidate("PH", false, false, false));
        assertFalse(UninformedLeavePolicy.isAbsenceCandidate("WO", false, false, false));
        assertFalse(UninformedLeavePolicy.isAbsenceCandidate("", false, false, true));
        assertTrue(UninformedLeavePolicy.isAbsenceCandidate("A", false, false, true));
        assertTrue(UninformedLeavePolicy.isAbsenceCandidate("", false, false, false));
    }
}
