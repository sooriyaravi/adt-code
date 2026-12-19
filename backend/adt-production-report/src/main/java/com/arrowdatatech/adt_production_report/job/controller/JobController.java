package com.arrowdatatech.adt_production_report.job.controller;

import com.arrowdatatech.adt_production_report.common.audit.dto.PagedResponse;
import com.arrowdatatech.adt_production_report.common.response.ApiResponse;
import com.arrowdatatech.adt_production_report.job.dto.*;
import com.arrowdatatech.adt_production_report.job.service.JobService;
import com.arrowdatatech.adt_production_report.job.service.ProductionAllocationService;
import com.arrowdatatech.adt_production_report.job.service.ProductionValidationService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/jobs")
@RequiredArgsConstructor
public class JobController {

        private final JobService jobService;
        private final com.arrowdatatech.adt_production_report.job.service.WorkDetailsAccess workDetailsAccess;
        private final com.arrowdatatech.adt_production_report.job.service.ProductionAllocationService productionAllocationService;
        private final ProductionValidationService validation;

        @GetMapping("/{id}/production/work-details/{recordId}/note")
        @PreAuthorize("@workDetailsAccess.canView()")
        public ResponseEntity<ApiResponse<ProductionWorkNote>> getWorkNote(@PathVariable UUID id,@PathVariable UUID recordId) {
                return ResponseEntity.ok(ApiResponse.success("Note retrieved",productionAllocationService.getNote(id,recordId)));
        }

        @PutMapping("/{id}/production/work-details/{recordId}/note")
        @PreAuthorize("@workDetailsAccess.canManage()")
        public ResponseEntity<ApiResponse<ProductionWorkNote>> saveWorkNote(@PathVariable UUID id,@PathVariable UUID recordId,@RequestBody ProductionWorkNote.Change change) {
                return ResponseEntity.ok(ApiResponse.success("Note saved",productionAllocationService.saveNote(id,recordId,change)));
        }

        @GetMapping("/{id}/production/work-details/source-files")
        @PreAuthorize("@workDetailsAccess.canView()")
        public ResponseEntity<ApiResponse<List<com.arrowdatatech.adt_production_report.job.dto.ProductionSourceFile>>> getProductionSourceFiles(@PathVariable UUID id) {
                return ResponseEntity.ok(ApiResponse.success("Source files retrieved",productionAllocationService.getSourceFiles(id)));
        }

        @PostMapping("/{id}/production/work-details/source-files")
        @PreAuthorize("@workDetailsAccess.canManage()")
        public ResponseEntity<ApiResponse<List<com.arrowdatatech.adt_production_report.job.dto.ProductionSourceFile>>> registerProductionSourceFiles(@PathVariable UUID id,@RequestBody List<com.arrowdatatech.adt_production_report.job.dto.ProductionSourceFile> files) {
                return ResponseEntity.ok(ApiResponse.success("Source files registered",productionAllocationService.registerSourceFiles(id,files)));
        }

        @PostMapping("/{id}/production/work-details/source-files/delete")
        @PreAuthorize("@workDetailsAccess.canManage()")
        public ResponseEntity<ApiResponse<List<ProductionWorkDetailResponse>>> deleteProductionSourceFiles(@PathVariable UUID id,@RequestBody List<UUID> sourceIds) {
                return ResponseEntity.ok(ApiResponse.success("Source files removed",productionAllocationService.deleteSourceFiles(id,sourceIds)));
        }

        @PutMapping("/{id}/production/work-details")
        @PreAuthorize("@workDetailsAccess.canManage()")
        public ResponseEntity<ApiResponse<List<ProductionWorkDetailResponse>>> saveProductionWorkDetails(
                        @PathVariable UUID id, @RequestBody List<ProductionWorkChange> changes) {
                return ResponseEntity.ok(ApiResponse.success("Production allocations saved",
                                productionAllocationService.save(id, changes)));
        }

        @PutMapping("/{id}/production/work-details/display-order")
        @PreAuthorize("@workDetailsAccess.canManage()")
        public ResponseEntity<ApiResponse<List<ProductionWorkDetailResponse>>> saveProductionDisplayOrder(
                        @PathVariable UUID id,@RequestBody List<UUID> orderedIds) {
                return ResponseEntity.ok(ApiResponse.success("Work Details order saved",productionAllocationService.saveDisplayOrder(id,orderedIds)));
        }

