package com.arrowdatatech.adt_production_report.job.controller;

import com.arrowdatatech.adt_production_report.common.response.ApiResponse;
import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import com.arrowdatatech.adt_production_report.job.service.ProductionReportService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/jobs")
public class ProductionReportController {
    private final ProductionReportService reports;
    public ProductionReportController(ProductionReportService reports) { this.reports=reports; }

    // Use the existing authenticated JSON API envelope, including its token refresh handling.
    @GetMapping("/{id}/production/work-details/report")
    @PreAuthorize("hasAnyRole('Admin','Manager','Team Leader')")
    public ResponseEntity<ApiResponse<ProductionReportService.Download>> download(@PathVariable UUID id,@RequestParam String format) {
        return ResponseEntity.ok(ApiResponse.success("Work Details report generated",reports.export(id,format,SecurityUtils.getCurrentUserId())));
    }
}
