package com.arrowdatatech.adt_production_report.job.controller;
import com.arrowdatatech.adt_production_report.common.response.ApiResponse;
import com.arrowdatatech.adt_production_report.job.dto.ProductionSplitPrefix;
import com.arrowdatatech.adt_production_report.job.service.ProductionPrefixService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
@RestController @RequiredArgsConstructor
@RequestMapping("/jobs/production/work-details/prefixes")
public class ProductionPrefixController {
 private final ProductionPrefixService prefixes;
 @GetMapping @PreAuthorize("@workDetailsAccess.canView()") public ApiResponse<List<ProductionSplitPrefix>> list(){return ApiResponse.success("Split prefixes retrieved",prefixes.list());}
 @PostMapping @PreAuthorize("@workDetailsAccess.canManage()") public ApiResponse<List<ProductionSplitPrefix>> add(@RequestBody ProductionSplitPrefix input){prefixes.save(null,input);return list();}
 @PutMapping("/{code}") @PreAuthorize("@workDetailsAccess.canManage()") public ApiResponse<List<ProductionSplitPrefix>> update(@PathVariable String code,@RequestBody ProductionSplitPrefix input){prefixes.save(code,input);return list();}
 @DeleteMapping("/{code}") @PreAuthorize("@workDetailsAccess.canManage()") public ApiResponse<List<ProductionSplitPrefix>> delete(@PathVariable String code){prefixes.delete(code);return list();}
}
