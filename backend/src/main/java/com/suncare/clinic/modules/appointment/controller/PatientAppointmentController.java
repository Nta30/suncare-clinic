package com.suncare.clinic.modules.appointment.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.appointment.dto.AppointmentScheduleDetailResponse;
import com.suncare.clinic.modules.appointment.dto.AppointmentScheduleListItemResponse;
import com.suncare.clinic.modules.appointment.dto.OnlineAppointmentCancellationResponse;
import com.suncare.clinic.modules.appointment.service.AppointmentScheduleService;
import com.suncare.clinic.modules.appointment.service.OnlineAppointmentCancellationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/patient/appointments")
public class PatientAppointmentController {
    private final AppointmentScheduleService service;
    private final OnlineAppointmentCancellationService cancellations;

    public PatientAppointmentController(AppointmentScheduleService service, OnlineAppointmentCancellationService cancellations) {
        this.service = service;
        this.cancellations = cancellations;
    }

    @GetMapping
    public List<AppointmentScheduleListItemResponse> mine(
            @AuthenticationPrincipal CurrentAccountResponse account) {
        return service.patientAppointments(account);
    }

    @GetMapping("/{appointmentId}")
    public AppointmentScheduleDetailResponse detail(
            @AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long appointmentId) {
        return service.patientAppointment(account, appointmentId);
    }

    @PostMapping("/{appointmentId}/cancel")
    public OnlineAppointmentCancellationResponse cancel(@AuthenticationPrincipal CurrentAccountResponse account,
                                                         @PathVariable long appointmentId) {
        return cancellations.cancel(account, appointmentId);
    }

    @GetMapping("/{appointmentId}/cancel")
    public OnlineAppointmentCancellationResponse cancellationStatus(@AuthenticationPrincipal CurrentAccountResponse account,
                                                                     @PathVariable long appointmentId) {
        return cancellations.status(account, appointmentId);
    }
}
