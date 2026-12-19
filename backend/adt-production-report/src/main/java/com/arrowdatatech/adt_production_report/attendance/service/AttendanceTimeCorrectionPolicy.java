package com.arrowdatatech.adt_production_report.attendance.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import java.time.LocalDate;
import java.time.OffsetDateTime;

final class AttendanceTimeCorrectionPolicy {
    private AttendanceTimeCorrectionPolicy() {}
    record Times(OffsetDateTime in, OffsetDateTime out) {}
    static Times apply(String action, LocalDate date, OffsetDateTime now,
            OffsetDateTime oldIn, OffsetDateTime oldOut,
            OffsetDateTime requestedIn, OffsetDateTime requestedOut) {
        OffsetDateTime in = oldIn, out = oldOut;
        if (action == null) throw new BadRequestException("Select a correction action.");
        switch (action) {
            case "RESET_IN" -> { if (in == null) throw new BadRequestException("No check-in to reset."); in = null; out = null; } // checkout cannot exist without check-in
            case "RESET_OUT" -> { if (in == null || out == null) throw new BadRequestException("No check-out to reset."); out = null; }
            case "RESET_BOTH" -> { if (in == null && out == null) throw new BadRequestException("No attendance times to reset."); in = null; out = null; }
            case "MANUAL" -> { in = requestedIn; out = requestedOut;
                if (in == null) throw new BadRequestException("Enter the check-in time."); }
            default -> throw new BadRequestException("Unknown correction action.");
        }
        if (in != null && (!in.atZoneSameInstant(AttendanceDuration.IST).toLocalDate().equals(date) || in.isAfter(now)))
            throw new BadRequestException("Check-in must be on the selected date and cannot be in the future.");
        if (out != null && (in == null || out.isBefore(in) || out.isAfter(now) || !out.atZoneSameInstant(AttendanceDuration.IST).toLocalDate().equals(date)))
            throw new BadRequestException("Check-out must be on the selected date, after check-in and not in the future.");
        return new Times(in, out);
    }
}
