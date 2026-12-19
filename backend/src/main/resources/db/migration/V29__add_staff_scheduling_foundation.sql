-- Additive foundation only. Existing rooms remain unconfigured; consumers must
-- filter ACTIVE before cancellation/replacement commands are enabled.
ALTER TABLE dbo.Room ADD max_concurrent_staff INT NULL;
GO
ALTER TABLE dbo.Room WITH CHECK ADD CONSTRAINT CK_Room_max_concurrent_staff
    CHECK (max_concurrent_staff IS NULL OR
        (max_concurrent_staff > 0 AND (room_type <> 'CONSULTATION' OR max_concurrent_staff = 1)));

ALTER TABLE dbo.WorkSchedule ADD
    cancelled_at DATETIME2(3) NULL,
    cancelled_by BIGINT NULL,
    cancel_reason NVARCHAR(1000) NULL;
GO
ALTER TABLE dbo.WorkSchedule ADD CONSTRAINT FK_WorkSchedule_cancelled_by
    FOREIGN KEY (cancelled_by) REFERENCES dbo.Account(id);
ALTER TABLE dbo.WorkSchedule DROP CONSTRAINT CK_WorkSchedule_status;
ALTER TABLE dbo.WorkSchedule WITH CHECK ADD CONSTRAINT CK_WorkSchedule_status
    CHECK (status IN ('DRAFT', 'PUBLISHED', 'CANCELLED'));
ALTER TABLE dbo.WorkSchedule WITH CHECK ADD CONSTRAINT CK_WorkSchedule_cancellation
    CHECK ((status = 'CANCELLED' AND cancelled_at IS NOT NULL AND cancelled_by IS NOT NULL
            AND cancel_reason IS NOT NULL AND LEN(LTRIM(RTRIM(cancel_reason))) > 0
            AND published_at IS NULL AND published_by IS NULL)
        OR (status <> 'CANCELLED' AND cancelled_at IS NULL AND cancelled_by IS NULL AND cancel_reason IS NULL));

ALTER TABLE dbo.WorkAssignment ADD
    status VARCHAR(32) NOT NULL CONSTRAINT DF_WorkAssignment_status DEFAULT ('ACTIVE') WITH VALUES,
    cancelled_at DATETIME2(3) NULL,
    cancelled_by BIGINT NULL,
    cancel_reason NVARCHAR(1000) NULL,
    replaces_assignment_id BIGINT NULL;
GO
ALTER TABLE dbo.WorkAssignment WITH CHECK ADD CONSTRAINT CK_WorkAssignment_status
    CHECK (status IN ('ACTIVE', 'CANCELLED'));
ALTER TABLE dbo.WorkAssignment ADD CONSTRAINT FK_WorkAssignment_cancelled_by
    FOREIGN KEY (cancelled_by) REFERENCES dbo.Account(id);
ALTER TABLE dbo.WorkAssignment WITH CHECK ADD CONSTRAINT CK_WorkAssignment_cancellation
    CHECK ((status = 'CANCELLED' AND cancelled_at IS NOT NULL AND cancelled_by IS NOT NULL
            AND cancel_reason IS NOT NULL AND LEN(LTRIM(RTRIM(cancel_reason))) > 0)
        OR (status = 'ACTIVE' AND cancelled_at IS NULL AND cancelled_by IS NULL AND cancel_reason IS NULL));
ALTER TABLE dbo.WorkAssignment WITH CHECK ADD CONSTRAINT CK_WorkAssignment_not_self_replacement
    CHECK (replaces_assignment_id IS NULL OR replaces_assignment_id <> id);
-- Same schedule and at most one successor; no cascade or rewrite of prior IDs.
ALTER TABLE dbo.WorkAssignment ADD CONSTRAINT UQ_WorkAssignment_id_schedule UNIQUE (id, schedule_id);
ALTER TABLE dbo.WorkAssignment ADD CONSTRAINT FK_WorkAssignment_replaces
    FOREIGN KEY (replaces_assignment_id, schedule_id) REFERENCES dbo.WorkAssignment(id, schedule_id);
CREATE UNIQUE INDEX UX_WorkAssignment_replaces ON dbo.WorkAssignment(replaces_assignment_id)
    WHERE replaces_assignment_id IS NOT NULL;
