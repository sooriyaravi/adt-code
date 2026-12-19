package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkChange;
import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkDetailResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.util.List;
import java.util.Collections;
import java.util.UUID;
import com.arrowdatatech.adt_production_report.job.dto.ProductionSourceFile;

/** Incomplete allocations must never appear as executable employee tasks. */
@Repository
@RequiredArgsConstructor
public class ProductionDraftStore {
    private final JdbcTemplate jdbc;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    record SourceLink(UUID sourceFileId, boolean importedFile) {}

    // An old allocation remains editable, but an inactive configured suffix cannot be selected for a new split.
    boolean inactivePrefix(String code) {
        var active=jdbc.query("SELECT active AND NOT deleted FROM production_split_prefixes WHERE code=? FOR SHARE",(rs,i)->rs.getBoolean(1),code);
        return active.isEmpty() || !active.get(0);
    }
    boolean inactiveSuffix(String category,String code) {
        var active=jdbc.query("SELECT active FROM production_split_suffixes WHERE category=? AND code=? FOR SHARE",
            (rs,i)->rs.getBoolean(1),category,code);
        return !active.isEmpty() && !active.get(0);
    }


    List<ProductionSourceFile> sourceFiles(UUID jobId) {
        return jdbc.query("SELECT id,filename,page_count FROM production_source_files WHERE job_id=? ORDER BY registration_order",
                (rs,n)->new ProductionSourceFile(rs.getObject(1,UUID.class),rs.getString(2),rs.getObject(3,Integer.class)),jobId);
    }

    ProductionSourceFile registerSource(UUID jobId,String name,Integer pages) {
        var existing=jdbc.query("SELECT id,filename,page_count FROM production_source_files WHERE job_id=? AND LOWER(filename)=LOWER(?)",
                (rs,n)->new ProductionSourceFile(rs.getObject(1,UUID.class),rs.getString(2),rs.getObject(3,Integer.class)),jobId,name);
        if(!existing.isEmpty()) {
            var f=existing.get(0);
            if(pages!=null && f.pageCount()!=null && !pages.equals(f.pageCount()))
                throw new BadRequestException("Source file already registered with a different page count: "+name);
            if(pages!=null && f.pageCount()==null) {
                jdbc.update("UPDATE production_source_files SET page_count=? WHERE job_id=? AND id=?",pages,jobId,f.id());
                return new ProductionSourceFile(f.id(),f.filename(),pages);
            }
            return f;
        }
        UUID id=UUID.randomUUID();
        jdbc.update("INSERT INTO production_source_files(id,job_id,filename,page_count) VALUES (?,?,?,?)",id,jobId,name,pages);
        return new ProductionSourceFile(id,name,pages);
    }

    void deleteSource(UUID jobId,UUID sourceId) {
        if(jdbc.update("DELETE FROM production_source_files WHERE job_id=? AND id=?",jobId,sourceId)!=1)
            throw new BadRequestException("Source file no longer exists for this job.");
    }

    java.util.Map<UUID,SourceLink> sourceLinks(UUID jobId) {
        java.util.Map<UUID,SourceLink> result=new java.util.LinkedHashMap<>();
        jdbc.query("SELECT record_id,source_file_id,imported_file FROM production_work_source_links WHERE job_id=? ORDER BY row_order",
                (org.springframework.jdbc.core.RowCallbackHandler) rs->result.put(rs.getObject(1,UUID.class),new SourceLink(rs.getObject(2,UUID.class),rs.getBoolean(3))),jobId);
        return result;
    }

    void saveSourceLink(UUID jobId,UUID recordId,UUID sourceId,boolean imported) {
        jdbc.update("""
            INSERT INTO production_work_source_links(job_id,record_id,source_file_id,imported_file) VALUES (?,?,?,?)
            ON CONFLICT(job_id,record_id) DO UPDATE SET source_file_id=EXCLUDED.source_file_id,imported_file=EXCLUDED.imported_file
            """,jobId,recordId,sourceId,imported);
    }

    java.util.Map<UUID,Integer> displayOrder(UUID jobId) {
        var result=new java.util.HashMap<UUID,Integer>();
        jdbc.query("SELECT record_id, display_position FROM production_work_display_order WHERE job_id=?",
            (org.springframework.jdbc.core.RowCallbackHandler) rs -> result.put(rs.getObject(1,UUID.class),rs.getInt(2)),jobId);
        return result;
    }

