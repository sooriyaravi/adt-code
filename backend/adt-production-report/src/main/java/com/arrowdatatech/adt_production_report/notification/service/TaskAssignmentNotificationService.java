package com.arrowdatatech.adt_production_report.notification.service;

import com.arrowdatatech.adt_production_report.notification.entity.Notification;
import com.arrowdatatech.adt_production_report.notification.dto.NotificationResponse;
import com.arrowdatatech.adt_production_report.notification.repository.NotificationRepository;
import com.arrowdatatech.adt_production_report.notification.websocket.TaskNotificationSocket;
import com.arrowdatatech.adt_production_report.task.entity.Task;
import com.arrowdatatech.adt_production_report.task.entity.TaskEmployeeAssignment;
import com.arrowdatatech.adt_production_report.user.entity.User;
import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TaskAssignmentNotificationService {
    private final NotificationRepository notifications;
    private final ApplicationEventPublisher events;
    public static final int BATCH_SIZE = 100;

    @Transactional(propagation = Propagation.MANDATORY)
    public void assigned(TaskEmployeeAssignment assignment, String jobCodes) {
        Task task = assignment.getTask();
        User employee = assignment.getUser();
        if (employee == null || task == null || task.getId() == null) return;
        // Reassignment of a previously removed employee supersedes any stale unread alert.
        notifications.supersedeAssignment(employee.getId(), task.getId(), OffsetDateTime.now());
        notifications.save(Notification.builder().user(employee).type("TASK_ASSIGNED")
            .entityType("TASK").entityId(task.getId()).title("New Task Assigned")
            .message(message(task, assignment.getAssignedPages(), jobCodes)).build());
        events.publishEvent(new TaskNotificationSocket.Assigned(employee.getId()));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void withdraw(UUID userId, UUID taskId) {
        notifications.supersedeAssignment(userId,taskId,OffsetDateTime.now());
    }
    static String message(Task task, Integer assignedPages, String jobCodes) {
        User creator = task.getAssignedBy();
        String by = creator == null ? null : creator.getEmployeeProfile() != null
            ? creator.getEmployeeProfile().getFullName() : creator.getEmail();
        StringBuilder result = new StringBuilder();
        line(result, "Task", task.getTaskTitle());
        line(result, "Job ID", jobCodes);
        line(result, "File/Article", task.getChapterArticleBatch());
        line(result, "Process", task.getProcess() == null ? null : task.getProcess().getName());
        line(result, "Assigned Pages", assignedPages == null ? null : assignedPages.toString());
        line(result, "Assigned By", by);
        return result.toString().stripTrailing();
    }
    private static void line(StringBuilder out, String name, String value) {
        if (value != null && !value.isBlank()) out.append(name).append(": ").append(value.replaceAll("[\\r\\n]+", " ")).append('\n');
    }
    @Transactional(readOnly = true)
    public List<NotificationResponse> unread() {
        return notifications.unreadAssignments(SecurityUtils.getCurrentUserId(), PageRequest.of(0, BATCH_SIZE))
            .stream().map(n -> NotificationResponse.builder().id(n.getId()).title(n.getTitle()).message(n.getMessage())
                .type(n.getType()).entityType(n.getEntityType()).entityId(n.getEntityId()).isRead(n.getIsRead())
                .createdAt(n.getCreatedAt()).readAt(n.getReadAt()).build()).toList();
    }
    @Transactional
    public int acknowledge(List<UUID> ids) {
        if (ids == null || ids.isEmpty() || ids.size() > BATCH_SIZE || ids.stream().anyMatch(java.util.Objects::isNull))
            throw new BadRequestException("Provide 1 to 100 notification IDs.");
        return notifications.acknowledgeAssignments(SecurityUtils.getCurrentUserId(), ids, OffsetDateTime.now());
    }
}
