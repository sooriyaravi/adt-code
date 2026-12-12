package com.arrowdatatech.adt_production_report.payroll;
import com.arrowdatatech.adt_production_report.common.response.ApiResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/payroll-bank")
@PreAuthorize("hasRole('Admin') and @payrollAdminAccess.allowed(authentication)")
public class PayrollBankController {
    private final PayrollBankService service;
    public PayrollBankController(PayrollBankService service){this.service=service;}
    @GetMapping("/user/{user}") public ApiResponse<PayrollBankService.BankDetails> user(@PathVariable UUID user){return ApiResponse.success(service.details(service.employeeForUser(user)));}
    @GetMapping("/employee/{employee}") public ApiResponse<PayrollBankService.BankDetails> employee(@PathVariable UUID employee){return ApiResponse.success(service.details(employee));}
    @PutMapping("/employee/{employee}") public ApiResponse<PayrollBankService.BankDetails> save(@PathVariable UUID employee,@RequestBody PayrollBankService.SaveBank request){return ApiResponse.success(service.save(employee,request));}
}
