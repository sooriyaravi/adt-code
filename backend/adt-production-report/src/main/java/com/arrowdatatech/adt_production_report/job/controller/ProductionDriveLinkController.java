package com.arrowdatatech.adt_production_report.job.controller;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.common.response.ApiResponse;
import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import com.arrowdatatech.adt_production_report.job.service.ProductionDriveUrl;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/jobs/{id}/production/work-details/drive-link")
public class ProductionDriveLinkController {
    private final JdbcTemplate jdbc;

    public record View(String url, boolean canManage) {}
    public record Change(String url) {}

    @GetMapping
    @PreAuthorize("@workDetailsAccess.canView()")
    @Transactional(readOnly = true)
    public ApiResponse<View> get(@PathVariable UUID id) {
        return ApiResponse.success(read(id));
    }

    @PutMapping
    @PreAuthorize("hasRole('Admin') and @workDetailsAccess.canView()")
    @Transactional
    public ApiResponse<View> save(@PathVariable UUID id, @RequestBody Change change) {
        lockActiveJob(id);
        String url = ProductionDriveUrl.validate(change == null ? null : change.url());
        jdbc.update("INSERT INTO production_job_drive_links (job_id, drive_url) VALUES (?, ?) "
                + "ON CONFLICT (job_id) DO UPDATE SET drive_url = EXCLUDED.drive_url", id, url);
        return ApiResponse.success("Drive link saved", new View(url, true));
    }

    @DeleteMapping
    @PreAuthorize("hasRole('Admin') and @workDetailsAccess.canView()")
    @Transactional
    public ApiResponse<View> remove(@PathVariable UUID id) {
        lockActiveJob(id);
        jdbc.update("DELETE FROM production_job_drive_links WHERE job_id = ?", id);
        return ApiResponse.success("Drive link removed", new View("", true));
    }

    private View read(UUID id) {
        var results = jdbc.query("SELECT d.drive_url FROM jobs j LEFT JOIN production_job_drive_links d "
                + "ON d.job_id = j.id WHERE j.id = ? AND j.deleted_at IS NULL",
                (rs, row) -> new View(rs.getString(1) == null ? "" : rs.getString(1), SecurityUtils.isAdmin()), id);
        if (results.isEmpty()) throw new BadRequestException("Job not found.");
        return results.get(0);
    }

    private void lockActiveJob(UUID id) {
        if (jdbc.query("SELECT id FROM jobs WHERE id = ? AND deleted_at IS NULL FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), id).isEmpty()) {
            throw new BadRequestException("Job not found.");
        }
    }
}