        @PostMapping("/{id}/production/work-details/{recordId}/create-task")
        @PreAuthorize("@workDetailsAccess.canManage()")
        public ResponseEntity<ApiResponse<List<ProductionWorkDetailResponse>>> createProductionTasks(
                        @PathVariable UUID id, @PathVariable UUID recordId, @RequestBody(required = false) ProductionWorkChange allocation) {
                return ResponseEntity.ok(ApiResponse.success("Production tasks sent", allocation == null ? productionAllocationService.createTasks(id, recordId) : productionAllocationService.createTasksWithAllocation(id, recordId, allocation)));
        }

        @PostMapping("/{id}/production/work-details/bulk-create-task")
        @PreAuthorize("@workDetailsAccess.canManage()")
        public ResponseEntity<ApiResponse<List<ProductionWorkDetailResponse>>> bulkCreateProductionTasks(
                        @PathVariable UUID id, @RequestBody List<ProductionWorkChange> allocations,@RequestParam(required=false) UUID operationId) {
                return ResponseEntity.ok(ApiResponse.success("Bulk tasks created",productionAllocationService.bulkCreateTasks(id,allocations,operationId)));
        }

        @PostMapping("/{id}/production/work-details/bulk-edit-context")
        @PreAuthorize("@workDetailsAccess.canManage() and (hasAnyRole('Admin','Manager','Team Leader') or hasAuthority('tasks.update'))")
        public ResponseEntity<ApiResponse<List<com.arrowdatatech.adt_production_report.task.dto.TaskResponse>>> bulkEditContext(
                        @PathVariable UUID id,@RequestBody List<ProductionBulkTaskEdit.RecordSelection> records) {
                return ResponseEntity.ok(ApiResponse.success("Task edit context",productionAllocationService.bulkEditContext(id,records)));
        }

        @PutMapping("/{id}/production/work-details/bulk-task-edit")
        @PreAuthorize("@workDetailsAccess.canManage() and (hasAnyRole('Admin','Manager','Team Leader') or hasAuthority('tasks.update'))")
        public ResponseEntity<ApiResponse<List<ProductionWorkDetailResponse>>> bulkEditProductionTasks(
                        @PathVariable UUID id, @RequestBody ProductionBulkTaskEdit edit,@RequestParam(required=false) UUID operationId) {
                return ResponseEntity.ok(ApiResponse.success("Linked tasks updated",productionAllocationService.bulkEditLinkedTasks(id,edit,operationId)));
        }

        @GetMapping("/{id}/production/work-details/bulk-operations/{operationId}")
        @PreAuthorize("@workDetailsAccess.canManage()")
        public ResponseEntity<ApiResponse<java.util.Map<String,String>>> bulkOperationStatus(@PathVariable UUID id,@PathVariable UUID operationId) {
                return ResponseEntity.ok(ApiResponse.success("Bulk operation status",productionAllocationService.bulkOperationStatus(id,operationId)));
        }

        @PutMapping("/{id}/production/work-details/{recordId}/tasks/{taskId}")
        @PreAuthorize("@workDetailsAccess.canManage() and (hasAnyRole('Admin','Manager','Team Leader') or hasAuthority('tasks.update'))")
        public ResponseEntity<ApiResponse<List<ProductionWorkDetailResponse>>> updateLinkedProductionTask(
                        @PathVariable UUID id, @PathVariable UUID recordId, @PathVariable UUID taskId,
                        @RequestBody ProductionLinkedTaskEdit edit) {
                return ResponseEntity.ok(ApiResponse.success("Linked task updated",productionAllocationService.updateLinkedTask(id,recordId,taskId,edit)));
        }

        @PostMapping("/{id}/production/work-details/{recordId}/tasks/{taskId}/handover")
        @PreAuthorize("@workDetailsAccess.canManage() and (hasAnyRole('Admin','Manager','Team Leader') or hasAuthority('tasks.update'))")
        public ResponseEntity<ApiResponse<List<ProductionWorkDetailResponse>>> reassignProductionTask(
                        @PathVariable UUID id,@PathVariable UUID recordId,@PathVariable UUID taskId,
                        @RequestBody ProductionAllocationService.Handover request) {
                return ResponseEntity.ok(ApiResponse.success("Task reassigned",productionAllocationService.reassign(id,recordId,taskId,request)));
        }

