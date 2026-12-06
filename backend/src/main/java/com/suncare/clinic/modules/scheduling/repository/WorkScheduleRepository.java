package com.suncare.clinic.modules.scheduling.repository;

import com.suncare.clinic.modules.scheduling.dto.WorkAssignmentResponse;
import com.suncare.clinic.modules.scheduling.dto.WorkAssignmentCreateRequest;
import com.suncare.clinic.modules.scheduling.dto.ScheduleOptionsResponse;
import com.suncare.clinic.modules.scheduling.dto.WorkScheduleResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Repository
public class WorkScheduleRepository {
    private final JdbcTemplate jdbc;

    public WorkScheduleRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // One clinic: serialize schedule mutations before taking schedule/resource rows.
    // This avoids cross-draft deadlocks while publication rechecks all overlapping schedules.
    // JDBC starts SQL transactions lazily; Spring still owns the final commit/rollback.
    public void lockMutation() {
        Integer result=jdbc.queryForObject("""
                DECLARE @result int;
                IF @@TRANCOUNT=0 BEGIN TRANSACTION;
                EXEC @result=sys.sp_getapplock @Resource=?,
                    @LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=10000;
                SELECT @result;
                """,Integer.class,"suncare:work-schedule-mutation");
        if(result==null || result<0) throw new com.suncare.clinic.common.exception.ApiException(
                org.springframework.http.HttpStatus.CONFLICT,"SCHEDULE_BUSY","Lịch đang được cập nhật. Hãy tải lại và thử lại.");
    }

    public List<WorkScheduleResponse> listForHead(long staffId) {
        return jdbc.query("""
                SELECT ws.id, ws.department_id, d.name AS department_name, ws.period_start, ws.period_end,
                       ws.status, ws.version, CONVERT(varchar(23), ws.created_at, 126) + 'Z' AS created_at,
                       (SELECT COUNT(*) FROM dbo.WorkAssignment wa WHERE wa.schedule_id = ws.id AND wa.status='ACTIVE') AS assignment_count
                FROM dbo.WorkSchedule ws
                JOIN dbo.Department d ON d.id = ws.department_id
                WHERE EXISTS (
                    SELECT 1 FROM dbo.DepartmentHeadAssignment h
                    WHERE h.staff_id = ? AND h.department_id = ws.department_id
                      AND h.valid_from <= SYSUTCDATETIME()
                      AND (h.valid_to IS NULL OR h.valid_to > SYSUTCDATETIME())
                )
                ORDER BY ws.period_start DESC, ws.id DESC
                """, (rs, rowNum) -> schedule(rs), staffId);
    }

