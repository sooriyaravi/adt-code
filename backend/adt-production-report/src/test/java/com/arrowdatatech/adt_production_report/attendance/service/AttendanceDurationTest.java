package com.arrowdatatech.adt_production_report.attendance.service;

import org.junit.jupiter.api.Test;
import java.time.OffsetDateTime;
import static org.junit.jupiter.api.Assertions.assertEquals;

class AttendanceDurationTest {
    private final OffsetDateTime start = OffsetDateTime.parse("2026-12-09T09:00:00+05:30");
    private String at(long seconds) { return AttendanceDuration.status(start.toLocalDate(), start, null, start.plusSeconds(seconds)); }
    @Test void exactThresholds() {
        assertEquals("A", at(0));
        assertEquals("A", at(7199));
        assertEquals("", at(7200));
        assertEquals("", at(21599));
        assertEquals("H", at(21600));
        assertEquals("H", at(28799));
        assertEquals("P", at(28800));
    }
    @Test void checkoutFreezesStatus() {
        assertEquals("A", AttendanceDuration.status(start.toLocalDate(), start, start.plusHours(1), start.plusHours(10)));
        assertEquals("", AttendanceDuration.status(start.toLocalDate(), start, start.plusHours(4), start.plusHours(10)));
        assertEquals("H", AttendanceDuration.status(start.toLocalDate(), start, start.plusHours(7), start.plusHours(10)));
    }
    @Test void missingOrLateShiftDoesNotAccrueAcrossDays() {
        assertEquals("A", AttendanceDuration.status(start.toLocalDate(), null, null, start.plusHours(10)));
        var late = start.plusHours(13);
        assertEquals("", AttendanceDuration.status(late.toLocalDate(), late, null, late.plusDays(2)));
    }
}
