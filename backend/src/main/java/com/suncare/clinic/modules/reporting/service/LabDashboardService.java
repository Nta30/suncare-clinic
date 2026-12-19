package com.suncare.clinic.modules.reporting.service;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.clinical.repository.LabWorkspaceRepository;
import com.suncare.clinic.modules.reporting.repository.LabDashboardRepository;
import com.suncare.clinic.modules.reporting.dto.LabDashboardResponse;
import java.time.*;
import java.util.List;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LabDashboardService {
    private final LabDashboardRepository repository;
    private final LabWorkspaceRepository lab;
    public LabDashboardService(LabDashboardRepository repository,LabWorkspaceRepository lab) { this.repository=repository;this.lab=lab; }
    @Transactional(readOnly=true)
    public LabDashboardResponse get(CurrentAccountResponse account) {
        if(account==null || account.staffId()==null || !account.roles().contains("LAB_STAFF")
                || !repository.active(account.accountId(),account.staffId())) throw new AccessDeniedException("Cần nhân viên LAB đang hoạt động.");
        var zone=ZoneId.of("Asia/Saigon");
        var today=LocalDate.now(zone);
        var start=today.atStartOfDay(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        var end=start.plusDays(1);
        var items=repository.items(account.staffId(),start,end);
        var ready=items.stream().filter(i->List.of("READY","QUEUED").contains(i.orderStatus())).toList();
        var work=items.stream().filter(i->List.of("ACCEPTED","IN_PROGRESS").contains(i.orderStatus())).toList();
        long completed=items.stream().filter(i->"COMPLETED".equals(i.orderStatus())
                && i.publishedAt()!=null && Instant.parse(i.publishedAt()).atZone(zone).toLocalDate().equals(today)).count();
        var shifts=lab.assignments(account.staffId(),false).stream()
                .filter(s->Instant.parse(s.startsAt()).atZone(zone).toLocalDate().equals(today)).toList();
        return new LabDashboardResponse(today,ready.size(),repository.acceptedPatients(account.staffId(),start,end),
                work.stream().filter(i->"ACCEPTED".equals(i.orderStatus())).count(),
                work.stream().filter(i->"IN_PROGRESS".equals(i.orderStatus())).count(),
                work.stream().filter(i->"IN_PROGRESS".equals(i.orderStatus()) && !"PUBLISHED".equals(i.resultStatus())).count(),
                completed,shifts,ready.stream().limit(8).toList(),work.stream().limit(8).toList());
    }
}
