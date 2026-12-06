package com.suncare.clinic.modules.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ForgotPasswordRequest(
        @NotBlank @Size(max=100) String loginName) {
    @Override public String toString() { return "ForgotPasswordRequest[REDACTED]"; }
}