    void replaceDisplayOrder(UUID jobId,List<UUID> records) {
        jdbc.update("DELETE FROM production_work_display_order WHERE job_id=?",jobId);
        var args=new java.util.ArrayList<Object[]>();
        for(int i=0;i<records.size();i++)args.add(new Object[]{jobId,records.get(i),i});
        if(!args.isEmpty())jdbc.batchUpdate("INSERT INTO production_work_display_order(job_id,record_id,display_position) VALUES (?,?,?)",args);
    }

    void removeDisplayOrder(UUID jobId,UUID recordId) {
        jdbc.update("DELETE FROM production_work_display_order WHERE job_id=? AND record_id=?",jobId,recordId);
    }

    void moveDisplayOrder(UUID jobId,UUID from,UUID to) {
        jdbc.update("UPDATE production_work_display_order SET record_id=? WHERE job_id=? AND record_id=?",to,jobId,from);
    }

    void deleteSourceLink(UUID jobId,UUID recordId) {
        jdbc.update("DELETE FROM production_work_source_links WHERE job_id=? AND record_id=?",jobId,recordId);
    }

    // Separate committed and staged timestamps so discarding pending task edits restores
    // the live row's previous metadata. All writes share the existing job transaction lock.
    record WorkTimes(java.time.OffsetDateTime assignedAt, java.time.OffsetDateTime completedAt) {}

    java.util.Map<UUID,WorkTimes> workTimes(UUID jobId, boolean pending) {
        var result = new java.util.HashMap<UUID,WorkTimes>();
        jdbc.query("SELECT record_id,assigned_at,completed_at FROM production_work_timestamps WHERE job_id=? AND pending=?",
            (org.springframework.jdbc.core.RowCallbackHandler) rs -> result.put(rs.getObject(1,UUID.class),
                new WorkTimes(rs.getObject(2,java.time.OffsetDateTime.class),rs.getObject(3,java.time.OffsetDateTime.class))),jobId,pending);
        return result;
    }

    WorkTimes pendingTimes(UUID jobId, UUID id) {
        return jdbc.query("SELECT assigned_at,completed_at FROM production_work_timestamps WHERE job_id=? AND record_id=? AND pending=TRUE",
            (rs,n)->new WorkTimes(rs.getObject(1,java.time.OffsetDateTime.class),rs.getObject(2,java.time.OffsetDateTime.class)),jobId,id)
            .stream().findFirst().orElse(null);
    }

    void saveWorkTimes(UUID jobId, UUID id, boolean pending, WorkTimes times) {
        jdbc.update("""
            INSERT INTO production_work_timestamps(job_id,record_id,pending,assigned_at,completed_at) VALUES (?,?,?,?,?)
            ON CONFLICT(job_id,record_id,pending) DO UPDATE SET assigned_at=EXCLUDED.assigned_at,completed_at=EXCLUDED.completed_at
            """,jobId,id,pending,times.assignedAt(),times.completedAt());
    }

    void deleteWorkTimes(UUID jobId, UUID id, boolean pending) {
        jdbc.update("DELETE FROM production_work_timestamps WHERE job_id=? AND record_id=? AND pending=?",jobId,id,pending);
    }

    record PendingChange(ProductionWorkChange change, com.fasterxml.jackson.databind.JsonNode baseline) {}

    com.fasterxml.jackson.databind.JsonNode snapshot(ProductionWorkDetailResponse row) {
        com.fasterxml.jackson.databind.node.ObjectNode snapshot = objectMapper.valueToTree(row);
        // PDF Name is Production-only metadata, not part of the task conflict baseline.
        snapshot.remove("pdfName");
        snapshot.remove("displayOrder");
        snapshot.remove("note"); // independent of task allocation and historical pending snapshots
        snapshot.remove("sourceFileId"); snapshot.remove("sourceFileName");
        snapshot.remove("sourcePageCount"); snapshot.remove("importedFile");
        snapshot.remove("taskUpdateProtected");
        snapshot.remove("pendingTaskStatusOnly");
        // Work Details timestamps are local metadata, not executable task conflict fields.
        snapshot.remove("assignedAt"); snapshot.remove("completedAt");
        snapshot.remove("workwiseStartedAt"); snapshot.remove("workwiseEndedAt"); snapshot.remove("processSeconds"); snapshot.remove("handoverProtected"); snapshot.remove("transferred"); snapshot.remove("transferredEmployeeIds");
        // Read-only editor lookup metadata must not invalidate previously saved baselines.
        snapshot.remove("linkedTasks");
        // Keep existing pending-task baselines compatible with rows predating page labels.
        if(row.getDraftStartPageLabel()==null)snapshot.remove("draftStartPageLabel");
        if(row.getDraftEndPageLabel()==null)snapshot.remove("draftEndPageLabel");
        return snapshot;
    }

