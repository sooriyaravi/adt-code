package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkChange;
import com.arrowdatatech.adt_production_report.job.entity.Job;
import com.arrowdatatech.adt_production_report.job.repository.JobRepository;
import com.arrowdatatech.adt_production_report.process.entity.Process;
import com.arrowdatatech.adt_production_report.process.repository.ProcessRepository;
import com.arrowdatatech.adt_production_report.project.entity.Project;
import com.arrowdatatech.adt_production_report.project.repository.ProjectRepository;
import com.arrowdatatech.adt_production_report.task.service.TaskService;
import com.arrowdatatech.adt_production_report.task.dto.CreateTaskRequest;
import com.arrowdatatech.adt_production_report.task.entity.*;
import com.arrowdatatech.adt_production_report.task.repository.*;
import com.arrowdatatech.adt_production_report.user.entity.User;
import com.arrowdatatech.adt_production_report.user.repository.UserRepository;
import com.arrowdatatech.adt_production_report.workwise.repository.TimeLogRepository;
import com.arrowdatatech.adt_production_report.common.audit.service.ActivityLogService;
import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Repository-backed unit doubles exercise task identity, count and employee membership. */
class ProductionSharedProcessTaskTest {
    final TaskRepository tasks=mock(TaskRepository.class);
    final TaskEmployeeAssignmentRepository employees=mock(TaskEmployeeAssignmentRepository.class);
    final TaskJobAssignmentRepository links=mock(TaskJobAssignmentRepository.class);
    final ProcessRepository processes=mock(ProcessRepository.class);
    final UserRepository users=mock(UserRepository.class);
    final TimeLogRepository logs=mock(TimeLogRepository.class);
    final ProductionDraftStore drafts=mock(ProductionDraftStore.class);
    final ProductionGroupStore groups=mock(ProductionGroupStore.class);
    final JobService jobService=mock(JobService.class);
    final Map<UUID,Task> taskRows=new LinkedHashMap<>();
    final Map<UUID,TaskEmployeeAssignment> assignmentRows=new LinkedHashMap<>();
    final Map<UUID,TaskJobAssignment> jobLinks=new LinkedHashMap<>();
    final List<UUID> people=List.of(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID());
    final List<UUID> stages=List.of(UUID.randomUUID(),UUID.randomUUID());
    final Job job=Job.builder().jobIdCode("BM0752").pageCount(200).project(Project.builder().name("EPUB").build()).build();
    final UUID parent=UUID.randomUUID();
    final LocalDate date=LocalDate.of(2026,12,3);
    ProductionAllocationService service;
    TaskService taskService;
    final com.arrowdatatech.adt_production_report.notification.service.TaskAssignmentNotificationService notifications =
        mock(com.arrowdatatech.adt_production_report.notification.service.TaskAssignmentNotificationService.class);
    final ProjectRepository projectRepository=mock(ProjectRepository.class);

