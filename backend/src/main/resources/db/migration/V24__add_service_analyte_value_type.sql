-- P27.b: explicit input type for each service analyte. No inferred default.
-- Both approved databases have an empty ServiceAnalyte catalog before V24.
-- Stop if an unexpected catalog needs an explicit, reviewed type mapping.
IF EXISTS (SELECT 1 FROM dbo.ServiceAnalyte)
    THROW 52701, 'ServiceAnalyte is not empty. Review existing value types before applying V24.', 1;

ALTER TABLE dbo.ServiceAnalyte ADD value_type VARCHAR(16) NOT NULL;

-- SQL Server compiles a batch before the new column exists; compile its CHECK afterwards.
EXEC(N'ALTER TABLE dbo.ServiceAnalyte WITH CHECK ADD CONSTRAINT CK_ServiceAnalyte_value_type
    CHECK (
        (value_type COLLATE Latin1_General_100_BIN2 = ''NUMERIC'' AND DATALENGTH(value_type) = 7)
        OR (value_type COLLATE Latin1_General_100_BIN2 = ''TEXT'' AND DATALENGTH(value_type) = 4)
    );');
