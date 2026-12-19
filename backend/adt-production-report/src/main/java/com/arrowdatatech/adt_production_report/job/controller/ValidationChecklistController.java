package com.arrowdatatech.adt_production_report.job.controller;

import com.arrowdatatech.adt_production_report.common.response.ApiResponse;
import com.arrowdatatech.adt_production_report.job.service.ProductionValidationService;
import com.arrowdatatech.adt_production_report.job.service.ProductionReportService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

/** Checklist access is independent of the page hosting the dialog. */
@RestController
@RequestMapping("/validation-checklists")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
@Slf4j
public class ValidationChecklistController {
    private final ProductionValidationService validation;
    private final ProductionReportService reports;

    @GetMapping("/{jobId}/report")
    public ResponseEntity<ApiResponse<ProductionReportService.Download>> report(@PathVariable UUID jobId,@RequestParam(required=false) UUID assignmentId) {
        var view=validation.view(jobId);
        try {
            return ResponseEntity.ok(ApiResponse.success("Checklist report generated",reports.exportChecklist(jobId,assignmentId,view)));
        } catch(ProductionReportService.ChecklistPdfException e) {
            log.error("Final Checklist PDF generation failed for job {} ({} validation records)",jobId,view.entries().size(),e);
            return ResponseEntity.internalServerError().body(ApiResponse.error("Final Checklist PDF generation failed. See the backend log for the cause."));
        }
    }

    @GetMapping("/{jobId}")
    public ResponseEntity<ApiResponse<ProductionValidationService.View>> get(@PathVariable UUID jobId) {
        return ResponseEntity.ok(ApiResponse.success("Checklist retrieved", validation.view(jobId)));
    }

    @PutMapping("/{jobId}")
    public ResponseEntity<ApiResponse<ProductionValidationService.View>> save(@PathVariable UUID jobId,
            @RequestBody ProductionValidationService.Change change) {
        // The service verifies the exact assignment belongs to the authenticated reviewer.
        return ResponseEntity.ok(ApiResponse.success("Checklist saved", validation.save(jobId, change)));
    }
}