        @DeleteMapping("/{id}/production/work-details/{recordId}/pending")
        @PreAuthorize("@workDetailsAccess.canManage()")
        public ResponseEntity<ApiResponse<List<ProductionWorkDetailResponse>>> discardPendingProductionTasks(
                        @PathVariable UUID id, @PathVariable UUID recordId) {
                return ResponseEntity.ok(ApiResponse.success("Pending task changes discarded", productionAllocationService.discardPending(id, recordId)));
        }

        // GET /jobs/search - Filtered search
        // Used by: BooksJobs admin table
        @GetMapping("/search")
        @PreAuthorize("hasAnyRole('Admin','Manager','Team Leader')")
        public ResponseEntity<ApiResponse<PagedResponse<JobResponse>>> searchJobs(
                        @RequestParam(required = false) UUID projectId,
                        @RequestParam(required = false) UUID clientId,
                        @RequestParam(required = false) UUID workflowId,
                        @RequestParam(required = false) String jobIdCode,
                        @RequestParam(required = false) String xmlIsbn,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startMonthFrom,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startMonthTo,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate uploadDateFrom,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate uploadDateTo,
                        @RequestParam(required = false) List<String> status,
                        @RequestParam(required = false) List<String> billingStatus,
                        @RequestParam(required = false) List<String> complexity,
                        @RequestParam(required = false) List<String> fileStatus,
                        @RequestParam(defaultValue = "0") int page,
                        @RequestParam(defaultValue = "50") int size) {

                Page<JobResponse> result = jobService.searchJobs(
                                projectId, clientId, workflowId, jobIdCode, xmlIsbn,
                                startMonthFrom, startMonthTo, uploadDateFrom, uploadDateTo,
                                status, billingStatus, complexity, fileStatus,
                                page, size);

                PagedResponse<JobResponse> response = PagedResponse
                                .<JobResponse>builder()
                                .content(result.getContent())
                                .pageNumber(result.getNumber())
                                .pageSize(result.getSize())
                                .totalElements(result.getTotalElements())
                                .totalPages(result.getTotalPages())
                                .last(result.isLast())
                                .build();

                return ResponseEntity.ok(
                                ApiResponse.success("Jobs retrieved", response));
        }

        // GET /jobs/{id}
        @GetMapping("/{id}")
        @PreAuthorize("hasAnyRole('Admin','Manager','Team Leader')")
        public ResponseEntity<ApiResponse<JobResponse>> getById(
                        @PathVariable UUID id) {
                JobResponse job = jobService.getJobById(id);
                return ResponseEntity.ok(ApiResponse.success("Job retrieved", job));
        }

        // GET /jobs/by-project/{projectId}
        // Used by: Invoice line item population
        @GetMapping("/by-project/{projectId}")
        public ResponseEntity<ApiResponse<List<JobResponse>>> getByProject(
                        @PathVariable UUID projectId) {
                List<JobResponse> jobs = jobService.getJobsByProject(projectId);
                return ResponseEntity.ok(ApiResponse.success("Jobs retrieved", jobs));
        }

        // POST /jobs - Create single job
        @PostMapping
        @PreAuthorize("hasAnyRole('Admin','Manager','Team Leader')")
        public ResponseEntity<ApiResponse<JobResponse>> createJob(
                        @RequestBody CreateJobRequest request) {
                JobResponse created = jobService.createJob(request);
                return ResponseEntity
                                .status(HttpStatus.CREATED)
                                .body(ApiResponse.success("Job created", created));
        }

        // PUT /jobs/{id} - Update job
        @PutMapping("/{id}")
        @PreAuthorize("hasAnyRole('Admin','Manager','Team Leader')")
        public ResponseEntity<ApiResponse<JobResponse>> updateJob(
                        @PathVariable UUID id,
                        @RequestBody CreateJobRequest request) {
                JobResponse updated = jobService.updateJob(id, request);
                return ResponseEntity.ok(
                                ApiResponse.success("Job updated", updated));
        }

        // DELETE /jobs/{id} - Hard delete (confirmed by frontend)
        @DeleteMapping("/{id}")
        @PreAuthorize("hasAnyRole('Admin','Manager','Team Leader')")
        public ResponseEntity<ApiResponse<Void>> deleteJob(
                        @PathVariable UUID id) {
                jobService.deleteJob(id);
                return ResponseEntity.ok(
                                ApiResponse.success("Job deleted", null));
        }

