package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.util.SecurityUtils;
import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkChange;
import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkDetailResponse;
import com.arrowdatatech.adt_production_report.job.entity.Job;
import com.arrowdatatech.adt_production_report.job.repository.JobRepository;
import com.arrowdatatech.adt_production_report.process.repository.ProcessRepository;
import com.arrowdatatech.adt_production_report.task.repository.*;
import com.arrowdatatech.adt_production_report.user.repository.UserRepository;
import com.arrowdatatech.adt_production_report.workwise.repository.TimeLogRepository;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductionWorkTimestampsTest {
    private static final LocalDate DATE=LocalDate.of(2026,12,7);
    private static final OffsetDateTime FIRST=OffsetDateTime.parse("2026-12-07T05:01:24Z");
    private static final OffsetDateTime FINISH=FIRST.plusHours(1);
    private static ProductionWorkDetailResponse row(String status, OffsetDateTime assigned, OffsetDateTime completed) {
        return ProductionWorkDetailResponse.builder().assignedDate(DATE).status(status).assignedAt(assigned).completedAt(completed).build();
    }
    @Test void newAssignmentAndFinishUseServerTimeAndRepeatedSavePreservesIt() {
        var initial=ProductionAllocationService.nextWorkTimes(null,DATE,"Pending",FIRST);
        assertEquals(FIRST,initial.assignedAt());assertNull(initial.completedAt());
        var finished=ProductionAllocationService.nextWorkTimes(row("Pending",FIRST,null),DATE,"FINISH",FINISH);
        assertEquals(FIRST,finished.assignedAt());assertEquals(FINISH,finished.completedAt());
        var repeated=ProductionAllocationService.nextWorkTimes(row("Completed",FIRST,FINISH),DATE.plusDays(1),"Completed",FINISH.plusHours(2));
        assertEquals(finished,repeated);
        var reopened=ProductionAllocationService.nextWorkTimes(row("Completed",FIRST,FINISH),DATE,"WIP",FINISH.plusHours(3));
        assertEquals(FIRST,reopened.assignedAt());assertNull(reopened.completedAt());
        var refinish=ProductionAllocationService.nextWorkTimes(row("In Progress",FIRST,null),DATE,"FINISH",FINISH.plusHours(4));
        assertEquals(FINISH.plusHours(4),refinish.completedAt());
    }
    @Test void historicalDatesAndAlreadyFinishedRecordsRemainWithoutInventedTimes() {
        var legacy=ProductionAllocationService.nextWorkTimes(row("Completed",null,null),DATE,"FINISH",FINISH);
        assertNull(legacy.assignedAt());assertNull(legacy.completedAt());
        var newDate=ProductionAllocationService.nextWorkTimes(ProductionWorkDetailResponse.builder().status("Pending").build(),DATE,"Pending",FIRST);
        assertEquals(FIRST,newDate.assignedAt());
    }
    private static ProductionAllocationService service(JobRepository jobs, JobService jobService, ProductionDraftStore drafts) {
        return new ProductionAllocationService(jobs,mock(TaskRepository.class),mock(TaskJobAssignmentRepository.class),
            mock(TaskEmployeeAssignmentRepository.class),mock(ProcessRepository.class),mock(UserRepository.class),mock(TimeLogRepository.class),
            jobService,drafts,mock(ProductionGroupStore.class),mock(com.arrowdatatech.adt_production_report.common.audit.service.ActivityLogService.class),
            mock(jakarta.persistence.EntityManager.class),mock(com.arrowdatatech.adt_production_report.task.service.TaskService.class));
    }
    private static ProductionWorkChange change(UUID id,String status,String key) {
        return new ProductionWorkChange(id,null,null,null,null,null,null,DATE,null,null,false,id!=null,key,status,false,null,true);
    }
    @Test void individualAndBulkSaveReadBackPersistedTimestampMetadata() {
        UUID jobId=UUID.randomUUID(),actor=UUID.randomUUID();
        Job job=Job.builder().pageCount(200).build();job.setId(jobId);
        var jobs=mock(JobRepository.class);when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        var jobService=mock(JobService.class);var drafts=mock(ProductionDraftStore.class);
        when(drafts.hasWorkTimestamps()).thenReturn(true);
        Map<UUID,ProductionWorkDetailResponse> rows=new LinkedHashMap<>();
        Map<UUID,ProductionDraftStore.WorkTimes> stored=new HashMap<>();
        when(drafts.list(jobId)).thenAnswer(i->rows.values().stream().map(r->r.toBuilder().build()).toList());
        when(drafts.workTimes(jobId,false)).thenAnswer(i->Map.copyOf(stored));
        when(drafts.save(eq(jobId),nullable(UUID.class),any(),nullable(String.class),nullable(String.class),nullable(String.class),anyString(),nullable(UUID.class)))
            .thenAnswer(i->{UUID id=i.getArgument(1);if(id==null)id=UUID.randomUUID();ProductionWorkChange c=i.getArgument(2);
                rows.put(id,ProductionWorkDetailResponse.builder().assignmentId(id).draft(true).assignedDate(c.assignedDate()).status(i.getArgument(6)).build());return id;});
        doAnswer(i->{stored.put(i.getArgument(1),i.getArgument(3));return null;}).when(drafts).saveWorkTimes(eq(jobId),any(),eq(false),any());
        var service=service(jobs,jobService,drafts);
        try(var security=mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getCurrentUserId).thenReturn(actor);
            var first=service.save(jobId,List.of(change(null,"Pending","one"))).get(0);
            assertNotNull(first.getAssignedAt());assertNull(first.getCompletedAt());
            var second=service.save(jobId,List.of(change(first.getAssignmentId(),"FINISH","one"),change(null,"FINISH","two")));
            assertEquals(2,second.size());assertTrue(second.stream().allMatch(r->r.getCompletedAt()!=null));
            var finished=second.stream().filter(r->r.getAssignmentId().equals(first.getAssignmentId())).findFirst().orElseThrow();
            assertEquals(first.getAssignedAt(),finished.getAssignedAt());
            var repeated=service.save(jobId,List.of(change(first.getAssignmentId(),"FINISH","one"))).stream().filter(r->r.getAssignmentId().equals(first.getAssignmentId())).findFirst().orElseThrow();
            assertEquals(finished.getCompletedAt(),repeated.getCompletedAt());
            var reopened=service.save(jobId,List.of(change(first.getAssignmentId(),"WIP","one"))).stream().filter(r->r.getAssignmentId().equals(first.getAssignmentId())).findFirst().orElseThrow();
            assertNull(reopened.getCompletedAt());
            // Recreate the service to model a fresh read rather than retaining the response object.
            assertNull(service(jobs,jobService,drafts).getWorkDetails(jobId).stream().filter(r->r.getAssignmentId().equals(first.getAssignmentId())).findFirst().orElseThrow().getCompletedAt());
        }
    }
    @Test void pendingLinkedFinishIsVisibleAndDiscardRestoresLiveStatus() {
        UUID jobId=UUID.randomUUID(),id=UUID.randomUUID(),task=UUID.randomUUID();
        var jobs=mock(JobRepository.class);var jobService=mock(JobService.class);var drafts=mock(ProductionDraftStore.class);
        when(drafts.hasWorkTimestamps()).thenReturn(true);
        when(jobs.findById(jobId)).thenReturn(Optional.of(Job.builder().build()));
        when(jobService.getProductionWorkDetails(jobId)).thenAnswer(i->List.of(row("Pending",FIRST,null).toBuilder().assignmentId(id).taskId(task).build()));
        var pending=new ProductionDraftStore.PendingChange(change(id,"Completed","one"),null);
        when(drafts.pending(jobId,id)).thenReturn(pending);
        when(drafts.pendingTimes(jobId,id)).thenReturn(new ProductionDraftStore.WorkTimes(FIRST,FINISH));
        doAnswer(i->{when(drafts.pending(jobId,id)).thenReturn(null);return null;}).when(drafts).clearPending(jobId,id);
        var service=service(jobs,jobService,drafts);
        var visible=service.getWorkDetails(jobId).get(0);
        assertTrue(visible.isPendingTaskChanges());assertEquals(FINISH,visible.getCompletedAt());
        var restored=service.discardPending(jobId,id).get(0);
        assertEquals("Pending",restored.getStatus());assertNull(restored.getCompletedAt());
    }

    @Test void v89DoesNotExposeTaskCreationAsAssignmentTimeOrWriteTimestampMetadata() {
        UUID jobId=UUID.randomUUID(),id=UUID.randomUUID(),task=UUID.randomUUID();
        var jobs=mock(JobRepository.class);var jobService=mock(JobService.class);var drafts=mock(ProductionDraftStore.class);
        when(jobs.findById(jobId)).thenReturn(Optional.of(Job.builder().build()));
        when(jobService.getProductionWorkDetails(jobId)).thenReturn(List.of(
            row("Pending",FIRST,null).toBuilder().assignmentId(id).taskId(task).build()));
        var visible=service(jobs,jobService,drafts).getWorkDetails(jobId).get(0);
        assertEquals(DATE,visible.getAssignedDate());
        assertNull(visible.getAssignedAt());
        assertNull(visible.getCompletedAt());
        verify(drafts,never()).saveWorkTimes(any(),any(),anyBoolean(),any());
    }
}
