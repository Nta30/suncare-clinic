package com.suncare.clinic.modules.appointment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RemovedVideoApiIT extends OnsiteAppointmentBookingIT {
    @Autowired private WebApplicationContext application;
    @Autowired private JdbcTemplate db;

    private String token(String name) throws Exception {
        var field = OnsiteAppointmentBookingIT.class.getDeclaredField(name);
        field.setAccessible(true);
        return (String) field.get(this);
    }

    @Test
    void videoRoutesAreUnregisteredAndDeniedWithoutChangingVideoHistory() throws Exception {
        assertEquals("SuncareClinicMigrationTest", db.queryForObject("SELECT DB_NAME()", String.class));
        long sessions = db.queryForObject("SELECT COUNT_BIG(*) FROM dbo.VideoSession", Long.class);
        long participations = db.queryForObject("SELECT COUNT_BIG(*) FROM dbo.VideoParticipation", Long.class);
        var mappings = application.getBean("requestMappingHandlerMapping", RequestMappingHandlerMapping.class);
        assertTrue(mappings.getHandlerMethods().keySet().stream()
                .flatMap(mapping -> mapping.getPatternValues().stream())
                .noneMatch(path -> path.startsWith("/api/video/")));
        assertTrue(application.getBeansOfType(Object.class).values().stream()
                .noneMatch(bean -> bean.getClass().getName().startsWith("com.suncare.clinic.modules.video.")));

        var secured = MockMvcBuilders.webAppContextSetup(application).apply(springSecurity()).build();
        var dispatchOnly = MockMvcBuilders.webAppContextSetup(application).build();
        var methods = List.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.DELETE);
        var paths = List.of("/api/video/appointments/1/token",
                "/api/video/appointments/1/participation/00000000-0000-0000-0000-000000000001",
                "/api/video/appointments/1/participation/00000000-0000-0000-0000-000000000001");
        for (int i = 0; i < methods.size(); i++) {
            for (String name : List.of("patientOneToken", "doctorToken")) {
                secured.perform(request(methods.get(i), URI.create(paths.get(i)))
                                .header("Authorization", "Bearer " + token(name)))
                        .andExpect(status().isForbidden());
            }
            secured.perform(request(methods.get(i), URI.create(paths.get(i))))
                    .andExpect(status().isUnauthorized());
            // No security filter: prove the handler itself is gone, rather than merely hidden.
            dispatchOnly.perform(request(methods.get(i), URI.create(paths.get(i))))
                    .andExpect(status().isNotFound());
        }
        secured.perform(get("/api/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        assertEquals(sessions, db.queryForObject("SELECT COUNT_BIG(*) FROM dbo.VideoSession", Long.class));
        assertEquals(participations, db.queryForObject("SELECT COUNT_BIG(*) FROM dbo.VideoParticipation", Long.class));
    }
}
