package com.arrowdatatech.adt_production_report.leave.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Predicate;

/** Pure calendar and attendance rules shared by automatic and manual records. */
final class UninformedLeavePolicy {
    private UninformedLeavePolicy() {}

    static boolean isWorkingDay(LocalDate date, boolean mandatoryHoliday) {
        return date.getDayOfWeek() != DayOfWeek.SUNDAY && !mandatoryHoliday;
    }

    static boolean isAbsenceCandidate(String status, boolean hasCheckInOrOut,
                                      boolean durationBased, boolean explicitlyMarked) {
        return !hasCheckInOrOut && !durationBased && ("A".equals(status)
                || (status != null && status.isBlank() && !explicitlyMarked));
    }

    static boolean adjacent(LocalDate earlierEnd, LocalDate laterStart, Predicate<LocalDate> working) {
        return !earlierEnd.isBefore(laterStart)
                || earlierEnd.plusDays(1).datesUntil(laterStart).noneMatch(working);
    }

    static List<LocalDate> workingDates(LocalDate start, LocalDate end, Predicate<LocalDate> working) {
        return start.datesUntil(end.plusDays(1)).filter(working).toList();
    }
}
