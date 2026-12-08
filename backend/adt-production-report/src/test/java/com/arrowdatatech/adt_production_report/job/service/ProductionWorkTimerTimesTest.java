package com.arrowdatatech.adt_production_report.job.service;

import org.junit.jupiter.api.Test;
import java.time.OffsetDateTime;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ProductionWorkTimerTimesTest {
    private static OffsetDateTime t(String value) { return OffsetDateTime.parse(value); }
    private static final OffsetDateTime FIRST=t("2026-12-07T09:15:20+05:30"), STOP=t("2026-12-07T10:30:00+05:30"), SECOND=t("2026-12-08T09:00:00+05:30"), FINISH=t("2026-12-08T11:42:35+05:30");
    @Test void spansFirstStartAndLastCompletionAcrossDates() {
        var times=ProductionWorkTimerTimes.fromSessions(List.of(new ProductionWorkTimerTimes.Session(FIRST,STOP,false),new ProductionWorkTimerTimes.Session(SECOND,FINISH,true)));
        assertEquals(FIRST,times.start());assertEquals(FINISH,times.end());
    }
    @Test void missingOrLaterUnfinishedSessionsDoNotInventCompletion() {
        assertNull(ProductionWorkTimerTimes.fromSessions(List.of()));
        assertNull(ProductionWorkTimerTimes.fromSessions(List.of(new ProductionWorkTimerTimes.Session(FIRST,STOP,true),new ProductionWorkTimerTimes.Session(SECOND,FINISH,false))));
        assertNull(ProductionWorkTimerTimes.fromSessions(List.of(new ProductionWorkTimerTimes.Session(FIRST,null,false))));
    }
    @Test void groupNeedsEveryMemberAndCombinesActualInstants() {
        assertNull(ProductionWorkTimerTimes.combine(Arrays.asList(new ProductionWorkTimerTimes.Times(FIRST,STOP),null)));
        var times=ProductionWorkTimerTimes.combine(List.of(new ProductionWorkTimerTimes.Times(SECOND,FINISH),new ProductionWorkTimerTimes.Times(FIRST,STOP)));
        assertEquals(FIRST,times.start());assertEquals(FINISH,times.end());
    }
    @Test void indexUsesTaskAndEmployeeNotJobOrName() {
        UUID task=UUID.randomUUID(), other=UUID.randomUUID(), employee=UUID.randomUUID(), colleague=UUID.randomUUID();
        var map=ProductionWorkTimerTimes.index(List.of(new Object[]{task,employee,FIRST,STOP,true,"FINISH"},new Object[]{task,colleague,SECOND,FINISH,false,"WIP"},new Object[]{other,employee,SECOND,FINISH,true,"FINISH"}));
        assertEquals(STOP,map.get(new ProductionWorkTimerTimes.Key(task,employee)).end());
        assertNull(map.get(new ProductionWorkTimerTimes.Key(task,colleague)));
        assertEquals(FINISH,map.get(new ProductionWorkTimerTimes.Key(other,employee)).end());
    }
}
