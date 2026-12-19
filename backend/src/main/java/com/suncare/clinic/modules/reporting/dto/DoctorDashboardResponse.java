package com.suncare.clinic.modules.reporting.dto;

import java.time.LocalDate;
import java.util.List;

public record DoctorDashboardResponse(LocalDate today, long assignedCount, long todayCount,
        long waitingCount, long inProgressCount, long waitingClsCount, long reviewCount,
        long unfinishedCount, List<Visit> todayVisits, List<Visit> pendingVisits, List<Shift> upcomingShifts) {
    public record Visit(long id, String code, String patientCode, String patientName, String status,
            LocalDate date, String startsAt, String room, long pendingReviews) {}
    public record Shift(long id, LocalDate date, String startsAt, String endsAt, String specialty, String room) {}
}
