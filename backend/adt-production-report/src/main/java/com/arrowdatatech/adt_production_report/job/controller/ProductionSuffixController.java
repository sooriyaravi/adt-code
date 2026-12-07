package com.arrowdatatech.adt_production_report.job.controller;

import com.arrowdatatech.adt_production_report.common.response.ApiResponse;
import com.arrowdatatech.adt_production_report.job.dto.ProductionSplitSuffix;
import com.arrowdatatech.adt_production_report.job.service.ProductionSuffixService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/jobs/production/work-details/suffixes")
@RequiredArgsConstructor
public class ProductionSuffixController {
    private final ProductionSuffixService suffixes;
    @GetMapping @PreAuthorize("@workDetailsAccess.canView()")
    public ApiResponse<List<ProductionSplitSuffix>> list() {
        return ApiResponse.success("Split suffixes retrieved",suffixes.list());
    }
    @PostMapping @PreAuthorize("@workDetailsAccess.canManage()")
    public ApiResponse<List<ProductionSplitSuffix>> add(@RequestBody ProductionSplitSuffix input) {
        suffixes.save(null,input); return list();
    }
    @PutMapping("/{id}") @PreAuthorize("@workDetailsAccess.canManage()")
    public ApiResponse<List<ProductionSplitSuffix>> update(@PathVariable UUID id,@RequestBody ProductionSplitSuffix input) {
        suffixes.save(id,input); return list();
    }
    @DeleteMapping("/{id}") @PreAuthorize("@workDetailsAccess.canManage()")
    public ApiResponse<List<ProductionSplitSuffix>> delete(@PathVariable UUID id) {
        suffixes.delete(id); return list();
    }
}
