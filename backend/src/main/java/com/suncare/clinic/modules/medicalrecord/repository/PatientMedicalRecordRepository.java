package com.suncare.clinic.modules.medicalrecord.repository;

import com.suncare.clinic.modules.medicalrecord.dto.PatientMedicalRecordResponse.*;
import com.suncare.clinic.modules.medicalrecord.dto.PatientDashboardResponse.Update;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.ArrayList;
import java.util.List;

@Repository
public class PatientMedicalRecordRepository {
    private static final String SCOPE = """
            FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id
            JOIN dbo.Staff doctor ON doctor.id=a.doctor_id
            JOIN dbo.Specialty sp ON sp.id=a.specialty_id
            JOIN dbo.Department dept ON dept.id=a.department_id
            WHERE a.patient_id=? AND a.visit_mode='ONSITE'
              AND e.status='COMPLETED' AND a.status='COMPLETED' AND e.completed_at IS NOT NULL
            """;
    private static final String SELECT = """
            SELECT e.id,e.code,CONVERT(varchar(23),e.completed_at,126)+'Z' completed_at,a.visit_mode,
                doctor.full_name doctor_name,sp.name specialty_name,dept.name department_name,
                (SELECT TOP 1 description FROM dbo.Diagnosis WHERE encounter_id=e.id
                 AND diagnosis_type='FINAL' AND is_primary=1 ORDER BY id) primary_diagnosis,
                CONVERT(varchar(23),COALESCE(e.started_at,e.completed_at),126)+'Z' visited_at,
                (SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE encounter_id=e.id) order_count,
                (SELECT COUNT(*) FROM dbo.Prescription WHERE encounter_id=e.id AND status='ISSUED') prescription_count
            """;
    private final JdbcTemplate jdbc;
    public PatientMedicalRecordRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    // Dashboard shares the exact EMR publication/ownership scope; a draft successor never hides a published version.
    private static final String PUBLISHED_RESULTS = """
            FROM dbo.ResultVersion r JOIN dbo.ClinicalOrder o ON o.id=r.order_id
            WHERE r.status='PUBLISHED'
              AND NOT EXISTS(SELECT 1 FROM dbo.ResultVersion newer WHERE newer.order_id=r.order_id
                  AND newer.status='PUBLISHED' AND newer.version_no>r.version_no)
              AND EXISTS(SELECT 1
            """ + SCOPE + " AND e.id=o.encounter_id)";
    private static final String ISSUED_PRESCRIPTIONS = """
            FROM dbo.Prescription p WHERE p.status='ISSUED' AND EXISTS(SELECT 1
            """ + SCOPE + " AND e.id=p.encounter_id)";
    public long publishedResultCount(long patientId) {
        return jdbc.queryForObject("SELECT COUNT_BIG(*) " + PUBLISHED_RESULTS, Long.class, patientId);
    }
    public long issuedPrescriptionCount(long patientId) {
        return jdbc.queryForObject("SELECT COUNT_BIG(*) " + ISSUED_PRESCRIPTIONS, Long.class, patientId);
    }
    public List<Update> latestUpdates(long patientId) {
        return jdbc.query("""
                SELECT TOP (4) type,encounter_id,encounter_code,title,published_at FROM (
                    SELECT 'RESULT' type,o.encounter_id,(SELECT code FROM dbo.Encounter WHERE id=o.encounter_id) encounter_code,
                        (SELECT name FROM dbo.Service WHERE id=o.service_id) title,r.published_at
                """ + PUBLISHED_RESULTS + """
                    UNION ALL
                    SELECT 'PRESCRIPTION',p.encounter_id,(SELECT code FROM dbo.Encounter WHERE id=p.encounter_id),p.code,p.issued_at
                """ + ISSUED_PRESCRIPTIONS + """
                ) updates ORDER BY published_at DESC,type,encounter_id,title
                """, (rs, row) -> new Update(
                        rs.getString("type"), rs.getLong("encounter_id"), rs.getString("encounter_code"), rs.getString("title"),
                        rs.getTimestamp("published_at").toLocalDateTime().toInstant(java.time.ZoneOffset.UTC).toString()), patientId, patientId);
    }