    PendingChange pending(UUID jobId, UUID id) {
        return jdbc.query("SELECT payload, baseline FROM production_work_pending_changes WHERE job_id=? AND record_id=?", (rs,n) -> {
            try { return new PendingChange(objectMapper.readValue(rs.getString(1), ProductionWorkChange.class), objectMapper.readTree(rs.getString(2))); }
            catch (com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalStateException("Invalid saved task change", ex); }
        }, jobId,id).stream().findFirst().orElse(null);
    }

    void savePending(UUID jobId, UUID id, ProductionWorkChange change, com.fasterxml.jackson.databind.JsonNode baseline) {
        try {
            jdbc.update("""
                INSERT INTO production_work_pending_changes(job_id,record_id,payload,baseline)
                VALUES (?,?,CAST(? AS jsonb),CAST(? AS jsonb))
                ON CONFLICT(job_id,record_id) DO UPDATE SET payload=EXCLUDED.payload
                """,jobId,id,objectMapper.writeValueAsString(change),objectMapper.writeValueAsString(baseline));
        } catch(com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalStateException("Could not save pending task change",ex); }
    }

    void clearPending(UUID jobId, UUID id) {
        jdbc.update("DELETE FROM production_work_pending_changes WHERE job_id=? AND record_id=?",jobId,id);
        deleteWorkTimes(jobId,id,true);
    }
    private final com.arrowdatatech.adt_production_report.user.repository.UserRepository users;

    /** A saved selection may exist before it is ready to become an executable task. */
    record EmployeeSelection(UUID jobId, String employeeName, String processName) {}

    List<EmployeeSelection> listEmployeeSelections(List<UUID> jobIds) {
        if (jobIds.isEmpty()) return List.of();
        String placeholders = String.join(",", Collections.nCopies(jobIds.size(), "?"));
        // Materialized groups are represented by the live task assignments, not the saved
        // snapshot: a Tasks edit must never leave stale names in the Production summary.
        String sql = """
            WITH selections AS (
                SELECT d.job_id, e.employee_id, s.process_id
                FROM production_work_drafts d
                LEFT JOIN production_work_groups g ON g.id = d.id
                CROSS JOIN LATERAL unnest(CASE WHEN g.id IS NULL THEN ARRAY[d.employee_id]
                                               ELSE g.employee_ids END) AS e(employee_id)
                LEFT JOIN LATERAL unnest(CASE WHEN g.id IS NULL THEN ARRAY[d.process_id]
                                              ELSE g.process_ids END) AS s(process_id) ON TRUE
                WHERE g.id IS NULL OR NOT g.materialized
                UNION ALL
                SELECT pending.job_id, e.employee_id::uuid, s.process_id::uuid
                FROM production_work_pending_changes pending
                CROSS JOIN LATERAL jsonb_array_elements_text(pending.payload->'employeeIds') AS e(employee_id)
                LEFT JOIN LATERAL jsonb_array_elements_text(pending.payload->'processIds') AS s(process_id) ON TRUE
                WHERE EXISTS (SELECT 1 FROM production_work_drafts d WHERE d.id=pending.record_id AND d.job_id=pending.job_id)
                   OR EXISTS (SELECT 1 FROM task_employee_assignments a JOIN tasks t ON t.id=a.task_id
                       JOIN task_job_assignments j ON j.task_id=t.id WHERE a.id=pending.record_id AND j.job_id=pending.job_id AND t.deleted_at IS NULL)
            )
            SELECT DISTINCT d.job_id, COALESCE(NULLIF(BTRIM(ep.full_name), ''), u.user_code) AS employee_name,
                            p.name AS process_name
            FROM selections d
            JOIN users u ON u.id = d.employee_id
            LEFT JOIN employee_profiles ep ON ep.user_id = u.id
            LEFT JOIN processes p ON p.id = d.process_id
            WHERE d.job_id IN (%s)
            ORDER BY d.job_id, employee_name, process_name
            """.formatted(placeholders);
        return jdbc.query(sql, (rs,n) -> new EmployeeSelection(rs.getObject("job_id", UUID.class),
                rs.getString("employee_name"), rs.getString("process_name")), jobIds.toArray());
    }

