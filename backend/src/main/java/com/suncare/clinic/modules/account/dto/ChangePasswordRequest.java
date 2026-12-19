package com.suncare.clinic.modules.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChangePasswordRequest(
        @NotBlank(message = "Nhập mật khẩu hiện tại.") @Size(max = 72, message = "Mật khẩu hiện tại tối đa 72 ký tự.") String currentPassword,
        @NotBlank(message = "Nhập mật khẩu mới.") @Size(min = 8, max = 72, message = "Mật khẩu mới cần từ 8 đến 72 ký tự.") String newPassword,
        @NotBlank(message = "Nhập xác nhận mật khẩu mới.") @Size(max = 72, message = "Xác nhận mật khẩu tối đa 72 ký tự.") String confirmPassword) {
    @Override
    public String toString() {
        return "ChangePasswordRequest[REDACTED]";
    }
}
