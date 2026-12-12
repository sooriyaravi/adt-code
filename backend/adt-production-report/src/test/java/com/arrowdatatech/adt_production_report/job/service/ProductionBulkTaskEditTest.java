package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.job.dto.ProductionBulkTaskEdit;
import com.arrowdatatech.adt_production_report.process.entity.Process;
import com.arrowdatatech.adt_production_report.task.entity.Task;
import com.arrowdatatech.adt_production_report.task.entity.TaskEmployeeAssignment;
import com.arrowdatatech.adt_production_report.user.entity.User;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ProductionBulkTaskEditTest {
    @Test void dueDateOnlyPreservesFileScopeAndEmployeePages() {
        var process=new Process();process.setId(UUID.randomUUID());
        var user=User.builder().id(UUID.randomUUID()).build();
        var task=Task.builder().process(process).taskTitle("Chapter 1").description("Own description")
            .chapterArticleBatch("BDM_CH-1").status("WIP").assignedPages(15).assignedPagesStr("1 - 15")
            .totalPages(15).assignedDate(LocalDate.of(2026,12,12)).build();
        var member=TaskEmployeeAssignment.builder().user(user).assignedPages(7).build();
        var due=LocalDate.of(2026,12,15);
        var edit=new ProductionBulkTaskEdit(List.of(new ProductionBulkTaskEdit.RecordSelection(UUID.randomUUID(),List.of(UUID.randomUUID()))),Set.of("dueDate"),null,null,null,due,null,"Ignored","FINISH");
        ProductionAllocationService.validateBulkTaskEdit(edit);
        var request=ProductionAllocationService.bulkTaskRequest(task,List.of(member),List.of(),edit);
        assertEquals(due,request.getDueDate());assertEquals("Own description",request.getDescription());
        assertEquals("WIP",request.getStatus());assertEquals("BDM_CH-1",request.getChapterArticleBatch());
        assertEquals("1 - 15",request.getAssignedPagesStr());assertEquals(15,request.getTotalPages());
        assertEquals(7,request.getEmployeeAssignments().get(0).getAssignedPages());
        assertEquals(user.getId(),request.getEmployeeAssignments().get(0).getUserId());
    }
    @Test void acceptsDistinctProcessesButRejectsEmptyOrDuplicateSelection() {
        var records=List.of(new ProductionBulkTaskEdit.RecordSelection(UUID.randomUUID(),List.of(UUID.randomUUID())));
        UUID first=UUID.randomUUID(),second=UUID.randomUUID();
        assertDoesNotThrow(()->ProductionAllocationService.validateBulkTaskEdit(new ProductionBulkTaskEdit(records,Set.of("processIds"),null,List.of(first,second),null,null,null,null,null)));
        for(List<UUID> invalid:List.of(List.<UUID>of(),List.of(first,first))) {
            assertThrows(BadRequestException.class,()->ProductionAllocationService.validateBulkTaskEdit(new ProductionBulkTaskEdit(records,Set.of("processIds"),null,invalid,null,null,null,null,null)));
        }
    }
    @Test void processSelectionDoesNotRepurposeRetainedTask() {
        var process=new Process();process.setId(UUID.randomUUID());
        var task=Task.builder().process(process).taskTitle("File 1").status("PENDING").build();
        var selection=List.of(new ProductionBulkTaskEdit.RecordSelection(UUID.randomUUID(),List.of(UUID.randomUUID())));
        var edit=new ProductionBulkTaskEdit(selection,Set.of("processIds"),null,List.of(process.getId(),UUID.randomUUID()),null,null,null,null,null);
        assertEquals(List.of(process.getId()),ProductionAllocationService.bulkTaskRequest(task,List.of(),List.of(),edit).getProcessIds());
    }
    @Test void commonDescriptionKeepsEachFileIdentity() {
        assertEquals("CH-1\nPriority",ProductionAllocationService.bulkDescription("CH-1","Priority"));
        assertEquals("CH-2\nPriority",ProductionAllocationService.bulkDescription("CH-2","Priority"));
        assertEquals("CH-1",ProductionAllocationService.bulkDescription("CH-1",""));
    }
    @Test void rejectsUnapprovedFieldsAndEmptyValues() {
        var selection=List.of(new ProductionBulkTaskEdit.RecordSelection(UUID.randomUUID(),List.of(UUID.randomUUID())));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.validateBulkTaskEdit(new ProductionBulkTaskEdit(selection,Set.of("totalPages"),null,null,null,null,null,null,null)));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.validateBulkTaskEdit(new ProductionBulkTaskEdit(selection,Set.of("employeeIds"),List.of(),null,null,null,null,null,null)));
    }
}
