package com.suncare.clinic.modules.clinical.service;

import com.suncare.clinic.modules.clinical.repository.LabWorkspaceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class LabCarryoverService {
    private final LabWorkspaceRepository lab;
    private final TransactionTemplate transaction;

    public LabCarryoverService(LabWorkspaceRepository lab, PlatformTransactionManager manager) {
        this.lab = lab;
        this.transaction = new TransactionTemplate(manager);
    }

    // One short transaction per order; use the same Encounter -> Order lock order as P25.
    public void refresh(long roomId) {
        for (long id : lab.carryoverCandidates(roomId)) {
            transaction.executeWithoutResult(status -> {
                Long encounterId = lab.encounterId(id);
                if (encounterId == null) return;
                lab.lockCarryover(encounterId, id);
                lab.carryover(id, encounterId, lab.now());
            });
        }
    }
}
