-- Password recovery for patients and non-admin staff. No changes to existing accounts.
CREATE TABLE dbo.PasswordResetChallenge (
    id UNIQUEIDENTIFIER NOT NULL CONSTRAINT PK_PasswordResetChallenge PRIMARY KEY,
    account_id BIGINT NULL,
    login_hash CHAR(64) NOT NULL,
    ip_hash CHAR(64) NOT NULL,
    email_hash CHAR(64) NOT NULL,
    otp_hash CHAR(64) NOT NULL,
    account_version BINARY(8) NULL,
    attempts TINYINT NOT NULL CONSTRAINT DF_PasswordResetChallenge_attempts DEFAULT (0),
    created_at DATETIME2(3) NOT NULL CONSTRAINT DF_PasswordResetChallenge_created DEFAULT (SYSUTCDATETIME()),
    expires_at DATETIME2(3) NOT NULL,
    consumed_at DATETIME2(3) NULL,
    CONSTRAINT FK_PasswordResetChallenge_account FOREIGN KEY (account_id) REFERENCES dbo.Account(id),
    CONSTRAINT CK_PasswordResetChallenge_attempts CHECK (attempts BETWEEN 0 AND 5),
    CONSTRAINT CK_PasswordResetChallenge_expiry CHECK (expires_at > created_at),
    CONSTRAINT CK_PasswordResetChallenge_snapshot CHECK (
        (account_id IS NULL AND account_version IS NULL) OR (account_id IS NOT NULL AND account_version IS NOT NULL))
);
CREATE INDEX IX_PasswordResetChallenge_login_created ON dbo.PasswordResetChallenge(login_hash, created_at);
CREATE INDEX IX_PasswordResetChallenge_ip_created ON dbo.PasswordResetChallenge(ip_hash, created_at);
CREATE INDEX IX_PasswordResetChallenge_account ON dbo.PasswordResetChallenge(account_id, consumed_at);
