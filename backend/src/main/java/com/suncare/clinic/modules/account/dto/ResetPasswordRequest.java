package com.suncare.clinic.modules.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record ResetPasswordRequest(
        @NotNull UUID challengeId,
        @NotBlank @Pattern(regexp="[A-Za-z0-9_-]{43}",message="Cần xác minh OTP trước khi đặt mật khẩu.") String resetToken,
        @NotBlank @Size(min=8,max=72,message="Mật khẩu mới cần từ 8 đến 72 ký tự.") String newPassword,
        @NotBlank @Size(max=72) String confirmPassword) {
    @Override public String toString() { return "ResetPasswordRequest[REDACTED]"; }
}
