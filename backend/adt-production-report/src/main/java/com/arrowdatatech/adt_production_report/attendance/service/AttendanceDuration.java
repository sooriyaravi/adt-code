package com.arrowdatatech.adt_production_report.attendance.service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/** Pure shift duration policy. Never let an open shift accrue on later dates. */
public final class AttendanceDuration {
    public static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private AttendanceDuration() {}

    public static String status(LocalDate date, OffsetDateTime checkIn, OffsetDateTime checkOut, OffsetDateTime now) {
        if (checkIn == null) return "A";
        OffsetDateTime end = checkOut == null ? now : checkOut;
        if (end.isAfter(now)) end = now;
        if (checkOut == null) {
            OffsetDateTime boundary = date.plusDays(1).atStartOfDay(IST).toOffsetDateTime();
            if (end.isAfter(boundary)) end = boundary;
        }
        long seconds = Math.max(0, Duration.between(checkIn, end).getSeconds());
        if (seconds < 2 * 3600L) return "A";
        if (seconds < 6 * 3600L) return "";
        if (seconds < 8 * 3600L) return "H";
        return "P";
    }
}
