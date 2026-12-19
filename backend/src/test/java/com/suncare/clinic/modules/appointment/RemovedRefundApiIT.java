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

class RemovedRefundApiIT extends OnsiteAppointmentBookingIT {
    @Autowired private WebApplicationContext application;
    @Autowired private JdbcTemplate db;

    private String token(String name) throws Exception {
        var field = OnsiteAppointmentBookingIT.class.getDeclaredField(name);
        field.setAccessible(true);
        return (String) field.get(this);
    }

    @Test
    void refundRoutesAreUnregisteredAndDeniedWithoutChangingFinancialHistory() throws Exception {
        assertEquals("SuncareClinicMigrationTest", db.queryForObject("SELECT DB_NAME()", String.class));
        long requests = db.queryForObject("SELECT COUNT_BIG(*) FROM dbo.RefundRequest", Long.class);
        long refunds = db.queryForObject("SELECT COUNT_BIG(*) FROM dbo.Refund", Long.class);
        var mappings = application.getBean("requestMappingHandlerMapping", RequestMappingHandlerMapping.class);
        assertTrue(mappings.getHandlerMethods().keySet().stream()
                .flatMap(mapping -> mapping.getPatternValues().stream())
                .noneMatch(path -> path.startsWith("/api/cashier/refund-requests")));
        assertTrue(application.getBeansOfType(Object.class).values().stream()
                .noneMatch(bean -> bean.getClass().getSimpleName().startsWith("CashRefund")));
        var cashier = OnsiteAppointmentBookingIT.class.getDeclaredMethod("cashierToken");
        cashier.setAccessible(true);
        cashier.invoke(this);

        var secured = MockMvcBuilders.webAppContextSetup(application).apply(springSecurity()).build();
        var dispatchOnly = MockMvcBuilders.webAppContextSetup(application).build();
        var methods = List.of(HttpMethod.GET, HttpMethod.GET, HttpMethod.POST, HttpMethod.POST);
        var paths = List.of("/api/cashier/refund-requests", "/api/cashier/refund-requests/1",
                "/api/cashier/refund-requests/1/start", "/api/cashier/refund-requests/1/refunds");
        for (int i = 0; i < methods.size(); i++) {
            for (String name : List.of("patientOneToken", "doctorToken", "doctorTwoToken")) {
                secured.perform(request(methods.get(i), URI.create(paths.get(i)))
                                .header("Authorization", "Bearer " + token(name)))
                        .andExpect(status().isForbidden());
            }
            secured.perform(request(methods.get(i), URI.create(paths.get(i))))
                    .andExpect(status().isUnauthorized());
            // Removing permissions alone is insufficient: the handlers must also be absent.
            dispatchOnly.perform(request(methods.get(i), URI.create(paths.get(i))))
                    .andExpect(status().isNotFound());
        }
        secured.perform(get("/api/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        assertEquals(requests, db.queryForObject("SELECT COUNT_BIG(*) FROM dbo.RefundRequest", Long.class));
        assertEquals(refunds, db.queryForObject("SELECT COUNT_BIG(*) FROM dbo.Refund", Long.class));
    }
}
