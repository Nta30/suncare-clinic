package com.suncare.clinic.modules.appointment.controller;

import com.suncare.clinic.modules.appointment.dto.OnlineAppointmentSlotResponse;
import com.suncare.clinic.modules.appointment.service.OnlineAppointmentSearchService;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OnlineAppointmentSearchController {
    private final OnlineAppointmentSearchService search;

    public OnlineAppointmentSearchController(OnlineAppointmentSearchService search) {
        this.search = search;
    }

    @GetMapping("/api/appointments/online/slots")
    public List<OnlineAppointmentSlotResponse> availability(@RequestParam long specialtyId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam long shiftId, @RequestParam(required = false) Long doctorId) {
        return search.availability(specialtyId, date, shiftId, doctorId);
    }
}
