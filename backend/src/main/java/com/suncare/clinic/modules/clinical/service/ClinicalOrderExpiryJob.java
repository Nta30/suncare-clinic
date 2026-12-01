package com.suncare.clinic.modules.clinical.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name="suncare.clinical.expiry-enabled",havingValue="true")
public class ClinicalOrderExpiryJob {
    private final ClinicalOrderExpiryService expiry;
    public ClinicalOrderExpiryJob(ClinicalOrderExpiryService expiry) { this.expiry=expiry; }

    @Scheduled(initialDelayString="${suncare.clinical.expiry-initial-delay-ms:60000}",
            fixedDelayString="${suncare.clinical.expiry-delay-ms:60000}")
    public void refresh() { expiry.refresh(); }
}
