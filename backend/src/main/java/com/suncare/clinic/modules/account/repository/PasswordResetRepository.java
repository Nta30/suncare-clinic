package com.suncare.clinic.modules.account.repository;

import com.suncare.clinic.common.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.UUID;

@Repository
public class PasswordResetRepository {
    private final JdbcTemplate jdbc;
    public PasswordResetRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    public boolean available() {
        return jdbc.queryForObject("SELECT CASE WHEN OBJECT_ID('dbo.PasswordResetChallenge','U') IS NULL THEN 0 ELSE 1 END",Integer.class)==1;
    }

    public void lockRate(String kind,String hash) {
        Integer result=jdbc.queryForObject("""
                DECLARE @result int;
                IF @@TRANCOUNT=0 BEGIN TRANSACTION;
                EXEC @result=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
                SELECT @result;
                """,Integer.class,"password-reset:"+kind+":"+hash);
        if (result==null || result<0) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"PASSWORD_RESET_BUSY","Hãy thử lại sau ít phút.");
    }

    public boolean rateAllowed(String loginHash,String ipHash) {
        return jdbc.queryForObject("""
                SELECT CASE WHEN
                  (SELECT COUNT(*) FROM dbo.PasswordResetChallenge WHERE login_hash=? AND created_at>DATEADD(hour,-1,SYSUTCDATETIME()))<5
                  AND NOT EXISTS(SELECT 1 FROM dbo.PasswordResetChallenge WHERE login_hash=? AND created_at>DATEADD(second,-60,SYSUTCDATETIME()))
                  AND (SELECT COUNT(*) FROM dbo.PasswordResetChallenge WHERE ip_hash=? AND created_at>DATEADD(hour,-1,SYSUTCDATETIME()))<30
                THEN 1 ELSE 0 END
                """,Integer.class,loginHash,loginHash,ipHash)==1;
    }

    public Target target(String column,Object value) {
        // Only these two server-owned column names are allowed into SQL.
        if (!java.util.Set.of("id","login_name").contains(column)) throw new IllegalArgumentException("Invalid account lookup");
        var rows=jdbc.query("SELECT id,password_hash,account_type,patient_id,staff_id,status,version FROM dbo.Account WITH(UPDLOCK,HOLDLOCK) WHERE "+column+"=?",
                (rs,n)->new AccountRow(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getObject(4,Long.class),rs.getObject(5,Long.class),rs.getString(6),rs.getBytes(7)),value);
        if (rows.isEmpty()) return null;
        var account=rows.getFirst();
        if (!"ACTIVE".equals(account.status()) || jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.AccountRole ar WITH(UPDLOCK,HOLDLOCK)
                JOIN dbo.Role r ON r.id=ar.role_id WHERE ar.account_id=? AND r.code='SYSTEM_ADMIN'
                """,Integer.class,account.id())>0) return null;
        boolean patient="PATIENT".equals(account.type());
        if (!patient && !"STAFF".equals(account.type())) return null;
        Long profileId=patient?account.patientId():account.staffId();
        if (profileId==null) return null;
        var emails=jdbc.query("SELECT email FROM dbo."+(patient?"Patient":"Staff")+" WITH(UPDLOCK,HOLDLOCK) WHERE id=? AND is_active=1",
                (rs,n)->rs.getString(1),profileId);
        if (emails.isEmpty() || emails.getFirst()==null || emails.getFirst().isBlank()) return null;
        return new Target(account.id(),account.type(),account.passwordHash(),emails.getFirst().strip(),account.version());
    }

    public void create(UUID id,Target target,String loginHash,String ipHash,String emailHash,String otpHash) {
        jdbc.update("""
                INSERT dbo.PasswordResetChallenge(id,account_id,login_hash,ip_hash,email_hash,otp_hash,account_version,expires_at)
                VALUES (?,?,?,?,?,?,?,DATEADD(minute,10,SYSUTCDATETIME()))
                """,id,target==null?null:target.id(),loginHash,ipHash,emailHash,otpHash,target==null?null:target.version());
    }

    public Long accountId(UUID id) {
        var rows=jdbc.query("SELECT account_id FROM dbo.PasswordResetChallenge WHERE id=?",(rs,n)->rs.getObject(1,Long.class),id);
        return rows.isEmpty()?null:rows.getFirst();
    }

    public Challenge lockChallenge(UUID id) {
        return jdbc.query("""
                SELECT account_id,email_hash,otp_hash,account_version,attempts,
                  CASE WHEN consumed_at IS NULL AND expires_at>SYSUTCDATETIME() AND attempts<5 THEN 1 ELSE 0 END
                FROM dbo.PasswordResetChallenge WITH(UPDLOCK,HOLDLOCK) WHERE id=?
                """,(rs,n)->new Challenge(rs.getObject(1,Long.class),rs.getString(2),rs.getString(3),rs.getBytes(4),rs.getInt(5),rs.getBoolean(6)),id)
                .stream().findFirst().orElse(null);
    }

    public void failedAttempt(UUID id) {
        jdbc.update("UPDATE dbo.PasswordResetChallenge SET attempts=attempts+1 WHERE id=? AND consumed_at IS NULL AND attempts<5",id);
    }

    public void verified(UUID id,String resetTokenHash) {
        // Replace the OTP proof, without extending the original expiry or storing the raw token.
        jdbc.update("UPDATE dbo.PasswordResetChallenge SET otp_hash=?,attempts=0 WHERE id=?",resetTokenHash,id);
    }

    public void consume(UUID id) {
        jdbc.update("UPDATE dbo.PasswordResetChallenge SET consumed_at=SYSUTCDATETIME() WHERE id=? AND consumed_at IS NULL",id);
    }

    public void consumeAll(long accountId) {
        jdbc.update("UPDATE dbo.PasswordResetChallenge SET consumed_at=SYSUTCDATETIME() WHERE account_id=? AND consumed_at IS NULL",accountId);
    }

    public void reset(long accountId,String passwordHash) {
        jdbc.update("UPDATE dbo.Account SET password_hash=? WHERE id=?",passwordHash,accountId);
        jdbc.update("UPDATE dbo.AuthToken SET revoked_at=SYSUTCDATETIME() WHERE account_id=? AND revoked_at IS NULL",accountId);
        consumeAll(accountId);
        jdbc.update("""
                INSERT dbo.AuditEvent(actor_id,actor_type,action,entity_type,entity_id,occurred_at,correlation_id)
                VALUES (NULL,'SYSTEM','ACCOUNT_PASSWORD_RESET','Account',?,SYSUTCDATETIME(),?)
                """,accountId,UUID.randomUUID().toString());
    }

    private record AccountRow(long id,String passwordHash,String type,Long patientId,Long staffId,String status,byte[] version) { }
    public record Target(long id,String type,String passwordHash,String email,byte[] version) {
        @Override public String toString() { return "ResetTarget[REDACTED]"; }
    }
    public record Challenge(Long accountId,String emailHash,String otpHash,byte[] accountVersion,int attempts,boolean usable) {
        @Override public String toString() { return "ResetChallenge[REDACTED]"; }
    }
}
