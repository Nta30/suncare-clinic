-- Preserve existing CASH/MOMO history. SePay uses the existing receipt/allocation model.
ALTER TABLE dbo.PaymentRequest DROP CONSTRAINT CK_PaymentRequest_provider;
ALTER TABLE dbo.PaymentRequest ADD CONSTRAINT CK_PaymentRequest_provider CHECK (provider IN ('MOMO','SEPAY'));
ALTER TABLE dbo.PaymentEvent DROP CONSTRAINT CK_PaymentEvent_provider;
ALTER TABLE dbo.PaymentEvent ADD CONSTRAINT CK_PaymentEvent_provider CHECK (provider IN ('MOMO','SEPAY'));
ALTER TABLE dbo.Payment DROP CONSTRAINT CK_Payment_method;
ALTER TABLE dbo.Payment ADD CONSTRAINT CK_Payment_method CHECK (method IN ('MOMO','CASH','SEPAY'));

-- Automatic waiting entries have no human check-in actor. Existing rows remain unchanged.
ALTER TABLE dbo.ClinicalQueueEntry ALTER COLUMN checked_in_by BIGINT NULL;
