package com.arrowdatatech.adt_production_report.attendance.dto;

import java.time.OffsetDateTime;

public record AttendanceTimeCorrectionRequest(String action, String reason,
        OffsetDateTime checkIn, OffsetDateTime checkOut,
        OffsetDateTime expectedCheckIn, OffsetDateTime expectedCheckOut) {}