    java.util.Map<UUID,String> pdfNames(UUID jobId) {
        java.util.Map<UUID,String> result = new java.util.HashMap<>();
        jdbc.query("""
            SELECT id, pdf_name, FALSE AS assignment_metadata FROM production_work_drafts WHERE job_id=? AND pdf_name IS NOT NULL
            UNION ALL
            SELECT DISTINCT a.id, CASE WHEN l.pdf_name_set THEN l.pdf_name ELSE a.production_pdf_name END, NOT COALESCE(l.pdf_name_set,FALSE) AS assignment_metadata
            FROM task_employee_assignments a
            JOIN task_job_assignments j ON j.task_id=a.task_id
            LEFT JOIN production_work_local_task_details l ON l.job_id=j.job_id
                AND l.task_id=a.task_id AND l.user_id=a.user_id
            WHERE j.job_id=?
            """, (org.springframework.jdbc.core.RowCallbackHandler) rs ->
                result.put(rs.getObject(1,UUID.class),rs.getBoolean(3)?ProductionGroupStore.visiblePdfName(rs.getString(2)):rs.getString(2)),jobId,jobId);
        return result;
    }

    String defaultPdfName(UUID jobId) {
        return jdbc.query("SELECT pdf_name FROM production_work_pdf_defaults WHERE job_id=?",
                (rs,n)->java.util.Optional.ofNullable(rs.getString(1)),jobId).stream()
                .findFirst().flatMap(value->value).orElse(null);
    }

    void saveDefaultPdfName(UUID jobId, String value) {
        jdbc.update("""
            INSERT INTO production_work_pdf_defaults(job_id,pdf_name) VALUES (?,?)
            ON CONFLICT(job_id) DO UPDATE SET pdf_name=EXCLUDED.pdf_name
            """,jobId,value);
    }

    void savePdfName(UUID jobId, UUID id, boolean draft, String value) {
        int count = draft ? jdbc.update("UPDATE production_work_drafts SET pdf_name=? WHERE job_id=? AND id=?",value,jobId,id)
            : jdbc.update("""
                INSERT INTO production_work_local_task_details(job_id,task_id,user_id,pdf_name_set,pdf_name)
                SELECT j.job_id,a.task_id,a.user_id,TRUE,? FROM task_employee_assignments a
                JOIN task_job_assignments j ON j.task_id=a.task_id WHERE a.id=? AND j.job_id=?
                ON CONFLICT(job_id,task_id,user_id) DO UPDATE SET pdf_name_set=TRUE,pdf_name=EXCLUDED.pdf_name
                """,value,id,jobId);
        if(count != 1) throw new BadRequestException("Work Details record no longer exists for this job.");
    }

    java.util.Set<UUID> hiddenAssignments(UUID jobId) {
        return new java.util.HashSet<>(jdbc.query("""
            SELECT a.id FROM task_employee_assignments a JOIN production_work_local_task_details l
              ON l.task_id=a.task_id AND l.user_id=a.user_id
            WHERE l.job_id=? AND l.hidden
            """,(rs,n)->rs.getObject(1,UUID.class),jobId));
    }

    void hideAssignment(UUID jobId, UUID assignmentId) {
        jdbc.update("""
            INSERT INTO production_work_local_task_details(job_id,task_id,user_id,hidden)
            SELECT j.job_id,a.task_id,a.user_id,TRUE FROM task_employee_assignments a
            JOIN task_job_assignments j ON j.task_id=a.task_id WHERE j.job_id=? AND a.id=?
            ON CONFLICT(job_id,task_id,user_id) DO UPDATE SET hidden=TRUE
            """,jobId,assignmentId);
    }

    // Draft/group IDs are stable; legacy task edits can recreate employee assignment IDs.
    static String noteKey(ProductionWorkDetailResponse row) {
        if (!row.isDraft() && row.getTaskId()!=null && row.getEmployeeId()!=null)
            return "task:"+row.getTaskId()+":"+row.getEmployeeId();
        return "record:"+row.getAssignmentId();
    }

