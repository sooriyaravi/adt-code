package com.arrowdatatech.adt_production_report.attendance.controller;

import com.arrowdatatech.adt_production_report.attendance.dto.SalaryCreditRow;
import com.arrowdatatech.adt_production_report.attendance.service.SalaryCreditService;
import com.arrowdatatech.adt_production_report.common.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/salary-credit")
@RequiredArgsConstructor
@PreAuthorize("hasRole('Admin') and @payrollAdminAccess.allowed(authentication)")
public class SalaryCreditController {
    private final SalaryCreditService service;
    @GetMapping
    
    public ApiResponse<List<SalaryCreditRow>> list(@RequestParam int year,@RequestParam int month) {
        return ApiResponse.success("Salary records retrieved",service.list(year,month));
    }
    @PostMapping
    
    public ApiResponse<SalaryCreditRow> record(@RequestBody SalaryCreditService.RecordPayment request) {
        return ApiResponse.success("Manual payment recorded",service.record(request));
    }
}
