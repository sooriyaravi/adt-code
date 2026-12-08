package com.arrowdatatech.adt_production_report.workwise.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.arrowdatatech.adt_production_report.workwise.service.TimeLogCorrectionRules.*;

class TimeLogCorrectionRulesTest {
    private static OffsetDateTime t(String time) {return OffsetDateTime.parse(time);}
    private static Interval i(String start,String end){return new Interval(t(start),t(end));}
    @Test void netHoursExcludeAllBreaks() {
        var session=i("2026-12-07T09:00:00+05:30","2026-12-07T18:00:00+05:30");
        var a=i("2026-12-07T11:00:00+05:30","2026-12-07T11:15:00+05:30");
        var b=i("2026-12-07T13:00:00+05:30","2026-12-07T13:30:00+05:30");
        assertEquals(new DurationTotals(32400,2700,29700),totals(session,List.of(b,a)));
    }
    @Test void negativeAndOverlappingTimesAreRejected() {
        var session=i("2026-12-07T09:00:00+05:30","2026-12-07T18:00:00+05:30");
        var a=i("2026-12-07T11:00:00+05:30","2026-12-07T11:30:00+05:30");
        var b=i("2026-12-07T11:15:00+05:30","2026-12-07T12:00:00+05:30");
        assertThrows(BadRequestException.class,()->totals(session,List.of(a,b)));
        assertThrows(BadRequestException.class,()->seconds(new Interval(session.end(),session.start())));
        assertThrows(BadRequestException.class,()->totals(session,List.of(i("2026-12-07T08:00:00+05:30","2026-12-07T09:00:00+05:30"))));
    }
    @Test void overnightAndOffsetHandling() {
        var shift=i("2026-12-07T23:00:00+05:30","2026-12-08T06:00:00+05:30");
        validateCorrectedInterval(shift,shift.start(),LocalDate.of(2026,12,7),t("2026-12-08T08:00:00+05:30"));
        assertEquals(25200,seconds(shift));
        assertTrue(same(shift.start(),t("2026-12-07T17:30:00Z")));
        assertThrows(BadRequestException.class,()->validateCorrectedInterval(shift,shift.start(),LocalDate.of(2026,12,7),t("2026-12-08T05:00:00+05:30")));
        assertThrows(BadRequestException.class,()->validateCorrectedInterval(i("2026-12-08T09:00:00+05:30","2026-12-08T10:00:00+05:30"),shift.start(),LocalDate.of(2026,12,7),t("2026-12-08T11:00:00+05:30")));
    }
    @Test void correctedPagesRespectCumulativeAllocationAndCompletion() {
        assertEquals(20,correctedTotal(30,-10,100));
        assertEquals(100,correctedTotal(90,10,100));
        assertThrows(BadRequestException.class,()->correctedTotal(90,11,100));
        assertThrows(BadRequestException.class,()->correctedTotal(30,-31,100));
        assertTrue(reopen("Completed",100,90));
        assertFalse(reopen("Completed",100,100));
        assertFalse(reopen("In Progress",100,90));
    }
    @Test void editRequiresExistingViewRoleAndGrant() {
        assertFalse(TimeLogCorrectionAccess.allows(false,true,Set.of("timelogs.view_all")));
        assertFalse(TimeLogCorrectionAccess.allows(false,true,Set.of("timelogs.update")));
        assertFalse(TimeLogCorrectionAccess.allows(false,false,Set.of("timelogs.view_all","timelogs.update")));
        assertTrue(TimeLogCorrectionAccess.allows(false,true,Set.of("timelogs.view_all","timelogs.update")));
        assertTrue(TimeLogCorrectionAccess.allows(true,true,Set.of("timelogs.update")));
        assertFalse(TimeLogCorrectionAccess.allows(true,true,Set.of()));
    }
}
