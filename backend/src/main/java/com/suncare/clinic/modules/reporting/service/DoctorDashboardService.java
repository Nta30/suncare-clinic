package com.suncare.clinic.modules.reporting.service;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.encounter.repository.EncounterRepository;
import com.suncare.clinic.modules.reporting.dto.DoctorDashboardResponse;
import com.suncare.clinic.modules.reporting.repository.DoctorDashboardRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DoctorDashboardService {
    private final DoctorDashboardRepository repository;
    private final EncounterRepository encounters;
    public DoctorDashboardService(DoctorDashboardRepository repository, EncounterRepository encounters) {
        this.repository = repository;
        this.encounters = encounters;
    }
    @Transactional(readOnly=true)
    public DoctorDashboardResponse get(CurrentAccountResponse account) {
        if (account == null || account.staffId() == null || !account.roles().contains("DOCTOR")
                || !encounters.activeDoctor(account.accountId(),account.staffId())) {
            throw new AccessDeniedException("Chỉ bác sĩ đang hoạt động được xem Dashboard của mình.");
        }
        return repository.read(account.staffId(),LocalDate.now(ZoneId.of("Asia/Saigon")));
    }
}
