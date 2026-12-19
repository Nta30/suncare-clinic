-- R07.b.3: read-only DATA gate for the independent V28 trial database.
-- No DDL/DML, migration authorization, automatic cleanup, or patient data export.
-- Run in backend/ using the documented SqlClient runner; stop writers separately.
-- Preserve caller session options: JDBC commands depend on affected-row counts.
IF DB_NAME() <> N'SuncareClinicMigrationTest'
    THROW 51000, 'CONTRACTION_WRONG_DATABASE', 1;

-- Immutable source checksums at V28. Any drift/new history requires a new review.
IF (SELECT COUNT_BIG(*) FROM dbo.flyway_schema_history) <> 28
    OR EXISTS (SELECT 1 FROM dbo.flyway_schema_history WHERE success <> 1)
    THROW 51001, 'CONTRACTION_HISTORY_NOT_V28', 1;
IF (SELECT COUNT_BIG(*) FROM dbo.flyway_schema_history h JOIN (VALUES
    ('1',1172859871),
    ('2',-953547672),
    ('3',-323172819),
    ('4',902064086),
    ('5',-1210829156),
    ('6',713728471),
    ('7',1988902032),
    ('8',-1698506766),
    ('9',-1903256590),
    ('10',1741262943),
    ('11',-1699416521),
    ('12',-1413118033),
    ('13',1149028157),
    ('14',-1982643913),
    ('15',-494253850),
    ('16',-1058937932),
    ('17',407417545),
    ('18',122473097),
    ('19',1495121737),
    ('20',374807758),
    ('21',-330445727),
    ('22',-1225627889),
    ('23',823334896),
    ('24',1516968922),
    ('25',2016199512),
    ('26',1466996400),
    ('27',-588688074),
    ('28',1811113608)
    ) expected(version,checksum) ON h.version=expected.version AND h.checksum=expected.checksum) <> 28
    THROW 51002, 'CONTRACTION_CHECKSUM_MISMATCH', 1;

DECLARE @report nvarchar(max) = (
    SELECT metric, policy, row_count FROM (
        SELECT 'OnlineSlot' metric, 'BLOCK' policy, COUNT_BIG(*) row_count FROM dbo.OnlineSlot
        UNION ALL SELECT 'BookingHold','BLOCK',COUNT_BIG(*) FROM dbo.BookingHold
        UNION ALL SELECT 'SlotReservation','BLOCK',COUNT_BIG(*) FROM dbo.SlotReservation
        UNION ALL SELECT 'VideoSession','BLOCK',COUNT_BIG(*) FROM dbo.VideoSession
        UNION ALL SELECT 'VideoParticipation','BLOCK',COUNT_BIG(*) FROM dbo.VideoParticipation
        UNION ALL SELECT 'RefundRequest','BLOCK',COUNT_BIG(*) FROM dbo.RefundRequest
        UNION ALL SELECT 'Refund','BLOCK',COUNT_BIG(*) FROM dbo.Refund
        UNION ALL SELECT 'Appointment_legacy_source','BLOCK',COUNT_BIG(*) FROM dbo.Appointment
            WHERE visit_mode <> 'ONSITE' OR hold_id IS NOT NULL OR online_slot_id IS NOT NULL OR onsite_assignment_id IS NULL
        UNION ALL SELECT 'Invoice_unsupported_source','BLOCK',COUNT_BIG(*) FROM dbo.Invoice i
            LEFT JOIN dbo.Encounter e ON e.id=i.encounter_id LEFT JOIN dbo.Appointment a ON a.id=e.appointment_id
            WHERE i.hold_id IS NOT NULL OR e.id IS NULL OR a.id IS NULL OR a.visit_mode <> 'ONSITE'
        UNION ALL SELECT 'WorkAssignment_ONLINE','BLOCK',COUNT_BIG(*) FROM dbo.WorkAssignment WHERE mode='ONLINE'
        UNION ALL SELECT 'Room_ONLINE','BLOCK',COUNT_BIG(*) FROM dbo.Room WHERE room_type='ONLINE'
        UNION ALL SELECT 'ServicePrice_ONLINE','BLOCK',COUNT_BIG(*) FROM dbo.ServicePrice WHERE visit_mode='ONLINE'
        UNION ALL SELECT 'InvoiceLine_legacy_cancel_reason','BLOCK',COUNT_BIG(*) FROM dbo.InvoiceLine
            WHERE cancel_reason IN ('BOOKING_EXPIRED','APPOINTMENT_CANCELLED')
        UNION ALL SELECT 'PrevisitResponse_symptom_progression','BLOCK',COUNT_BIG(*) FROM dbo.PrevisitResponse
            WHERE symptom_progression IS NOT NULL
        UNION ALL SELECT 'KEEP_PrevisitResponse','KEEP',COUNT_BIG(*) FROM dbo.PrevisitResponse
        UNION ALL SELECT 'KEEP_Invoice','KEEP',COUNT_BIG(*) FROM dbo.Invoice
        UNION ALL SELECT 'KEEP_PaymentRequest','KEEP',COUNT_BIG(*) FROM dbo.PaymentRequest
        UNION ALL SELECT 'KEEP_PendingPaymentRequest','KEEP',COUNT_BIG(*) FROM dbo.PaymentRequest WHERE status IN ('CREATED','PENDING')
        UNION ALL SELECT 'KEEP_PaymentEvent','KEEP',COUNT_BIG(*) FROM dbo.PaymentEvent
        UNION ALL SELECT 'KEEP_UnprocessedPaymentEvent','KEEP',COUNT_BIG(*) FROM dbo.PaymentEvent WHERE processing_status IN ('RECEIVED','REVIEW')
        UNION ALL SELECT 'KEEP_Payment','KEEP',COUNT_BIG(*) FROM dbo.Payment
        UNION ALL SELECT 'KEEP_PaymentAllocation','KEEP',COUNT_BIG(*) FROM dbo.PaymentAllocation
        UNION ALL SELECT 'KEEP_UnallocatedPayment','KEEP',COUNT_BIG(*) FROM dbo.Payment p
            OUTER APPLY (SELECT COALESCE(SUM(a.amount),0) allocated FROM dbo.PaymentAllocation a WHERE a.payment_id=p.id) x
            WHERE p.amount > x.allocated
    ) metrics ORDER BY metric FOR JSON PATH
);
SELECT metric,policy,row_count,
       CASE WHEN policy='BLOCK' AND row_count>0 THEN 'BLOCKED' ELSE 'PRESERVE_OR_CLEAR' END finding,
       CAST(0 AS bit) migration_authorized
FROM OPENJSON(@report) WITH (metric varchar(80),policy varchar(8),row_count bigint)
ORDER BY metric;
IF EXISTS (SELECT 1 FROM OPENJSON(@report) WITH (policy varchar(8),row_count bigint)
           WHERE policy='BLOCK' AND row_count>0)
    THROW 51003, 'CONTRACTION_DATA_BLOCKED: retain history; do not clean automatically', 1;
-- Successful execution certifies only this data scan, not caller/schema/backup readiness.