    java.util.Map<String,com.arrowdatatech.adt_production_report.job.dto.ProductionWorkNote> workNotes(UUID jobId) {
        var notes = new java.util.HashMap<String,com.arrowdatatech.adt_production_report.job.dto.ProductionWorkNote>();
        jdbc.query("SELECT record_key,content,revision,updated_by,updated_at FROM production_work_notes WHERE job_id=?",
            rs -> { notes.put(rs.getString(1),new com.arrowdatatech.adt_production_report.job.dto.ProductionWorkNote(rs.getString(2),rs.getLong(3),rs.getString(4),rs.getObject(5,java.time.OffsetDateTime.class))); },jobId);
        return notes;
    }

    void saveWorkNote(UUID jobId,String key,com.arrowdatatech.adt_production_report.job.dto.ProductionWorkNote note) {
        jdbc.update("""
            INSERT INTO production_work_notes(job_id,record_key,content,revision,updated_by,updated_at) VALUES (?,?,?,?,?,?)
            ON CONFLICT (job_id,record_key) DO UPDATE SET content=EXCLUDED.content,revision=EXCLUDED.revision,
                updated_by=EXCLUDED.updated_by,updated_at=EXCLUDED.updated_at
            """,jobId,key,note.content(),note.revision(),note.updatedBy(),note.updatedAt());
    }
    void deleteWorkNote(UUID jobId,String key) {
        jdbc.update("DELETE FROM production_work_notes WHERE job_id=? AND record_key=?",jobId,key);
    }
    void moveWorkNote(UUID jobId,String oldKey,String newKey) {
        if(!oldKey.equals(newKey)) jdbc.update("""
            UPDATE production_work_notes SET record_key=? WHERE job_id=? AND record_key=?
              AND NOT EXISTS (SELECT 1 FROM production_work_notes WHERE job_id=? AND record_key=?)
            """,newKey,jobId,oldKey,jobId,newKey);
    }

