package com.suncare.clinic.modules.clinical.repository;

import com.suncare.clinic.modules.clinical.dto.ClinicalResultConfigResponse.Analyte;
import com.suncare.clinic.modules.clinical.dto.ClinicalResultResponse;
import com.suncare.clinic.modules.clinical.dto.ClinicalResultSaveRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

@Repository
public class ClinicalResultRepository {
    private final JdbcTemplate jdbc;
    public ClinicalResultRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Context context(long orderId) {
        return jdbc.query("""
                SELECT o.*,s.result_type,e.status AS encounter_status,q.id AS queue_id,q.room_id,
                    q.accepted_by,q.status AS queue_status,st.is_active AS staff_active
                FROM dbo.ClinicalOrder o JOIN dbo.Service s WITH (HOLDLOCK) ON s.id=o.service_id
                JOIN dbo.Encounter e ON e.id=o.encounter_id
                OUTER APPLY (SELECT TOP 1 * FROM dbo.ClinicalQueueEntry cq
                    WHERE cq.order_id=o.id ORDER BY cq.id DESC) q
                LEFT JOIN dbo.Staff st ON st.id=q.accepted_by WHERE o.id=?
                """, (rs,n) -> new Context(rs.getLong("id"),rs.getLong("encounter_id"),rs.getLong("service_id"),
                    rs.getString("result_type"),rs.getString("status"),rs.getString("encounter_status"),
                    Base64.getEncoder().encodeToString(rs.getBytes("version")),
                    rs.getObject("started_at",LocalDateTime.class),rs.getObject("expires_at",LocalDateTime.class),
                    rs.getObject("fully_paid_at",LocalDateTime.class),rs.getObject("queue_id",Long.class),
                    rs.getObject("room_id",Long.class),rs.getObject("accepted_by",Long.class),
                    rs.getString("queue_status"),rs.getBoolean("staff_active")),orderId)
                .stream().findFirst().orElse(null);
    }

    public List<Analyte> analytes(long serviceId) {
        return jdbc.query("""
                SELECT id,code,name,value_type,default_unit,reference_text,sort_order
                FROM dbo.ServiceAnalyte WITH (HOLDLOCK)
                WHERE service_id=? AND is_active=1 ORDER BY sort_order,id
                """, (rs,n) -> new Analyte(rs.getLong("id"),rs.getString("code"),rs.getString("name"),
                    rs.getString("value_type"),rs.getString("default_unit"),rs.getString("reference_text"),
                    rs.getInt("sort_order")),serviceId);
    }

    public ClinicalResultResponse.Result latest(long orderId) {
        return readResult("order_id=? ORDER BY version_no DESC",orderId);
    }

    public ClinicalResultResponse.Result published(long resultId) {
        return readResult("id=? AND status='PUBLISHED'",resultId);
    }

    private ClinicalResultResponse.Result readResult(String predicate,long id) {
        var headers=jdbc.query("""
                SELECT TOP 1 *,CONVERT(varchar(23),created_at,126)+'Z' AS created_utc,
                    CONVERT(varchar(23),updated_at,126)+'Z' AS updated_utc,
                    CONVERT(varchar(23),confirmed_at,126)+'Z' AS confirmed_utc,
                    CONVERT(varchar(23),published_at,126)+'Z' AS published_utc
                FROM dbo.ResultVersion WITH (HOLDLOCK) WHERE
                """+predicate,(rs,n) -> new ClinicalResultResponse.Result(rs.getLong("id"),rs.getInt("version_no"),
                    rs.getString("status"),Base64.getEncoder().encodeToString(rs.getBytes("version")),
                    rs.getString("description"),rs.getString("conclusion"),rs.getLong("authored_by"),
                    rs.getString("created_utc"),rs.getString("updated_utc"),List.of(),
                    rs.getObject("confirmed_by",Long.class),rs.getString("confirmed_utc"),
                    rs.getObject("published_by",Long.class),rs.getString("published_utc")),id);
        if(headers.isEmpty()) return null;
        var header=headers.getFirst();
        var values=jdbc.query("""
                SELECT v.*,a.code FROM dbo.ResultValue v LEFT JOIN dbo.ServiceAnalyte a ON a.id=v.analyte_id
                WHERE v.result_version_id=? ORDER BY v.sort_order,v.line_no
                """,(rs,n) -> new ClinicalResultResponse.Value(rs.getLong("id"),rs.getInt("line_no"),
                    rs.getObject("analyte_id",Long.class),rs.getString("code"),rs.getString("analyte_name"),
                    rs.getBigDecimal("numeric_value"),rs.getString("text_value"),rs.getString("unit"),
                    rs.getString("reference_text"),rs.getString("abnormal_flag"),rs.getInt("sort_order")),header.id());
        return new ClinicalResultResponse.Result(header.id(),header.versionNo(),header.status(),header.version(),
                header.description(),header.conclusion(),header.authoredBy(),header.createdAt(),header.updatedAt(),values,
                header.confirmedBy(),header.confirmedAt(),header.publishedBy(),header.publishedAt());
    }

