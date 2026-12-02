package com.suncare.clinic.modules.billing.service;

import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

@Component
public class MomoDemoMode {
    private final MomoPaymentRequestRepository requests;
    private final Environment environment;
    private final boolean enabled;

    public MomoDemoMode(MomoPaymentRequestRepository requests, Environment environment,
                        @Value("${suncare.momo.online-demo:false}") boolean enabled) {
        this.requests = requests;
        this.environment = environment;
        this.enabled = enabled;
    }

    boolean available() {
        if (!enabled) return false;
        String database = requests.databaseName();
        return ("SuncareClinicMigrationTest".equals(database) && environment.acceptsProfiles(Profiles.of("migrationtest")))
                || ("SuncareClinic".equals(database) && environment.acceptsProfiles(Profiles.of("online-demo-local"))
                    && "127.0.0.1".equals(environment.getProperty("server.address")));
    }
}
