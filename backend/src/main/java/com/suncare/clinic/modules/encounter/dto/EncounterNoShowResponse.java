package com.suncare.clinic.modules.encounter.dto;

public record EncounterNoShowResponse(long encounterId, String status, String reason, boolean replayed) {}
