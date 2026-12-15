package com.arrowdatatech.adt_production_report.job.controller;

import com.arrowdatatech.adt_production_report.common.response.ApiResponse;
import com.arrowdatatech.adt_production_report.job.service.ReferenceTypeService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/jobs/reference-types")
@RequiredArgsConstructor
public class ReferenceTypeController {
    private final ReferenceTypeService referenceTypes;

    @GetMapping
    @PreAuthorize("hasAnyRole('Admin','Manager','Team Leader') or @workDetailsAccess.canView()")
    public ApiResponse<List<String>> list() {
        return ApiResponse.success("Ref Types retrieved", referenceTypes.list());
    }

    @PostMapping
    @PreAuthorize("hasRole('Admin') or (hasAnyRole('Manager','Team Leader') and hasAuthority('jobs.create'))")
    public ApiResponse<List<String>> add(@RequestBody Change change) {
        return ApiResponse.success("Ref Type added", referenceTypes.add(change == null ? null : change.code()));
    }

    @DeleteMapping
    @PreAuthorize("hasRole('Admin') or (hasAnyRole('Manager','Team Leader') and hasAuthority('jobs.create'))")
    public ApiResponse<List<String>> remove(@RequestParam String code) {
        return ApiResponse.success("Ref Type removed", referenceTypes.remove(code));
    }

    public record Change(String code) {}
}
