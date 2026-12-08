package com.arrowdatatech.adt_production_report.workwise.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import java.time.*;
import java.util.*;

/** Pure validation and calculation for historical corrections; not used by live timers. */
public final class TimeLogCorrectionRules {
    private TimeLogCorrectionRules() {}
    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    public record Interval(OffsetDateTime start, OffsetDateTime end) {}
    public record DurationTotals(int elapsed, int breaks, int working) {}
    static boolean same(OffsetDateTime a, OffsetDateTime b) {
        return a == null ? b == null : b != null && a.isEqual(b);
    }
    static boolean overlaps(Interval a, Interval b) {
        return a.start().isBefore(b.end()) && b.start().isBefore(a.end());
    }
    static int seconds(Interval value) {
        if (value.start() == null || value.end() == null || value.end().isBefore(value.start()))
            throw new BadRequestException("Enter a valid start and end date/time.");
        long seconds = Duration.between(value.start(), value.end()).getSeconds();
        if (seconds > Integer.MAX_VALUE) throw new BadRequestException("Duration is too large.");
        return (int) seconds;
    }
    static void validateCorrectedInterval(Interval interval, OffsetDateTime originalStart, LocalDate recordDate, OffsetDateTime now) {
        int duration = seconds(interval);
        if (interval.end().isAfter(now)) throw new BadRequestException("Corrected times cannot be in the future.");
        if (duration > 48 * 3600) throw new BadRequestException("Corrections cannot span more than 48 hours.");
        LocalDate actual = interval.start().atZoneSameInstant(IST).toLocalDate();
        LocalDate original = originalStart == null ? recordDate : originalStart.atZoneSameInstant(IST).toLocalDate();
        if (!actual.equals(original) && !actual.equals(recordDate)) throw new BadRequestException("The record date cannot be changed.");
    }
    static DurationTotals totals(Interval session, List<Interval> breaks) {
        int elapsed = seconds(session);
        List<Interval> sorted = new ArrayList<>(breaks);
        for (Interval b : sorted) {
            seconds(b);
            if (b.start().isBefore(session.start()) || b.end().isAfter(session.end()))
                throw new BadRequestException("Break and lunch times must be inside their task session.");
        }
        sorted.sort(Comparator.comparing(Interval::start));
        int sum = 0;
        Interval previous = null;
        for (Interval b : sorted) {
            if (previous != null && overlaps(previous, b)) throw new BadRequestException("Break or lunch intervals overlap.");
            sum = Math.addExact(sum, seconds(b));
            previous = b;
        }
        return new DurationTotals(elapsed, sum, elapsed - sum);
    }
    static int correctedTotal(int current, long delta, Integer assigned) {
        long next = (long) current + delta;
        if (next < 0 || next > Integer.MAX_VALUE || (assigned != null && next > assigned))
            throw new BadRequestException("Corrected total pages must be within the employee's assigned allocation.");
        return (int) next;
    }
    static boolean reopen(String status, Integer assigned, int total) {
        return "Completed".equals(status) && assigned != null && total < assigned;
    }
}