    public ScheduleIdentity lockSchedule(long scheduleId) {
        List<ScheduleIdentity> rows = jdbc.query("""
                SELECT ws.id, ws.department_id, ws.period_start, ws.period_end, ws.status
                FROM dbo.WorkSchedule ws WITH (UPDLOCK, HOLDLOCK)
                WHERE ws.id = ?
                """, (rs, rowNum) -> new ScheduleIdentity(rs.getLong("id"), rs.getLong("department_id"),
                rs.getDate("period_start").toLocalDate(), rs.getDate("period_end").toLocalDate(), rs.getString("status")), scheduleId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public Map<String, Object> pageForHead(long staff, Long department, String status, LocalDate from, LocalDate to, int page, int size) {
        String where = """
                FROM dbo.WorkSchedule w JOIN dbo.Department d ON d.id=w.department_id
                WHERE EXISTS (SELECT 1 FROM dbo.DepartmentHeadAssignment h WHERE h.staff_id=?
                  AND h.department_id=w.department_id AND h.valid_from<=SYSUTCDATETIME()
                  AND (h.valid_to IS NULL OR h.valid_to>SYSUTCDATETIME()))
                  AND (? IS NULL OR w.department_id=?) AND (? IS NULL OR w.status=?)
                  AND (? IS NULL OR w.period_end>=?) AND (? IS NULL OR w.period_start<=?)
                """;
        Object[] filters = {staff, department, department, status, status, from, from, to, to};
        Long total = jdbc.queryForObject("SELECT COUNT_BIG(*) " + where, Long.class, filters);
        var args = new java.util.ArrayList<Object>(java.util.Arrays.asList(filters));
        args.add(page * size); args.add(size);
        var items = jdbc.query("""
                SELECT w.id,w.department_id,d.name department_name,w.period_start,w.period_end,w.status,w.version,
                  CONVERT(varchar(23),w.created_at,126)+'Z' created_at,
                  (SELECT COUNT(*) FROM dbo.WorkAssignment a WHERE a.schedule_id=w.id AND a.status='ACTIVE') assignment_count
                """ + where + " ORDER BY w.period_start DESC,w.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (rs, n) -> schedule(rs), args.toArray());
        return Map.of("items", items, "totalElements", total, "page", page, "size", size);
    }

    public List<Map<String, Object>> availability(long schedule, long department, LocalDate from, LocalDate to) {
        return jdbc.queryForList("""
                SELECT a.staff_id staffId,
                  CASE WHEN w.department_id=? THEN a.id END assignmentId,
                  CASE WHEN w.department_id=? THEN a.schedule_id END scheduleId,
                  CASE WHEN w.department_id=? THEN a.room_id END roomId,
                  CASE WHEN w.department_id=? THEN r.code ELSE N'Bận ở khoa khác' END resourceCode,
                  CONVERT(varchar(23),a.starts_at,126)+'Z' startsAt,
                  CONVERT(varchar(23),a.ends_at,126)+'Z' endsAt
                FROM dbo.WorkAssignment a JOIN dbo.WorkSchedule w ON w.id=a.schedule_id
                LEFT JOIN dbo.Room r ON r.id=a.room_id
                WHERE a.status='ACTIVE' AND (w.status='PUBLISHED' OR w.id=?)
                  AND a.starts_at<DATEADD(hour,17,CAST(? AS datetime2))
                  AND a.ends_at>DATEADD(hour,-7,CAST(? AS datetime2))
                  AND (w.department_id=? OR EXISTS (SELECT 1 FROM dbo.StaffDepartment sd
                    WHERE sd.staff_id=a.staff_id AND sd.department_id=?
                      AND sd.valid_from<DATEADD(hour,17,CAST(? AS datetime2))
                      AND (sd.valid_to IS NULL OR sd.valid_to>DATEADD(hour,-7,CAST(? AS datetime2)))))
                ORDER BY a.starts_at,a.id
                """, department,department,department,department,schedule,to,from,department,department,to,from);
    }

    public boolean headCoversPeriod(long staffId, long departmentId, LocalDate start, LocalDate end) {
        LocalDateTime startUtc = start.atStartOfDay().minusHours(7);
        LocalDateTime endUtc = end.plusDays(1).atStartOfDay().minusHours(7);
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.DepartmentHeadAssignment WITH (UPDLOCK, HOLDLOCK)
                WHERE staff_id = ? AND department_id = ? AND valid_from <= ?
                  AND (valid_to IS NULL OR valid_to >= ?)
                """, Integer.class, staffId, departmentId, startUtc, endUtc);
        return count != null && count > 0;
    }

    public boolean schedulableDepartment(long departmentId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Department WHERE id = ? AND is_active = 1 AND department_type IN ('CLINICAL','LAB')", Integer.class, departmentId);
        return count != null && count > 0;
    }

    public String departmentType(long departmentId) {
        return jdbc.query("SELECT department_type FROM dbo.Department WHERE id=? AND is_active=1",
                (rs,n)->rs.getString(1),departmentId).stream().findFirst().orElse("");
    }

    public boolean labRoomSupportsService(long roomId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RoomService rs WITH (HOLDLOCK)
                JOIN dbo.Service s WITH (HOLDLOCK) ON s.id=rs.service_id
                WHERE rs.room_id=? AND rs.is_active=1 AND s.is_active=1 AND s.service_type='CLS'
                """,Integer.class,roomId)>0;
    }

    public List<ScheduleOptionsResponse.DepartmentOption> headDepartments(long staffId) {
        return jdbc.query("""
                SELECT d.id, d.code, d.name, d.department_type,
                       CONVERT(varchar(23), h.valid_from, 126) AS valid_from,
                       CONVERT(varchar(23), h.valid_to, 126) AS valid_to
                FROM dbo.DepartmentHeadAssignment h
                JOIN dbo.Department d ON d.id = h.department_id
                WHERE h.staff_id = ? AND h.valid_from <= SYSUTCDATETIME()
                  AND (h.valid_to IS NULL OR h.valid_to > SYSUTCDATETIME())
                  AND d.is_active = 1 AND d.department_type IN ('CLINICAL','LAB')
                ORDER BY d.name
                """, (rs, rowNum) -> new ScheduleOptionsResponse.DepartmentOption(rs.getLong("id"), rs.getString("code"),
                rs.getString("name"), rs.getString("valid_from"), rs.getString("valid_to"), rs.getString("department_type")), staffId);
    }

    public HeadTerm currentHeadTerm(long staffId, long departmentId) {
        List<HeadTerm> terms = jdbc.query("""
                SELECT CONVERT(varchar(23), valid_from, 126) AS valid_from,
                       CONVERT(varchar(23), valid_to, 126) AS valid_to
                FROM dbo.DepartmentHeadAssignment
                WHERE staff_id = ? AND department_id = ? AND valid_from <= SYSUTCDATETIME()
                  AND (valid_to IS NULL OR valid_to > SYSUTCDATETIME())
                ORDER BY valid_from DESC
                """, (rs, rowNum) -> new HeadTerm(rs.getString("valid_from"), rs.getString("valid_to")), staffId, departmentId);
        return terms.isEmpty() ? null : terms.getFirst();
    }

    public boolean currentHeadOf(long staffId, long departmentId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.DepartmentHeadAssignment
                WHERE staff_id = ? AND department_id = ? AND valid_from <= SYSUTCDATETIME()
                  AND (valid_to IS NULL OR valid_to > SYSUTCDATETIME())
                """, Integer.class, staffId, departmentId);
        return count != null && count > 0;
    }

    public List<ScheduleOptionsResponse.StaffOption> staffOptions(long departmentId,LocalDate start,LocalDate end) {
        Map<Long, StaffOptionBuilder> staff = new LinkedHashMap<>();
        jdbc.query("""
                SELECT s.id, s.code, s.full_name, r.code AS role_code,
                       sp.id AS specialty_id, sp.code AS specialty_code, sp.name AS specialty_name
                FROM dbo.Staff s
                LEFT JOIN dbo.[Account] a ON a.staff_id = s.id AND a.status = 'ACTIVE'
                LEFT JOIN dbo.AccountRole ar ON ar.account_id = a.id
                LEFT JOIN dbo.[Role] r ON r.id = ar.role_id AND r.account_type = a.account_type
                LEFT JOIN dbo.StaffSpecialty ss ON ss.staff_id = s.id AND ss.is_active = 1
                LEFT JOIN dbo.Specialty sp ON sp.id = ss.specialty_id AND sp.is_active = 1
                WHERE s.is_active = 1 AND EXISTS (
                    SELECT 1 FROM dbo.StaffDepartment sd
                    WHERE sd.staff_id = s.id AND sd.department_id = ?
                      AND sd.valid_from < ?
                      AND (sd.valid_to IS NULL OR sd.valid_to > ?)
                )
                ORDER BY s.code, r.code, sp.code
                """, rs -> {
            long id = rs.getLong("id");
            StaffOptionBuilder person = staff.computeIfAbsent(id, ignored -> new StaffOptionBuilder(
                    id, rsString(rs, "code"), rsString(rs, "full_name")));
            String role = rsString(rs, "role_code");
            if (role != null) person.roles.add(role);
            long specialtyId = rs.getLong("specialty_id");
            if (!rs.wasNull()) {
                person.specialties.putIfAbsent(specialtyId, new ScheduleOptionsResponse.SpecialtyOption(
                        specialtyId, rsString(rs, "specialty_code"), rsString(rs, "specialty_name")));
            }
        }, departmentId,end.plusDays(1).atStartOfDay().minusHours(7),start.atStartOfDay().minusHours(7));
        return staff.values().stream().map(person -> new ScheduleOptionsResponse.StaffOption(
                person.id, person.code, person.name, List.copyOf(person.roles),
                List.copyOf(person.specialties.values()),membershipPeriods(person.id,departmentId))).toList();
    }

    private List<ScheduleOptionsResponse.MembershipPeriod> membershipPeriods(long staff,long department) {
        return jdbc.query("SELECT valid_from,valid_to FROM dbo.StaffDepartment WHERE staff_id=? AND department_id=? ORDER BY valid_from",(rs,n)->new ScheduleOptionsResponse.MembershipPeriod(rs.getTimestamp(1).toLocalDateTime()+"Z",rs.getTimestamp(2)==null?null:rs.getTimestamp(2).toLocalDateTime()+"Z"),staff,department);
    }

    public List<ScheduleOptionsResponse.RoomOption> roomOptions(long departmentId) {
        return jdbc.query("""
                SELECT id, code, name, room_type,max_concurrent_staff FROM dbo.Room
                WHERE department_id = ? AND room_type IN ('CONSULTATION', 'LAB') AND is_active = 1
                  AND (room_type<>'LAB' OR EXISTS (SELECT 1 FROM dbo.RoomService rs JOIN dbo.Service s ON s.id=rs.service_id
                    WHERE rs.room_id=dbo.Room.id AND rs.is_active=1 AND s.is_active=1 AND s.service_type='CLS'))
                ORDER BY room_type, code
                """, (rs, rowNum) -> new ScheduleOptionsResponse.RoomOption(rs.getLong("id"), rs.getString("code"),
                rs.getString("name"), rs.getString("room_type"),rs.getObject("max_concurrent_staff",Integer.class)), departmentId);
    }

    public List<ScheduleOptionsResponse.SpecialtyOption> specialtyOptions(long departmentId) {
        return jdbc.query("""
                SELECT s.id, s.code, s.name FROM dbo.DepartmentSpecialty ds
                JOIN dbo.Specialty s ON s.id = ds.specialty_id
                WHERE ds.department_id = ? AND ds.is_active = 1 AND s.is_active = 1
                ORDER BY s.name
                """, (rs, rowNum) -> new ScheduleOptionsResponse.SpecialtyOption(rs.getLong("id"), rs.getString("code"), rs.getString("name")), departmentId);
    }

    public List<ScheduleOptionsResponse.ShiftOption> activeShiftOptions() {
        return jdbc.query("""
                SELECT id, code, name, CONVERT(varchar(8), local_start, 108) AS local_start,
                       CONVERT(varchar(8), local_end, 108) AS local_end
                FROM dbo.ShiftDefinition WHERE is_active = 1 ORDER BY local_start
                """, (rs, rowNum) -> new ScheduleOptionsResponse.ShiftOption(rs.getLong("id"), rs.getString("code"),
                rs.getString("name"), rs.getString("local_start"), rs.getString("local_end")));
    }

    public long insertSchedule(long departmentId, LocalDate start, LocalDate end) {
        return jdbc.queryForObject("""
                INSERT INTO dbo.WorkSchedule (department_id, period_start, period_end, status)
                OUTPUT INSERTED.id VALUES (?, ?, ?, 'DRAFT')
                """, Long.class, departmentId, start, end);
    }

    public WorkScheduleResponse findSchedule(long scheduleId) {
        List<WorkScheduleResponse> rows = jdbc.query("""
                SELECT ws.id, ws.department_id, d.name AS department_name, ws.period_start, ws.period_end,
                       ws.status, ws.version, CONVERT(varchar(23), ws.created_at, 126) + 'Z' AS created_at,
                       (SELECT COUNT(*) FROM dbo.WorkAssignment wa WHERE wa.schedule_id = ws.id AND wa.status='ACTIVE') AS assignment_count
                FROM dbo.WorkSchedule ws JOIN dbo.Department d ON d.id = ws.department_id
                WHERE ws.id = ?
                """, (rs, rowNum) -> schedule(rs), scheduleId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public StaffIdentity staff(long staffId) {
        List<StaffIdentity> rows = jdbc.query("""
                SELECT id, code, full_name, is_active FROM dbo.Staff WITH (UPDLOCK, HOLDLOCK) WHERE id = ?
                """, (rs, rowNum) -> new StaffIdentity(rs.getLong("id"), rs.getString("code"), rs.getString("full_name"), rs.getBoolean("is_active")), staffId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public boolean hasDepartmentMembership(long staffId, long departmentId, LocalDate date) {
        LocalDateTime startUtc = date.atStartOfDay().minusHours(7);
        LocalDateTime endUtc = date.plusDays(1).atStartOfDay().minusHours(7);
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.StaffDepartment WITH (UPDLOCK, HOLDLOCK)
                WHERE staff_id = ? AND department_id = ? AND valid_from <= ? AND (valid_to IS NULL OR valid_to >= ?)
                """, Integer.class, staffId, departmentId, startUtc, endUtc);
        return count != null && count > 0;
    }

    public boolean hasRole(long staffId, String role) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.[Account] a
                JOIN dbo.AccountRole ar ON ar.account_id = a.id
                JOIN dbo.[Role] r ON r.id = ar.role_id
                WHERE a.staff_id = ? AND a.status = 'ACTIVE' AND r.code = ?
                """, Integer.class, staffId, role);
        return count != null && count > 0;
    }

    public boolean hasSpecialty(long staffId, long departmentId, long specialtyId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.StaffSpecialty ss
                JOIN dbo.DepartmentSpecialty ds ON ds.specialty_id = ss.specialty_id AND ds.department_id = ? AND ds.is_active = 1
                JOIN dbo.Specialty sp ON sp.id = ss.specialty_id AND sp.is_active = 1
                WHERE ss.staff_id = ? AND ss.specialty_id = ? AND ss.is_active = 1
                """, Integer.class, departmentId, staffId, specialtyId);
        return count != null && count > 0;
    }

    public RoomIdentity lockRoom(long roomId) {
        List<RoomIdentity> rows = jdbc.query("""
                SELECT id, department_id, room_type, is_active FROM dbo.Room WITH (UPDLOCK, HOLDLOCK) WHERE id = ?
                """, (rs, rowNum) -> new RoomIdentity(rs.getLong("id"), rs.getLong("department_id"), rs.getString("room_type"), rs.getBoolean("is_active")), roomId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public ShiftIdentity lockShift(long shiftId) {
        List<ShiftIdentity> rows = jdbc.query("""
                SELECT id, code, name, local_start, local_end, is_active FROM dbo.ShiftDefinition WITH (UPDLOCK, HOLDLOCK) WHERE id = ?
                """, (rs, rowNum) -> new ShiftIdentity(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
                rs.getTime("local_start").toLocalTime().toString(), rs.getTime("local_end").toLocalTime().toString(), rs.getBoolean("is_active")), shiftId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public boolean staffConflict(long scheduleId, long staffId, LocalDateTime startsAt, LocalDateTime endsAt) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.WorkAssignment wa WITH (UPDLOCK, HOLDLOCK)
                JOIN dbo.WorkSchedule ws ON ws.id = wa.schedule_id
                WHERE wa.status='ACTIVE' AND wa.staff_id = ? AND wa.starts_at < ? AND wa.ends_at > ?
                  AND (wa.schedule_id = ? OR ws.status = 'PUBLISHED')
                """, Integer.class, staffId, endsAt, startsAt, scheduleId);
        return count != null && count > 0;
    }

    public List<Map<String,Object>> conflictDetails(long scheduleId,long resourceId,boolean staff,LocalDateTime start,LocalDateTime end) {
        String column=staff ? "wa.staff_id" : "wa.room_id";
        // Resource column is chosen by server code, never interpolated from user input.
        return jdbc.query("""
                SELECT wa.id,wa.starts_at,wa.ends_at,wa.schedule_id,
                       CASE WHEN ws.department_id=current_schedule.department_id THEN 1 ELSE 0 END AS same_scope
                FROM dbo.WorkAssignment wa JOIN dbo.WorkSchedule ws ON ws.id=wa.schedule_id
                JOIN dbo.WorkSchedule current_schedule ON current_schedule.id=?
                WHERE wa.status='ACTIVE' AND %s=? AND wa.starts_at<? AND wa.ends_at>?
                    AND (wa.schedule_id=? OR ws.status='PUBLISHED')
                ORDER BY wa.starts_at,wa.id
                """.formatted(column), (rs,n)-> {
                    Map<String,Object> item=new LinkedHashMap<>();
                    item.put("startsAt",rs.getTimestamp("starts_at").toLocalDateTime()+"Z");
                    item.put("endsAt",rs.getTimestamp("ends_at").toLocalDateTime()+"Z");
                    if(rs.getBoolean("same_scope")) { item.put("assignmentId",rs.getLong("id")); item.put("scheduleId",rs.getLong("schedule_id")); }
                    else item.put("scope","Bận ở khoa khác");
                    return item;
                },scheduleId,resourceId,end,start,scheduleId);
    }

    public List<AssignmentIdentity> lockAssignments(long scheduleId) {
        return jdbc.query("""
                SELECT id, staff_id, room_id, specialty_id, work_date, shift_id, mode, starts_at, ends_at, capacity
                FROM dbo.WorkAssignment WITH (UPDLOCK, HOLDLOCK)
                WHERE schedule_id = ? AND status='ACTIVE'
                ORDER BY starts_at, staff_id, id
                """, (rs, rowNum) -> new AssignmentIdentity(rs.getLong("id"), rs.getLong("staff_id"),
                rs.getObject("room_id", Long.class), rs.getObject("specialty_id", Long.class),
                rs.getDate("work_date").toLocalDate(), rs.getObject("shift_id", Long.class), rs.getString("mode"),
                rs.getTimestamp("starts_at").toLocalDateTime(), rs.getTimestamp("ends_at").toLocalDateTime(),
                rs.getObject("capacity", Integer.class)), scheduleId);
    }

    public void lockAssignmentResources(List<AssignmentIdentity> assignments) {
        assignments.stream().map(AssignmentIdentity::staffId).distinct().sorted().forEach(this::staff);
        assignments.stream().map(AssignmentIdentity::roomId).filter(Objects::nonNull).distinct().sorted().forEach(this::lockRoom);
    }

    public boolean scheduleHasOverlappingAssignments(long scheduleId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM dbo.WorkAssignment left_assignment WITH (UPDLOCK, HOLDLOCK)
                JOIN dbo.WorkAssignment right_assignment WITH (UPDLOCK, HOLDLOCK)
                  ON right_assignment.schedule_id = left_assignment.schedule_id
                 AND right_assignment.id > left_assignment.id
                 AND left_assignment.starts_at < right_assignment.ends_at
                 AND right_assignment.starts_at < left_assignment.ends_at
                WHERE left_assignment.status='ACTIVE' AND right_assignment.status='ACTIVE' AND left_assignment.schedule_id = ?
                  AND left_assignment.staff_id = right_assignment.staff_id
                """, Integer.class, scheduleId);
        return count != null && count > 0;
    }

    public boolean overlapsPublishedSchedule(long scheduleId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM dbo.WorkAssignment candidate WITH (UPDLOCK, HOLDLOCK)
                JOIN dbo.WorkAssignment published_assignment WITH (UPDLOCK, HOLDLOCK)
                  ON published_assignment.starts_at < candidate.ends_at
                 AND candidate.starts_at < published_assignment.ends_at
                 AND published_assignment.staff_id = candidate.staff_id
                JOIN dbo.WorkSchedule published_schedule WITH (UPDLOCK, HOLDLOCK)
                  ON published_schedule.id = published_assignment.schedule_id
                WHERE candidate.status='ACTIVE' AND published_assignment.status='ACTIVE' AND candidate.schedule_id = ?
                  AND published_assignment.schedule_id <> candidate.schedule_id
                  AND published_schedule.status = 'PUBLISHED'
                """, Integer.class, scheduleId);
        return count != null && count > 0;
    }

    public List<Map<String,Object>> publicationConflicts(long scheduleId) {
        return jdbc.query("""
                SELECT candidate.id AS candidate_id,other.id AS other_id,other.starts_at,other.ends_at,
                    CASE WHEN other_schedule.department_id=current_schedule.department_id THEN 1 ELSE 0 END AS same_scope
                FROM dbo.WorkAssignment candidate JOIN dbo.WorkSchedule current_schedule ON current_schedule.id=candidate.schedule_id
                JOIN dbo.WorkAssignment other ON candidate.id<>other.id AND candidate.starts_at<other.ends_at AND other.starts_at<candidate.ends_at
                JOIN dbo.WorkSchedule other_schedule ON other_schedule.id=other.schedule_id
                WHERE candidate.schedule_id=? AND candidate.status='ACTIVE' AND other.status='ACTIVE'
                  AND (other.schedule_id=candidate.schedule_id OR other_schedule.status='PUBLISHED')
                  AND candidate.staff_id=other.staff_id
                ORDER BY candidate.id,other.id
                """,(rs,n)-> {
                    Map<String,Object> conflict=new LinkedHashMap<>();
                    conflict.put("assignmentId",rs.getLong("candidate_id"));
                    conflict.put("startsAt",rs.getTimestamp("starts_at").toLocalDateTime()+"Z");
                    conflict.put("endsAt",rs.getTimestamp("ends_at").toLocalDateTime()+"Z");
                    if(rs.getBoolean("same_scope")) conflict.put("conflictingAssignmentId",rs.getLong("other_id"));
                    else conflict.put("scope","Bận ở khoa khác");
                    return conflict;
                },scheduleId);
    }

    public boolean hasExaminationPrice(long staffId, long specialtyId,
                                       LocalDateTime startsAt, LocalDateTime endsAt) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM dbo.ServicePrice price WITH (UPDLOCK, HOLDLOCK)
                JOIN dbo.[Service] service WITH (UPDLOCK, HOLDLOCK) ON service.id = price.service_id
                WHERE service.service_type = 'EXAMINATION' AND service.is_active = 1
                  AND (service.specialty_id IS NULL OR service.specialty_id = ?)
                  AND price.doctor_id = ? AND price.visit_mode = 'ONSITE'
                  AND price.valid_from <= ? AND (price.valid_to IS NULL OR price.valid_to >= ?)
                """, Integer.class, specialtyId, staffId, startsAt, endsAt);
        return count != null && count > 0;
    }

    public int publishSchedule(long scheduleId, long accountId) {
        return jdbc.update("""
                UPDATE dbo.WorkSchedule
                SET status = 'PUBLISHED', published_at = SYSUTCDATETIME(), published_by = ?, updated_at = SYSUTCDATETIME()
                WHERE id = ? AND status = 'DRAFT'
                """, accountId, scheduleId);
    }

    public long insertAssignment(long scheduleId, WorkAssignmentCreateRequest request, String mode,
                                 long shiftId, Integer capacity, LocalDate workDate,
                                 LocalDateTime startsAt, LocalDateTime endsAt) {
        return jdbc.queryForObject("""
                INSERT INTO dbo.WorkAssignment (schedule_id, staff_id, room_id, specialty_id, work_date, shift_id, mode, starts_at, ends_at, capacity)
                OUTPUT INSERTED.id VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, Long.class, scheduleId, request.staffId(), request.roomId(), request.specialtyId(), workDate,
                shiftId, mode, startsAt, endsAt, capacity);
    }

    public int cancelAssignment(long scheduleId, long assignmentId,long actorId,String reason) {
        return jdbc.update("UPDATE dbo.WorkAssignment SET status='CANCELLED',cancelled_at=SYSUTCDATETIME(),cancelled_by=?,cancel_reason=?,updated_at=SYSUTCDATETIME() WHERE id=? AND schedule_id=? AND status='ACTIVE'",actorId,reason,assignmentId,scheduleId);
    }

    public long updateAssignment(long id,WorkAssignmentCreateRequest request,String mode,long shiftId,LocalDate date,LocalDateTime start,LocalDateTime end) {
        jdbc.update("""
                UPDATE dbo.WorkAssignment SET staff_id=?,room_id=?,specialty_id=?,mode=?,shift_id=?,work_date=?,starts_at=?,ends_at=?,capacity=?,
                    status='ACTIVE',cancelled_at=NULL,cancelled_by=NULL,cancel_reason=NULL,updated_at=SYSUTCDATETIME() WHERE id=?
                """,request.staffId(),request.roomId(),request.specialtyId(),mode,shiftId,date,start,end,request.capacity(),id);
        return id;
    }

    public List<WorkAssignmentResponse> listAssignments(long scheduleId) { return listAssignments(scheduleId,false); }

    public List<WorkAssignmentResponse> listAssignments(long scheduleId,boolean includeCancelled) {
        return jdbc.query("""
                SELECT wa.id, wa.schedule_id, wa.mode, wa.staff_id, st.code AS staff_code, st.full_name AS staff_name,
                       wa.room_id, r.code AS room_code, r.name AS room_name,
                       wa.specialty_id, sp.name AS specialty_name, wa.shift_id, sh.code AS shift_code, sh.name AS shift_name,
                       CONVERT(varchar(8), DATEADD(HOUR, 7, wa.starts_at), 108) AS local_start,
                       CONVERT(varchar(8), DATEADD(HOUR, 7, wa.ends_at), 108) AS local_end,
                       CONVERT(varchar(10), wa.work_date, 23) AS work_date,
                       CONVERT(varchar(23), wa.starts_at, 126) + 'Z' AS starts_at,
                       CONVERT(varchar(23), wa.ends_at, 126) + 'Z' AS ends_at,
                       wa.capacity, wa.version, wa.status, wa.replaces_assignment_id, wa.cancel_reason
                FROM dbo.WorkAssignment wa
                JOIN dbo.Staff st ON st.id = wa.staff_id
                JOIN dbo.Room r ON r.id = wa.room_id
                LEFT JOIN dbo.Specialty sp ON sp.id = wa.specialty_id
                LEFT JOIN dbo.ShiftDefinition sh ON sh.id = wa.shift_id
                WHERE wa.schedule_id = ? AND (wa.status='ACTIVE' OR ?=1)
                ORDER BY wa.work_date, wa.starts_at, st.code
                """, (rs, rowNum) -> new WorkAssignmentResponse(rs.getLong("id"), rs.getLong("schedule_id"),
                rs.getString("mode"), rs.getLong("staff_id"), rs.getString("staff_code"), rs.getString("staff_name"),
                rs.getLong("room_id"), rs.getString("room_code"), rs.getString("room_name"),
                rs.getObject("specialty_id", Long.class), rs.getString("specialty_name"), rs.getObject("shift_id", Long.class),
                rs.getString("shift_code"), rs.getString("shift_name"), rs.getString("local_start"), rs.getString("local_end"),
                rs.getString("work_date"), rs.getString("starts_at"), rs.getString("ends_at"), rs.getObject("capacity", Integer.class),
                Base64.getEncoder().encodeToString(rs.getBytes("version")),rs.getString("status"),rs.getObject("replaces_assignment_id",Long.class),rs.getString("cancel_reason")), scheduleId,includeCancelled);
    }

    public void audit(long actorId, String action, String entity, long entityId, String detail) {
        jdbc.update("""
                INSERT INTO dbo.AuditEvent (actor_id, actor_type, action, entity_type, entity_id, occurred_at, correlation_id, redacted_change)
                VALUES (?, 'USER', ?, ?, ?, SYSUTCDATETIME(), ?, ?)
                """, actorId, action, entity, entityId, UUID.randomUUID().toString(), detail);
    }

    public List<Map<String,Object>> commandReceipt(String type,String key) {
        return jdbc.queryForList("SELECT account_id,request_hash,resource_id FROM dbo.CommandReceipt WHERE command_type=? AND idempotency_key=?",type,key);
    }

    public String commandResponse(String correlation,long actor,long schedule) {
        return jdbc.queryForObject("SELECT redacted_change FROM dbo.AuditEvent WHERE action='SCHEDULE_COMMAND_COMMITTED' AND correlation_id=? AND actor_id=? AND entity_id=?",String.class,correlation,actor,schedule);
    }

    public void saveCommand(long actor,String type,String key,String hash,long schedule,String correlation,String reason,String auditJson) {
        jdbc.update("INSERT dbo.CommandReceipt(account_id,command_type,idempotency_key,request_hash,resource_type,resource_id) VALUES (?,?,?,?, 'WorkSchedule',?)",actor,type,key,hash,schedule);
        jdbc.update("INSERT dbo.AuditEvent(actor_id,actor_type,action,entity_type,entity_id,occurred_at,correlation_id,reason,redacted_change) VALUES (?,'USER','SCHEDULE_COMMAND_COMMITTED','WorkSchedule',?,SYSUTCDATETIME(),?,?,?)",actor,schedule,correlation,reason,auditJson);
    }

    public void updateDraft(long id,long department,LocalDate start,LocalDate end) {
        jdbc.update("UPDATE dbo.WorkSchedule SET department_id=?,period_start=?,period_end=?,updated_at=SYSUTCDATETIME() WHERE id=?",department,start,end,id);
    }

    public void cancelDraft(long id,long actor,String reason) {
        jdbc.update("UPDATE dbo.WorkSchedule SET status='CANCELLED',cancelled_at=SYSUTCDATETIME(),cancelled_by=?,cancel_reason=?,updated_at=SYSUTCDATETIME() WHERE id=?",actor,reason,id);
    }

    public void touchSchedule(long id) {
        jdbc.update("UPDATE dbo.WorkSchedule SET updated_at=SYSUTCDATETIME() WHERE id=?",id);
    }

    public int historicalAssignmentCount(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=?",Integer.class,id);
    }

    public List<Map<String,Object>> outsideAssignments(long id,LocalDate start,LocalDate end) {
        return jdbc.queryForList("SELECT id,work_date FROM dbo.WorkAssignment WHERE schedule_id=? AND status='ACTIVE' AND (work_date<? OR work_date>?)",id,start,end);
    }

    public void linkReplacement(long successor,long predecessor) {
        jdbc.update("UPDATE dbo.WorkAssignment SET replaces_assignment_id=? WHERE id=? AND status='ACTIVE'",predecessor,successor);
    }

    public List<Map<String,Object>> dependentAssignments(long scheduleId,Long assignmentId) {
        return jdbc.queryForList("""
                SELECT wa.id assignmentId,wa.room_id roomId,
                  CONVERT(varchar(23),wa.starts_at,126)+'Z' startsAt,CONVERT(varchar(23),wa.ends_at,126)+'Z' endsAt,
                  CASE WHEN EXISTS(SELECT 1 FROM dbo.Appointment a WHERE a.onsite_assignment_id=wa.id)
                       THEN 'Appointment' ELSE 'ClinicalQueueEntry (history/active/uncertain staff)' END dependencyType
                FROM dbo.WorkAssignment wa WITH (UPDLOCK,HOLDLOCK)
                WHERE wa.schedule_id=? AND wa.status='ACTIVE' AND (? IS NULL OR wa.id=?) AND
                    (EXISTS(SELECT 1 FROM dbo.Appointment a WHERE a.onsite_assignment_id=wa.id)
                    OR (wa.mode='LAB' AND EXISTS(SELECT 1 FROM dbo.ClinicalQueueEntry q
                        JOIN dbo.ClinicalOrder o ON o.id=q.order_id
                        LEFT JOIN dbo.Account ac ON ac.id=q.checked_in_by
                        WHERE q.room_id=wa.room_id
                          AND (q.accepted_by=wa.staff_id OR ac.staff_id=wa.staff_id
                            OR (q.accepted_by IS NULL AND ac.staff_id IS NULL))
                          AND ((q.checked_in_at>=wa.starts_at AND q.checked_in_at<wa.ends_at)
                            OR (q.accepted_at>=wa.starts_at AND q.accepted_at<wa.ends_at)
                            OR (o.started_at>=wa.starts_at AND o.started_at<wa.ends_at)
                            OR q.status IN ('WAITING','ACCEPTED','STARTED')))))
                """,scheduleId,assignmentId,assignmentId);
    }

    public LocalDateTime now() {
        return jdbc.queryForObject("SELECT CAST(SYSUTCDATETIME() AS datetime2(3))",LocalDateTime.class);
    }

    public List<List<java.time.LocalTime>> shiftTimes(long id) {
        return jdbc.query("SELECT local_start,local_end FROM dbo.ShiftDefinition WHERE id=?",(rs,n)->List.of(rs.getTime(1).toLocalTime(),rs.getTime(2).toLocalTime()),id);
    }

    private WorkScheduleResponse schedule(ResultSet rs) throws SQLException {
        return new WorkScheduleResponse(rs.getLong("id"), rs.getLong("department_id"), rs.getString("department_name"),
                rs.getString("period_start"), rs.getString("period_end"), rs.getString("status"), rs.getInt("assignment_count"),
                Base64.getEncoder().encodeToString(rs.getBytes("version")), rs.getString("created_at"));
    }

    private String rsString(ResultSet rs, String column) {
        try {
            return rs.getString(column);
        } catch (SQLException exception) {
            throw new org.springframework.dao.DataRetrievalFailureException("Không đọc được cột " + column, exception);
        }
    }

    private static class StaffOptionBuilder {
        private final long id;
        private final String code;
        private final String name;
        private final LinkedHashSet<String> roles = new LinkedHashSet<>();
        private final Map<Long, ScheduleOptionsResponse.SpecialtyOption> specialties = new LinkedHashMap<>();

        private StaffOptionBuilder(long id, String code, String name) {
            this.id = id;
            this.code = code;
            this.name = name;
        }
    }

    public record ScheduleIdentity(long id, long departmentId, LocalDate periodStart, LocalDate periodEnd, String status) { }
    public record StaffIdentity(long id, String code, String name, boolean active) { }
    public record RoomIdentity(long id, long departmentId, String type, boolean active) { }
    public record ShiftIdentity(long id, String code, String name, String localStart, String localEnd, boolean active) { }
    public record HeadTerm(String validFrom, String validTo) { }
    public record AssignmentIdentity(long id, long staffId, Long roomId, Long specialtyId, LocalDate workDate,
                                     Long shiftId, String mode, LocalDateTime startsAt, LocalDateTime endsAt,
                                     Integer capacity) { }
}
