package com.arrowdatatech.adt_production_report.job.controller;

import com.arrowdatatech.adt_production_report.common.response.ApiResponse;
import com.arrowdatatech.adt_production_report.job.service.ProductionValidationService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/jobs/production/work-details/checklist-template")
@PreAuthorize("@workDetailsAccess.canManage()")
public class ProductionChecklistTemplateController {
    private final ProductionValidationService validation;
    @GetMapping
    public ApiResponse<ProductionValidationService.Template> get() {
        return ApiResponse.success("Checklist items retrieved",validation.template());
    }
    @PutMapping
    public ApiResponse<ProductionValidationService.Template> update(@RequestBody ProductionValidationService.TemplateChange change) {
        return ApiResponse.success("Checklist items saved",validation.updateTemplate(change));
    }
}
