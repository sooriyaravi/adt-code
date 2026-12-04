package com.arrowdatatech.adt_production_report.task.repository;

import com.arrowdatatech.adt_production_report.task.entity.Task;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Repository
public interface TaskRepository extends JpaRepository<Task, UUID> {

    // Serialize allocation edits with Workwise task start.
    @Query(value = "SELECT id FROM tasks WHERE id = :id AND deleted_at IS NULL FOR UPDATE", nativeQuery = true)
    java.util.Optional<UUID> lockActiveTask(@Param("id") UUID id);

    // ─────────────────────────────────────────────────────────────
    // Admin search — all tasks, all filters
    // ─────────────────────────────────────────────────────────────
    @Query("""
            SELECT DISTINCT t FROM Task t
            LEFT JOIN FETCH t.project p
            LEFT JOIN FETCH p.client c
            LEFT JOIN FETCH p.workflow w
            LEFT JOIN FETCH t.process proc
            WHERE (:projectId IS NULL OR p.id = :projectId)
            AND   (:clientId IS NULL OR c.id = :clientId)
            AND   (:workflowId IS NULL OR w.id = :workflowId)
            AND   (:processId IS NULL OR proc.id = :processId)
            AND   (:status    IS NULL OR t.status = :status)
            AND   (CAST(:fromDate AS date) IS NULL OR t.assignedDate >= :fromDate)
            AND   (:search IS NULL OR :search = ''
                   OR LOWER(t.taskTitle) LIKE LOWER(CONCAT('%',:search,'%')))
            AND   (:userId IS NULL OR EXISTS (
                      SELECT tea FROM TaskEmployeeAssignment tea
                      WHERE tea.task = t AND tea.user.id = :userId))
            ORDER BY t.assignedDate DESC, t.createdAt DESC
            """)
    Page<Task> searchTasks(
            @Param("projectId")  UUID projectId,
            @Param("clientId")   UUID clientId,
            @Param("workflowId") UUID workflowId,
            @Param("processId")  UUID processId,
            @Param("userId")     UUID userId,
            @Param("status")     String status,
            @Param("search")     String search,
            @Param("fromDate")   LocalDate fromDate,
            Pageable pageable
    );

    // ─────────────────────────────────────────────────────────────
    // Employee: ACTIVE (not completed) tasks assigned to THIS user.
    // BUG FIX: tea.status DB constraint = ('Pending','In Progress','Completed')
    //          — 'FINISH' never appears there, so we filter only 'Completed'.
    //          Task.status IS checked for both 'FINISH' and 'Completed'
    //          because WorkwiseService writes 'FINISH' to tasks.status.
    // Priority = earliest tea.createdAt (first assigned = do first).
    // ─────────────────────────────────────────────────────────────
    @Query("""
            SELECT t FROM Task t
            WHERE t.id IN (
                SELECT tea.task.id FROM TaskEmployeeAssignment tea
                WHERE tea.user.id = :userId
                AND   tea.status != 'Completed'
            )
            AND t.status NOT IN ('FINISH', 'Completed')
            ORDER BY (
                SELECT MIN(tea2.createdAt)
                FROM TaskEmployeeAssignment tea2
                WHERE tea2.task.id = t.id
                AND   tea2.user.id = :userId
            ) ASC
            """)
    List<Task> findByAssignedUserId(@Param("userId") UUID userId);

    // ─────────────────────────────────────────────────────────────
    // Employee: ALL tasks assigned to this user (including completed).
    // Used by getMyTaskOptions so completed tasks appear in dropdown.
    // ─────────────────────────────────────────────────────────────
    @Query("""
            SELECT t FROM Task t
            WHERE t.id IN (
                SELECT tea.task.id FROM TaskEmployeeAssignment tea
                WHERE tea.user.id = :userId
            )
            ORDER BY (
                SELECT MAX(tea2.updatedAt)
                FROM TaskEmployeeAssignment tea2
                WHERE tea2.task.id = t.id
                AND   tea2.user.id = :userId
            ) DESC
            """)
    List<Task> findAllByAssignedUserId(@Param("userId") UUID userId);

    // ─────────────────────────────────────────────────────────────
    // First incomplete task for this user — used for nextTask banner.
    // ─────────────────────────────────────────────────────────────
    @Query("""
            SELECT t FROM Task t
            WHERE t.id IN (
                SELECT tea.task.id FROM TaskEmployeeAssignment tea
                WHERE tea.user.id = :userId
                AND   tea.status != 'Completed'
            )
            AND t.status NOT IN ('FINISH', 'Completed')
            ORDER BY (
                SELECT MIN(tea2.createdAt)
                FROM TaskEmployeeAssignment tea2
                WHERE tea2.task.id = t.id
                AND   tea2.user.id = :userId
            ) ASC
            """)
    List<Task> findNextTaskForUser(
            @Param("userId") UUID userId,
            Pageable pageable
    );

    @Query("SELECT COUNT(t) FROM Task t")
    long countTotalTasks();

    @Query("SELECT DISTINCT t.process.name FROM Task t WHERE t.project.id = :projectId AND t.process IS NOT NULL")
    List<String> findProcessNamesByProjectId(@Param("projectId") UUID projectId);

    @Query("""
           SELECT DISTINCT t.project.id, t.process.name
           FROM Task t
           WHERE t.project.id IN :projectIds
           AND t.process IS NOT NULL
           """)
    List<Object[]> findProcessNamesByProjectIds(@Param("projectIds") List<UUID> projectIds);

    @Query("SELECT DISTINCT t.serverPath FROM Task t WHERE t.serverPath IS NOT NULL AND t.serverPath != ''")
    List<String> findAllServerPaths();

    /**
     * Returns pairs of [jobId, taskTitle] for all TaskJobAssignments
     * belonging to tasks of the given project. Used to populate
     * taskName in the Page Output Registry.
     */
    @Query("""
           SELECT tja.job.id, t.taskTitle
           FROM TaskJobAssignment tja
           JOIN tja.task t
           WHERE t.project.id = :projectId
           AND t.taskTitle IS NOT NULL
           AND tja.job IS NOT NULL
           """)
    List<Object[]> findJobIdToTaskTitleByProjectId(@Param("projectId") UUID projectId);
}