        // DELETE /jobs/bulk-delete - Bulk delete selected jobs
        @DeleteMapping("/bulk-delete")
        @PreAuthorize("hasAnyRole('Admin','Manager','Team Leader')")
        public ResponseEntity<ApiResponse<Integer>> bulkDelete(
                        @RequestBody BulkDeleteRequest request) {
                int deleted = jobService.bulkDelete(request.getIds());
                return ResponseEntity.ok(
                                ApiResponse.success("Bulk delete complete: " + deleted + " jobs deleted", deleted));
        }

        // POST /jobs/bulk-import - Bulk import from pasted data
        @PostMapping("/bulk-import")
        @PreAuthorize("hasAnyRole('Admin','Manager','Team Leader')")
        public ResponseEntity<ApiResponse<BulkImportResponse>> bulkImport(
                        @RequestBody BulkImportRequest request) {
                BulkImportResponse result = jobService.bulkImport(request);
                return ResponseEntity.ok(
                                ApiResponse.success("Bulk import complete", result));
        }

        // PUT /jobs/bulk-update - Bulk update selected jobs' fields
        @PutMapping("/bulk-update")
        @PreAuthorize("hasAnyRole('Admin','Manager','Team Leader')")
        public ResponseEntity<ApiResponse<Integer>> bulkUpdate(
                        @RequestBody BulkUpdateRequest request) {
                int updated = jobService.bulkUpdate(request);
                return ResponseEntity.ok(
                                ApiResponse.success("Bulk update complete: " + updated + " jobs updated", updated));
        }

        // POST /jobs/field-mapping/{projectId} - Save field mapping
        // Replaces localStorage in frontend
        @PostMapping("/field-mapping/{projectId}")
        @PreAuthorize("hasAnyRole('Admin','Manager','Team Leader')")
        public ResponseEntity<ApiResponse<Void>> saveFieldMapping(
                        @PathVariable UUID projectId,
                        @RequestBody FieldMappingRequest request) {
                jobService.saveFieldMapping(projectId, request.getFieldOrder());
                return ResponseEntity.ok(
                                ApiResponse.success("Field mapping saved", null));
        }

        // GET /jobs/field-mapping/{projectId} - Load field mapping
        @GetMapping("/field-mapping/{projectId}")
        @PreAuthorize("hasAnyRole('Admin','Manager','Team Leader')")
        public ResponseEntity<ApiResponse<List<String>>> getFieldMapping(
                        @PathVariable UUID projectId) {
                List<String> mapping = jobService.getFieldMapping(projectId);
                return ResponseEntity.ok(
                                ApiResponse.success("Field mapping retrieved", mapping));
        }

        // POST /jobs/batch/{batchId}/rollback - Rollback import
        @PostMapping("/batch/{batchId}/rollback")
        @PreAuthorize("hasRole('Admin')")
        public ResponseEntity<ApiResponse<Void>> rollbackBatch(
                        @PathVariable UUID batchId) {
                jobService.rollbackBatch(batchId);
                return ResponseEntity.ok(
                                ApiResponse.success("Batch rolled back", null));
        }

        // GET /jobs/production/search
        @GetMapping("/production/search")
        @PreAuthorize("hasAnyRole('Admin','Manager','Team Leader') or @workDetailsAccess.canView()")
        public ResponseEntity<ApiResponse<PagedResponse<JobResponse>>> searchProductionJobs(
                        @RequestParam(required = false) UUID projectId,
                        @RequestParam(required = false) UUID clientId,
                        @RequestParam(required = false) UUID workflowId,
                        @RequestParam(required = false) String jobIdCode,
                        @RequestParam(required = false) List<String> complexity,
                        @RequestParam(required = false) List<String> processStatus,
                        @RequestParam(required = false) List<String> qcStatus,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                        @RequestParam(defaultValue = "0") int page,
                        @RequestParam(defaultValue = "50") int size) {

                Page<JobResponse> result = jobService.searchProductionJobs(
                                projectId, clientId, workflowId, jobIdCode, complexity,
                                processStatus, qcStatus, startDate, endDate, page, size);

                PagedResponse<JobResponse> response = PagedResponse
                                .<JobResponse>builder()
                                .content(result.getContent())
                                .pageNumber(result.getNumber())
                                .pageSize(result.getSize())
                                .totalElements(result.getTotalElements())
                                .totalPages(result.getTotalPages())
                                .last(result.isLast())
                                .build();

                return ResponseEntity.ok(
                                ApiResponse.success("Production jobs retrieved", response));
        }

