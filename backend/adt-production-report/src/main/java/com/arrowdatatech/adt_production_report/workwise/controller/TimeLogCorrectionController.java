package com.arrowdatatech.adt_production_report.workwise.controller;

import com.arrowdatatech.adt_production_report.common.response.ApiResponse;
import com.arrowdatatech.adt_production_report.workwise.service.TimeLogCorrectionAccess;
import com.arrowdatatech.adt_production_report.workwise.service.TimeLogCorrectionService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/workwise/admin/corrections")
public class TimeLogCorrectionController {
    private final TimeLogCorrectionService service;
    private final TimeLogCorrectionAccess access;
    public TimeLogCorrectionController(TimeLogCorrectionService service, TimeLogCorrectionAccess access) {
        this.service = service; this.access = access;
    }
    @GetMapping("/access")
    public ApiResponse<Map<String,Boolean>> access() {
        return ApiResponse.success("Time Log correction access", Map.of("canEdit", access.canEdit()));
    }
    @GetMapping("/{userId}/{date}")
    @PreAuthorize("@timeLogCorrectionAccess.canEdit()")
    public ApiResponse<TimeLogCorrectionService.Day> get(@PathVariable UUID userId,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ApiResponse.success("Time Log correction details", service.get(userId, date));
    }
    @PutMapping("/{userId}/{date}")
    @PreAuthorize("@timeLogCorrectionAccess.canEdit()")
    public ApiResponse<TimeLogCorrectionService.Day> save(@PathVariable UUID userId,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestBody TimeLogCorrectionService.Request request) {
        return ApiResponse.success("Time Log corrected", service.save(userId, date, request));
    }
    @GetMapping("/{userId}/{date}/history")
    @PreAuthorize("@timeLogCorrectionAccess.canEdit()")
    public ApiResponse<?> history(@PathVariable UUID userId,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ApiResponse.success("Time Log correction history", service.history(userId, date));
    }
}