    public boolean visible(long patientId,long encounterId) {
        return jdbc.queryForObject("SELECT COUNT_BIG(*) "+SCOPE+" AND e.id=?",Long.class,patientId,encounterId)==1;
    }
    public boolean publishedResult(long encounterId,long resultId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ResultVersion r JOIN dbo.ClinicalOrder o ON o.id=r.order_id WHERE o.encounter_id=? AND r.id=? AND r.status='PUBLISHED'",Integer.class,encounterId,resultId)==1;
    }
    private Summary summary(java.sql.ResultSet rs,int n) throws java.sql.SQLException {
        return new Summary(rs.getLong("id"),rs.getString("code"),rs.getString("completed_at"),rs.getString("visit_mode"),
                rs.getString("doctor_name"),rs.getString("specialty_name"),rs.getString("department_name"),rs.getString("primary_diagnosis"),
                rs.getString("visited_at"),rs.getInt("order_count"),rs.getInt("prescription_count"));
    }
    public Summary find(long patientId,long encounterId) {
        return jdbc.query(SELECT+SCOPE+" AND e.id=?",this::summary,patientId,encounterId).stream().findFirst().orElse(null);
    }
    public Page list(long patientId,int page,String search,String filter) {
        var args=new ArrayList<Object>(); args.add(patientId);
        String where=SCOPE;
        if(!search.isBlank()) {
            // Literal contains search, including SQL Server LIKE metacharacters.
            String term="%"+search.replace("~","~~").replace("%","~%").replace("_","~_").replace("[","~[")+"%";
            where+=" AND (e.code LIKE ? ESCAPE '~' OR doctor.full_name LIKE ? ESCAPE '~' OR sp.name LIKE ? ESCAPE '~' OR dept.name LIKE ? ESCAPE '~')";
            for(int i=0;i<4;i++) args.add(term);
        }
        where+=switch(filter) {
            case "WITH_CLS" -> " AND EXISTS(SELECT 1 FROM dbo.ClinicalOrder o WHERE o.encounter_id=e.id)";
            case "WITHOUT_CLS" -> " AND NOT EXISTS(SELECT 1 FROM dbo.ClinicalOrder o WHERE o.encounter_id=e.id)";
            case "WITH_PRESCRIPTION" -> " AND EXISTS(SELECT 1 FROM dbo.Prescription p WHERE p.encounter_id=e.id AND p.status='ISSUED')";
            default -> "";
        };
        long total=jdbc.queryForObject("SELECT COUNT_BIG(*) "+where,Long.class,args.toArray());
        args.add((long)(page-1)*10);
        var items=jdbc.query(SELECT+where+" ORDER BY e.completed_at DESC,e.id DESC OFFSET ? ROWS FETCH NEXT 10 ROWS ONLY",this::summary,args.toArray());
        return new Page(items,total,page,10,(int)Math.min(Integer.MAX_VALUE,(total+9)/10));
    }
    public List<Order> orders(long encounterId) {
        return jdbc.query("""
                SELECT o.id,o.code,s.name,s.result_type,o.status,CONVERT(varchar(23),o.created_at,126)+'Z' ordered_at,
                    (SELECT TOP 1 id FROM dbo.ResultVersion WHERE order_id=o.id AND status='PUBLISHED' ORDER BY version_no DESC) result_id
                FROM dbo.ClinicalOrder o JOIN dbo.Service s ON s.id=o.service_id WHERE o.encounter_id=? ORDER BY o.id
                """,(rs,n)->new Order(rs.getLong("id"),rs.getString("code"),rs.getString("name"),rs.getString("result_type"),
                rs.getString("status"),rs.getString("ordered_at"),rs.getObject("result_id",Long.class)),encounterId);
    }
    public List<Prescription> prescriptions(long encounterId) {
        var headers=jdbc.query("SELECT id,code,CONVERT(varchar(23),issued_at,126)+'Z' issued_at,instruction FROM dbo.Prescription WHERE encounter_id=? AND status='ISSUED' ORDER BY id",
                (rs,n)->new Prescription(rs.getLong("id"),rs.getString("code"),rs.getString("issued_at"),rs.getString("instruction"),List.of()),encounterId);
        return headers.stream().map(p->new Prescription(p.id(),p.code(),p.issuedAt(),p.instruction(),jdbc.query("""
                SELECT drug_name,strength,dose,dose_unit,route,frequency,duration_days,quantity,unit,dispensing_unit,instruction
                FROM dbo.PrescriptionItem WHERE prescription_id=? ORDER BY line_no
                """,(rs,n)->new DrugItem(rs.getString("drug_name"),rs.getString("strength"),rs.getString("dose"),rs.getString("dose_unit"),
                rs.getString("route"),rs.getString("frequency"),rs.getInt("duration_days"),rs.getBigDecimal("quantity"),rs.getString("unit"),
                rs.getString("dispensing_unit"),rs.getString("instruction")),p.id()))).toList();
    }
}
