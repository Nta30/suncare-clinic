package com.suncare.clinic.modules.appointment;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.test.context.SpringBootTest;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in manual provider acceptance: keeps only its own Test fixture until the operator finishes. */
@EnabledIfSystemProperty(named="suncare.sepay.provider",matches="true")
@SpringBootTest(properties="suncare.sepay.enabled=false")
class SepayProviderAcceptanceIT extends InvoiceQrIT {
    private final Path directory=Path.of("target/sepay-local");
    @org.springframework.beans.factory.annotation.Autowired tools.jackson.databind.ObjectMapper mapper;
    private String loginOnBackend(HttpClient http,long staff) throws Exception {
        String login=db.queryForObject("SELECT login_name FROM dbo.Account WHERE staff_id=?",String.class,staff);
        var response=http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:8087/api/auth/login"))
                .header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(Map.of("loginName",login,"password",field("PASSWORD"))))).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode(),"Fixture login on real backend");
        return mapper.readTree(response.body()).path("accessToken").asText();
    }

    @AfterEach void removeSystemAudit() throws Exception {
        db.update("DELETE dbo.AuditEvent WHERE entity_type='ClinicalOrder' AND action='SEPAY_CLINICAL_QUEUED' AND entity_id IN (SELECT o.id FROM dbo.ClinicalOrder o JOIN dbo.Service s ON s.id=o.service_id WHERE s.code=?)",field("prefix")+"CLS");
        db.update("DELETE ae FROM dbo.AuditEvent ae JOIN dbo.PaymentRequest r ON r.id=ae.entity_id JOIN dbo.Invoice i ON i.id=r.invoice_id JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE ae.entity_type='PaymentRequest' AND r.provider='SEPAY' AND a.patient_id IN (?,?)",field("patientOneId"),field("patientTwoId"));
        Files.deleteIfExists(directory.resolve("acceptance-private.json"));
    }

    @Test void providerPaymentsAgainstIsolatedInvoices() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        Files.createDirectories(directory);
        Files.deleteIfExists(directory.resolve("acceptance-finish"));
        long[] orders=(long[])fixture("labSetup",new Class<?>[]{boolean.class},false);
        long cls=db.queryForObject("SELECT invoice_id FROM dbo.InvoiceLine WHERE order_id=?",Long.class,orders[0]);
        long encounter=db.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?",Long.class,cls);
        long exam=db.queryForObject("SELECT id FROM dbo.Invoice WHERE encounter_id=? AND id<>? AND status='ISSUED'",Long.class,encounter,cls);
        var http=HttpClient.newHttpClient();
        String doctor=loginOnBackend(http,(long)field("doctorOneId"));
        fixture("cashierToken",new Class<?>[0]);
        String cashier=loginOnBackend(http,(long)field("doctorTwoId"));
        var references=new ArrayList<Map<String,Object>>();
        for(long id:new long[]{exam,cls}) {
            var response=http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:8087/api/doctor/encounters/"+encounter+"/invoices/"+id+"/print-detail"))
                    .header("Authorization","Bearer "+doctor).GET().build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,response.statusCode(),"Real backend print API must be available");
            var data=mapper.readTree(response.body());
            assertEquals("READY",data.path("sepay").path("status").asText());
            references.add(Map.of("invoiceId",id,"invoiceCode",data.path("invoice").path("code").asText(),
                    "reference",data.path("sepay").path("reference").asText(),"amount",data.path("sepay").path("outstandingAmount").asText()));
        }
        var info=new LinkedHashMap<String,Object>();
        info.put("invoices",references);info.put("orderIds",orders);info.put("encounterId",encounter);
        info.put("encounterCode",db.queryForObject("SELECT code FROM dbo.Encounter WHERE id=?",String.class,encounter));
        info.put("date",db.queryForObject("SELECT CONVERT(varchar(10),w.work_date,23) FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id JOIN dbo.WorkAssignment w ON w.id=a.onsite_assignment_id WHERE e.id=?",String.class,encounter));
        Files.writeString(directory.resolve("acceptance-ready.json"),mapper.writeValueAsString(info));
        Files.writeString(directory.resolve("acceptance-private.json"),mapper.writeValueAsString(Map.of("doctorToken",doctor,"cashierToken",cashier)));
        System.out.println("PROVIDER_FIXTURE_READY: target/sepay-local/acceptance-ready.json; awaiting SePay Test only");
        Instant deadline=Instant.now().plusSeconds(7200);
        while(!Files.exists(directory.resolve("acceptance-finish")) && Instant.now().isBefore(deadline)) Thread.sleep(1000);
        assertTrue(Files.exists(directory.resolve("acceptance-finish")),"Provider acceptance timed out; own fixture will be cleaned");
        assertEquals(new BigDecimal("1000000"),db.queryForObject("SELECT SUM(amount) FROM dbo.Payment WHERE invoice_id IN (?,?) AND method='SEPAY'",BigDecimal.class,exam,cls));
        assertEquals(new BigDecimal("950000"),db.queryForObject("SELECT SUM(p.amount) FROM dbo.PaymentAllocation p JOIN dbo.Payment r ON r.id=p.payment_id WHERE r.invoice_id IN (?,?)",BigDecimal.class,exam,cls));
        assertEquals(3,db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id IN (?,?)",Integer.class,exam,cls));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id IN (?,?) AND status='WAITING'",Integer.class,orders[0],orders[1]));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE id IN (?,?) AND status='QUEUED'",Integer.class,orders[0],orders[1]));
    }
}
