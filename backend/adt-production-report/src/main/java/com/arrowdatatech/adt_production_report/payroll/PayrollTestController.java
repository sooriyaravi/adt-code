package com.arrowdatatech.adt_production_report.payroll;
import com.arrowdatatech.adt_production_report.common.response.ApiResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;
@RestController
@RequestMapping("/salary-credit/test")
@PreAuthorize("hasRole('Admin') and @payrollAdminAccess.allowed(authentication)")
public class PayrollTestController {
    private final PayrollTestService service;
    public PayrollTestController(PayrollTestService service){this.service=service;}
    @GetMapping public ApiResponse<PayrollTestService.MonthData> list(@RequestParam int year,@RequestParam int month){return ApiResponse.success(service.list(year,month));}
    @PostMapping public ApiResponse<PayrollTestService.Batch> prepare(@RequestBody PayrollTestService.Prepare request){return ApiResponse.success(service.prepare(request));}
    @PostMapping("/{id}/approve") public ApiResponse<PayrollTestService.Batch> approve(@PathVariable UUID id){return ApiResponse.success(service.approve(id));}
    @PostMapping("/{id}/cancel") public ApiResponse<PayrollTestService.Batch> cancel(@PathVariable UUID id){return ApiResponse.success(service.cancel(id));}
    @PostMapping("/{id}/run") public ApiResponse<PayrollTestService.Batch> run(@PathVariable UUID id,@RequestBody PayrollTestService.Run request){return ApiResponse.success(service.run(id,request));}
    @GetMapping("/{id}/events") public ApiResponse<List<PayrollTestService.Event>> events(@PathVariable UUID id){return ApiResponse.success(service.events(id));}
    @PutMapping("/config") public ApiResponse<PayrollTestService.Config> config(@RequestBody PayrollTestService.ChangeConfig request){return ApiResponse.success(service.configure(request));}
}
