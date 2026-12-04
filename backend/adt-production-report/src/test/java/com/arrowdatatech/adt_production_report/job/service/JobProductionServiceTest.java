package com.arrowdatatech.adt_production_report.job.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.arrowdatatech.adt_production_report.job.dto.JobResponse;
import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkDetailResponse;
import com.arrowdatatech.adt_production_report.process.entity.Process;
import com.arrowdatatech.adt_production_report.job.dto.UpdateProductionRequest;
import com.arrowdatatech.adt_production_report.job.entity.Job;
import com.arrowdatatech.adt_production_report.job.repository.JobRepository;
import com.arrowdatatech.adt_production_report.project.entity.Project;
import com.arrowdatatech.adt_production_report.task.entity.Task;
import com.arrowdatatech.adt_production_report.task.entity.TaskEmployeeAssignment;
import com.arrowdatatech.adt_production_report.task.entity.TaskJobAssignment;
import com.arrowdatatech.adt_production_report.task.repository.TaskJobAssignmentRepository;
import com.arrowdatatech.adt_production_report.task.repository.TaskRepository;
import com.arrowdatatech.adt_production_report.user.entity.EmployeeProfile;
import com.arrowdatatech.adt_production_report.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;

import java.time.LocalDate;
import java.util.*;

@ExtendWith(MockitoExtension.class)
class JobProductionServiceTest {

    @Mock
    private JobRepository jobRepository;

    @Mock
    private TaskJobAssignmentRepository taskJobAssignmentRepository;

    @Mock
    private TaskRepository taskRepository;

    @Mock
    private ProductionDraftStore productionDraftStore;

    @InjectMocks
    private JobService jobService;

    private Job testJob;
    private Project testProject;
    private UUID jobId;

    @BeforeEach
    void setUp() {
        jobId = UUID.randomUUID();
        testProject = Project.builder()
                .name("Test Publisher")
                .build();
        testProject.setId(UUID.randomUUID());

        testJob = Job.builder()
                .jobIdCode("JOB001")
                .titleName("Test Book Title")
                .project(testProject)
                .processStatus("PENDING")
                .qcStatus("PENDING")
                .build();
        testJob.setId(jobId);
    }

