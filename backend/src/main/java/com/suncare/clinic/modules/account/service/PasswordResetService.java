package com.suncare.clinic.modules.account.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.ForgotPasswordRequest;
import com.suncare.clinic.modules.account.dto.ResetPasswordRequest;
import com.suncare.clinic.modules.account.dto.VerifyPasswordResetRequest;
import com.suncare.clinic.modules.account.repository.AccountAuthRepository;
import com.suncare.clinic.modules.account.repository.PasswordResetRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

@Service
public class PasswordResetService {
    private static final Logger LOG=LoggerFactory.getLogger(PasswordResetService.class);
    private final PasswordResetRepository resets;
    private final AccountAuthRepository accounts;
    private final PasswordResetMailer mailer;
    private final TaskExecutor executor;
    private final TransactionTemplate transaction;
    private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder();
    private final SecureRandom random=new SecureRandom();
    private final boolean enabled;
    private final byte[] secret;

    public PasswordResetService(PasswordResetRepository resets,AccountAuthRepository accounts,PasswordResetMailer mailer,
            @Qualifier("passwordResetMailExecutor") TaskExecutor executor,PlatformTransactionManager manager,
            @Value("${suncare.account.password-reset-enabled:false}") boolean enabled,
            @Value("${suncare.account.password-reset-secret:}") String secret) {
        this.resets=resets; this.accounts=accounts; this.mailer=mailer; this.executor=executor;
        this.transaction=new TransactionTemplate(manager); this.enabled=enabled;
        this.secret=secret.getBytes(StandardCharsets.UTF_8);
    }

