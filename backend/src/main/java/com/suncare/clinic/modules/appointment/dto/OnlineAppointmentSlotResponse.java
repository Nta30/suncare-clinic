package com.suncare.clinic.modules.appointment.dto;

import java.time.Instant;

public record OnlineAppointmentSlotResponse(long slotId, long doctorId, String doctorName,
        String departmentName, String specialtyName, String roomCode, String roomName,
        Instant startsAt, Instant endsAt, String amount) {}
