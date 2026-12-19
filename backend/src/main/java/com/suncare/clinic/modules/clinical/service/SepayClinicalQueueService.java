package com.suncare.clinic.modules.clinical.service;

import com.suncare.clinic.modules.encounter.repository.EncounterRepository;
import com.suncare.clinic.modules.scheduling.repository.WorkScheduleRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.UUID;

/** Automatic waiting is not acceptance or execution; no staff/patient-presence claim is created. */
@Service
public class SepayClinicalQueueService {
    private final JdbcTemplate db;
    private final EncounterRepository encounters;
    private final WorkScheduleRepository scheduling;
    public SepayClinicalQueueService(JdbcTemplate db, EncounterRepository encounters, WorkScheduleRepository scheduling) {
        this.db=db; this.encounters=encounters; this.scheduling=scheduling;
    }
    public void lockScheduling() { scheduling.lockMutation(); }
    public void enqueue(long encounterId) {
        if(!encounters.billingSettled(encounterId)) return;
        // Prefer the doctor's valid room; otherwise use stable room-code order, without assigning staff.
        var candidates=db.query("""
                SELECT o.id,available.room_id FROM dbo.ClinicalOrder o WITH (UPDLOCK,HOLDLOCK)
                CROSS APPLY (SELECT TOP (1) r.id room_id FROM dbo.Room r
                    JOIN dbo.Department d ON d.id=r.department_id
                    JOIN dbo.RoomService rs ON rs.room_id=r.id AND rs.service_id=o.service_id
                    WHERE r.department_id=o.performing_department_id AND r.room_type='LAB' AND r.is_active=1
                      AND d.department_type='LAB' AND d.is_active=1 AND rs.is_active=1
                    ORDER BY CASE WHEN r.id=o.requested_room_id THEN 0 ELSE 1 END,r.code,r.id) available
                WHERE o.encounter_id=? AND o.status='READY' AND o.fully_paid_at IS NOT NULL
                  AND o.started_at IS NULL AND o.expires_at>SYSUTCDATETIME()
                  AND NOT EXISTS (SELECT 1 FROM dbo.ClinicalQueueEntry q WHERE q.order_id=o.id AND q.status IN ('WAITING','ACCEPTED','STARTED'))
                ORDER BY o.id
                """,(rs,n)->new long[]{rs.getLong(1),rs.getLong(2)},encounterId);
        for(var candidate:candidates) {
            long order=candidate[0];
            db.update("""
                    INSERT dbo.ClinicalQueueEntry(order_id,room_id,checked_in_by,checked_in_at,status)
                    VALUES (?,?,NULL,SYSUTCDATETIME(),'WAITING')
                    """,order,candidate[1]);
            db.update("UPDATE dbo.ClinicalOrder SET status='QUEUED',updated_at=SYSUTCDATETIME() WHERE id=? AND status='READY'",order);
            db.update("""
                    INSERT dbo.ClinicalOrderEvent(order_id,from_status,to_status,occurred_at,reason)
                    VALUES (?,'READY','QUEUED',SYSUTCDATETIME(),N'Hệ thống tự xếp hàng sau thanh toán SePay đủ điều kiện')
                    """,order);
            db.update("""
                    INSERT dbo.AuditEvent(actor_type,action,entity_type,entity_id,occurred_at,correlation_id)
                    VALUES ('SYSTEM','SEPAY_CLINICAL_QUEUED','ClinicalOrder',?,SYSUTCDATETIME(),?)
                    """,order,UUID.randomUUID().toString());
        }
    }
    public int awaitingRoom(long encounterId) {
        if(!encounters.billingSettled(encounterId)) return 0;
        return db.queryForObject("""
                SELECT COUNT(*) FROM dbo.ClinicalOrder o WHERE o.encounter_id=? AND o.status='READY'
                AND o.fully_paid_at IS NOT NULL AND o.expires_at>SYSUTCDATETIME() AND o.started_at IS NULL
                AND NOT EXISTS (SELECT 1 FROM dbo.Room r JOIN dbo.Department d ON d.id=r.department_id
                    JOIN dbo.RoomService rs ON rs.room_id=r.id AND rs.service_id=o.service_id
                    WHERE r.department_id=o.performing_department_id AND r.room_type='LAB' AND r.is_active=1
                    AND d.department_type='LAB' AND d.is_active=1 AND rs.is_active=1)
                """,Integer.class,encounterId);
    }
}