    public Requested request(ForgotPasswordRequest request,String remoteAddress) {
        requireReady();
        UUID id=UUID.randomUUID();
        String otp=String.format(Locale.ROOT,"%06d",random.nextInt(1000000));
        String loginHash=hash("login:"+normalize(request.loginName()));
        String ipHash=hash("ip:"+remoteAddress);
        String destination=transaction.execute(status -> {
            // Stable lock order across all requests; limits apply to unknown/admin logins too.
            resets.lockRate("ip",ipHash);
            resets.lockRate("login",loginHash);
            if (!resets.rateAllowed(loginHash,ipHash)) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "PASSWORD_RESET_RATE_LIMIT","Vui lòng chờ ít nhất 60 giây; mỗi tài khoản tối đa 5 yêu cầu mỗi giờ.");
            var target=resets.target("login_name",normalize(request.loginName()));
            if (target!=null) resets.consumeAll(target.id());
            String emailHash=hash(target==null?"missing-email:"+id:"email:"+normalize(target.email()));
            resets.create(id,target,loginHash,ipHash,emailHash,hash("otp:"+id+":"+otp));
            return target==null?null:target.email();
        });
        try {
            // Queue both real and dummy requests; SMTP timing must not reveal account existence.
            executor.execute(() -> {
                if (destination==null) return;
                try { mailer.send(destination,otp); }
                catch (RuntimeException failure) {
                    LOG.warn("Password reset mail not confirmed for challenge {}",id);
                    try { transaction.executeWithoutResult(status -> resets.consume(id)); }
                    catch (RuntimeException ignored) { LOG.warn("Password reset mail invalidation pending for challenge {}",id); }
                }
            });
        } catch (org.springframework.core.task.TaskRejectedException failure) {
            transaction.executeWithoutResult(status -> resets.consume(id));
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"PASSWORD_RESET_BUSY","Dịch vụ gửi mã đang bận. Hãy thử lại sau.");
        }
        return new Requested(id,600,maskedEmail(destination,loginHash),"Nếu tài khoản được hỗ trợ, mã xác nhận sẽ được gửi tới email đã lưu. Hãy kiểm tra cả thư rác.");
    }

    public Verified verify(VerifyPasswordResetRequest request) {
        requireReady();
        Long accountId=resets.accountId(request.challengeId());
        byte[] bytes=new byte[32];
        random.nextBytes(bytes);
        String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Integer minimum=transaction.execute(status -> {
            if (accountId!=null) accounts.lockAccount(accountId);
            var challenge=resets.lockChallenge(request.challengeId());
            if (challenge==null || !challenge.usable()) return null;
            if (!constantEquals(challenge.otpHash(),hash("otp:"+request.challengeId()+":"+request.otp()))) {
                resets.failedAttempt(request.challengeId());
                return null;
            }
            var target=validTarget(accountId,challenge);
            if (target==null) {
                resets.consume(request.challengeId());
                return null;
            }
            resets.verified(request.challengeId(),hash("reset-token:"+request.challengeId()+":"+token));
            return "STAFF".equals(target.type())?12:8;
        });
        if (minimum==null) throw invalid();
        return new Verified(token,minimum);
    }

    public void reset(ResetPasswordRequest request) {
        requireReady();
        if (!request.newPassword().equals(request.confirmPassword())) throw bad("PASSWORD_CONFIRMATION_MISMATCH","Xác nhận mật khẩu mới không khớp.");
        if (request.newPassword().getBytes(StandardCharsets.UTF_8).length>72) throw bad("PASSWORD_POLICY","Mật khẩu tối đa 72 byte UTF-8.");
        Long accountId=resets.accountId(request.challengeId());
        // Return validation outcomes after commit so bad OTP attempts cannot roll back their counter.
        Outcome outcome=transaction.execute(status -> {
            if (accountId!=null) accounts.lockAccount(accountId);
            var challenge=resets.lockChallenge(request.challengeId());
            if (challenge==null || !challenge.usable()) return Outcome.INVALID;
            if (!constantEquals(challenge.otpHash(),hash("reset-token:"+request.challengeId()+":"+request.resetToken()))) {
                resets.failedAttempt(request.challengeId());
                return Outcome.INVALID;
            }
            var target=validTarget(accountId,challenge);
            if (target==null) {
                resets.consume(request.challengeId());
                return Outcome.INVALID;
            }
            int minimum="STAFF".equals(target.type())?12:8;
            if (request.newPassword().length()<minimum) return Outcome.POLICY;
            if (passwords.matches(request.newPassword(),target.passwordHash())) return Outcome.REUSED;
            resets.reset(target.id(),passwords.encode(request.newPassword()));
            return Outcome.SUCCESS;
        });
        if (outcome==Outcome.INVALID) throw invalid();
        if (outcome==Outcome.POLICY) throw bad("PASSWORD_POLICY","Tài khoản nhân viên cần mật khẩu ít nhất 12 ký tự.");
        if (outcome==Outcome.REUSED) throw bad("PASSWORD_REUSED","Mật khẩu mới phải khác mật khẩu hiện tại.");
    }

    private PasswordResetRepository.Target validTarget(Long accountId,PasswordResetRepository.Challenge challenge) {
        var target=accountId==null?null:resets.target("id",accountId);
        if (target==null || !accountId.equals(challenge.accountId())
                || !Arrays.equals(target.version(),challenge.accountVersion())
                || !constantEquals(challenge.emailHash(),hash("email:"+normalize(target.email())))) return null;
        return target;
    }

    private String maskedEmail(String email,String loginHash) {
        if (email==null || email.lastIndexOf('@')<1) {
            String mask=hash("mask:"+loginHash).substring(0,4);
            return mask+"***@gmail.com";
        }
        int at=email.lastIndexOf('@');
        return email.substring(0,Math.min(4,at))+"***"+email.substring(at);
    }

    private ApiException invalid() {
        return bad("PASSWORD_RESET_INVALID","Mã hoặc phiên xác minh không hợp lệ, đã hết hạn hoặc đã dùng. Hãy yêu cầu mã mới nếu cần.");
    }

    private void requireReady() {
        if (!enabled || secret.length<32 || !mailer.available() || !resets.available())
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"PASSWORD_RESET_UNAVAILABLE","Chức năng khôi phục mật khẩu chưa sẵn sàng. Vui lòng liên hệ quản trị viên.");
    }

    private String normalize(String value) { return value.strip().toLowerCase(Locale.ROOT); }
    private String hash(String value) {
        try {
            var mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret,"HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) { throw new IllegalStateException("Cannot protect password reset challenge"); }
    }
    private boolean constantEquals(String left,String right) {
        return MessageDigest.isEqual(left.getBytes(StandardCharsets.US_ASCII),right.getBytes(StandardCharsets.US_ASCII));
    }
    private ApiException bad(String code,String message) { return new ApiException(HttpStatus.BAD_REQUEST,code,message); }
    private enum Outcome { SUCCESS, INVALID, POLICY, REUSED }
    public record Requested(UUID challengeId,int expiresIn,String maskedEmail,String message) { }
    public record Verified(String resetToken,int passwordMinimum) {
        @Override public String toString() { return "VerifiedPasswordReset[REDACTED]"; }
    }
}
