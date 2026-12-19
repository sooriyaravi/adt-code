package com.arrowdatatech.adt_production_report.job.controller;

import com.arrowdatatech.adt_production_report.common.response.ApiResponse;
import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import com.arrowdatatech.adt_production_report.job.service.ProductionReportService;
import com.arrowdatatech.adt_production_report.job.service.ProductionValidationService;
import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/jobs")
public class ProductionReportController {
    private final ProductionReportService reports;
    private final ProductionValidationService validation;
    public ProductionReportController(ProductionReportService reports,ProductionValidationService validation) { this.reports=reports;this.validation=validation; }

    // Use the existing authenticated JSON API envelope, including its token refresh handling.
    @GetMapping("/{id}/production/work-details/report")
    @PreAuthorize("@workDetailsAccess.canManage()")
    public ResponseEntity<ApiResponse<ProductionReportService.Download>> download(@PathVariable UUID id,@RequestParam String format,@RequestParam(defaultValue="false") boolean includeChecklist) {
        if(includeChecklist&&!"pdf".equals(format)) throw new BadRequestException("Checklist report is available only in PDF.");
        return ResponseEntity.ok(ApiResponse.success("Work Details report generated",reports.export(id,format,SecurityUtils.getCurrentUserId(),includeChecklist?validation.view(id):null)));
    }
}