        @GetMapping("/{id}/production/work-details/pdf-default")
        @PreAuthorize("@workDetailsAccess.canView()")
        public ResponseEntity<ApiResponse<java.util.Map<String,String>>> getProductionPdfDefault(@PathVariable UUID id) {
                return ResponseEntity.ok(ApiResponse.success("Production PDF default retrieved",
                                java.util.Map.of("pdfName",productionAllocationService.getDefaultPdfName(id))));
        }

        // GET /jobs/{id}/production/work-details
        @GetMapping("/{id}/production/work-details")
        @PreAuthorize("@workDetailsAccess.canView()")
        public ResponseEntity<ApiResponse<List<ProductionWorkDetailResponse>>> getProductionWorkDetails(
                        @PathVariable UUID id) {
                return ResponseEntity.ok(ApiResponse.success("Production work details retrieved",
                                productionAllocationService.getWorkDetails(id)));
        }

        @GetMapping("/{id}/production/work-details/progress")
        @PreAuthorize("@workDetailsAccess.canView()")
        public ResponseEntity<ApiResponse<List<ProductionAllocationService.WorkProgress>>> getProductionWorkProgress(@PathVariable UUID id) {
                return ResponseEntity.ok(ApiResponse.success("Production work progress retrieved",productionAllocationService.getWorkProgress(id)));
        }

        @GetMapping("/production/work-details/access")
        @PreAuthorize("@workDetailsAccess.canView()")
        public ResponseEntity<ApiResponse<java.util.Map<String,Boolean>>> getWorkDetailsAccess() {
                return ResponseEntity.ok(ApiResponse.success("Work Details access retrieved",
                        java.util.Map.of("canManage",workDetailsAccess.canManage())));
        }

        @PutMapping("/{id}/production/work-details/file-status")
        @PreAuthorize("@workDetailsAccess.canManage()")
        public ResponseEntity<ApiResponse<JobResponse>> updateWorkDetailsFileStatus(
                        @PathVariable UUID id, @RequestBody java.util.Map<String,String> input) {
                return ResponseEntity.ok(ApiResponse.success("File Status saved",
                        jobService.updateWorkDetailsFileStatus(id,input.get("qcStatus"))));
        }

        @GetMapping("/{id}/production/validation-checklist")
        @PreAuthorize("@workDetailsAccess.canView()")
        public ResponseEntity<ApiResponse<com.arrowdatatech.adt_production_report.job.service.ProductionValidationService.View>> getValidation(@PathVariable UUID id) {
                return ResponseEntity.ok(ApiResponse.success("Checklist retrieved",validation.view(id)));
        }

        @PutMapping("/{id}/production/validation-checklist")
        @PreAuthorize("@workDetailsAccess.canView()")
        public ResponseEntity<ApiResponse<com.arrowdatatech.adt_production_report.job.service.ProductionValidationService.View>> saveValidation(@PathVariable UUID id,@RequestBody com.arrowdatatech.adt_production_report.job.service.ProductionValidationService.Change change) {
                return ResponseEntity.ok(ApiResponse.success("Checklist saved",validation.save(id,change)));
        }

        @PutMapping("/{id}/production/qc-final-status")
        @PreAuthorize("@workDetailsAccess.canView()")
        public ResponseEntity<ApiResponse<JobResponse>> updateQcFinal(@PathVariable UUID id,@RequestBody com.arrowdatatech.adt_production_report.job.service.ProductionValidationService.StatusChange change) {
                if(!validation.canChangeStatus(id,change.status())) throw new org.springframework.security.access.AccessDeniedException("QC status access required.");
                return ResponseEntity.ok(ApiResponse.success("QC/Final Status saved",jobService.updateWorkDetailsFileStatus(id,change.status(),change.confirmed())));
        }

        // PUT /jobs/{id}/production
        @PutMapping("/{id}/production")
        @PreAuthorize("hasAnyRole('Admin','Manager','Team Leader')")
        public ResponseEntity<ApiResponse<JobResponse>> updateProductionStatus(
                        @PathVariable UUID id,
                        @RequestBody UpdateProductionRequest request) {
                JobResponse updated = jobService.updateProductionStatus(id, request);
                return ResponseEntity.ok(
                                ApiResponse.success("Job production status updated", updated));
        }
}
