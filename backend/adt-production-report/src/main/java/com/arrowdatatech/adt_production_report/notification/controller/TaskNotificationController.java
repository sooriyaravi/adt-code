package com.arrowdatatech.adt_production_report.notification.controller;

import com.arrowdatatech.adt_production_report.common.response.ApiResponse;
import com.arrowdatatech.adt_production_report.notification.dto.NotificationResponse;
import com.arrowdatatech.adt_production_report.notification.service.TaskAssignmentNotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/notifications/task-assignments")
@RequiredArgsConstructor
public class TaskNotificationController {
    private final TaskAssignmentNotificationService notifications;
    @GetMapping public ApiResponse<List<NotificationResponse>> unread() { return ApiResponse.success(notifications.unread()); }
    @PostMapping("/acknowledge") public ApiResponse<Integer> acknowledge(@RequestBody List<UUID> ids) {
        return ApiResponse.success(notifications.acknowledge(ids));
    }
}
