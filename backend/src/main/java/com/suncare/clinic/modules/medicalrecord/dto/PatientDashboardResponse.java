package com.suncare.clinic.modules.medicalrecord.dto;

import java.util.List;

public record PatientDashboardResponse(Profile patient, String generatedAt, long upcomingCount,
        long completedCount, long publishedResultCount, long issuedPrescriptionCount,
        List<Appointment> upcoming, Appointment latestAppointment,
        List<PatientMedicalRecordResponse.Summary> recentRecords, List<Update> updates) {
    public record Profile(String code, String fullName, String birthDate, String sex) { }
    public record Appointment(long id, String code, String startsAt, String endsAt, String status,
            String doctorName, String specialtyName, String roomName) { }
    public record Update(String type, long encounterId, String encounterCode, String title, String publishedAt) { }
}
