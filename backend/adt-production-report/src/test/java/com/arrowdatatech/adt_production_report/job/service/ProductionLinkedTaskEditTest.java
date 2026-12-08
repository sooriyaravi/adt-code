package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.task.dto.CreateTaskRequest;
import com.arrowdatatech.adt_production_report.task.entity.Task;
import com.arrowdatatech.adt_production_report.task.entity.TaskEmployeeAssignment;
import com.arrowdatatech.adt_production_report.user.entity.User;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ProductionLinkedTaskEditTest {
    @Test void peerUpdateCopiesOnlySharedFields() {
        var peer=Task.builder().taskTitle("Other process").status("WIP").description("Own instructions").complexity("Simple").serverPath("own path").build();
        var request=new CreateTaskRequest();request.setTaskTitle("Selected process");request.setStatus("FINISH");request.setProcessIds(List.of(UUID.randomUUID()));request.setProjectId(UUID.randomUUID());
        request.setAssignedDate(LocalDate.of(2026,12,8));request.setDueDate(LocalDate.of(2026,12,10));request.setAssignedPages(4);request.setAssignedPagesStr("1 - 4");request.setTotalPages(4);request.setChapterArticleBatch("BDM_book");request.setAssignedBy(UUID.randomUUID());
        var assignment=new CreateTaskRequest.EmployeeAssignment();assignment.setUserId(UUID.randomUUID());assignment.setAssignedPages(4);request.setEmployeeAssignments(List.of(assignment));
        var result=ProductionAllocationService.linkedSharedRequest(peer,request);
        assertEquals("Other process",result.getTaskTitle());assertEquals("WIP",result.getStatus());assertEquals("Own instructions",result.getDescription());assertEquals("own path",result.getServerPath());
        assertNull(result.getProcessIds());assertNull(result.getProjectId());assertNull(result.getJobAssignments());
        assertEquals(request.getAssignedDate(),result.getAssignedDate());assertEquals(request.getDueDate(),result.getDueDate());assertEquals(request.getAssignedBy(),result.getAssignedBy());assertEquals(request.getAssignedPagesStr(),result.getAssignedPagesStr());assertEquals(request.getEmployeeAssignments(),result.getEmployeeAssignments());
    }
    @Test void unchangedEmployeeAllocationRetainsExistingAssignment() {
        UUID id=UUID.randomUUID();var existing=TaskEmployeeAssignment.builder().user(User.builder().id(id).build()).assignedPages(3).build();
        var next=new CreateTaskRequest.EmployeeAssignment();next.setUserId(id);next.setAssignedPages(3);
        assertFalse(ProductionAllocationService.linkedEmployeesChanged(List.of(existing),List.of(next)));
        next.setAssignedPages(4);assertTrue(ProductionAllocationService.linkedEmployeesChanged(List.of(existing),List.of(next)));
        next.setAssignedPages(3);next.setUserId(UUID.randomUUID());assertTrue(ProductionAllocationService.linkedEmployeesChanged(List.of(existing),List.of(next)));
    }
}
