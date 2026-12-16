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
    public ApiResponse<?> list(@RequestParam(defaultValue = "false") boolean includeColors) {
        if (includeColors) return ApiResponse.success("Ref Types retrieved", referenceTypes.catalog());
        return ApiResponse.success("Ref Types retrieved", referenceTypes.list());
    }

    @PostMapping
    @PreAuthorize("hasRole('Admin') or (hasAnyRole('Manager','Team Leader') and hasAuthority('jobs.create'))")
    public ApiResponse<?> add(@RequestBody Change change, @RequestParam(defaultValue = "false") boolean includeColors) {
        if (includeColors) return ApiResponse.success("Ref Type added", referenceTypes.addWithColor(change == null ? null : change.code(), change == null ? null : change.color()));
        return ApiResponse.success("Ref Type added", referenceTypes.add(change == null ? null : change.code()));
    }

    @DeleteMapping
    @PreAuthorize("hasRole('Admin') or (hasAnyRole('Manager','Team Leader') and hasAuthority('jobs.create'))")
    public ApiResponse<?> remove(@RequestParam String code, @RequestParam(defaultValue = "false") boolean includeColors) {
        if (includeColors) return ApiResponse.success("Ref Type removed", referenceTypes.removeFromCatalog(code));
        return ApiResponse.success("Ref Type removed", referenceTypes.remove(code));
    }

    @PutMapping
    @PreAuthorize("hasRole('Admin') or (hasAnyRole('Manager','Team Leader') and hasAuthority('jobs.create'))")
    public ApiResponse<List<ReferenceTypeService.Entry>> updateColor(@RequestBody Change change) {
        return ApiResponse.success("Ref Type colour updated", referenceTypes.updateColor(
                change == null ? null : change.code(), change == null ? null : change.color()));
    }

    public record Change(String code, String color) {}
}
