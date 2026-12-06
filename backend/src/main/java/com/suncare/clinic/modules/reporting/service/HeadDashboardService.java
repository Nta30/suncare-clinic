package com.suncare.clinic.modules.reporting.service;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.scheduling.service.WorkScheduleService;
import com.suncare.clinic.modules.reporting.dto.HeadDashboardResponse;
import com.suncare.clinic.modules.reporting.repository.HeadDashboardRepository;
import java.time.*;
import java.util.List;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class HeadDashboardService {
    private final HeadDashboardRepository repository;
    private final WorkScheduleService schedules;
    public HeadDashboardService(HeadDashboardRepository repository,WorkScheduleService schedules) { this.repository=repository;this.schedules=schedules; }
    @Transactional(readOnly=true)
    public HeadDashboardResponse get(CurrentAccountResponse account,Long departmentId) {
        var departments=schedules.options(account,null,null,null).departments();
        var today=LocalDate.now(ZoneId.of("Asia/Saigon"));
        if(departmentId!=null && departments.stream().noneMatch(d->d.id()==departmentId)) throw new AccessDeniedException("Khoa không thuộc nhiệm kỳ quản lý hiện tại.");
        if(departments.isEmpty()) return new HeadDashboardResponse(today,departments,null,0,0,0,0,0,0,0,0,0,0,List.of(),List.of(),List.of(),List.of());
        long selected=departmentId==null?departments.getFirst().id():departmentId;
        return repository.read(selected,today,departments);
    }
}