    @Test
    void testSearchProductionJobs_withCalculatedFields() {
        // Mock repository search response
        Page<Job> jobPage = new PageImpl<>(List.of(testJob));
        when(jobRepository.searchProductionJobs(eq(testProject.getId()), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(jobPage);
        when(taskRepository.findProcessNamesByProjectIds(anyList()))
                .thenReturn(new ArrayList<>());

        // Setup Task & Employee Assignments
        LocalDate taskDate1 = LocalDate.of(2026, 6, 1);
        LocalDate taskDate2 = LocalDate.of(2026, 6, 10);

        Task task1 = Task.builder()
                .process(Process.builder().name("OCR - Process").build())
                .assignedDate(taskDate1)
                .build();
        Task task2 = Task.builder()
                .process(Process.builder().name("EPUB - Tagging").build())
                .assignedDate(taskDate2)
                .build();

        EmployeeProfile profile1 = EmployeeProfile.builder().fullName("Alice Smith").build();
        User user1 = User.builder().userCode("EMP001").employeeProfile(profile1).build();
        TaskEmployeeAssignment tea1 = TaskEmployeeAssignment.builder().user(user1).build();
        task1.setEmployeeAssignments(Set.of(tea1));

        EmployeeProfile profile2 = EmployeeProfile.builder().fullName("Bob Jones").build();
        User user2 = User.builder().userCode("EMP002").employeeProfile(profile2).build();
        TaskEmployeeAssignment tea2 = TaskEmployeeAssignment.builder().user(user2).build();
        task2.setEmployeeAssignments(Set.of(tea2));

        TaskJobAssignment tja1 = TaskJobAssignment.builder()
                .job(testJob)
                .task(task1)
                .build();
        TaskJobAssignment tja2 = TaskJobAssignment.builder()
                .job(testJob)
                .task(task2)
                .build();

        when(taskJobAssignmentRepository.findAssignmentsByJobIds(List.of(jobId)))
                .thenReturn(List.of(tja1, tja2));

        // Execute service method
        Page<JobResponse> result = jobService.searchProductionJobs(
                testProject.getId(), null, null, null, null, null, null, null, null, 0, 10);

        // Assertions
        assertNotNull(result);
        assertEquals(1, result.getTotalElements());
        JobResponse response = result.getContent().get(0);
        assertEquals("JOB001", response.getJobIdCode());
        assertEquals("PENDING", response.getProcessStatus());

        // Verify employees collected correctly
        assertNotNull(response.getEmployees());
        assertEquals(2, response.getEmployees().size());
        assertTrue(response.getEmployees().contains("Alice Smith"));
        assertTrue(response.getEmployees().contains("Bob Jones"));
        assertEquals(List.of("Alice Smith"), response.getQcEmployees());

        // Verify earliest task date is mapped as productionStartDate
        assertEquals(taskDate1, response.getProductionStartDate());
    }

    @Test
    void summaryCombinesSavedSplitsAndTasksWithoutDuplicatesOrOtherBooks() {
        testJob.setEmployeeNames("ALICE SMITH, Manual Employee");
        testJob.setQcEmployeeNames("Manual QC");
        testJob.setPageCount(200);
        testJob.setXmlIsbn("book-isbn");
        testJob.setStartMonth(LocalDate.of(2026, 6, 1));
        when(jobRepository.searchProductionJobs(eq(testProject.getId()), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(testJob)));
        when(taskRepository.findProcessNamesByProjectIds(anyList())).thenReturn(List.of());
        User alice = User.builder().employeeProfile(EmployeeProfile.builder().fullName("Alice Smith").build()).build();
        Task task = Task.builder().process(Process.builder().name("XML - Tagging").build())
                .assignedDate(LocalDate.of(2026, 6, 3))
                .employeeAssignments(Set.of(TaskEmployeeAssignment.builder().user(alice).build())).build();
        when(taskJobAssignmentRepository.findAssignmentsByJobIds(List.of(jobId)))
                .thenReturn(List.of(TaskJobAssignment.builder().job(testJob).task(task).build()));
        when(productionDraftStore.listEmployeeSelections(List.of(jobId))).thenReturn(List.of(
                new ProductionDraftStore.EmployeeSelection(jobId, "Alice Smith", "OCR - Process"),
                new ProductionDraftStore.EmployeeSelection(jobId, "Bob Jones", null),
                new ProductionDraftStore.EmployeeSelection(jobId, "Bob Jones", "XML - Tagging"),
                new ProductionDraftStore.EmployeeSelection(jobId, "Carol", "VALID - Process"),
                new ProductionDraftStore.EmployeeSelection(jobId, "Carol", "EPUB - QC Process"),
                new ProductionDraftStore.EmployeeSelection(jobId, "", "QC"),
                new ProductionDraftStore.EmployeeSelection(UUID.randomUUID(), "Other Book Employee", "QC")));
        JobResponse result = jobService.searchProductionJobs(testProject.getId(), null, null, null,
                null, null, null, null, null, 0, 10).getContent().get(0);
        assertEquals(List.of("Alice Smith", "Bob Jones", "Carol", "Manual Employee"), result.getEmployees());
        assertEquals(List.of("Alice Smith", "Carol", "Manual QC"), result.getQcEmployees());
        assertEquals(200, result.getPageCount());
        assertEquals("book-isbn", result.getXmlIsbn());
        assertEquals("PENDING", result.getProcessStatus());
        assertEquals("PENDING", result.getQcStatus());
        assertEquals(LocalDate.of(2026, 6, 1), result.getStartMonth());
        assertEquals(LocalDate.of(2026, 6, 3), result.getProductionStartDate());
        verify(jobRepository, never()).save(any(Job.class));
    }

    @Test
    void summaryRecalculatesAfterRemovalRatherThanAppendingNames() {
        when(jobRepository.searchProductionJobs(eq(testProject.getId()), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(testJob)));
        when(taskRepository.findProcessNamesByProjectIds(anyList())).thenReturn(List.of());
        when(taskJobAssignmentRepository.findAssignmentsByJobIds(List.of(jobId))).thenReturn(List.of());
        when(productionDraftStore.listEmployeeSelections(List.of(jobId)))
                .thenReturn(List.of(new ProductionDraftStore.EmployeeSelection(jobId, "Alice", "QC"),
                        new ProductionDraftStore.EmployeeSelection(jobId, "Alice", "XML - Tagging")))
                .thenReturn(List.of(new ProductionDraftStore.EmployeeSelection(jobId, "Alice", "XML - Tagging")))
                .thenReturn(List.of());
        JobResponse first = jobService.searchProductionJobs(testProject.getId(), null, null, null,
                null, null, null, null, null, 0, 10).getContent().get(0);
        assertEquals(List.of("Alice"), first.getEmployees());
        assertEquals(List.of("Alice"), first.getQcEmployees());
        JobResponse second = jobService.searchProductionJobs(testProject.getId(), null, null, null,
                null, null, null, null, null, 0, 10).getContent().get(0);
        assertEquals(List.of("Alice"), second.getEmployees());
        assertTrue(second.getQcEmployees().isEmpty());
        JobResponse third = jobService.searchProductionJobs(testProject.getId(), null, null, null,
                null, null, null, null, null, 0, 10).getContent().get(0);
        assertTrue(third.getEmployees().isEmpty());
        assertTrue(third.getQcEmployees().isEmpty());
        assertNull(testJob.getEmployeeNames());
        assertNull(testJob.getQcEmployeeNames());
        verify(jobRepository, never()).save(any(Job.class));
    }

    @Test
    void workDetailsUseRecordedEmployeeAssignmentsAndTaskRanges() {
        when(jobRepository.findById(jobId)).thenReturn(Optional.of(testJob));
        Task task = Task.builder()
                .assignedDate(LocalDate.of(2026, 6, 1))
                .process(Process.builder().name("Conversion").build())
                .assignedPagesStr("1 - 100").chapterArticleBatch("1 - 3").build();
        task.setId(UUID.randomUUID());
        User alice = User.builder().userCode("EMP001")
                .employeeProfile(EmployeeProfile.builder().fullName("Alice Smith").build()).build();
        User bob = User.builder().userCode("EMP002").build();
        TaskEmployeeAssignment a = TaskEmployeeAssignment.builder().id(UUID.randomUUID())
                .user(alice).assignedPages(100).pagesCompleted(75).status("In Progress").productionIsbn("001-234567890").build();
        TaskEmployeeAssignment b = TaskEmployeeAssignment.builder().id(UUID.randomUUID())
                .user(bob).assignedPages(100).pagesCompleted(0).status("Pending").build();
        task.setEmployeeAssignments(Set.of(a, b));
        TaskJobAssignment link = TaskJobAssignment.builder().job(testJob).task(task).build();
        task.setJobAssignments(Set.of(link));
        when(taskJobAssignmentRepository.findAssignmentsByJobIds(List.of(jobId))).thenReturn(List.of(link));

        List<ProductionWorkDetailResponse> rows = jobService.getProductionWorkDetails(jobId);
        assertEquals(2, rows.size());
        ProductionWorkDetailResponse row = rows.get(0);
        assertEquals("Alice Smith", row.getEmployeeName());
        assertEquals("Conversion", row.getProcessName());
        assertEquals("1 - 100", row.getAssignedPagesStr());
        assertEquals("1 - 3", row.getChapterArticleBatch());
        assertEquals("001-234567890", row.getIsbn());
        assertNull(rows.get(1).getIsbn());
        assertEquals(100, row.getAssignedPages());
        assertEquals(75, row.getPagesCompleted());
        assertEquals("In Progress", row.getStatus());
        assertTrue(row.isSharedAssignment());
        assertFalse(row.isMultiJob());
        assertEquals("EMP002", rows.get(1).getEmployeeName());
        assertEquals(0, rows.get(1).getPagesCompleted());
        verify(jobRepository, never()).save(any(Job.class));
    }

    @Test
    void workDetailsMarkMultiJobTasksWithoutInventingPageSplits() {
        when(jobRepository.findById(jobId)).thenReturn(Optional.of(testJob));
        Task task = Task.builder().assignedPagesStr("All Pages").build();
        task.setId(UUID.randomUUID());
        TaskEmployeeAssignment employee = TaskEmployeeAssignment.builder().id(UUID.randomUUID())
                .user(User.builder().userCode("EMP001").build()).assignedPages(200)
                .pagesCompleted(125).status("In Progress").build();
        task.setEmployeeAssignments(Set.of(employee));
        TaskJobAssignment link = TaskJobAssignment.builder().task(task).job(testJob).build();
        TaskJobAssignment other = TaskJobAssignment.builder().task(task).job(Job.builder().build()).build();
        task.setJobAssignments(Set.of(link, other));
        when(taskJobAssignmentRepository.findAssignmentsByJobIds(List.of(jobId))).thenReturn(List.of(link));
        ProductionWorkDetailResponse row = jobService.getProductionWorkDetails(jobId).get(0);
        assertTrue(row.isMultiJob());
        assertFalse(row.isSharedAssignment());
        assertEquals(200, row.getAssignedPages());
        assertEquals(125, row.getPagesCompleted());
        assertEquals("All Pages", row.getAssignedPagesStr());
    }

    @Test
    void workDetailsForUnassignedJobAreEmpty() {
        when(jobRepository.findById(jobId)).thenReturn(Optional.of(testJob));
        when(taskJobAssignmentRepository.findAssignmentsByJobIds(List.of(jobId))).thenReturn(List.of());
        assertTrue(jobService.getProductionWorkDetails(jobId).isEmpty());
    }

    @Test
    void testUpdateProductionStatus() {
        when(jobRepository.findById(jobId)).thenReturn(Optional.of(testJob));
        when(jobRepository.save(any(Job.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(taskRepository.findProcessNamesByProjectId(any()))
                .thenReturn(new ArrayList<>());

        when(productionDraftStore.listEmployeeSelections(List.of(jobId))).thenReturn(List.of(
                new ProductionDraftStore.EmployeeSelection(jobId, "Draft Employee", "INDEX - Process")));
        UpdateProductionRequest request = new UpdateProductionRequest();
        request.setProcessStatus("FINISH");
        request.setQcStatus("WIP");
        LocalDate customEndDate = LocalDate.of(2026, 6, 15);
        request.setEndDate(customEndDate);
        LocalDate customStartMonth = LocalDate.of(2026, 6, 1);
        request.setStartMonth(customStartMonth);
        // Execute service method
        JobResponse response = jobService.updateProductionStatus(jobId, request);

        // Assertions
        assertNotNull(response);
        assertEquals("FINISH", response.getProcessStatus());
        assertEquals("WIP", response.getQcStatus());
        assertEquals(customEndDate, response.getEndDate());

        assertEquals(List.of("Draft Employee"), response.getEmployees());
        assertEquals(List.of("Draft Employee"), response.getQcEmployees());
        assertNull(testJob.getEmployeeNames());
        assertNull(testJob.getQcEmployeeNames());
        verify(jobRepository).save(testJob);
    }
}
