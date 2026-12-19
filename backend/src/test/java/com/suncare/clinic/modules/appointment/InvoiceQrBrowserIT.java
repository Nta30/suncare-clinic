package com.suncare.clinic.modules.appointment;

import com.suncare.clinic.modules.billing.service.MomoSandboxClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@EnabledIfSystemProperty(named="suncare.browser",matches="true")
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={
        "server.port=8081", "spring.flyway.enabled=false", "spring.sql.init.mode=never",
        "suncare.sepay.enabled=false",
        "suncare.bootstrap.admin.enabled=false", "suncare.clinical.carryover-enabled=false", "suncare.clinical.expiry-enabled=false",
        "suncare.billing.facility-name=R03 Test Clinic", "suncare.billing.facility-address=Fictional test address",
        "suncare.momo.partner-code=test-partner", "suncare.momo.access-key=test-access", "suncare.momo.secret-key=test-secret",
        "suncare.momo.redirect-url=https://web.example.test/return", "suncare.momo.ipn-url=https://api.example.test/ipn"})
class InvoiceQrBrowserIT extends InvoiceQrIT {
    @Test void qrBrowserDoctorAndCashierPrintRealApiWithProviderSpy() throws Exception {
        long id=invoice();
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        doAnswer(call->{
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            if(calls.incrementAndGet()==1) throw new com.suncare.clinic.common.exception.ApiException(
                    org.springframework.http.HttpStatus.BAD_GATEWAY,"MOMO_CHECKOUT_UNAVAILABLE","Provider fixture unavailable");
            return new MomoSandboxClient.Checkout("https://test-payment.momo.vn/pay","fixture-qr-browser-payload");
        }).when(gateway).createCheckout(anyString(),anyString(),anyLong());
        long encounter=db.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?",Long.class,id);
        var f=new HashMap<String,Object>();
        f.put("invoiceId",id); f.put("token",field("doctorToken"));f.put("cashierToken",fixture("cashierToken",new Class<?>[0]));
        f.put("code",db.queryForObject("SELECT code FROM dbo.Encounter WHERE id=?",String.class,encounter));
        f.put("invoiceCode",db.queryForObject("SELECT code FROM dbo.Invoice WHERE id=?",String.class,id));
        f.put("date",db.queryForObject("SELECT CONVERT(varchar(10),wa.work_date,23) FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id JOIN dbo.WorkAssignment wa ON wa.id=a.onsite_assignment_id WHERE e.id=?",String.class,encounter));
        f.put("url",System.getProperty("suncare.browser.url","http://127.0.0.1:5178")); f.put("output",Path.of("target").toAbsolutePath().toString());
        var process=new ProcessBuilder("node",Path.of("../frontend/tests/invoice-qr.cjs").toAbsolutePath().toString());
        process.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        process.environment().put("INVOICE_QR_FIXTURE",new tools.jackson.databind.ObjectMapper().writeValueAsString(f));
        process.redirectErrorStream(true).redirectOutput(Path.of("target/r03b-browser.log").toFile());
        var running=process.start();boolean done=running.waitFor(180,TimeUnit.SECONDS);
        if(!done) running.destroyForcibly();
        assertTrue(done,"Browser timed out"); assertEquals(0,running.exitValue(),"See target/r03b-browser.log");
        assertEquals(2,calls.get());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?",Integer.class,id));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.PaymentRequest WHERE invoice_id=?",Integer.class,id));
    }
}