    @BeforeEach void setup() {
        job.setId(UUID.randomUUID());
        JobRepository jobs=mock(JobRepository.class);
        when(jobs.findById(job.getId())).thenReturn(Optional.of(job));
        ActivityLogService audit=mock(ActivityLogService.class);
        job.getProject().setId(UUID.randomUUID());
        when(projectRepository.findById(job.getProject().getId())).thenReturn(Optional.of(job.getProject()));
        taskService=new TaskService(tasks,links,employees,projectRepository,processes,jobs,users,audit,mock(ProductionValidationService.class),logs,
                notifications);
        service=new ProductionAllocationService(jobs,tasks,links,employees,processes,users,logs,jobService,drafts,groups,audit,mock(jakarta.persistence.EntityManager.class),taskService);
        for(UUID e:people) {
            User user=User.builder().id(e).isActive(true).build();
            when(users.findById(e)).thenReturn(Optional.of(user));
            when(users.findByIdWithProfile(e)).thenReturn(Optional.of(user));
        }
        for(UUID p:stages) {
            Process process=Process.builder().name("Stage "+p).isActive(true).build();process.setId(p);
            when(processes.findById(p)).thenReturn(Optional.of(process));
        }
        when(tasks.save(any(Task.class))).thenAnswer(inv->{Task t=inv.getArgument(0);if(t.getId()==null)t.setId(UUID.randomUUID());taskRows.put(t.getId(),t);return t;});
        when(tasks.findById(any(UUID.class))).thenAnswer(inv->Optional.ofNullable(taskRows.get(inv.getArgument(0))));
        when(links.save(any(TaskJobAssignment.class))).thenAnswer(inv->{TaskJobAssignment l=inv.getArgument(0);jobLinks.put(l.getTask().getId(),l);return l;});
        when(links.findByTaskId(any(UUID.class))).thenAnswer(inv->Optional.ofNullable(jobLinks.get(inv.getArgument(0))).map(List::of).orElseGet(List::of));
        when(employees.saveAndFlush(any(TaskEmployeeAssignment.class))).thenAnswer(inv->{TaskEmployeeAssignment a=inv.getArgument(0);if(a.getId()==null)a.setId(UUID.randomUUID());assignmentRows.put(a.getId(),a);return a;});
        when(employees.save(any(TaskEmployeeAssignment.class))).thenAnswer(inv->{TaskEmployeeAssignment a=inv.getArgument(0);if(a.getId()==null)a.setId(UUID.randomUUID());assignmentRows.put(a.getId(),a);return a;});
        when(employees.findById(any(UUID.class))).thenAnswer(inv->Optional.ofNullable(assignmentRows.get(inv.getArgument(0))));
        when(employees.findByTaskId(any(UUID.class))).thenAnswer(inv->{UUID id=inv.getArgument(0);return assignmentRows.values().stream().filter(a->a.getTask().getId().equals(id)).toList();});
        doAnswer(inv->{TaskEmployeeAssignment a=inv.getArgument(0);assignmentRows.remove(a.getId());return null;}).when(employees).delete(any(TaskEmployeeAssignment.class));
        when(drafts.save(eq(job.getId()),nullable(UUID.class),any(),any(),nullable(String.class),nullable(String.class),any(),nullable(UUID.class))).thenReturn(parent);
    }
    ProductionWorkChange change(List<UUID> es,List<UUID> ps,Integer end) {
        return new ProductionWorkChange(null,es.get(0),ps.get(0),"Chapter 1",null,1,end,date,null,null,false,false,"row","PENDING",false,null,true,es,ps,false);
    }
    long activeTasks(){return taskRows.values().stream().filter(t->t.getDeletedAt()==null).count();}
    Map<String,UUID> pairs(){Map<String,UUID> result=new HashMap<>();assignmentRows.values().forEach(a->result.put(ProductionGroupStore.pair(a.getUser().getId(),a.getTask().getProcess().getId()),a.getId()));return result;}
    List<UUID> reconcile(UUID stage,List<UUID> es,Map<String,UUID> old,Set<UUID> owned){
        return ReflectionTestUtils.invokeMethod(service,"reconcileProcess",job,change(es,List.of(stage),30),stage,es,old,owned,"Chapter 1",null,null,"Pending",null);
    }
    @Test void threeEmployeesAndTwoProcessesCreateTwoTasksAndSixAssignments() {
        UUID id=ReflectionTestUtils.invokeMethod(service,"applyGroup",job,change(people,stages,30),Set.of());
        assertEquals(parent,id);assertEquals(2,activeTasks());assertEquals(6,assignmentRows.size());assertEquals(2,jobLinks.size());
        for(Task t:taskRows.values()) {
            assertEquals(t.getProcess().getName()+" - BM0752 - EPUB",t.getTaskTitle());
            assertEquals(30,t.getAssignedPages());assertEquals(30,jobLinks.get(t.getId()).getAssignedPages());
            assertEquals(3,employees.findByTaskId(t.getId()).size());
            assertEquals(Set.copyOf(people),new HashSet<>(employees.findByTaskId(t.getId()).stream().map(a->a.getUser().getId()).toList()));
        }
        verify(groups).save(eq(parent),eq(people),eq(stages),argThat(ids->ids.size()==6&&new HashSet<>(ids).size()==6));
    }
    @Test void eachCreatedProcessTaskUsesPdfAndSplitAsDescription() {
        var c=new ProductionWorkChange(null,people.get(0),stages.get(0),"Chapter 1",null,1,30,date,null,null,false,false,"row","PENDING",false,null,true,people,stages,false,"BM0752",false);
        ReflectionTestUtils.invokeMethod(service,"applyGroup",job,c,Set.of());
        assertEquals(2,activeTasks());
        taskRows.values().forEach(t->assertEquals("BM0752_Chapter 1",t.getDescription()));
    }
    @Test void generatedFileArticleIsTheDescriptionForEverySelectedProcess() {
        var c=new ProductionWorkChange(null,people.get(0),stages.get(0),"BDM-ch1",null,1,30,date,null,null,false,false,"row","PENDING",false,null,true,people,stages,false,"BDM_BM0752-ch1",false);
        ReflectionTestUtils.invokeMethod(service,"applyGroup",job,c,Set.of());
        assertEquals(2,activeTasks());
        taskRows.values().forEach(t->{
            assertEquals("BDM_BM0752-ch1",t.getDescription());
            assertEquals("BDM_BM0752-ch1",t.getChapterArticleBatch());
        });
        verify(groups).setTaskScope(parent,"BDM_BM0752-ch1");
    }
    @Test void existingGroupReconciliationPublishesTheCurrentFilename() {
        UUID stage=stages.get(0);
        List<UUID> first=reconcile(stage,people,Map.of(),Set.of());
        var c=new ProductionWorkChange(null,people.get(0),stage,"Chapter 1",null,1,30,date,null,null,false,false,"row","PENDING",false,null,true,people,List.of(stage),false,"BDM_newname",false);
        List<UUID> result=ReflectionTestUtils.invokeMethod(service,"reconcileProcess",job,c,stage,people,pairs(),Set.copyOf(first),"Chapter 1",null,null,"Pending",null);
        assertEquals(first,result);
        assertEquals(1,activeTasks());
        assertEquals("BDM_newname",assignmentRows.get(result.get(0)).getTask().getChapterArticleBatch());
    }
    @Test void singleSplitUsesOriginalTaskTitleAndJobLink() {
        UUID employee=people.get(0),stage=stages.get(0);
        var c=new ProductionWorkChange(null,employee,stage,"Chapter 1",null,1,30,date,null,null,false,false,"row","PENDING",false,null,true);
        UUID id=ReflectionTestUtils.invokeMethod(service,"apply",job,c);
        assertEquals(1,activeTasks()); assertEquals(1,assignmentRows.size());
        Task task=assignmentRows.get(id).getTask();
        assertEquals(task.getProcess().getName()+" - BM0752 - EPUB",task.getTaskTitle());
        assertEquals(30,jobLinks.get(task.getId()).getAssignedPages());
        assertEquals("Pending",assignmentRows.get(id).getStatus());
    }
    CreateTaskRequest originalRequest(List<UUID> es,List<UUID> ps) {
        CreateTaskRequest request=new CreateTaskRequest();
        request.setProjectId(job.getProject().getId());request.setProcessIds(ps);
        request.setAssignedDate(date);request.setAssignedPages(30);request.setAssignedPagesStr("1 - 30");
        request.setChapterArticleBatch("Chapter 1");request.setTotalPages(200);request.setStatus("PENDING");
        var link=new CreateTaskRequest.JobAssignment();link.setJobId(job.getId());link.setAssignedPages(30);
        request.setJobAssignments(List.of(link));
        request.setEmployeeAssignments(es.stream().map(id->{var a=new CreateTaskRequest.EmployeeAssignment();a.setUserId(id);a.setAssignedPages(30);return a;}).toList());
        return request;
    }
    @Test void newAllocationNotifiesOnlyNewRecipients() {
        UUID stage=stages.get(0);
        List<UUID> first=reconcile(stage,people.subList(0,2),Map.of(),Set.of());
        verify(notifications,times(2)).assigned(any(TaskEmployeeAssignment.class),eq("BM0752"));
        clearInvocations(notifications);
        reconcile(stage,people.subList(0,2),pairs(),Set.copyOf(first));
        verifyNoInteractions(notifications);
        reconcile(stage,people,pairs(),Set.copyOf(first));
        verify(notifications).assigned(argThat(a -> people.get(2).equals(a.getUser().getId())),eq("BM0752"));
    }
    @Test void originalAddTaskStillCreatesOneTaskPerProcess() {
        var responses=taskService.createTask(originalRequest(people,stages));
        assertEquals(2,responses.size());assertEquals(2,activeTasks());assertEquals(6,assignmentRows.size());
        verify(notifications,times(6)).assigned(any(TaskEmployeeAssignment.class),eq("BM0752"));
        responses.forEach(r->{assertEquals(3,r.getEmployees().size());assertEquals(1,r.getJobs().size());
            assertEquals(r.getProcessName()+" - BM0752 - EPUB",r.getTaskTitle());assertEquals(30,r.getAssignedPages());});
    }
    @Test void ordinaryTaskEditPreservesProductionGroupAssignmentIds() {
        UUID stage=stages.get(0);List<UUID> before=reconcile(stage,people,Map.of(),Set.of());
        Task task=assignmentRows.get(before.get(0)).getTask();
        when(tasks.lockActiveTask(task.getId())).thenReturn(Optional.of(task.getId()));
        when(employees.hasProductionGroupMembers(task.getId())).thenReturn(true);
        var request=originalRequest(people,List.of(stage));request.setTaskTitle(task.getTaskTitle());
        taskService.updateTask(task.getId(),request);
        verify(employees,never()).deleteByTaskId(task.getId());
        assertEquals(Set.copyOf(before),assignmentRows.keySet());
    }
    @Test void pendingBulkCreatedTaskCanReplaceAWithBAndCWithoutNewTask() {
        UUID stage=stages.get(0);
        List<UUID> before=reconcile(stage,List.of(people.get(0)),Map.of(),Set.of());
        Task task=assignmentRows.get(before.get(0)).getTask();
        UUID batch=UUID.randomUUID();task.setBulkTaskGroupId(batch);
        when(tasks.lockActiveTask(task.getId())).thenReturn(Optional.of(task.getId()));
        var request=originalRequest(people.subList(1,3),List.of(stage));request.setTaskTitle(task.getTaskTitle());
        taskService.updateTask(task.getId(),request);
        assertEquals(1,activeTasks());assertEquals(batch,task.getBulkTaskGroupId());
        assertEquals(Set.copyOf(people.subList(1,3)),new HashSet<>(employees.findByTaskId(task.getId()).stream().map(a->a.getUser().getId()).toList()));
        assertFalse(assignmentRows.containsKey(before.get(0)));
        verify(notifications).withdraw(people.get(0),task.getId());
    }
    @Test void timerHistoryBlocksOrdinaryEmployeeReplacement() {
        UUID stage=stages.get(0);
        List<UUID> before=reconcile(stage,List.of(people.get(0)),Map.of(),Set.of());
        Task task=assignmentRows.get(before.get(0)).getTask();
        when(tasks.lockActiveTask(task.getId())).thenReturn(Optional.of(task.getId()));
        when(logs.existsByTaskIdAndUserId(task.getId(),people.get(0))).thenReturn(true);
        var request=originalRequest(people.subList(1,3),List.of(stage));request.setTaskTitle(task.getTaskTitle());
        assertThrows(BadRequestException.class,()->taskService.updateTask(task.getId(),request));
        assertTrue(assignmentRows.containsKey(before.get(0)));assertEquals(1,activeTasks());
    }
    @Test void incompleteGroupCreatesNoTasks() {
        UUID id=ReflectionTestUtils.invokeMethod(service,"applyGroup",job,change(people,stages,null),Set.of());
        assertEquals(parent,id);assertEquals(0,activeTasks());assertTrue(assignmentRows.isEmpty());
        verify(groups).save(parent,people,stages,List.of());
    }
    @Test void reSavingSharedProcessRetainsTaskAndAssignmentIds() {
        UUID stage=stages.get(0);List<UUID> first=reconcile(stage,people,Map.of(),Set.of());
        UUID taskId=taskRows.keySet().iterator().next();
        assertEquals(first,reconcile(stage,people,pairs(),Set.copyOf(first)));
        assertEquals(1,activeTasks());assertEquals(Set.of(taskId),taskRows.keySet());assertEquals(3,assignmentRows.size());
    }
    @Test void legacyPendingTasksConsolidateWithoutChangingAssignmentIds() {
        UUID stage=stages.get(0);
        List<UUID> first=reconcile(stage,List.of(people.get(0)),Map.of(),Set.of());
        List<UUID> second=reconcile(stage,List.of(people.get(1)),Map.of(),Set.of());
        assertEquals(2,activeTasks());
        Set<UUID> before=Set.of(first.get(0),second.get(0));
        assertEquals(before,new HashSet<>(reconcile(stage,people.subList(0,2),pairs(),before)));
        assertEquals(1,activeTasks());assertEquals(2,assignmentRows.size());
        assertEquals(1,assignmentRows.values().stream().map(a->a.getTask().getId()).distinct().count());
    }
    @Test void unrelatedEmployeeOnSharedTaskIsNotMovedOrRewritten() {
        UUID stage=stages.get(0);List<UUID> first=reconcile(stage,people.subList(0,2),Map.of(),Set.of());
        TaskEmployeeAssignment outsider=assignmentRows.get(first.get(1));UUID outsideTask=outsider.getTask().getId();
        List<UUID> result=reconcile(stage,List.of(people.get(0),people.get(2)),pairs(),Set.of(first.get(0)));
        assertEquals(2,activeTasks());assertEquals(outsideTask,outsider.getTask().getId());
        assertEquals(1,employees.findByTaskId(outsideTask).size());assertEquals(first.get(0),result.get(0));
        assertNotEquals(outsideTask,assignmentRows.get(result.get(0)).getTask().getId());
    }
    @Test void existingWorkHistoryPreventsConsolidation() {
        UUID stage=stages.get(0);List<UUID> first=reconcile(stage,List.of(people.get(0)),Map.of(),Set.of());
        TaskEmployeeAssignment a=assignmentRows.get(first.get(0));a.setPagesCompleted(1);
        var c=new ProductionWorkChange(a.getId(),people.get(0),stage,"Chapter 1",null,1,30,date,null,null,false,false,"row","PENDING",false,null,true,people,List.of(stage),false);
        assertThrows(BadRequestException.class,()->ReflectionTestUtils.invokeMethod(service,"applyGroup",job,c,Set.of(a.getTask().getId())));
        assertEquals(1,activeTasks());assertEquals(1,a.getPagesCompleted());
    }
    @Test void completeSplitSaveStoresSelectionsWithoutCreatingTasks() {
        UUID id=ReflectionTestUtils.invokeMethod(service,"storeOnly",job,change(people,stages,30),null);
        assertEquals(parent,id);
        assertEquals(0,activeTasks()); assertTrue(assignmentRows.isEmpty());
        verify(groups).save(parent,people,stages,List.of());
    }
    @Test void explicitTaskCreationRequiresCompleteAllocation() {
        assertThrows(BadRequestException.class,()->ProductionAllocationService.requireTaskReady(job,change(people,stages,null)));
        assertDoesNotThrow(()->ProductionAllocationService.requireTaskReady(job,change(people,stages,30)));
    }
    @Test void alreadySentRecordDoesNotCreateTasksOnRepeatedButtonRequest() {
        UUID id=UUID.randomUUID();
        var live=com.arrowdatatech.adt_production_report.job.dto.ProductionWorkDetailResponse.builder()
                .assignmentId(id).taskId(UUID.randomUUID()).employeeId(people.get(0)).processId(stages.get(0)).build();
        when(jobService.getProductionWorkDetails(job.getId())).thenReturn(List.of(live));
        var result=service.createTasks(job.getId(),id);
        assertEquals(1,result.size()); assertTrue(result.get(0).isTaskCreated());
        assertEquals(0,activeTasks()); assertTrue(assignmentRows.isEmpty());
        verify(drafts,never()).save(any(),any(),any(),any(),any(),any(),any(),any());
    }
}
