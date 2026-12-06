package com.suncare.clinic.modules.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;

public record VerifyPasswordResetRequest(
        @NotNull UUID challengeId,
        @NotBlank @Pattern(regexp="[0-9]{6}",message="OTP phải gồm 6 chữ số.") String otp) {
    @Override public String toString() { return "VerifyPasswordResetRequest[REDACTED]"; }
}
