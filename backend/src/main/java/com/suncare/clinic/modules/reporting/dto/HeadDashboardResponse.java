package com.suncare.clinic.modules.reporting.dto;

import com.suncare.clinic.modules.scheduling.dto.ScheduleOptionsResponse.DepartmentOption;
import java.time.LocalDate;
import java.util.List;

public record HeadDashboardResponse(LocalDate today,List<DepartmentOption> departments,Long departmentId,
        long doctorsToday,long staffToday,long totalVisits,long visitsToday,long waitingToday,long processingToday,
        long draftCount,long publishedCount,long conflicts,long expiringMemberships,
        List<Count> clinical,List<Assignment> todayAssignments,List<Assignment> upcoming,List<Schedule> schedules) {
    public record Count(String status,long count) {}
    public record Assignment(long id,long scheduleId,String staffName,String roomName,String mode,String startsAt,String endsAt) {}
    public record Schedule(long id,String status,LocalDate from,LocalDate to) {}
}
