package com.arrowdatatech.adt_production_report.job.service;

import com.arrowdatatech.adt_production_report.common.exception.BadRequestException;
import com.arrowdatatech.adt_production_report.job.dto.ProductionWorkDetailResponse;
import com.arrowdatatech.adt_production_report.user.repository.UserRepository;
import com.arrowdatatech.adt_production_report.process.repository.ProcessRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class ProductionGroupStore {
    private final JdbcTemplate jdbc;
    Map<String,String> prefixColors() {
        Map<String,String> result=new LinkedHashMap<>();
        jdbc.query("SELECT code,color FROM production_split_prefixes",(org.springframework.jdbc.core.RowCallbackHandler)r->result.put(r.getString(1),r.getString(2)));
        return result;
    }
    private final UserRepository users;
    private final ProcessRepository processes;
    record Group(UUID id,List<UUID> employees,List<UUID> processes,List<UUID> members,boolean materialized,String taskScope,boolean scopeConflict) {
        Group(UUID id,List<UUID> employees,List<UUID> processes,List<UUID> members,boolean materialized,String taskScope) {
            this(id,employees,processes,members,materialized,taskScope,false);
        }
        Group(UUID id,List<UUID> employees,List<UUID> processes,List<UUID> members,boolean materialized) {
            this(id,employees,processes,members,materialized,null);
        }
    }
    static List<UUID> parse(String value) {
        return value == null || value.isBlank() ? List.of() : Arrays.stream(value.split(",")).map(UUID::fromString).toList();
    }
    private static String encode(List<UUID> ids) {return ids.stream().map(UUID::toString).collect(Collectors.joining(","));}
    List<Group> list(UUID jobId) {
        var records=jdbc.query("""
            SELECT g.id,array_to_string(g.employee_ids,',') AS employees,array_to_string(g.process_ids,',') AS processes,g.materialized
            FROM production_work_groups g JOIN production_work_drafts d ON d.id=g.id WHERE d.job_id=?
            """,(rs,n)->new Group(rs.getObject("id",UUID.class),parse(rs.getString("employees")),parse(rs.getString("processes")),List.of(),rs.getBoolean("materialized")),jobId);
        if(records.isEmpty())return List.of();
        Map<UUID,List<ScopeMember>> members=new HashMap<>();
        jdbc.query("""
            SELECT m.group_id,m.assignment_id,a.production_pdf_name FROM production_work_group_members m
            JOIN task_employee_assignments a ON a.id=m.assignment_id
            JOIN production_work_drafts d ON d.id=m.group_id WHERE d.job_id=? ORDER BY m.assignment_id
            """,(org.springframework.jdbc.core.RowCallbackHandler)rs->members.computeIfAbsent(rs.getObject(1,UUID.class),k->new ArrayList<>()).add(new ScopeMember(rs.getObject(2,UUID.class),rs.getString(3))),jobId);
        return records.stream().map(g->withPublishedScope(g,members.getOrDefault(g.id(),List.of()))).toList();
    }
    Group require(UUID jobId, UUID id) {
        var records=jdbc.query("""
            SELECT g.id,array_to_string(g.employee_ids,',') AS employees,array_to_string(g.process_ids,',') AS processes,g.materialized
            FROM production_work_groups g JOIN production_work_drafts d ON d.id=g.id WHERE d.job_id=? AND g.id=?
            """,(rs,n)->new Group(rs.getObject("id",UUID.class),parse(rs.getString("employees")),parse(rs.getString("processes")),List.of(),rs.getBoolean("materialized")),jobId,id);
        if(records.isEmpty())throw new BadRequestException("Work group no longer exists. Reload the details.");
        var members=jdbc.query("""
            SELECT m.assignment_id,a.production_pdf_name FROM production_work_group_members m
            JOIN task_employee_assignments a ON a.id=m.assignment_id WHERE m.group_id=? ORDER BY m.assignment_id
            """,(rs,n)->new ScopeMember(rs.getObject(1,UUID.class),rs.getString(2)),id);
        return withPublishedScope(records.get(0),members);
    }
    record TaskLocation(UUID jobId,UUID recordId) {}
    List<TaskLocation> taskLocations(UUID taskId) {
        return jdbc.query("""
            SELECT DISTINCT d.job_id,g.id FROM production_work_group_members m
            JOIN task_employee_assignments a ON a.id=m.assignment_id
            JOIN production_work_groups g ON g.id=m.group_id
            JOIN production_work_drafts d ON d.id=g.id WHERE a.task_id=?
            """,(rs,n)->new TaskLocation(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class)),taskId);
    }
    boolean isGroup(UUID id) {return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM production_work_groups WHERE id=?)",Boolean.class,id));}
    boolean isMember(UUID id) {return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM production_work_group_members WHERE assignment_id=?)",Boolean.class,id));}
    void save(UUID id,List<UUID> employees,List<UUID> processes,List<UUID> members) {
        jdbc.update("""
            INSERT INTO production_work_groups(id,employee_ids,process_ids,materialized) VALUES (?,string_to_array(?,',')::uuid[],string_to_array(?,',')::uuid[],?)
            ON CONFLICT(id) DO UPDATE SET employee_ids=EXCLUDED.employee_ids,process_ids=EXCLUDED.process_ids,materialized=EXCLUDED.materialized
            """,id,encode(employees),encode(processes),!members.isEmpty());
        jdbc.update("DELETE FROM production_work_group_members WHERE group_id=?",id);
        for(UUID member:members) jdbc.update("INSERT INTO production_work_group_members(group_id,assignment_id) VALUES (?,?)",id,member);
    }
    void recordHandover(UUID jobId, UUID recordId, UUID taskId, UUID fromId, UUID toId,
                        UUID fromUser, UUID toUser, ProductionHandoverPages.Partition pages, String reason, UUID actor) {
        jdbc.update("""
            INSERT INTO production_task_handovers(task_id,job_id,record_id,from_assignment_id,to_assignment_id,
              from_user_id,to_user_id,original_assigned_pages,completed_pages,transferred_pages,remaining_range,reason,transferred_by)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,taskId,jobId,recordId,fromId,toId,fromUser,toUser,pages.original(),pages.completed(),pages.remaining(),pages.remainingRange(),reason,actor);
    }
    void recordRecheck(UUID jobId,UUID recordId,UUID taskId,UUID fromId,UUID toId,String reason,UUID actor) {
        jdbc.update("""
            INSERT INTO production_task_rechecks(job_id,record_id,task_id,from_assignment_id,to_assignment_id,reason,created_by)
            VALUES (?,?,?,?,?,?,?)
            """,jobId,recordId,taskId,fromId,toId,reason,actor);
    }
    Set<UUID> extraAssignments(UUID recordId) {
        return new HashSet<>(jdbc.query("""
            SELECT to_assignment_id FROM production_task_rechecks WHERE record_id=?
            UNION SELECT to_assignment_id FROM production_task_handovers WHERE record_id=?
            """,(rs,n)->rs.getObject(1,UUID.class),recordId,recordId));
    }
    boolean conflictWithHistory(ProductionWorkDetailResponse d,Group g,List<ProductionWorkDetailResponse> members) {
        if(!conflict(d,g,members))return false;
        if(g.processes().size()<2)return true;
        return conflict(d,g,members,extraAssignments(g.id()));
    }
    // V82 already provides a 255-character assignment filename metadata field.
    // Store a group-qualified publication snapshot there, independent of local draft renames.
    // Old plain filenames are not snapshots and retain the legacy split comparison.
    private static final String SCOPE_MARKER="@ADT_SCOPE:";
    record ScopeMember(UUID id,String metadata) {}
    static String scopePrefix(UUID id) {return SCOPE_MARKER+id+":";}
    static String visiblePdfName(String metadata) {
        if(metadata!=null && metadata.matches("(?s)^@ADT_SCOPE:[0-9a-f-]{36}:.*$"))
            return metadata.substring(SCOPE_MARKER.length()+37);
        return metadata;
    }
    static Group withPublishedScope(Group g,List<ScopeMember> members) {
        String prefix=scopePrefix(g.id());
        var scopes=members.stream().map(ScopeMember::metadata).filter(Objects::nonNull)
                .filter(s->s.startsWith(prefix)).map(s->s.substring(prefix.length())).toList();
        boolean inconsistent=!scopes.isEmpty() && (scopes.size()!=members.size() || new HashSet<>(scopes).size()!=1 || scopes.get(0).isBlank());
        return new Group(g.id(),g.employees(),g.processes(),members.stream().map(ScopeMember::id).toList(),g.materialized(),scopes.isEmpty()?null:scopes.get(0),inconsistent);
    }
    void setTaskScope(UUID id,String scope) {
        if(scope==null || scope.isBlank() || scope.length()>200) throw new BadRequestException("Invalid published task scope.");
        jdbc.update("""
            UPDATE task_employee_assignments a SET production_pdf_name=?
            FROM production_work_group_members m WHERE m.group_id=? AND m.assignment_id=a.id
            """,scopePrefix(id)+scope,id);
    }
    static Map<UUID,String> selectNames(List<UUID> ids,Map<UUID,String> names) {
        Map<UUID,String> result=new LinkedHashMap<>();
        for(UUID id:ids)if(names.containsKey(id))result.put(id,names.get(id));
        return result;
    }
    Map<UUID,String> employeeNames(List<UUID> ids) {
        if(ids.isEmpty())return new LinkedHashMap<>();
        Map<UUID,String> names=new HashMap<>();
        for(var u:users.findAllById(ids))names.put(u.getId(),u.getEmployeeProfile()!=null && u.getEmployeeProfile().getFullName()!=null ? u.getEmployeeProfile().getFullName() : u.getUserCode());
        return selectNames(ids,names);
    }
    Map<UUID,String> processNames(List<UUID> ids) {
        if(ids.isEmpty())return new LinkedHashMap<>();
        Map<UUID,String> names=new HashMap<>();
        for(var p:processes.findAllById(ids))names.put(p.getId(),p.getName());
        return selectNames(ids,names);
    }
    static String memberRange(ProductionWorkDetailResponse m) {
        String range=Objects.toString(m.getAssignedPagesStr(), "").trim();
        if("All Pages".equalsIgnoreCase(range)&&m.getAssignedPages()!=null)return "1-"+m.getAssignedPages();
        return range.replaceAll("\\s+", "").replace('–','-');
    }
    static String pair(UUID employee, UUID process) {return employee+":"+process;}
    static boolean conflict(ProductionWorkDetailResponse d,Group g,List<ProductionWorkDetailResponse> members) {
        return conflict(d,g,members,Set.of());
    }
    static boolean conflict(ProductionWorkDetailResponse d,Group g,List<ProductionWorkDetailResponse> members,Set<UUID> extra) {
        if(g.scopeConflict()||members.size()!=g.members().size())return true;
        if(members.isEmpty())return g.materialized();
        if(!g.materialized())return true;
        Set<String> expected=new HashSet<>();
        Set<UUID> ordinaryEmployees=extra.isEmpty()?new HashSet<>(g.employees()):members.stream().filter(m->!extra.contains(m.getAssignmentId())).map(ProductionWorkDetailResponse::getEmployeeId).collect(Collectors.toSet());
        if(!new HashSet<>(g.employees()).equals(members.stream().map(ProductionWorkDetailResponse::getEmployeeId).collect(Collectors.toSet())))return true;
        for(UUID e:ordinaryEmployees)for(UUID p:g.processes())expected.add(pair(e,p));
        for(var m:members)if(extra.contains(m.getAssignmentId())) {
            if(!g.processes().contains(m.getProcessId()))return true;
            expected.add(pair(m.getEmployeeId(),m.getProcessId()));
        }
        Set<String> actual=new HashSet<>();
        String range=Objects.toString(d.getDraftStartPageLabel(),Objects.toString(d.getDraftStartPage(),""))+"-"+Objects.toString(d.getDraftEndPageLabel(),Objects.toString(d.getDraftEndPage(),""));
        // Legacy groups stored the split as the task scope; new groups store the
        // last published filename, not the current (possibly locally edited) filename.
        String expectedScope=g.taskScope()==null?d.getChapterArticleBatch():g.taskScope();
        for(var m:members) {
            actual.add(pair(m.getEmployeeId(),m.getProcessId()));
            if(m.isMultiJob()||!Objects.equals(m.getChapterArticleBatch(),expectedScope)||!Objects.equals(m.getIsbn(),d.getIsbn())||!Objects.equals(m.getAssignedDate(),d.getAssignedDate())||!Objects.equals(m.getDueDate(),d.getDueDate())||!Objects.equals(m.getTaskCreatorId(),d.getTaskCreatorId())||!range.equals(memberRange(m)))return true;
        }
        return actual.size()!=members.size()||!expected.equals(actual);
    }
}
