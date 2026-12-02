package com.suncare.clinic.modules.clinical.repository;

import com.suncare.clinic.modules.clinical.dto.ClinicalReviewResponse;
import com.suncare.clinic.modules.clinical.dto.DoctorClinicalResultSummary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

@Repository
public class ClinicalReviewRepository {
    private final JdbcTemplate jdbc;

    public ClinicalReviewRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    public boolean actorActive(long accountId,long staffId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.Account a JOIN dbo.Staff s ON s.id=a.staff_id
                JOIN dbo.AccountRole ar ON ar.account_id=a.id JOIN dbo.Role r ON r.id=ar.role_id
                WHERE a.id=? AND s.id=? AND a.status='ACTIVE' AND s.is_active=1 AND r.code='DOCTOR'
                """,Integer.class,accountId,staffId)>0;
    }

    public List<DoctorClinicalResultSummary> list(long encounterId) {
        return jdbc.query("""
                SELECT o.id AS order_id,o.code AS order_code,COALESCE(l.service_name,s.name) AS service_name,
                    s.result_type,r.id,r.version_no,r.version,CONVERT(varchar(23),r.published_at,126)+'Z' AS published_utc,
                    CASE WHEN EXISTS(SELECT 1 FROM dbo.ResultVersion n WHERE n.order_id=o.id
                        AND n.status='PUBLISHED' AND n.version_no>r.version_no) THEN 0 ELSE 1 END AS is_current,
                    cr.id AS review_id,cr.encounter_id,cr.result_version_id,cr.reviewed_by,cr.assessment,
                    CONVERT(varchar(23),cr.reviewed_at,126)+'Z' AS reviewed_utc
                FROM dbo.ClinicalOrder o JOIN dbo.Service s ON s.id=o.service_id
                JOIN dbo.ResultVersion r ON r.order_id=o.id AND r.status='PUBLISHED'
                OUTER APPLY(SELECT TOP 1 il.service_name FROM dbo.InvoiceLine il WHERE il.order_id=o.id ORDER BY il.id) l
                LEFT JOIN dbo.ClinicalReview cr ON cr.encounter_id=o.encounter_id AND cr.result_version_id=r.id
                WHERE o.encounter_id=? ORDER BY o.id,r.version_no DESC
                """,(rs,n)->new DoctorClinicalResultSummary(rs.getLong("order_id"),rs.getString("order_code"),
                    rs.getString("service_name"),rs.getString("result_type"),rs.getLong("id"),rs.getInt("version_no"),
                    Base64.getEncoder().encodeToString(rs.getBytes("version")),rs.getString("published_utc"),
                    rs.getBoolean("is_current"),rs.getObject("review_id")==null?null:mapReview(rs,"review_id")),encounterId);
    }

    public Published lockPublished(long encounterId,long resultId) {
        return jdbc.query("""
                SELECT o.id,o.status AS order_status,r.version,r.version_no,
                    CASE WHEN EXISTS(SELECT 1 FROM dbo.ResultVersion n WHERE n.order_id=o.id
                        AND n.status='PUBLISHED' AND n.version_no>r.version_no) THEN 0 ELSE 1 END AS is_current
                FROM dbo.ClinicalOrder o WITH (UPDLOCK,HOLDLOCK)
                JOIN dbo.ResultVersion r WITH (UPDLOCK,HOLDLOCK) ON r.order_id=o.id
                WHERE o.encounter_id=? AND r.id=? AND r.status='PUBLISHED'
                """,(rs,n)->new Published(rs.getLong("id"),rs.getString("order_status"),
                    Base64.getEncoder().encodeToString(rs.getBytes("version")),rs.getBoolean("is_current")),encounterId,resultId)
                .stream().findFirst().orElse(null);
    }

    public ClinicalReviewResponse find(long encounterId,long resultId) {
        return jdbc.query("""
                SELECT *,CONVERT(varchar(23),reviewed_at,126)+'Z' AS reviewed_utc
                FROM dbo.ClinicalReview WHERE encounter_id=? AND result_version_id=?
                """,(rs,n)->mapReview(rs,"id"),encounterId,resultId).stream().findFirst().orElse(null);
    }

    public long insert(long encounterId,long resultId,long actorId,byte[] version,String assessment) {
        // Encounter/Order locks serialize reviews and publication; the INSERT also guards the FK relationship.
        var ids=jdbc.query("""
                INSERT dbo.ClinicalReview(encounter_id,result_version_id,reviewed_by,reviewed_at,assessment)
                OUTPUT INSERTED.id
                SELECT o.encounter_id,r.id,?,SYSUTCDATETIME(),?
                FROM dbo.ClinicalOrder o JOIN dbo.ResultVersion r ON r.order_id=o.id
                JOIN dbo.Encounter e ON e.id=o.encounter_id
                WHERE o.encounter_id=? AND r.id=? AND r.status='PUBLISHED' AND r.version=?
                    AND o.status='COMPLETED' AND e.status IN ('IN_PROGRESS','WAITING_CLS')
                    AND NOT EXISTS(SELECT 1 FROM dbo.ResultVersion n WHERE n.order_id=o.id
                        AND n.status='PUBLISHED' AND n.version_no>r.version_no)
                    AND NOT EXISTS(SELECT 1 FROM dbo.ClinicalReview cr WHERE cr.encounter_id=o.encounter_id AND cr.result_version_id=r.id)
                """,(rs,n)->rs.getLong(1),actorId,assessment,encounterId,resultId,version);
        return ids.isEmpty()?0:ids.getFirst();
    }

    public Receipt receipt(String key) {
        return jdbc.query("""
                SELECT account_id,request_hash,resource_id FROM dbo.CommandReceipt
                WHERE command_type='CLINICAL_RESULT_REVIEW' AND idempotency_key=? AND resource_type='ClinicalReview'
                """,(rs,n)->new Receipt(rs.getLong(1),rs.getString(2),rs.getLong(3)),key).stream().findFirst().orElse(null);
    }

    public void receipt(long actor,long reviewId,String key,String hash) {
        jdbc.update("""
                INSERT dbo.CommandReceipt(account_id,command_type,idempotency_key,request_hash,resource_type,resource_id)
                VALUES (?,'CLINICAL_RESULT_REVIEW',?,?,'ClinicalReview',?)
                """,actor,key,hash,reviewId);
    }

    public void audit(long actor,long reviewId) {
        jdbc.update("""
                INSERT dbo.AuditEvent(actor_id,actor_type,action,entity_type,entity_id,occurred_at,correlation_id)
                VALUES (?,'USER','CLINICAL_RESULT_REVIEWED','ClinicalReview',?,SYSUTCDATETIME(),?)
                """,actor,reviewId,UUID.randomUUID().toString());
    }

    private ClinicalReviewResponse mapReview(ResultSet rs,String idColumn) throws SQLException {
        return new ClinicalReviewResponse(rs.getLong(idColumn),rs.getLong("encounter_id"),rs.getLong("result_version_id"),
                rs.getLong("reviewed_by"),rs.getString("reviewed_utc"),rs.getString("assessment"));
    }

    public record Published(long orderId,String orderStatus,String version,boolean current) { }
    public record Receipt(long actorId,String hash,long reviewId) { }
}
