package com.suncare.clinic.modules.clinical.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public class ClinicalOrderExpiryRepository {
    private final JdbcTemplate jdbc;
    public ClinicalOrderExpiryRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    public List<Long> candidates() {
        return jdbc.query("""
                SELECT TOP (100) id FROM dbo.ClinicalOrder
                WHERE fully_paid_at IS NOT NULL AND started_at IS NULL AND expires_at<=SYSUTCDATETIME()
                  AND status IN ('READY','QUEUED','ACCEPTED') ORDER BY expires_at,id
                """,(rs,n)->rs.getLong(1));
    }

    public Long encounterId(long orderId) {
        return jdbc.query("SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?",(rs,n)->rs.getLong(1),orderId)
                .stream().findFirst().orElse(null);
    }

    public void lock(long encounterId,long orderId) {
        // Shared with START/carryover. Do not acquire Appointment after these locks.
        jdbc.queryForList("SELECT id FROM dbo.Encounter WITH (UPDLOCK,HOLDLOCK) WHERE id=?",encounterId);
        jdbc.queryForList("SELECT id FROM dbo.ClinicalOrder WITH (UPDLOCK,HOLDLOCK) WHERE id=? AND encounter_id=?",orderId,encounterId);
    }

    public String eligibleStatus(long orderId) {
        // Read the SQL clock after waiting for locks, including the exact expiry boundary.
        return jdbc.query("""
                SELECT status FROM dbo.ClinicalOrder WHERE id=? AND fully_paid_at IS NOT NULL
                  AND started_at IS NULL AND expires_at<=SYSUTCDATETIME()
                  AND status IN ('READY','QUEUED','ACCEPTED')
                  AND NOT EXISTS (SELECT 1 FROM dbo.ResultVersion WHERE order_id=?)
                  AND NOT EXISTS (SELECT 1 FROM dbo.ClinicalQueueEntry WHERE order_id=? AND status IN ('STARTED','DONE'))
                """,(rs,n)->rs.getString(1),orderId,orderId,orderId).stream().findFirst().orElse(null);
    }

    public boolean validLine(long orderId,long encounterId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.InvoiceLine l WITH (UPDLOCK,HOLDLOCK)
                JOIN dbo.Invoice i ON i.id=l.invoice_id
                WHERE l.order_id=? AND l.status='ACTIVE' AND l.line_type='CLS'
                  AND i.encounter_id=? AND i.status='ISSUED'
                """,Integer.class,orderId,encounterId)==1;
    }
}
