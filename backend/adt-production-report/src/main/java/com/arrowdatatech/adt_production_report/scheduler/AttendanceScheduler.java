package com.arrowdatatech.adt_production_report.scheduler;

import com.arrowdatatech.adt_production_report.leave.service.UninformedLeaveService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class AttendanceScheduler {
    private final UninformedLeaveService uninformedLeave;

    // First check at 00:15 IST; hourly retries also reconcile deferred requests and downtime.
    @Scheduled(cron = "0 15 * * * *", zone = "Asia/Kolkata")
    public void recordUninformedLeave() {
        try { uninformedLeave.scanCompletedDays(); }
        catch (RuntimeException e) { log.error("Uninformed leave scan failed; checkpoint retained for retry", e); }
    }
}
