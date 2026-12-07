package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkChange;
import com.arrowdatatech.adt_production_report.job.entity.Job;
import com.arrowdatatech.adt_production_report.job.repository.JobRepository;
import com.arrowdatatech.adt_production_report.process.repository.ProcessRepository;
import com.arrowdatatech.adt_production_report.task.repository.*;
import com.arrowdatatech.adt_production_report.user.repository.UserRepository;
import com.arrowdatatech.adt_production_report.workwise.repository.TimeLogRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.UUID;
import java.util.List;
import java.time.LocalDate;
import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkDetailResponse;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductionAllocationOptionalFieldsTest {
    @Mock JobRepository jobs;
    @Mock TaskRepository tasks;
    @Mock TaskJobAssignmentRepository links;
    @Mock TaskEmployeeAssignmentRepository employees;
    @Mock ProcessRepository processes;
    @Mock UserRepository users;
    @Mock TimeLogRepository logs;
    @Mock JobService jobService;
    @Mock ProductionDraftStore drafts;
    @Mock ProductionGroupStore groups;
    @Mock com.arrowdatatech.adt_production_report.common.audit.service.ActivityLogService activityLogService;
    @Mock jakarta.persistence.EntityManager entityManager;
    @Mock com.arrowdatatech.adt_production_report.task.service.TaskService taskService;
    @InjectMocks ProductionAllocationService service;

    private ProductionWorkChange change(Integer start, Integer end) {
        return new ProductionWorkChange(null,null,null,null,"",start,end,null,null,null,false,false,"new-1","",false,null,true);
    }
    @Test void filenameScopeDoesNotConflictWithIndependentPlanningSplit() {
        UUID group=UUID.randomUUID(), member=UUID.randomUUID(), e=UUID.randomUUID(), p=UUID.randomUUID();
        var d=ProductionWorkDetailResponse.builder().chapterArticleBatch("BDM-ch1").pdfName("BDM_local_rename-ch1").draftStartPage(1).draftEndPage(30).build();
        var m=ProductionWorkDetailResponse.builder().assignmentId(member).employeeId(e).processId(p).chapterArticleBatch("BDM_original-ch1").assignedPagesStr("1 - 30").build();
        var g=new ProductionGroupStore.Group(group,List.of(e),List.of(p),List.of(member),true,"BDM_original-ch1");
        assertFalse(ProductionGroupStore.conflict(d,g,List.of(m)));
        assertTrue(ProductionGroupStore.conflict(d,g,List.of(m.toBuilder().chapterArticleBatch("Changed in Tasks").build())));
        var legacy=new ProductionGroupStore.Group(group,List.of(e),List.of(p),List.of(member),true);
        assertFalse(ProductionGroupStore.conflict(d,legacy,List.of(m.toBuilder().chapterArticleBatch("BDM-ch1").build())));
    }
    @Test void publishedScopeUsesExistingAssignmentMetadataAndDetectsPartialSnapshots() {
        UUID group=UUID.randomUUID(), a=UUID.randomUUID(), b=UUID.randomUUID();
        var g=new ProductionGroupStore.Group(group,List.of(),List.of(),List.of(a,b),true);
        String scope="x".repeat(200), stored=ProductionGroupStore.scopePrefix(group)+scope;
        assertTrue(stored.length()<=255);
        assertEquals(scope,ProductionGroupStore.visiblePdfName(stored));
        assertEquals("legacy_filename",ProductionGroupStore.visiblePdfName("legacy_filename"));
        var good=ProductionGroupStore.withPublishedScope(g,List.of(new ProductionGroupStore.ScopeMember(a,stored),new ProductionGroupStore.ScopeMember(b,stored)));
        assertEquals(scope,good.taskScope());assertFalse(good.scopeConflict());
        var partial=ProductionGroupStore.withPublishedScope(g,List.of(new ProductionGroupStore.ScopeMember(a,stored),new ProductionGroupStore.ScopeMember(b,null)));
        assertTrue(partial.scopeConflict());
        var legacy=ProductionGroupStore.withPublishedScope(g,List.of(new ProductionGroupStore.ScopeMember(a,"old"),new ProductionGroupStore.ScopeMember(b,null)));
        assertNull(legacy.taskScope());assertFalse(legacy.scopeConflict());
    }
    @Test void allBlankIsStoredWithoutCreatingAnExecutableTask() {
        Job job=Job.builder().pageCount(200).build();
        UUID jobId=UUID.randomUUID(), draftId=UUID.randomUUID(); job.setId(jobId);
        ProductionWorkChange c=change(null,null);
        when(drafts.save(jobId,null,c,null,null,null,null,null)).thenReturn(draftId);
        assertEquals(draftId,ReflectionTestUtils.invokeMethod(service,"apply",job,c));
        verifyNoInteractions(tasks,links,employees,processes,users,logs);
    }
    @Test void creatorOnlyIsStoredWithIncompleteAllocation() {
        Job job=Job.builder().pageCount(200).build();
        UUID jobId=UUID.randomUUID(), draftId=UUID.randomUUID(), creatorId=UUID.randomUUID(); job.setId(jobId);
        var creator=mock(com.arrowdatatech.adt_production_report.user.entity.User.class);
        when(creator.getIsActive()).thenReturn(true);
        when(users.findById(creatorId)).thenReturn(java.util.Optional.of(creator));
        var c=new ProductionWorkChange(null,null,null,null,"",null,null,null,null,null,false,false,"new-2","",false,creatorId,true);
        when(drafts.save(jobId,null,c,null,null,null,null,creatorId)).thenReturn(draftId);
        assertEquals(draftId,ReflectionTestUtils.invokeMethod(service,"apply",job,c));
        verifyNoInteractions(tasks,links,employees,processes,logs);
    }
    @Test void optionalPagesAreValidButInvalidValuesAreRejected() {
        assertDoesNotThrow(()->ProductionAllocationService.validateOptionalFields(change(null,null),200));
        assertDoesNotThrow(()->ProductionAllocationService.validateOptionalFields(change(31,null),200));
        assertDoesNotThrow(()->ProductionAllocationService.validateOptionalFields(change(null,50),200));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.validateOptionalFields(change(50,30),200));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.validateOptionalFields(change(null,201),200));
    }
    @Test void statusMappingUsesExistingEmployeeConstraintValues() {
        assertNull(ProductionAllocationService.normalizeStatus(""));
        assertEquals("Pending",ProductionAllocationService.normalizeStatus("PENDING"));
        assertEquals("In Progress",ProductionAllocationService.normalizeStatus("WIP"));
        assertEquals("Completed",ProductionAllocationService.normalizeStatus("FINISH"));
        assertThrows(BadRequestException.class,()->ProductionAllocationService.normalizeStatus("UNKNOWN"));
    }
    @Test void groupedSelectionsAreDistinctAndPreserveLegacyValues() {
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        assertEquals(List.of(a,b),ProductionAllocationService.selection(List.of(a,b,a),null));
        assertEquals(List.of(a),ProductionAllocationService.selection(null,a));
        assertEquals(List.of(),ProductionAllocationService.selection(List.of(),a));
    }
    @Test void groupedReadReturnsOneRowAndDerivesMixedStatusFromActualTasks() {
        UUID job=UUID.randomUUID(), group=UUID.randomUUID(), a=UUID.randomUUID(), b=UUID.randomUUID(), p=UUID.randomUUID(), one=UUID.randomUUID(), two=UUID.randomUUID();
        LocalDate date=LocalDate.of(2026,12,3);
        var draft=ProductionWorkDetailResponse.builder().assignmentId(group).draft(true).chapterArticleBatch("Chapter 1").draftStartPage(1).draftEndPage(30).assignedDate(date).status("Pending").build();
        var first=ProductionWorkDetailResponse.builder().assignmentId(one).taskId(UUID.randomUUID()).employeeId(a).processId(p).chapterArticleBatch("Chapter 1").assignedPagesStr("1 - 30").assignedDate(date).status("Pending").build();
        var second=ProductionWorkDetailResponse.builder().assignmentId(two).taskId(UUID.randomUUID()).employeeId(b).processId(p).chapterArticleBatch("Chapter 1").assignedPagesStr("1 - 30").assignedDate(date).status("Completed").build();
        when(jobService.getProductionWorkDetails(job)).thenReturn(List.of(first,second));
        when(drafts.list(job)).thenReturn(List.of(draft));
        when(groups.list(job)).thenReturn(List.of(new ProductionGroupStore.Group(group,List.of(a,b),List.of(p),List.of(one,two),true)));
        var result=service.getWorkDetails(job);
        assertEquals(1,result.size());assertEquals(group,result.get(0).getAssignmentId());assertTrue(result.get(0).isGrouped());
        assertEquals(List.of(a,b),result.get(0).getEmployeeIds());assertEquals("Mixed",result.get(0).getStatus());assertTrue(result.get(0).isGroupProtected());assertFalse(result.get(0).isGroupConflict());
    }
    @Test void incompleteGroupsAndDeletedMembersAreDistinguished() {
        UUID id=UUID.randomUUID(),e=UUID.randomUUID(),p=UUID.randomUUID();
        var d=ProductionWorkDetailResponse.builder().assignmentId(id).draft(true).build();
        assertFalse(ProductionGroupStore.conflict(d,new ProductionGroupStore.Group(id,List.of(e),List.of(p),List.of(),false),List.of()));
        assertTrue(ProductionGroupStore.conflict(d,new ProductionGroupStore.Group(id,List.of(e),List.of(p),List.of(),true),List.of()));
    }
    @Test void protectedGroupCanBeRemovedWithoutTouchingTasks() {
        UUID job=UUID.randomUUID(), group=UUID.randomUUID(), a=UUID.randomUUID(), b=UUID.randomUUID();
        var row=ProductionWorkDetailResponse.builder().assignmentId(group).draft(true).grouped(true)
            .taskCreated(true).groupProtected(true).status("In Progress").build();
        when(groups.require(job,group)).thenReturn(new ProductionGroupStore.Group(group,List.of(),List.of(),List.of(a,b),true));
        service.removeLocal(job,row);
        verify(drafts).hideAssignment(job,a); verify(drafts).hideAssignment(job,b);
        verify(drafts).clearPending(job,group); verify(drafts).delete(job,group);
        verifyNoInteractions(tasks,links,employees,logs,taskService);
    }
    @Test void sharedLegacyRowRemovalIsBookSpecificAndPreservesTask() {
        UUID job=UUID.randomUUID(), id=UUID.randomUUID();
        var row=ProductionWorkDetailResponse.builder().assignmentId(id).taskCreated(true).multiJob(true).build();
        service.removeLocal(job,row);
        verify(drafts).hideAssignment(job,id); verify(drafts).clearPending(job,id);
        verify(drafts,never()).delete(any(),any());
        verifyNoInteractions(tasks,links,employees,logs,taskService);
    }
    @Test void removedAssignmentDoesNotReappearInWorkDetails() {
        UUID job=UUID.randomUUID(), id=UUID.randomUUID(), other=UUID.randomUUID();
        var hidden=ProductionWorkDetailResponse.builder().assignmentId(id).taskId(UUID.randomUUID()).employeeId(UUID.randomUUID()).status("In Progress").build();
        var visible=ProductionWorkDetailResponse.builder().assignmentId(other).taskId(UUID.randomUUID()).employeeId(UUID.randomUUID()).status("Pending").build();
        when(jobService.getProductionWorkDetails(job)).thenReturn(List.of(hidden,visible));
        when(drafts.hiddenAssignments(job)).thenReturn(java.util.Set.of(id));
        assertEquals(List.of(other),service.getWorkDetails(job).stream().map(ProductionWorkDetailResponse::getAssignmentId).toList());
    }
    @Test void protectedRecordAcceptsLocalChangesWithoutTaskUpdates() {
        UUID jobId=UUID.randomUUID(), group=UUID.randomUUID();
        Job job=Job.builder().pageCount(200).build();job.setId(jobId);
        var base=ProductionWorkDetailResponse.builder().assignmentId(group).draft(true).grouped(true)
            .taskCreated(true).groupProtected(true).taskUpdateProtected(true).status("In Progress").build();
        var change=new ProductionWorkChange(group,null,null,"Chapter 1","",1,40,null,null,null,false,true,"row","Pending",false,null,true,List.of(),List.of(),true);
        var baseline=new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();
        when(drafts.snapshot(base)).thenReturn(baseline);
        assertEquals(group,ReflectionTestUtils.invokeMethod(service,"storeOnly",job,change,base));
        verify(drafts).savePending(eq(jobId),eq(group),argThat(c->c.endPage()==40 && !c.statusOnly()),eq(baseline));
        verifyNoInteractions(tasks,links,employees,logs,taskService);
    }
    @Test void sourceDeletionRejectsForeignSourceBeforeRemovingAnyRecords() {
        UUID jobId=UUID.randomUUID(), registered=UUID.randomUUID(), foreign=UUID.randomUUID();
        when(jobs.findById(jobId)).thenReturn(java.util.Optional.of(Job.builder().build()));
        when(drafts.sourceFiles(jobId)).thenReturn(List.of(new com.arrowdatatech.adt_production_report.job.dto.ProductionSourceFile(registered,"Book",100)));
        assertThrows(BadRequestException.class,()->service.deleteSourceFiles(jobId,List.of(registered,foreign)));
        verify(drafts,never()).deleteSource(any(),any());
        verify(drafts,never()).hideAssignment(any(),any());
        verifyNoInteractions(jobService,tasks,links,employees,taskService);
    }
    @Test void sourceDeletionRemovesLocalDraftAndHidesLinkedTaskWithoutDeletingOtherSource() {
        UUID jobId=UUID.randomUUID(), a=UUID.randomUUID(), b=UUID.randomUUID(), draft=UUID.randomUUID(), linked=UUID.randomUUID(), keep=UUID.randomUUID(), actor=UUID.randomUUID();
        var fileA=new com.arrowdatatech.adt_production_report.job.dto.ProductionSourceFile(a,"BookA",100);
        var fileB=new com.arrowdatatech.adt_production_report.job.dto.ProductionSourceFile(b,"BookB",100);
        var draftRow=ProductionWorkDetailResponse.builder().assignmentId(draft).draft(true).build();
        var actual=ProductionWorkDetailResponse.builder().assignmentId(linked).status("In Progress").build();
        var other=ProductionWorkDetailResponse.builder().assignmentId(keep).draft(true).build();
        when(jobs.findById(jobId)).thenReturn(java.util.Optional.of(Job.builder().build()));
        when(drafts.sourceFiles(jobId)).thenReturn(List.of(fileA,fileB),List.of(fileB));
        when(drafts.sourceLinks(jobId)).thenReturn(java.util.Map.of(draft,new ProductionDraftStore.SourceLink(a,false),linked,new ProductionDraftStore.SourceLink(a,false),keep,new ProductionDraftStore.SourceLink(b,false)),java.util.Map.of(keep,new ProductionDraftStore.SourceLink(b,false)));
        when(jobService.getProductionWorkDetails(jobId)).thenReturn(List.of(actual));
        when(drafts.list(jobId)).thenReturn(List.of(draftRow,other),List.of(other));
        when(drafts.hiddenAssignments(jobId)).thenReturn(java.util.Set.of(),java.util.Set.of(linked));
        try(var security=mockStatic(com.arrowdatatech.adt_production_report.common.util.SecurityUtils.class)) {
            security.when(com.arrowdatatech.adt_production_report.common.util.SecurityUtils::getCurrentUserId).thenReturn(actor);
            assertEquals(List.of(keep),service.deleteSourceFiles(jobId,List.of(a)).stream().map(ProductionWorkDetailResponse::getAssignmentId).toList());
        }
        verify(drafts).delete(jobId,draft);verify(drafts).hideAssignment(jobId,linked);
        verify(drafts).deleteSource(jobId,a);verify(drafts,never()).deleteSource(jobId,b);
        verify(drafts,never()).delete(jobId,keep);
        verifyNoInteractions(tasks,links,employees,taskService);
    }
    @Test void saveAndSaveAllAcceptBlankDraftsWithoutCreatingTasksOrClearingDefaultFilename() {
        UUID jobId=UUID.randomUUID(), first=UUID.randomUUID(), second=UUID.randomUUID(), third=UUID.randomUUID(), actor=UUID.randomUUID();
        Job job=Job.builder().pageCount(200).build(); job.setId(jobId);
        when(jobs.findById(jobId)).thenReturn(java.util.Optional.of(job));
        when(drafts.defaultPdfName(jobId)).thenReturn("ExistingBook");
        when(drafts.save(eq(jobId),isNull(),any(),isNull(),isNull(),isNull(),eq("Pending"),isNull())).thenReturn(first,second,third);
        var row1=ProductionWorkDetailResponse.builder().assignmentId(first).draft(true).status("Pending").build();
        var row2=ProductionWorkDetailResponse.builder().assignmentId(second).draft(true).status("Pending").build();
        var row3=ProductionWorkDetailResponse.builder().assignmentId(third).draft(true).status("Pending").build();
        when(drafts.list(jobId)).thenReturn(List.of(),List.of(row1),List.of(row1),List.of(row1,row2,row3));
        java.util.function.Function<String,ProductionWorkChange> blank=key->new ProductionWorkChange(null,null,null,null,"",null,null,null,null,null,false,true,key,"Pending",false,null,true,List.of(),List.of(),false,"",false);
        try(var security=mockStatic(com.arrowdatatech.adt_production_report.common.util.SecurityUtils.class)) {
            security.when(com.arrowdatatech.adt_production_report.common.util.SecurityUtils::getCurrentUserId).thenReturn(actor);
            var saved=service.save(jobId,List.of(blank.apply("new-1")));
            assertEquals(1,saved.size()); assertEquals("new-1",saved.get(0).getClientKey());
            var all=service.save(jobId,List.of(blank.apply("new-2"),blank.apply("new-3")));
            assertEquals(3,all.size());
            assertEquals("new-2",all.stream().filter(r->second.equals(r.getAssignmentId())).findFirst().orElseThrow().getClientKey());
            assertEquals("new-3",all.stream().filter(r->third.equals(r.getAssignmentId())).findFirst().orElseThrow().getClientKey());
        }
        verify(drafts,times(3)).save(eq(jobId),isNull(),any(),isNull(),isNull(),isNull(),eq("Pending"),isNull());
        verify(drafts,never()).saveDefaultPdfName(any(),any());
        verify(groups).save(first,List.of(),List.of(),List.of());
        verify(groups).save(second,List.of(),List.of(),List.of());
        verify(groups).save(third,List.of(),List.of(),List.of());
        verifyNoInteractions(tasks,links,employees,processes,logs,taskService);
    }
}
