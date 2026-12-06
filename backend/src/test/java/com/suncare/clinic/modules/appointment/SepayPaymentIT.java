package com.suncare.clinic.modules.appointment;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.http.MediaType;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={"server.port=8081",
        "suncare.sepay.enabled=true","suncare.sepay.mode=TEST","suncare.sepay.bank-code=MB",
        "suncare.sepay.bank-account-number=9999999999999","suncare.sepay.bank-account-name=SUNCARE TEST ONLY",
        "suncare.sepay.webhook-secret=sepay-fictional-test-secret-at-least-32-characters",
        "suncare.sepay.payment-prefix=SC"})
class SepayPaymentIT extends InvoiceQrIT {
    private static final String SECRET="sepay-fictional-test-secret-at-least-32-characters";
    @org.springframework.beans.factory.annotation.Autowired tools.jackson.databind.ObjectMapper mapper;
    private final List<String> keys=new ArrayList<>();
    private final List<Long> extraRooms=new ArrayList<>();
    @AfterEach void cleanEventsWithoutInvoices() {
        try {
            db.update("""
                    DELETE ae FROM dbo.AuditEvent ae JOIN dbo.PaymentRequest r ON r.id=ae.entity_id
                    JOIN dbo.Invoice i ON i.id=r.invoice_id JOIN dbo.Encounter e ON e.id=i.encounter_id
                    JOIN dbo.Appointment a ON a.id=e.appointment_id
                    WHERE ae.entity_type='PaymentRequest' AND r.provider='SEPAY' AND a.patient_id IN (?,?)
                    """,field("patientOneId"),field("patientTwoId"));
        } catch(Exception failure) { throw new IllegalStateException("Fixture cleanup failed",failure); }
        try {
            db.update("DELETE dbo.AuditEvent WHERE entity_type='ClinicalOrder' AND action='SEPAY_CLINICAL_QUEUED' AND entity_id IN (SELECT o.id FROM dbo.ClinicalOrder o JOIN dbo.Service s ON s.id=o.service_id WHERE s.code=?)",field("prefix")+"CLS");
        } catch(Exception failure) { throw new IllegalStateException("Queue fixture cleanup failed",failure); }
        for(String key:keys) db.update("DELETE dbo.PaymentEvent WHERE provider='SEPAY' AND provider_event_key=?",key);
        keys.clear();
        for(long room:extraRooms) {
            db.update("DELETE dbo.ClinicalQueueEntry WHERE room_id=?",room);
            db.update("DELETE dbo.RoomService WHERE room_id=?",room);
            db.update("DELETE dbo.Room WHERE id=?",room);
        }
        extraRooms.clear();
    }
    private String reference(long id) throws Exception {
        var result=client().perform(get(path(id)+"/print-detail").header("Authorization",token("doctorToken")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sepay.status").value("READY")).andReturn();
        var data=mapper.readTree(result.getResponse().getContentAsString()).get("sepay");
        assertEquals("9999999999999",data.get("accountNumber").asText());
        assertTrue(data.get("qrImageUrl").asText().contains("bank=MB"));
        assertTrue(data.get("qrImageUrl").asText().contains("amount="+data.get("outstandingAmount").asText()));
        return data.get("reference").asText();
    }
    private String body(String ref,long id,long amount,String bankRef,String recipient,String direction) {
        var data=new LinkedHashMap<String,Object>();
        data.put("id",id); data.put("gateway","MBBank"); data.put("transactionDate",LocalDateTime.now(ZoneId.of("Asia/Saigon")).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        data.put("accountNumber",recipient); data.put("subAccount",""); data.put("code",ref); data.put("content",ref==null?"wrong content":ref+" chuyen tien");
        data.put("transferType",direction); data.put("transferAmount",amount); data.put("referenceCode",bankRef); data.put("description",""); data.put("accumulated",0);
        keys.add("SEPAY:TEST:"+id);
        return mapper.writeValueAsString(data);
    }
    private org.springframework.test.web.servlet.ResultActions deliver(String body) throws Exception {
        String ts=Long.toString(Instant.now().getEpochSecond());
        Mac mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        String signature="sha256="+HexFormat.of().formatHex(mac.doFinal((ts+"."+body).getBytes(StandardCharsets.UTF_8)));
        return client().perform(post("/api/payments/sepay/test/webhook").contentType(MediaType.APPLICATION_JSON)
                .header("X-SePay-Timestamp",ts).header("X-SePay-Signature",signature).content(body));
    }
    private void ok(String body) throws Exception {
        var result=deliver(body).andReturn();
        if(result.getResponse().getStatus()!=200) {
            throw new AssertionError("Webhook HTTP "+result.getResponse().getStatus()+" code="
                    +mapper.readTree(result.getResponse().getContentAsString()).path("code").asText());
        }
        assertTrue(mapper.readTree(result.getResponse().getContentAsString()).path("success").asBoolean());
    }
    @Test void partialFullExcessReplayAndStableReference() throws Exception {
        long invoice=invoice(); String ref=reference(invoice); String original=ref;
        assertEquals(original,reference(invoice));
        String first=body(ref,91001,200000,"BANK-"+field("prefix")+"1","9999999999999","in");
        ok(first); ok(first);
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?",Integer.class,invoice));
        assertEquals(original,reference(invoice));
        client().perform(get(path(invoice)+"/print-detail").header("Authorization",token("doctorToken")))
                .andExpect(jsonPath("$.sepay.outstandingAmount").value(300000));
        ok(body(ref,91002,400000,"BANK-"+field("prefix")+"2","9999999999999","in"));
        client().perform(get(path(invoice)+"/print-detail").header("Authorization",token("doctorToken")))
                .andExpect(jsonPath("$.sepay.status").value("PAID")).andExpect(jsonPath("$.sepay.qrImageUrl").isEmpty());
        assertEquals(new BigDecimal("600000"),db.queryForObject("SELECT SUM(amount) FROM dbo.Payment WHERE invoice_id=?",BigDecimal.class,invoice));
        assertEquals(new BigDecimal("500000"),db.queryForObject("SELECT SUM(pa.amount) FROM dbo.PaymentAllocation pa JOIN dbo.Payment p ON p.id=pa.payment_id WHERE p.invoice_id=?",BigDecimal.class,invoice));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.PaymentEvent WHERE provider='SEPAY' AND processing_status='REVIEW' AND payment_request_id IN (SELECT id FROM dbo.PaymentRequest WHERE invoice_id=?)",Integer.class,invoice));
    }
    @Test void authenticationRecipientDirectionContentAndEnvironment() throws Exception {
        long invoice=invoice(); String ref=reference(invoice);
        String body=body(ref,92001,500000,"BANK-"+field("prefix"),"9999999999999","in");
        client().perform(post("/api/payments/sepay/test/webhook").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        client().perform(post("/api/payments/sepay/live/webhook").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        client().perform(post("/api/payments/sepay/test/webhook").contentType(MediaType.APPLICATION_JSON)
                .header("X-SePay-Timestamp","1000000000").header("X-SePay-Signature","sha256="+"0".repeat(64)).content(body)).andExpect(status().isUnauthorized());
        ok(body(ref,92002,500000,"BANK-"+field("prefix")+"badrecipient","1111111111","in"));
        ok(body(ref,92003,500000,"BANK-"+field("prefix")+"out","9999999999999","out"));
        ok(body(null,92004,500000,"BANK-"+field("prefix")+"unknown","9999999999999","in"));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?",Integer.class,invoice));
        ok(body); deliver(body.replace("500000","600000")).andExpect(status().isConflict());
        // Same bank transaction with a different SePay ID is also deduplicated.
        ok(body.replace("92001","92005"));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?",Integer.class,invoice));
        client().perform(get(path(invoice)+"/print-detail").header("Authorization",token("doctorTwoToken"))).andExpect(status().isNotFound());
        client().perform(get(path(invoice)+"/print-detail").header("Authorization",token("patientOneToken"))).andExpect(status().isForbidden());
    }
    @Test void cashAndConcurrentWebhooksNeverOverAllocate() throws Exception {
        long invoice=invoice(); String ref=reference(invoice);
        String cashier=(String)fixture("cashierToken",new Class<?>[0]);
        String body=body(ref,93001,500000,"BANK-"+field("prefix"),"9999999999999","in");
        var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(3)) {
            var a=pool.submit(()->{gate.await();return deliver(body).andReturn().getResponse().getStatus();});
            var b=pool.submit(()->{gate.await();return deliver(body).andReturn().getResponse().getStatus();});
            var c=pool.submit(()->{gate.await();return client().perform((org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder)fixture("cashRequest",new Class<?>[]{long.class,String.class,String.class,String.class},invoice,cashier,field("prefix")+"sepaycash","{\"amount\":500000}")).andReturn().getResponse().getStatus();});
            gate.countDown(); assertEquals(200,a.get(30,TimeUnit.SECONDS)); assertEquals(200,b.get(30,TimeUnit.SECONDS));
            assertTrue(Set.of(200,409).contains(c.get(30,TimeUnit.SECONDS)));
        }
        assertEquals(new BigDecimal("500000"),db.queryForObject("SELECT SUM(pa.amount) FROM dbo.PaymentAllocation pa JOIN dbo.Payment p ON p.id=pa.payment_id WHERE p.invoice_id=?",BigDecimal.class,invoice));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=? AND method='SEPAY'",Integer.class,invoice));
        assertTrue(db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=? AND method='CASH'",Integer.class,invoice)<=1);
    }

    @Test void paidClinicalOrdersAutoQueueRequestedRoomAndAcceptWithoutPresenceConfirmation() throws Exception {
        long[] orders=(long[])fixture("labSetup",new Class<?>[]{boolean.class},false);
        long room=(long)field("labRoom");
        long service=db.queryForObject("SELECT service_id FROM dbo.ClinicalOrder WHERE id=?",Long.class,orders[0]);
        long alternative=db.queryForObject("INSERT dbo.Room(code,name,room_type,department_id,is_active) OUTPUT INSERTED.id VALUES (?,N'Fallback Test','LAB',?,1)",Long.class,field("prefix")+"AAA",field("labDepartmentId"));
        extraRooms.add(alternative);
        db.update("INSERT dbo.RoomService(room_id,service_id,is_active) VALUES (?,?,1)",alternative,service);
        db.update("UPDATE dbo.ClinicalOrder SET requested_room_id=? WHERE id=?",room,orders[0]);
        long invoice=db.queryForObject("SELECT invoice_id FROM dbo.InvoiceLine WHERE order_id=?",Long.class,orders[0]);
        long encounter=db.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?",Long.class,invoice);
        long exam=db.queryForObject("SELECT id FROM dbo.Invoice WHERE encounter_id=? AND id<>? AND status='ISSUED'",Long.class,encounter,invoice);
        String cashier=(String)fixture("cashierToken",new Class<?>[0]);
        client().perform((org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder)fixture("cashRequest",new Class<?>[]{long.class,String.class,String.class,String.class},exam,cashier,field("prefix")+"exam","{\"amount\":500000}")).andExpect(status().isOk());
        String ref=reference(invoice);
        ok(body(ref,94001,100000,"BANK-"+field("prefix")+"partial","9999999999999","in"));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id IN (?,?)",Integer.class,orders[0],orders[1]));
        String finalBody=body(ref,94002,350000,"BANK-"+field("prefix")+"final","9999999999999","in");
        ok(finalBody); ok(finalBody);
        assertEquals("QUEUED",db.queryForObject("SELECT status FROM dbo.ClinicalOrder WHERE id=?",String.class,orders[0]));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id IN (?,?) AND status='WAITING'",Integer.class,orders[0],orders[1]));
        assertEquals(alternative,db.queryForObject("SELECT room_id FROM dbo.ClinicalQueueEntry WHERE order_id=?",Long.class,orders[1]));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=? AND room_id=? AND status='WAITING' AND checked_in_by IS NULL AND accepted_by IS NULL",Integer.class,orders[0],room));
        client().perform(get("/api/lab/orders").param("roomId",Long.toString(room)).header("Authorization",token("doctorToken")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == "+orders[0]+" && @.status == 'QUEUED')]").isNotEmpty());
        client().perform(get("/api/lab/dashboard").header("Authorization",token("doctorToken")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.readyCount").value(1))
                .andExpect(jsonPath("$.ready[0].orderStatus").value("QUEUED"));
        String acceptBody=(String)fixture("labBody",new Class<?>[]{long.class,boolean.class},orders[0],false);
        client().perform((org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder)fixture("labRequest",new Class<?>[]{long.class,String.class,String.class,String.class,String.class},orders[0],"accept",field("doctorToken"),field("prefix")+"autoaccept",acceptBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=?",Integer.class,orders[0]));
        String startBody=(String)fixture("labBody",new Class<?>[]{long.class,boolean.class},orders[0],false);
        client().perform((org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder)fixture("labRequest",new Class<?>[]{long.class,String.class,String.class,String.class,String.class},orders[0],"start",field("doctorToken"),field("prefix")+"autostart",startBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
    }

    @Test void rootDotenvImportAndSafeResponse() throws Exception {
        if(java.nio.file.Files.exists(java.nio.file.Path.of("../.env"))) {
            var env=(org.springframework.core.env.ConfigurableEnvironment)clientEnvironment;
            assertTrue(java.util.stream.StreamSupport.stream(env.getPropertySources().spliterator(),false).anyMatch(source->source.getName().contains(".env")));
        }
        long invoice=invoice();
        var response=client().perform(get(path(invoice)+"/print-detail").header("Authorization",token("doctorToken")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertFalse(response.contains(SECRET));
        assertFalse(response.contains("webhookSecret"));
    }
    @org.springframework.beans.factory.annotation.Autowired org.springframework.core.env.Environment clientEnvironment;

    @Test void encounterDebtAndMissingRoomPreventAutomaticQueueWithoutLosingReceipts() throws Exception {
        long[] orders=(long[])fixture("labSetup",new Class<?>[]{boolean.class},false);
        long invoice=db.queryForObject("SELECT invoice_id FROM dbo.InvoiceLine WHERE order_id=?",Long.class,orders[0]);
        long encounter=db.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?",Long.class,invoice);
        long exam=db.queryForObject("SELECT id FROM dbo.Invoice WHERE encounter_id=? AND id<>? AND status='ISSUED'",Long.class,encounter,invoice);
        String ref=reference(invoice);
        ok(body(ref,96001,450000,"BANK-"+field("prefix")+"cls","9999999999999","in"));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE encounter_id=? AND status='READY'",Integer.class,encounter));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id IN (?,?)",Integer.class,orders[0],orders[1]));
        db.update("UPDATE dbo.RoomService SET is_active=0 WHERE service_id IN (SELECT service_id FROM dbo.ClinicalOrder WHERE encounter_id=?)",encounter);
        String examRef=reference(exam);
        ok(body(examRef,96002,500000,"BANK-"+field("prefix")+"exam","9999999999999","in"));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id IN (?,?)",Integer.class,orders[0],orders[1]));
        client().perform(get(path(exam)+"/print-detail").header("Authorization",token("doctorToken")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sepay.status").value("PAID"))
                .andExpect(jsonPath("$.sepay.awaitingLabRoom").value(2));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id IN (?,?) AND method='SEPAY'",Integer.class,invoice,exam));
    }

    @Test void failedAuditRollsBackReceiptAllocationsAndEventThenRetrySucceeds() throws Exception {
        long invoice=invoice(); String ref=reference(invoice);
        String body=body(ref,97001,500000,"BANK-"+field("prefix"),"9999999999999","in");
        var repository=(com.suncare.clinic.modules.billing.repository.MomoSettlementRepository)field("momoSettlement");
        org.mockito.Mockito.doThrow(new IllegalStateException("Synthetic SePay audit failure")).when(repository)
                .audit(org.mockito.ArgumentMatchers.eq("SEPAY_PAYMENT_CONFIRMED"),org.mockito.ArgumentMatchers.eq("Payment"),org.mockito.ArgumentMatchers.anyLong());
        assertThrows(Exception.class,()->deliver(body));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?",Integer.class,invoice));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.PaymentEvent WHERE provider_event_key='SEPAY:TEST:97001'",Integer.class));
        org.mockito.Mockito.reset(repository);
        ok(body);
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?",Integer.class,invoice));
    }

    @Test void optionalBankReferenceStillUsesUniqueSepayTransactionId() throws Exception {
        long invoice=invoice(); String ref=reference(invoice);
        String body=body(ref,98001,500000,"","9999999999999","in");
        ok(body); ok(body);
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?",Integer.class,invoice));
        assertTrue(db.queryForObject("SELECT provider_transaction_ref FROM dbo.Payment WHERE invoice_id=?",String.class,invoice).endsWith(":ID:98001"));
        // Even zero debt must not present a voided document as an actionable paid invoice.
        db.update("UPDATE dbo.Invoice SET status='VOID' WHERE id=?",invoice);
        client().perform(get(path(invoice)+"/print-detail").header("Authorization",token("doctorToken")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sepay.status").value("NOT_PAYABLE"))
                .andExpect(jsonPath("$.sepay.qrImageUrl").isEmpty());
    }

    @Test void distinctConcurrentBankReceiptsPreserveActualMoneyAndCapAllocations() throws Exception {
        long invoice=invoice(); String ref=reference(invoice);
        String first=body(ref,99001,200000,"BANK-"+field("prefix")+"a","9999999999999","in");
        String second=body(ref,99002,400000,"BANK-"+field("prefix")+"b","9999999999999","in");
        var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->{gate.await();ok(first);return true;});
            var b=pool.submit(()->{gate.await();ok(second);return true;});
            gate.countDown(); assertTrue(a.get(30,TimeUnit.SECONDS)); assertTrue(b.get(30,TimeUnit.SECONDS));
        }
        assertEquals(new BigDecimal("600000"),db.queryForObject("SELECT SUM(amount) FROM dbo.Payment WHERE invoice_id=?",BigDecimal.class,invoice));
        assertEquals(new BigDecimal("500000"),db.queryForObject("SELECT SUM(pa.amount) FROM dbo.PaymentAllocation pa JOIN dbo.Payment p ON p.id=pa.payment_id WHERE p.invoice_id=?",BigDecimal.class,invoice));
    }

    @Test @EnabledIfSystemProperty(named="suncare.browser",matches="true")
    void browserDoctorCashierPollingAndPrint() throws Exception {
        long id=invoice(); String ref=reference(id);
        keys.add("SEPAY:TEST:95001"); keys.add("SEPAY:TEST:95002");
        long encounter=db.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?",Long.class,id);
        var fixture=new HashMap<String,Object>();
        fixture.put("url",System.getProperty("suncare.browser.url","http://127.0.0.1:5187")); fixture.put("reference",ref); fixture.put("token",field("doctorToken"));
        fixture.put("cashierToken",fixture("cashierToken",new Class<?>[0])); fixture.put("secret",SECRET);
        fixture.put("bankRef",field("prefix")+"BROWSER");
        fixture.put("invoiceCode",db.queryForObject("SELECT code FROM dbo.Invoice WHERE id=?",String.class,id));
        fixture.put("code",db.queryForObject("SELECT code FROM dbo.Encounter WHERE id=?",String.class,encounter));
        fixture.put("date",db.queryForObject("SELECT CONVERT(varchar(10),wa.work_date,23) FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id JOIN dbo.WorkAssignment wa ON wa.id=a.onsite_assignment_id WHERE e.id=?",String.class,encounter));
        fixture.put("transactionDate",LocalDateTime.now(ZoneId.of("Asia/Saigon")).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        var builder=new ProcessBuilder("node",java.nio.file.Path.of("../frontend/tests/sepay-payment.cjs").toAbsolutePath().toString());
        builder.environment().put("SUNCARE_PLAYWRIGHT_TEST",java.nio.file.Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        builder.environment().put("SUNCARE_QR_DECODER",java.nio.file.Path.of("target/sepay-qr-check").toAbsolutePath().toString());
        builder.environment().put("SEPAY_FIXTURE",mapper.writeValueAsString(fixture));
        builder.redirectErrorStream(true).redirectOutput(java.nio.file.Path.of("target/sepay-browser.log").toFile());
        var process=builder.start(); boolean done=process.waitFor(180,TimeUnit.SECONDS);
        if(!done) process.destroyForcibly(); assertTrue(done,"Browser timeout"); assertEquals(0,process.exitValue(),"See target/sepay-browser.log");
    }
}
