package com.suncare.clinic.modules.appointment.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.appointment.dto.OnlinePrevisitRequest;
import com.suncare.clinic.modules.appointment.dto.OnlinePrevisitResponse;
import com.suncare.clinic.modules.appointment.service.OnlinePrevisitService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OnlinePrevisitController {
    private final OnlinePrevisitService declarations;

    public OnlinePrevisitController(OnlinePrevisitService declarations) {
        this.declarations = declarations;
    }

    @GetMapping("/api/patient/appointments/{appointmentId}/previsit")
    public OnlinePrevisitResponse patient(@AuthenticationPrincipal CurrentAccountResponse account, @PathVariable long appointmentId) {
        return declarations.forPatient(account, appointmentId);
    }

    @PostMapping("/api/patient/appointments/{appointmentId}/previsit")
    public OnlinePrevisitResponse submit(@AuthenticationPrincipal CurrentAccountResponse account, @PathVariable long appointmentId,
                                         @Valid @RequestBody OnlinePrevisitRequest request) {
        return declarations.submit(account, appointmentId, request);
    }

    @GetMapping("/api/doctor/appointments/{appointmentId}/previsit")
    public OnlinePrevisitResponse doctor(@AuthenticationPrincipal CurrentAccountResponse account, @PathVariable long appointmentId) {
        return declarations.forDoctor(account, appointmentId);
    }
}
