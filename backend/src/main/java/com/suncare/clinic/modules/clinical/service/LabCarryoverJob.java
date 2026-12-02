package com.suncare.clinic.modules.clinical.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "suncare.clinical.carryover-enabled", havingValue = "true", matchIfMissing = true)
public class LabCarryoverJob {
    private final LabCarryoverService carryover;

    public LabCarryoverJob(LabCarryoverService carryover) {
        this.carryover = carryover;
    }

    @Scheduled(initialDelay = 60000, fixedDelay = 60000)
    public void refresh() {
        carryover.refresh(0);
    }
}