    public long create(long orderId,long actorId,LocalDateTime now) {
        return jdbc.queryForObject("""
                INSERT dbo.ResultVersion(order_id,version_no,status,authored_by,created_at,updated_at)
                OUTPUT INSERTED.id VALUES (?,1,'DRAFT',?,?,?)
                """,Long.class,orderId,actorId,now,now);
    }

    public int update(long id,byte[] version,String description,String conclusion,LocalDateTime now) {
        return jdbc.update("""
                UPDATE dbo.ResultVersion SET description=?,conclusion=?,updated_at=?
                WHERE id=? AND version=? AND status='DRAFT'
                """,description,conclusion,now,id,version);
    }

    public void removeValue(long resultId,long valueId) {
        jdbc.update("DELETE dbo.ResultValue WHERE result_version_id=? AND id=?",resultId,valueId);
    }

    public void updateValue(long resultId,long valueId,ClinicalResultSaveRequest.Value value,LocalDateTime now) {
        // Retain the snapshot and stable row ID when saving an existing analyte again.
        jdbc.update("""
                UPDATE dbo.ResultValue SET numeric_value=?,text_value=?,updated_at=?
                WHERE result_version_id=? AND id=?
                """,value.numericValue(),value.textValue(),now,resultId,valueId);
    }

    public void insertValue(long resultId,int lineNo,Analyte analyte,ClinicalResultSaveRequest.Value value,LocalDateTime now) {
        jdbc.update("""
                INSERT dbo.ResultValue(result_version_id,line_no,analyte_id,analyte_name,numeric_value,
                    text_value,unit,reference_text,sort_order,created_at,updated_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?)
                """,resultId,lineNo,analyte.id(),analyte.name(),value.numericValue(),value.textValue(),
                analyte.unit(),analyte.referenceText(),analyte.sortOrder(),now,now);
    }

    public Receipt receipt(String key) {
        return jdbc.query("""
                SELECT account_id,request_hash,resource_id FROM dbo.CommandReceipt
                WHERE command_type='CLINICAL_RESULT_DRAFT_SAVE' AND idempotency_key=? AND resource_type='ResultVersion'
                """,(rs,n) -> new Receipt(rs.getLong("account_id"),rs.getString("request_hash"),rs.getLong("resource_id")),key)
                .stream().findFirst().orElse(null);
    }

    public void record(long actorId,long resultId,String key,String hash,boolean created,LocalDateTime now) {
        jdbc.update("""
                INSERT dbo.AuditEvent(actor_id,actor_type,action,entity_type,entity_id,occurred_at,correlation_id)
                VALUES (?,'USER',?,'ResultVersion',?,?,?)
                """,actorId,created?"CLINICAL_RESULT_DRAFT_CREATED":"CLINICAL_RESULT_DRAFT_SAVED",resultId,now,UUID.randomUUID().toString());
        jdbc.update("""
                INSERT dbo.CommandReceipt(account_id,command_type,idempotency_key,request_hash,resource_type,resource_id)
                VALUES (?,'CLINICAL_RESULT_DRAFT_SAVE',?,?,'ResultVersion',?)
                """,actorId,key,hash,resultId);
    }

    public record Context(long id,long encounterId,long serviceId,String resultType,String status,
            String encounterStatus,String version,LocalDateTime startedAt,LocalDateTime expiresAt,
            LocalDateTime fullyPaidAt,Long queueId,Long roomId,Long acceptedBy,String queueStatus,boolean staffActive) { }
    public record Receipt(long accountId,String hash,long resultId) { }
}
