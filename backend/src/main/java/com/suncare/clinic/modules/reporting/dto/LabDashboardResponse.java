package com.suncare.clinic.modules.reporting.dto;

import com.suncare.clinic.modules.clinical.dto.LabAssignmentResponse;
import java.time.LocalDate;
import java.util.List;

public record LabDashboardResponse(LocalDate today, long readyCount, long acceptedPatientsToday,
        long acceptedCount, long inProgressCount, long pendingResultCount, long completedToday,
        List<LabAssignmentResponse> shifts, List<Item> ready, List<Item> work) {
    public record Item(long id, String code, long roomId, String roomName, String patientCode,
            String patientName, String serviceName, String orderStatus, String resultStatus,
            String acceptedAt, String publishedAt) {}
}
