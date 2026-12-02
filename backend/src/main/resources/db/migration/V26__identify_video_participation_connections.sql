ALTER TABLE dbo.VideoParticipation ADD connection_id UNIQUEIDENTIFIER NULL;

EXEC(N'CREATE UNIQUE INDEX UX_VideoParticipation_connection
    ON dbo.VideoParticipation(session_id, account_id, connection_id)
    WHERE connection_id IS NOT NULL');
