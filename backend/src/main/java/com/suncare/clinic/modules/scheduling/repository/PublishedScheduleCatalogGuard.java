package com.suncare.clinic.modules.scheduling.repository;

import com.suncare.clinic.common.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Catalog writers and publication take the same transaction lock before any row lock. */
@Repository
public class PublishedScheduleCatalogGuard {
    private final JdbcTemplate jdbc;
    private final WorkScheduleRepository schedules;

    public PublishedScheduleCatalogGuard(JdbcTemplate jdbc, WorkScheduleRepository schedules) {
        this.jdbc = jdbc;
        this.schedules = schedules;
    }

    public record Baseline(LocalDateTime cutoff, Set<String> conflicts) { }

    public Baseline beforeChange() {
        schedules.lockMutation();
        LocalDateTime cutoff = jdbc.queryForObject("SELECT SYSUTCDATETIME()", LocalDateTime.class);
        return new Baseline(cutoff, conflicts(cutoff).stream().map(this::key).collect(Collectors.toSet()));
    }

    public void afterChange(Baseline baseline) {
        // Compare reasons as well as IDs: existing legacy defects must not hide a new defect.
        List<Map<String, Object>> added = conflicts(baseline.cutoff()).stream()
                .filter(row -> !baseline.conflicts().contains(key(row))).toList();
        if (added.isEmpty()) return;
        Map<String, Object> first = added.getFirst();
        throw new ApiException(HttpStatus.CONFLICT, "CATALOG_BREAKS_PUBLISHED_SCHEDULE",
                "Không thể đổi danh mục: phân công #" + first.get("assignmentId")
                        + " thuộc đợt #" + first.get("scheduleId") + ", phòng #" + first.get("roomId")
                        + ", nhân viên #" + first.get("staffId") + " (UTC " + first.get("startsAt")
                        + " đến " + first.get("endsAt") + ") bị mất điều kiện: " + first.get("reason")
                        + ". Giữ cấu hình hiện tại hoặc điều chỉnh phân công không có dữ liệu phụ thuộc trước; "
                        + "với giá/dịch vụ, có thể bổ sung cấu hình thay thế hợp lệ rồi thử lại.",
                Map.of("conflicts", added, "remedy", "Giữ danh mục hoặc điều chỉnh lịch hợp lệ trước khi đổi."));
    }

    private String key(Map<String, Object> row) {
        return row.get("assignmentId") + ":" + row.get("reason");
    }

    private List<Map<String, Object>> conflicts(LocalDateTime cutoff) {
        return jdbc.queryForList("""
                SELECT a.id assignmentId, a.schedule_id scheduleId, a.staff_id staffId,
                       a.room_id roomId, a.starts_at startsAt, a.ends_at endsAt, v.reason
                FROM dbo.WorkAssignment a
                JOIN dbo.WorkSchedule w ON w.id=a.schedule_id
                JOIN dbo.Department d ON d.id=w.department_id
                JOIN dbo.ShiftDefinition sh ON sh.id=a.shift_id
                CROSS APPLY (
                    SELECT N'khoa ngừng hoạt động' reason
                    WHERE d.is_active=0
                    UNION ALL
                    SELECT N'loại khoa không khớp phân công'
                    WHERE (a.mode='LAB' AND d.department_type<>'LAB')
                       OR (a.mode='ONSITE' AND d.department_type<>'CLINICAL')
                    UNION ALL
                    SELECT N'ca ngừng hoạt động'
                    WHERE sh.is_active=0
                    UNION ALL
                    SELECT N'giờ ca khác giờ đã công bố'
                    WHERE CAST(DATEADD(hour,7,a.starts_at) AS time)<>sh.local_start
                       OR CAST(DATEADD(hour,7,a.ends_at) AS time)<>sh.local_end
                    UNION ALL
                    SELECT N'phân khoa không phủ trọn ngày làm việc'
                    WHERE NOT EXISTS (SELECT 1 FROM dbo.StaffDepartment sd
                        WHERE sd.staff_id=a.staff_id AND sd.department_id=w.department_id
                          AND sd.valid_from<=DATEADD(hour,-7,CAST(a.work_date AS datetime2))
                          AND (sd.valid_to IS NULL OR sd.valid_to>=DATEADD(hour,17,CAST(a.work_date AS datetime2))))
                    UNION ALL
                    SELECT N'chuyên khoa ngừng hoạt động'
                    WHERE a.mode='ONSITE' AND NOT EXISTS (
                        SELECT 1 FROM dbo.Specialty sp WHERE sp.id=a.specialty_id AND sp.is_active=1)
                    UNION ALL
                    SELECT N'liên kết bác sĩ với chuyên khoa ngừng hoạt động'
                    WHERE a.mode='ONSITE' AND NOT EXISTS (
                        SELECT 1 FROM dbo.StaffSpecialty ss
                        WHERE ss.staff_id=a.staff_id AND ss.specialty_id=a.specialty_id
                          AND ss.is_active=1)
                    UNION ALL
                    SELECT N'liên kết khoa với chuyên khoa ngừng hoạt động'
                    WHERE a.mode='ONSITE' AND NOT EXISTS (
                        SELECT 1 FROM dbo.DepartmentSpecialty ds WHERE ds.specialty_id=a.specialty_id
                          AND ds.is_active=1 AND ds.department_id=w.department_id)
                    UNION ALL
                    SELECT N'không còn giá khám trực tiếp phủ toàn ca'
                    WHERE a.mode='ONSITE' AND NOT EXISTS (
                        SELECT 1 FROM dbo.ServicePrice p JOIN dbo.Service s ON s.id=p.service_id
                        WHERE s.service_type='EXAMINATION' AND s.is_active=1
                          AND (s.specialty_id IS NULL OR s.specialty_id=a.specialty_id)
                          AND p.doctor_id=a.staff_id AND p.visit_mode='ONSITE'
                          AND p.valid_from<=a.starts_at AND (p.valid_to IS NULL OR p.valid_to>=a.ends_at))
                    UNION ALL
                    SELECT N'phòng LAB không còn dịch vụ CLS hoạt động'
                    WHERE a.mode='LAB' AND NOT EXISTS (
                        SELECT 1 FROM dbo.RoomService rs JOIN dbo.Service s ON s.id=rs.service_id
                        WHERE rs.room_id=a.room_id AND rs.is_active=1 AND s.is_active=1 AND s.service_type='CLS')
                ) v
                WHERE a.status='ACTIVE' AND w.status='PUBLISHED' AND a.ends_at>?
                ORDER BY a.id,v.reason
                """, cutoff);
    }
}
