package com.suncare.clinic.modules.reporting.dto;

import java.time.LocalDate;
import java.util.List;

public record AdminDashboardResponse(LocalDate from, LocalDate to, LocalDate today, String generatedAt,
        long totalPatients, long totalEncounters, long periodEncounters, long todayEncounters,
        String receivedAmount, String allocatedAmount, String outstandingAmount,
        List<Daily> daily, List<Count> statuses, List<Department> departments, List<Activity> activities) {
    public record Daily(LocalDate date, long encounters, String receivedAmount) { }
    public record Count(String status, long count) { }
    public record Department(String code, String name, long encounters, long completed) { }
    public record Activity(String type, String code, String occurredAt) { }
}