    /** Check under the existing per-job transaction lock. A receipt exists only after commit. */
    boolean bulkOperationRecorded(UUID jobId,UUID operationId,UUID actor,String type,String digest) {
        if(operationId==null)return false;
        var receipts=jdbc.query("SELECT operation_type,request_digest,actor_id FROM production_bulk_operations WHERE job_id=? AND operation_id=?",
            (rs,n)->new BulkReceipt(rs.getString(1),rs.getString(2),rs.getObject(3,UUID.class)),jobId,operationId);
        if(receipts.isEmpty())return false;
        var receipt=receipts.get(0);
        if(!java.util.Objects.equals(receipt.actor(),actor)||!receipt.type().equals(type)||!receipt.digest().equals(digest))
            throw new BadRequestException("This operation ID has already been used for a different request.");
        return true;
    }
    private record BulkReceipt(String type,String digest,UUID actor) {}
    String bulkRequestDigest(Object request) {
        try {
            com.fasterxml.jackson.databind.JsonNode tree=objectMapper.valueToTree(request);
            // Field masks are sets, not ordered lists. Normalize before hashing.
            if(tree.isObject()&&tree.has("fields")&&tree.get("fields").isArray()) {
                var fields=new java.util.TreeSet<String>();tree.get("fields").forEach(n->fields.add(n.asText()));
                var array=objectMapper.createArrayNode();fields.forEach(array::add);
                ((com.fasterxml.jackson.databind.node.ObjectNode)tree).set("fields",array);
            }
            var digest=java.security.MessageDigest.getInstance("SHA-256").digest(objectMapper.writeValueAsBytes(tree));
            return java.util.HexFormat.of().formatHex(digest);
        }catch(Exception e){throw new BadRequestException("Unable to verify the bulk request.");}
    }
    void recordBulkOperation(UUID jobId,UUID operationId,UUID actor,String type,String digest) {
        if(operationId!=null) jdbc.update("INSERT INTO production_bulk_operations(job_id,operation_id,actor_id,operation_type,request_digest) VALUES (?,?,?,?,?)",jobId,operationId,actor,type,digest);
    }
    boolean bulkOperationCommitted(UUID jobId,UUID operationId,UUID actor) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM production_bulk_operations WHERE job_id=? AND operation_id=? AND actor_id=?)",Boolean.class,jobId,operationId,actor));
    }

    public void lockJob(UUID jobId) {
        // Serialize Production draft writers without locking the job row before a Workwise task lock.
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", (rs,n) -> 1, "production-work:" + jobId);
    }

    public void require(UUID jobId, UUID id) {
        if (id == null || jdbc.query("SELECT id FROM production_work_drafts WHERE job_id = ? AND id = ?", (rs,n)->rs.getObject(1, UUID.class), jobId,id).isEmpty())
            throw new BadRequestException("Draft no longer exists for this job. Reload the details.");
    }

    public UUID save(UUID jobId, UUID id, ProductionWorkChange c, String chapter, String isbn, String remarks, String status, UUID creatorId) {
        if (id == null) id = UUID.randomUUID();
        int count = jdbc.update("""
            INSERT INTO production_work_drafts(id,job_id,employee_id,process_id,chapter,isbn,start_page,end_page,start_page_label,end_page_label,assigned_date,due_date,remarks,status,task_creator_id)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            ON CONFLICT (id) DO UPDATE SET employee_id=EXCLUDED.employee_id,process_id=EXCLUDED.process_id,
            chapter=EXCLUDED.chapter,isbn=EXCLUDED.isbn,start_page=EXCLUDED.start_page,end_page=EXCLUDED.end_page,start_page_label=EXCLUDED.start_page_label,end_page_label=EXCLUDED.end_page_label,
            assigned_date=EXCLUDED.assigned_date,due_date=EXCLUDED.due_date,remarks=EXCLUDED.remarks,status=EXCLUDED.status,task_creator_id=EXCLUDED.task_creator_id
            WHERE production_work_drafts.job_id=EXCLUDED.job_id
            """, id,jobId,c.employeeId(),c.processId(),chapter,isbn,c.startPage(),c.endPage(),c.startPageLabel(),c.endPageLabel(),c.assignedDate(),c.dueDate(),remarks,status,creatorId);
        if (count != 1) throw new BadRequestException("Draft does not belong to this job.");
        return id;
    }

    void updateLinkedTaskSchedule(UUID jobId, UUID id, LocalDate assigned, LocalDate due, UUID creator) {
        if (jdbc.update("UPDATE production_work_drafts SET assigned_date=?, due_date=?, task_creator_id=? WHERE job_id=? AND id=?", assigned, due, creator, jobId, id)!=1)
            throw new BadRequestException("Work Details record no longer exists. Reload the details.");
    }

    void updateLinkedTaskAllocation(UUID jobId, UUID id, UUID employee, UUID process, int start, int end, String startLabel, String endLabel) {
        if (jdbc.update("UPDATE production_work_drafts SET employee_id=?, process_id=?, start_page=?, end_page=?, start_page_label=?, end_page_label=? WHERE job_id=? AND id=?", employee,process,start,end,startLabel,endLabel,jobId,id)!=1)
            throw new BadRequestException("Work Details record no longer exists. Reload the details.");
    }

    public UUID creatorId(UUID jobId, UUID id) {
        return jdbc.query("SELECT task_creator_id FROM production_work_drafts WHERE job_id=? AND id=?", (rs,n)->rs.getObject(1,UUID.class),jobId,id).stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
    }

    public void delete(UUID jobId, UUID id) {
        if (jdbc.update("DELETE FROM production_work_drafts WHERE job_id=? AND id=?",jobId,id)!=1)
            throw new BadRequestException("Draft no longer exists for this job.");
    }

    public List<ProductionWorkDetailResponse> list(UUID jobId) {
        return jdbc.query("""
            SELECT d.*,COALESCE(ep.full_name,u.user_code) AS creator_name
            FROM production_work_drafts d
            LEFT JOIN users u ON u.id=d.task_creator_id AND u.deleted_at IS NULL
            LEFT JOIN employee_profiles ep ON ep.user_id=u.id
            WHERE d.job_id=? ORDER BY d.created_at,d.id
            """, (rs,n) -> {
            Integer start = rs.getObject("start_page", Integer.class), end = rs.getObject("end_page", Integer.class);
            return ProductionWorkDetailResponse.builder().draft(true).assignmentId(rs.getObject("id",UUID.class))
                .employeeId(rs.getObject("employee_id",UUID.class)).processId(rs.getObject("process_id",UUID.class))
                .taskCreatorId(rs.getObject("task_creator_id",UUID.class))
                .taskCreatorName(rs.getString("creator_name"))
                .chapterArticleBatch(rs.getString("chapter")).isbn(rs.getString("isbn"))
                .draftStartPage(start).draftEndPage(end).draftStartPageLabel(rs.getString("start_page_label")).draftEndPageLabel(rs.getString("end_page_label")).assignedDate(rs.getObject("assigned_date",LocalDate.class))
                .dueDate(rs.getObject("due_date",LocalDate.class)).remarks(rs.getString("remarks"))
                .status(rs.getString("status")).pagesCompleted(0).build();
        },jobId);
    }
}
