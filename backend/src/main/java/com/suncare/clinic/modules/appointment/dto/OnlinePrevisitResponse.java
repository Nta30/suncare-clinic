package com.suncare.clinic.modules.appointment.dto;

import java.time.Instant;

public record OnlinePrevisitResponse(String symptoms, String symptomProgression, String currentMedications,
        String otherNotes, Instant submittedAt) {}
