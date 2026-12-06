package com.suncare.clinic.modules.appointment;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

class InvoiceIssuanceRegressionIT extends OnsiteAppointmentBookingIT {
    @Autowired private JdbcTemplate db;
    @Autowired private ObjectMapper json;

    private Object field(String name) throws Exception {
        var field = OnsiteAppointmentBookingIT.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(this);
    }

    private void issueDraft() throws Exception {
        assertEquals("SuncareClinicMigrationTest", db.queryForObject("SELECT DB_NAME()", String.class));
        var method = OnsiteAppointmentBookingIT.class.getDeclaredMethod("startedEncounter", String.class);
        method.setAccessible(true);
        long encounter = (long) method.invoke(this, "issuance-regression");
        String root = "/api/doctor/encounters/" + encounter + "/invoices";
        var mvc = (MockMvc) field("mvc");
        String token = "Bearer " + field("doctorToken");
        var detail = mvc.perform(post(root).header("Authorization", token)
                .header("Idempotency-Key", field("prefix") + "regression-draft")).andReturn().getResponse();
        assertEquals(200, detail.getStatus());
        var draft = json.readTree(detail.getContentAsString());
        long invoice = draft.get("id").asLong();
        var result = mvc.perform(post(root + "/" + invoice + "/issue").header("Authorization", token)
                .header("Idempotency-Key", field("prefix") + "regression-issue")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("version", draft.get("version").asText()))))
                .andReturn().getResponse();
        var response = json.readTree(result.getContentAsString());
        assertEquals(200, result.getStatus(), "Invoice issuance error code: " + response.path("code").asText());
        assertEquals("ISSUED", response.path("status").asText());
        assertEquals("ISSUED", db.queryForObject("SELECT status FROM dbo.Invoice WHERE id=?", String.class, invoice));
    }

    @Test void issueWithIndependentRequestTransactions() throws Exception { issueDraft(); }

    @RepeatedTest(6) void issueInsideFixtureRollbackTransaction() {
        new TransactionTemplate(new JdbcTransactionManager(db.getDataSource())).executeWithoutResult(tx -> {
            try { issueDraft(); }
            catch (Exception failure) { throw new IllegalStateException(failure); }
            finally { tx.setRollbackOnly(); }
        });
    }
}
