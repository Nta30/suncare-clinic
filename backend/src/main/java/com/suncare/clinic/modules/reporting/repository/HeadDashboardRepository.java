package com.suncare.clinic.modules.reporting.repository;

import com.suncare.clinic.modules.reporting.dto.HeadDashboardResponse;
import com.suncare.clinic.modules.reporting.dto.HeadDashboardResponse.*;
import com.suncare.clinic.modules.scheduling.dto.ScheduleOptionsResponse.DepartmentOption;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class HeadDashboardRepository {
    private final JdbcTemplate jdbc;
    public HeadDashboardRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public HeadDashboardResponse read(long department,LocalDate today,List<DepartmentOption> departments) {
        var staff=jdbc.queryForObject("""
                SELECT COUNT(DISTINCT CASE WHEN w.mode='ONSITE' THEN w.staff_id END) doctors,COUNT(DISTINCT w.staff_id) staff
                FROM dbo.WorkAssignment w JOIN dbo.WorkSchedule s ON s.id=w.schedule_id
                WHERE s.department_id=? AND s.status='PUBLISHED' AND w.status='ACTIVE' AND w.work_date=?
                """,(rs,n)->new long[]{rs.getLong(1),rs.getLong(2)},department,today);
        var visits=jdbc.queryForObject("""
                SELECT COUNT_BIG(*) total,
                  COALESCE(SUM(CASE WHEN w.work_date=? THEN CONVERT(bigint,1) ELSE 0 END),0) today,
                  COALESCE(SUM(CASE WHEN w.work_date=? AND e.status='PLANNED' AND a.status='BOOKED' THEN CONVERT(bigint,1) ELSE 0 END),0) waiting,
                  COALESCE(SUM(CASE WHEN w.work_date=? AND e.status IN ('IN_PROGRESS','WAITING_CLS') AND a.status='BOOKED' THEN CONVERT(bigint,1) ELSE 0 END),0) processing
                FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id
                JOIN dbo.WorkAssignment w ON w.id=a.onsite_assignment_id WHERE a.department_id=? AND a.visit_mode='ONSITE'
                """,(rs,n)->new long[]{rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getLong(4)},today,today,today,department);
        var counts=jdbc.queryForObject("""
                SELECT COALESCE(SUM(CASE WHEN status='DRAFT' THEN CONVERT(bigint,1) ELSE 0 END),0),
                  COALESCE(SUM(CASE WHEN status='PUBLISHED' THEN CONVERT(bigint,1) ELSE 0 END),0)
                FROM dbo.WorkSchedule WHERE department_id=?
                """,(rs,n)->new long[]{rs.getLong(1),rs.getLong(2)},department);
        var clinical=jdbc.query("""
                SELECT o.status,COUNT_BIG(*) n FROM dbo.ClinicalOrder o JOIN dbo.Encounter e ON e.id=o.encounter_id
                JOIN dbo.Appointment a ON a.id=e.appointment_id JOIN dbo.Department d ON d.id=?
                WHERE a.visit_mode='ONSITE' AND ((d.department_type='LAB' AND o.performing_department_id=d.id)
                    OR (d.department_type='CLINICAL' AND a.department_id=d.id)) GROUP BY o.status ORDER BY o.status
                """,(rs,n)->new Count(rs.getString(1),rs.getLong(2)),department);
        long conflicts=jdbc.queryForObject("""
                SELECT COUNT_BIG(*) FROM dbo.WorkAssignment w JOIN dbo.WorkSchedule s ON s.id=w.schedule_id
                WHERE s.department_id=? AND s.status IN ('DRAFT','PUBLISHED') AND w.status='ACTIVE' AND w.work_date BETWEEN ? AND ?
                AND EXISTS (SELECT 1 FROM dbo.WorkAssignment x JOIN dbo.WorkSchedule xs ON xs.id=x.schedule_id
                    WHERE x.id<>w.id AND x.staff_id=w.staff_id AND x.status='ACTIVE'
                    AND (xs.status='PUBLISHED' OR (xs.id=s.id AND xs.status='DRAFT'))
                    AND x.starts_at<w.ends_at AND x.ends_at>w.starts_at)
                """,Long.class,department,today,today.plusDays(30));
        long expiring=jdbc.queryForObject("""
                SELECT COUNT_BIG(*) FROM dbo.StaffDepartment sd JOIN dbo.Staff st ON st.id=sd.staff_id
                WHERE sd.department_id=? AND st.is_active=1 AND sd.valid_from<=SYSUTCDATETIME()
                AND sd.valid_to>SYSUTCDATETIME() AND sd.valid_to<=DATEADD(day,30,SYSUTCDATETIME())
                """,Long.class,department);
        var schedules=jdbc.query("""
                SELECT TOP (8) id,status,period_start,period_end FROM dbo.WorkSchedule WHERE department_id=?
                ORDER BY CASE WHEN status='DRAFT' THEN 0 WHEN status='PUBLISHED' THEN 1 ELSE 2 END,period_start DESC,id DESC
                """,(rs,n)->new Schedule(rs.getLong(1),rs.getString(2),rs.getDate(3).toLocalDate(),rs.getDate(4).toLocalDate()),department);
        return new HeadDashboardResponse(today,departments,department,staff[0],staff[1],visits[0],visits[1],visits[2],visits[3],
                counts[0],counts[1],conflicts,expiring,clinical,assignments(department,today,today),assignments(department,today.plusDays(1),today.plusDays(7)),schedules);
    }
    private List<Assignment> assignments(long department,LocalDate start,LocalDate end) {
        return jdbc.query("""
                SELECT TOP (20) w.id,w.schedule_id,st.full_name,r.name,w.mode,
                    CONVERT(varchar(23),w.starts_at,126)+'Z',CONVERT(varchar(23),w.ends_at,126)+'Z'
                FROM dbo.WorkAssignment w JOIN dbo.WorkSchedule s ON s.id=w.schedule_id
                JOIN dbo.Staff st ON st.id=w.staff_id JOIN dbo.Room r ON r.id=w.room_id
                WHERE s.department_id=? AND s.status='PUBLISHED' AND w.status='ACTIVE' AND w.work_date BETWEEN ? AND ?
                ORDER BY w.starts_at,w.id
                """,(rs,n)->new Assignment(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6),rs.getString(7)),department,start,end);
    }
}
