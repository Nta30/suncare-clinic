package com.suncare.clinic.modules.account.controller;

import com.suncare.clinic.modules.account.dto.ForgotPasswordRequest;
import com.suncare.clinic.modules.account.dto.ResetPasswordRequest;
import com.suncare.clinic.modules.account.dto.VerifyPasswordResetRequest;
import com.suncare.clinic.modules.account.service.PasswordResetService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PasswordResetController {
    private final PasswordResetService service;
    public PasswordResetController(PasswordResetService service) { this.service=service; }

    @PostMapping("/api/auth/forgot-password")
    public ResponseEntity<PasswordResetService.Requested> request(@Valid @RequestBody ForgotPasswordRequest request,HttpServletRequest servlet) {
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .body(service.request(request,servlet.getRemoteAddr()));
    }

    @PostMapping("/api/auth/reset-password")
    public ResponseEntity<Void> reset(@Valid @RequestBody ResetPasswordRequest request) {
        service.reset(request);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/api/auth/verify-reset-otp")
    public ResponseEntity<PasswordResetService.Verified> verify(@Valid @RequestBody VerifyPasswordResetRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.verify(request));
    }
}
