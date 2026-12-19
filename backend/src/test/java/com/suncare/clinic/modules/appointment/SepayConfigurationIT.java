package com.suncare.clinic.modules.appointment;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(properties={"suncare.sepay.enabled=true","suncare.sepay.mode=TEST",
        "suncare.sepay.bank-account-number=","suncare.sepay.bank-account-name=","suncare.sepay.webhook-secret=",
        "spring.flyway.enabled=true","spring.flyway.target=30",
        "spring.flyway.url=jdbc:sqlserver://127.0.0.1:1433;databaseName=SuncareClinicMigrationTest;integratedSecurity=true;authenticationScheme=NativeAuthentication;encrypt=true;trustServerCertificate=true"})
class SepayConfigurationIT extends InvoiceQrIT {
    @Test void migrationOnTestAndMissingSepayConfigurationKeepCashAvailable() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE version='30' AND success=1",Integer.class));
        long id=invoice();
        client().perform(get(path(id)+"/print-detail").header("Authorization",token("doctorToken")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sepay.status").value("NOT_CONFIGURED"))
                .andExpect(jsonPath("$.sepay.qrImageUrl").isEmpty());
        client().perform(post("/api/payments/sepay/test/webhook").contentType("application/json").content("{}"))
                .andExpect(status().isServiceUnavailable());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.PaymentRequest WHERE provider='SEPAY' AND invoice_id=?",Integer.class,id));
        String cashier=(String)fixture("cashierToken",new Class<?>[0]);
        client().perform((org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder)fixture("cashRequest",new Class<?>[]{long.class,String.class,String.class,String.class},id,cashier,field("prefix")+"sepaydisabledcash","{\"amount\":500000}"))
                .andExpect(status().isOk());
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=? AND method='CASH'",Integer.class,id));
    }
}
