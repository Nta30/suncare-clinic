-- PROPOSAL ONLY. Not in Flyway's migration directory. Tested only on the isolated clone.
-- Existing V1-V30 and old rows remain unchanged. No defaults/backfill for historical rows.
CREATE TABLE dbo.DemoDailyCounter (
    entity_kind varchar(16) NOT NULL,
    business_day date NOT NULL,
    scope_id bigint NOT NULL,
    last_number int NOT NULL,
    CONSTRAINT PK_DemoDailyCounter PRIMARY KEY(entity_kind,business_day,scope_id),
    CONSTRAINT CK_DemoDailyCounter_number CHECK(last_number > 0),
    CONSTRAINT CK_DemoDailyCounter_kind CHECK(entity_kind IN ('ENCOUNTER','LAB'))
);
CREATE TABLE dbo.DemoNumberReservation (
    id bigint IDENTITY PRIMARY KEY,
    entity_kind varchar(16) NOT NULL,
    business_day date NOT NULL,
    scope_id bigint NOT NULL,
    daily_number int NOT NULL,
    request_key varchar(64) NOT NULL,
    request_hash varchar(64) NOT NULL,
    status varchar(16) NOT NULL,
    encounter_id bigint NULL,
    queue_entry_id bigint NULL,
    created_at datetime2(3) NOT NULL DEFAULT SYSUTCDATETIME(),
    CONSTRAINT UQ_DemoNumberReservation_request UNIQUE(request_key),
    CONSTRAINT UQ_DemoNumberReservation_number UNIQUE(entity_kind,business_day,scope_id,daily_number),
    CONSTRAINT FK_DemoNumberReservation_encounter FOREIGN KEY(encounter_id) REFERENCES dbo.Encounter(id),
    CONSTRAINT FK_DemoNumberReservation_queue FOREIGN KEY(queue_entry_id) REFERENCES dbo.ClinicalQueueEntry(id),
    CONSTRAINT CK_DemoNumberReservation_status CHECK(status IN ('RESERVED','ATTACHED','VOID')),
    CONSTRAINT CK_DemoNumberReservation_number CHECK(daily_number>0),
    CONSTRAINT CK_DemoNumberReservation_kind CHECK(entity_kind IN ('ENCOUNTER','LAB')),
    CONSTRAINT CK_DemoNumberReservation_target CHECK(
      (status IN ('RESERVED','VOID') AND encounter_id IS NULL AND queue_entry_id IS NULL)
      OR (status='ATTACHED' AND entity_kind='ENCOUNTER' AND encounter_id IS NOT NULL AND queue_entry_id IS NULL)
      OR (status='ATTACHED' AND entity_kind='LAB' AND encounter_id IS NULL AND queue_entry_id IS NOT NULL))
);
ALTER TABLE dbo.Encounter ADD business_day date NULL,daily_number int NULL;
GO
CREATE UNIQUE INDEX UX_Encounter_daily_number ON dbo.Encounter(business_day,daily_number)
WHERE business_day IS NOT NULL AND daily_number IS NOT NULL;
ALTER TABLE dbo.Encounter ADD CONSTRAINT CK_Encounter_daily_number CHECK(
 (business_day IS NULL AND daily_number IS NULL) OR (business_day IS NOT NULL AND daily_number IS NOT NULL AND daily_number>0));
ALTER TABLE dbo.ClinicalQueueEntry ADD business_day date NULL,daily_number int NULL;
GO
CREATE UNIQUE INDEX UX_ClinicalQueueEntry_daily_number ON dbo.ClinicalQueueEntry(room_id,business_day,daily_number)
WHERE business_day IS NOT NULL AND daily_number IS NOT NULL;
ALTER TABLE dbo.ClinicalQueueEntry ADD CONSTRAINT CK_ClinicalQueueEntry_daily_number CHECK(
 (business_day IS NULL AND daily_number IS NULL) OR (business_day IS NOT NULL AND daily_number IS NOT NULL AND daily_number>0));
GO
CREATE TRIGGER dbo.TR_Encounter_daily_number_immutable ON dbo.Encounter AFTER UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE d.daily_number IS NOT NULL
   AND (i.daily_number IS NULL OR i.business_day IS NULL OR i.daily_number<>d.daily_number OR i.business_day<>d.business_day))
   THROW 51001,'Encounter daily number is immutable',1;
END;
GO
CREATE TRIGGER dbo.TR_Queue_daily_number_immutable ON dbo.ClinicalQueueEntry AFTER UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE d.daily_number IS NOT NULL
   AND (i.daily_number IS NULL OR i.business_day IS NULL OR i.daily_number<>d.daily_number OR i.business_day<>d.business_day OR i.room_id<>d.room_id))
   THROW 51002,'LAB daily number is immutable',1;
END;
