package com.arrowdatatech.adt_production_report.workwise.repository;

import com.arrowdatatech.adt_production_report.workwise.entity.TimeLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TimeLogRepository extends JpaRepository<TimeLog, UUID> {

    @Query(value = "SELECT id FROM time_logs WHERE id=:id AND status IN ('Running','On Break') FOR UPDATE", nativeQuery = true)
    Optional<UUID> lockRunningLog(@Param("id") UUID id);

    boolean existsByTaskIdAndUserId(UUID taskId, UUID userId);

    // Batched equivalent of the per-assignment history existence check.
    // Deliberately includes all jobs and statuses, matching existsByTaskIdAndUserId.
    @Query("SELECT DISTINCT t.task.id, t.user.id FROM TimeLog t WHERE t.task.id IN :taskIds")
    List<Object[]> findWorkHistoryPairs(@Param("taskIds") java.util.Collection<UUID> taskIds);
    @Query("SELECT COALESCE(SUM(t.workingSeconds),0) FROM TimeLog t WHERE t.task.id=:taskId AND t.user.id=:userId AND t.endTime IS NOT NULL AND t.status NOT IN ('Running','On Break')")
    Long sumClosedWorkingSeconds(@Param("taskId") UUID taskId,@Param("userId") UUID userId);

    // Read-only projection for Production; no timer or assignment mutations.
    @Query("""
            SELECT t.task.id, t.user.id, t.startTime, t.endTime, t.markTaskCompleted, t.status, t.workingSeconds
            FROM TimeLog t LEFT JOIN t.job j
            WHERE t.task.id IN :taskIds AND (j.id IS NULL OR j.id = :jobId)
            """)
    List<Object[]> findProductionSessionTimes(@Param("taskIds") java.util.Collection<UUID> taskIds,
                                              @Param("jobId") UUID jobId);

    boolean existsByTaskIdAndUserIdAndStatusIn(UUID taskId, UUID userId, List<String> statuses);

    Optional<TimeLog> findByUserIdAndStatus(UUID userId, String status);

    boolean existsByUserIdAndStatus(UUID userId, String status);

    @Query("""
            SELECT t FROM TimeLog t
            LEFT JOIN t.project p
            LEFT JOIN t.process pr
            WHERE t.user.id = :userId
            AND (:clientId IS NULL OR (p IS NOT NULL AND p.client.id = :clientId))
            AND (:projectId IS NULL OR p.id = :projectId)
            AND (:workflowId IS NULL OR (p IS NOT NULL AND p.workflow.id = :workflowId))
            AND (:processId IS NULL OR pr.id = :processId)
            AND (:status IS NULL OR t.status = :status)
            AND (CAST(:startDate AS date) IS NULL OR t.logDate >= :startDate)
            AND (CAST(:endDate AS date) IS NULL OR t.logDate <= :endDate)
            ORDER BY t.startTime DESC
            """)
    Page<TimeLog> searchTimeLogs(
            @Param("userId")     UUID userId,
            @Param("clientId")   UUID clientId,
            @Param("projectId")  UUID projectId,
            @Param("workflowId") UUID workflowId,
            @Param("processId")  UUID processId,
            @Param("status")     String status,
            @Param("startDate")  LocalDate startDate,
            @Param("endDate")    LocalDate endDate,
            Pageable pageable
    );

    @Query("""
            SELECT t FROM TimeLog t
            LEFT JOIN t.project p
            LEFT JOIN t.process pr
            WHERE (:userId IS NULL OR t.user.id = :userId)
            AND (:projectId IS NULL OR p.id = :projectId)
            AND (:processId IS NULL OR pr.id = :processId)
            AND (:status IS NULL OR t.status = :status)
            AND (CAST(:startDate AS date) IS NULL OR t.logDate >= :startDate)
            AND (CAST(:endDate AS date) IS NULL OR t.logDate <= :endDate)
            ORDER BY t.startTime DESC
            """)
    List<TimeLog> searchAdminTimeLogs(
            @Param("userId")    UUID userId,
            @Param("projectId") UUID projectId,
            @Param("processId") UUID processId,
            @Param("status")    String status,
            @Param("startDate") LocalDate startDate,
            @Param("endDate")   LocalDate endDate
    );

    @Query("""
            SELECT t FROM TimeLog t
            LEFT JOIN FETCH t.project
            WHERE t.user.id = :userId
            AND t.logDate >= :startDate
            AND t.logDate <= :endDate
            ORDER BY t.logDate ASC
            """)
    List<TimeLog> findByUserIdAndLogDateBetween(
            @Param("userId")    UUID userId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate")   LocalDate endDate
    );

    @Query("SELECT COALESCE(SUM(t.workingSeconds), 0) FROM TimeLog t")
    long sumTotalWorkingSeconds();

    @Query("SELECT COUNT(t) FROM TimeLog t WHERE t.logDate = :date AND t.status = 'FINISH'")
    long countTasksCompletedOnDate(@Param("date") LocalDate date);

    @Query("""
            SELECT CASE WHEN COUNT(t) > 0 THEN true ELSE false END FROM TimeLog t
            WHERE t.user.id = :userId
            AND t.logDate = :date
            AND (t.task IS NOT NULL OR t.devTask IS NOT NULL)
            """)
    boolean hasStartedTaskOnDate(@Param("userId") UUID userId, @Param("date") LocalDate date);
}