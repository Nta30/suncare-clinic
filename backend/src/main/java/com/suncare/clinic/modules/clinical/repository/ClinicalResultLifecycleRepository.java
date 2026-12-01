package com.suncare.clinic.modules.clinical.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.time.LocalDateTime;
import java.util.UUID;

@Repository
public class ClinicalResultLifecycleRepository {
    private final JdbcTemplate jdbc;
    public ClinicalResultLifecycleRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void lockResult(long resultId) {
        jdbc.queryForList("SELECT id FROM dbo.ResultVersion WITH (UPDLOCK,HOLDLOCK) WHERE id=?",resultId);
    }

    public boolean validAnalytes(long resultId,long serviceId,boolean requireActive) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.ResultValue v LEFT JOIN dbo.ServiceAnalyte a WITH (HOLDLOCK) ON a.id=v.analyte_id
                WHERE v.result_version_id=? AND (a.id IS NULL OR a.service_id<>?
                    OR (?=1 AND (a.is_active=0
                        OR (a.value_type='NUMERIC' AND (v.numeric_value IS NULL OR v.text_value IS NOT NULL))
                        OR (a.value_type='TEXT' AND (v.text_value IS NULL OR v.numeric_value IS NOT NULL)))))
                """,Integer.class,resultId,serviceId,requireActive?1:0)==0;
    }

    public int confirm(long id,byte[] version,long actor,LocalDateTime now) {
        return jdbc.update("""
                UPDATE dbo.ResultVersion SET status='CONFIRMED',confirmed_by=?,confirmed_at=?,updated_at=?
                WHERE id=? AND version=? AND status='DRAFT' AND replaces_version_id IS NULL AND version_no=1
                """,actor,now,now,id,version);
    }

    public int publish(long id,byte[] version,long actor,LocalDateTime now) {
        return jdbc.update("""
                UPDATE dbo.ResultVersion SET status='PUBLISHED',published_by=?,published_at=?,updated_at=?
                WHERE id=? AND version=? AND status='CONFIRMED' AND replaces_version_id IS NULL AND version_no=1
                    AND confirmed_by IS NOT NULL AND confirmed_at<=?
                """,actor,now,now,id,version,now);
    }

    public int completeOrder(long id,byte[] version,LocalDateTime now) {
        return jdbc.update("UPDATE dbo.ClinicalOrder SET status='COMPLETED',completed_at=?,updated_at=? WHERE id=? AND version=? AND status='IN_PROGRESS'",now,now,id,version);
    }

    public int closeQueue(long queueId,long orderId,LocalDateTime now) {
        return jdbc.update("UPDATE dbo.ClinicalQueueEntry SET status='DONE',closed_at=?,updated_at=? WHERE id=? AND order_id=? AND status='STARTED'",now,now,queueId,orderId);
    }

    public Receipt receipt(String type,String key) {
        return jdbc.query("SELECT account_id,request_hash,resource_id FROM dbo.CommandReceipt WHERE command_type=? AND idempotency_key=? AND resource_type='ResultVersion'",
                (rs,n)->new Receipt(rs.getLong(1),rs.getString(2),rs.getLong(3)),type,key).stream().findFirst().orElse(null);
    }

    public void record(long actor,long resultId,String type,String key,String hash,LocalDateTime now) {
        jdbc.update("INSERT dbo.AuditEvent(actor_id,actor_type,action,entity_type,entity_id,occurred_at,correlation_id) VALUES (?,'USER',?,'ResultVersion',?,?,?)",
                actor,type,resultId,now,UUID.randomUUID().toString());
        jdbc.update("INSERT dbo.CommandReceipt(account_id,command_type,idempotency_key,request_hash,resource_type,resource_id) VALUES (?,?,?,?,'ResultVersion',?)",
                actor,type,key,hash,resultId);
    }

    public record Receipt(long accountId,String hash,long resultId) { }
}
