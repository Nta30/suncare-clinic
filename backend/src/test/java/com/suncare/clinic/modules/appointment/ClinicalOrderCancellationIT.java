package com.suncare.clinic.modules.appointment;

import com.suncare.clinic.modules.clinical.repository.ClinicalOrderCancellationRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.flyway.enabled=false","suncare.clinical.carryover-enabled=false",
        "suncare.billing.facility-name=P20 Test Clinic","suncare.billing.facility-address=P20 fictional address"})
class ClinicalOrderCancellationIT extends OnsiteAppointmentBookingIT {
    @Autowired JdbcTemplate db;
    @MockitoSpyBean ClinicalOrderCancellationRepository cancellation;
    private long order,encounter,invoice;
    private String token,prefix;
    private MockMvc client;
    private Object field(String name) throws Exception {
        var f=OnsiteAppointmentBookingIT.class.getDeclaredField(name); f.setAccessible(true); return f.get(this);
    }
    private Object fixture(String name,Class<?>[] types,Object...args) throws Exception {
        var m=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types); m.setAccessible(true); return m.invoke(this,args);
    }
    private void ready(boolean paid) throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        client=(MockMvc)field("mvc"); token=(String)field("doctorToken"); prefix=(String)field("prefix");
        order=((long[])fixture("labSetup",new Class<?>[]{boolean.class},paid))[0];
        encounter=db.queryForObject("SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?",Long.class,order);
        invoice=db.queryForObject("SELECT invoice_id FROM dbo.InvoiceLine WHERE order_id=?",Long.class,order);
    }
    private String body() {
        String version=db.queryForObject("SELECT version FROM dbo.ClinicalOrder WHERE id=?",
                (rs,n)->java.util.Base64.getEncoder().encodeToString(rs.getBytes(1)),order);
        return "{\"version\":\""+version+"\",\"reason\":\"CLINICAL_DECISION\",\"note\":\"Hủy chỉ định giả để kiểm thử\"}";
    }
    private MockHttpServletRequestBuilder cancel(String key,String body) {
        return post("/api/doctor/encounters/"+encounter+"/clinical-orders/"+order+"/cancel")
                .header("Authorization","Bearer "+token).header("Idempotency-Key",prefix+key)
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }
    private int requests() {
        return db.queryForObject("""
                SELECT COUNT(*) FROM dbo.RefundRequest rr JOIN dbo.PaymentAllocation a ON a.id=rr.allocation_id
                JOIN dbo.InvoiceLine l ON l.id=a.invoice_line_id WHERE l.order_id=?
                """,Integer.class,order);
    }
    private String financialState() {
        return db.queryForObject("""
                SELECT (SELECT (SELECT * FROM dbo.Invoice WHERE id=? FOR JSON PATH,INCLUDE_NULL_VALUES) AS invoices,
                    (SELECT * FROM dbo.InvoiceLine WHERE invoice_id=? ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES) AS lines,
                    (SELECT * FROM dbo.Payment WHERE invoice_id=? ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES) AS payments,
                    (SELECT a.* FROM dbo.PaymentAllocation a JOIN dbo.Payment p ON p.id=a.payment_id
                     WHERE p.invoice_id=? ORDER BY a.id FOR JSON PATH,INCLUDE_NULL_VALUES) AS allocations
                FOR JSON PATH,WITHOUT_ARRAY_WRAPPER) AS snapshot
                """,String.class,invoice,invoice,invoice,invoice);
    }
    private long legacyAllocation() throws Exception {
        long actor=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorTwoId"));
        long payment=db.queryForObject("""
                INSERT dbo.Payment(code,invoice_id,method,amount,currency,status,paid_at,confirmed_by,idempotency_key)
                OUTPUT INSERTED.id VALUES (?,?,'CASH',50000,'VND','CONFIRMED',SYSUTCDATETIME(),?,?)
                """,Long.class,prefix+"partial",invoice,actor,prefix+"partial");
        return db.queryForObject("""
                INSERT dbo.PaymentAllocation(payment_id,invoice_line_id,amount) OUTPUT INSERTED.id
                SELECT ?,id,50000 FROM dbo.InvoiceLine WHERE order_id=?
                """,Long.class,payment,order);
    }
    @AfterEach void cleanCancellation() {
        reset(cancellation);
        if(encounter!=0) db.update("""
                DELETE f FROM dbo.Refund f JOIN dbo.RefundRequest r ON r.id=f.request_id
                JOIN dbo.PaymentAllocation a ON a.id=r.allocation_id JOIN dbo.InvoiceLine l ON l.id=a.invoice_line_id
                JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=?
                """,encounter);
        if(encounter!=0) db.update("""
                DELETE dbo.RefundRequest WHERE allocation_id IN (SELECT a.id FROM dbo.PaymentAllocation a
                JOIN dbo.InvoiceLine l ON l.id=a.invoice_line_id JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=?)
                """,encounter);
    }
    @Test void cancellationPaidIsRejectedWithoutChangingMoneyOrDeadline() throws Exception {
        ready(true);
        String before=financialState();
        var dates=db.queryForMap("SELECT fully_paid_at,expires_at FROM dbo.ClinicalOrder WHERE id=?",order);
        client.perform(get("/api/doctor/encounters/"+encounter+"/clinical-orders/"+order+"/cancellation")
                .header("Authorization","Bearer "+token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY")).andExpect(jsonPath("$.refundRequests").doesNotExist());
        for(int i=0;i<3;i++) client.perform(cancel("paid",body())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLINICAL_ORDER_ALREADY_PAID"));
        assertEquals(before,financialState()); assertEquals(0,requests());
        assertEquals("READY",db.queryForObject("SELECT status FROM dbo.ClinicalOrder WHERE id=?",String.class,order));
        assertEquals(dates,db.queryForMap("SELECT fully_paid_at,expires_at FROM dbo.ClinicalOrder WHERE id=?",order));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrderEvent WHERE order_id=? AND to_status='CANCELLED'",Integer.class,order));
    }
    @Test void cancellationUnpaidValidatesOwnershipInputAndStaleVersion() throws Exception {
        ready(false);
        String body=body();
        client.perform(cancel("bad",body.replace("CLINICAL_DECISION","EXPIRED"))).andExpect(status().isBadRequest());
        String owner=token; token=(String)field("doctorTwoToken");
        client.perform(cancel("foreign",body)).andExpect(status().isNotFound()); token=owner;
        db.update("UPDATE dbo.ClinicalOrder SET updated_at=SYSUTCDATETIME() WHERE id=?",order);
        client.perform(cancel("stale",body)).andExpect(status().isConflict());
        String current=body();
        client.perform(cancel("unpaid",current)).andExpect(status().isOk()).andExpect(jsonPath("$.refundRequests").doesNotExist());
        for(int i=0;i<3;i++) client.perform(cancel("unpaid",current)).andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true));
        client.perform(cancel("unpaid",current.replace("CLINICAL_DECISION","PATIENT_REQUEST"))).andExpect(status().isConflict());
        assertEquals("CANCELLED",db.queryForObject("SELECT status FROM dbo.InvoiceLine WHERE order_id=?",String.class,order));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrderEvent WHERE order_id=? AND to_status='CANCELLED'",Integer.class,order));
        assertEquals(0,requests());
    }
    @Test void cancellationRejectsAcceptedAndStartedOrders() throws Exception {
        ready(true);
        String body=(String)fixture("labBody",new Class<?>[]{long.class,boolean.class},order,true);
        client.perform((MockHttpServletRequestBuilder)fixture("labRequest",new Class<?>[]{long.class,String.class,String.class,String.class,String.class},
                order,"accept",token,prefix+"accept",body)).andExpect(status().isOk());
        client.perform(cancel("accepted",body())).andExpect(status().isConflict());
        body=(String)fixture("labBody",new Class<?>[]{long.class,boolean.class},order,true);
        client.perform((MockHttpServletRequestBuilder)fixture("labRequest",new Class<?>[]{long.class,String.class,String.class,String.class,String.class},
                order,"start",token,prefix+"start",body)).andExpect(status().isOk());
        client.perform(cancel("started",body())).andExpect(status().isConflict());
        assertEquals(0,requests());
    }
    @Test void cancellationRollsBackWhenAuditFails() throws Exception {
        ready(false); String body=body();
        doThrow(new IllegalStateException("P29 audit rollback fixture")).when(cancellation).audit(anyLong(),anyLong());
        var failure=assertThrows(jakarta.servlet.ServletException.class,()->client.perform(cancel("rollback",body)));
        assertInstanceOf(IllegalStateException.class,failure.getCause());
        assertEquals("PENDING_PAYMENT",db.queryForObject("SELECT status FROM dbo.ClinicalOrder WHERE id=?",String.class,order));
        assertEquals("ACTIVE",db.queryForObject("SELECT status FROM dbo.InvoiceLine WHERE order_id=?",String.class,order));
        assertEquals(0,requests());
        reset(cancellation);
        client.perform(cancel("rollback",body)).andExpect(status().isOk());
    }
    @Test void cancellationCannotClosePaidWaitingQueue() throws Exception {
        ready(true);
        long actor=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorOneId"));
        db.update("INSERT dbo.ClinicalQueueEntry(order_id,room_id,checked_in_by,checked_in_at,status) VALUES (?,?,?,SYSUTCDATETIME(),'WAITING')",order,field("labRoom"),actor);
        db.update("UPDATE dbo.ClinicalOrder SET status='QUEUED' WHERE id=?",order);
        String before=financialState();
        client.perform(cancel("queued",body())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLINICAL_ORDER_ALREADY_PAID"));
        assertEquals("WAITING",db.queryForObject("SELECT status FROM dbo.ClinicalQueueEntry WHERE order_id=?",String.class,order));
        assertEquals("IN_PROGRESS",db.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,encounter));
        assertEquals(before,financialState()); assertEquals(0,requests());
    }
    @Test void cancellationRejectsLegacyPartialPaymentBeforeReady() throws Exception {
        ready(false); legacyAllocation(); String before=financialState();
        client.perform(cancel("partial",body())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLINICAL_ORDER_ALREADY_PAID"));
        assertEquals("PENDING_PAYMENT",db.queryForObject("SELECT status FROM dbo.ClinicalOrder WHERE id=?",String.class,order));
        assertEquals(before,financialState()); assertEquals(0,requests());
    }
    @Test void cancellationCannotErasePriorCollectionAfterHistoricalRefund() throws Exception {
        ready(false); long allocation=legacyAllocation();
        long actor=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorTwoId"));
        long request=db.queryForObject("""
                INSERT dbo.RefundRequest(code,payment_id,allocation_id,reason,amount,status,requested_at,idempotency_key)
                OUTPUT INSERTED.id SELECT ?,payment_id,id,'LINE_CANCELLED',50000,'COMPLETED',SYSUTCDATETIME(),?
                FROM dbo.PaymentAllocation WHERE id=?
                """,Long.class,prefix+"old-request",prefix+"old-request",allocation);
        db.update("INSERT dbo.Refund(code,request_id,amount,refunded_at,processed_by,method,idempotency_key) VALUES (?,?,50000,SYSUTCDATETIME(),?,'CASH',?)",prefix+"old-refund",request,actor,prefix+"old-refund");
        String before=financialState();
        client.perform(cancel("historical",body())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLINICAL_ORDER_ALREADY_PAID"));
        assertEquals(before,financialState()); assertEquals(1,requests());
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.Refund WHERE request_id=?",Integer.class,request));
    }
    @Test void cancellationReplayStillChecksCurrentRole() throws Exception {
        ready(false); String body=body();
        client.perform(cancel("revoked",body)).andExpect(status().isOk());
        long actor=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorOneId"));
        db.update("DELETE dbo.AccountRole WHERE account_id=? AND role_id=(SELECT id FROM dbo.Role WHERE code='DOCTOR')",actor);
        client.perform(cancel("revoked",body)).andExpect(status().isForbidden());
        assertEquals(0,requests());
    }

    @Test void cancellationDraftStillAllowsIssuingRemainingLines() throws Exception {
        client=(MockMvc)field("mvc"); token=(String)field("doctorToken"); prefix=(String)field("prefix");
        long original=(long)fixture("cashInvoice",new Class<?>[]{boolean.class},true);
        encounter=db.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?",Long.class,original);
        long service=(long)fixture("clinicalOrderService",new Class<?>[0]);
        var draft=(tools.jackson.databind.JsonNode)fixture("clsDraft",new Class<?>[]{long.class,long.class,String.class},encounter,service,"cancel-draft");
        order=draft.get("id").asLong(); invoice=draft.get("invoiceId").asLong();
        fixture("clsDraft",new Class<?>[]{long.class,long.class,String.class},encounter,service,"keep-draft");
        client.perform(cancel("draft",body())).andExpect(status().isOk());
        String version=db.queryForObject("SELECT version FROM dbo.Invoice WHERE id=?",
                (rs,n)->java.util.Base64.getEncoder().encodeToString(rs.getBytes(1)),invoice);
        client.perform((MockHttpServletRequestBuilder)fixture("clsIssue",new Class<?>[]{long.class,long.class,String.class,String.class},
                encounter,invoice,version,prefix+"issue-after-cancel")).andExpect(status().isOk());
        assertEquals(0,requests());
        assertEquals(300000,db.queryForObject("SELECT total_amount FROM dbo.Invoice WHERE id=?",Integer.class,invoice));
    }

    @Test void cancellationPaidCannotWinRaceAgainstAccept() throws Exception {
        ready(true);
        var lab=(com.suncare.clinic.modules.clinical.repository.LabWorkspaceRepository)field("labRepository");
        var held=new java.util.concurrent.CountDownLatch(1);
        var competing=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var sessions=java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        doAnswer(invocation->{
            Object result=invocation.callRealMethod();
            sessions.add(db.queryForObject("SELECT @@SPID",Integer.class));
            held.countDown(); assertTrue(release.await(15,java.util.concurrent.TimeUnit.SECONDS)); return result;
        }).when(cancellation).lock(encounter,order);
        doAnswer(invocation->{
            sessions.add(db.queryForObject("SELECT @@SPID",Integer.class)); competing.countDown();
            return invocation.callRealMethod();
        }).when(lab).lock(anyLong(),anyLong(),anyLong());
        String cancelBody=body();
        String labBody=(String)fixture("labBody",new Class<?>[]{long.class,boolean.class},order,true);
        var labCommand=(MockHttpServletRequestBuilder)fixture("labRequest",new Class<?>[]{long.class,String.class,String.class,String.class,String.class},
                order,"accept",token,prefix+"race-accept",labBody);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first=pool.submit(()->client.perform(cancel("race-cancel",cancelBody)).andReturn().getResponse().getStatus());
            assertTrue(held.await(15,java.util.concurrent.TimeUnit.SECONDS));
            var second=pool.submit(()->client.perform(labCommand).andReturn().getResponse().getStatus());
            assertTrue(competing.await(15,java.util.concurrent.TimeUnit.SECONDS)); release.countDown();
            assertEquals(409,first.get(20,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(200,second.get(20,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2,sessions.size()); assertEquals(0,requests());
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=? AND status='ACCEPTED'",Integer.class,order));
        } finally { release.countDown(); pool.shutdownNow(); reset(lab,cancellation); }
    }
    @Test void cancellationWinsAgainstCashWithoutCollectingCancelledCharge() throws Exception { cashRace(false); }
    @Test void cashWinsAndCancellationCannotUndoItsAllocations() throws Exception { cashRace(true); }

    private void cashRace(boolean cashWins) throws Exception {
        ready(false);
        var cash=(com.suncare.clinic.modules.billing.repository.CashPaymentRepository)field("cashPaymentRepository");
        var encounters=(com.suncare.clinic.modules.encounter.repository.EncounterRepository)field("encounterRepository");
        var cashCommand=(MockHttpServletRequestBuilder)fixture("cashRequest",new Class<?>[]{long.class,String.class,String.class,String.class},
                invoice,fixture("cashierToken",new Class<?>[0]),prefix+"race-cash","{\"amount\":450000}");
        var cancelCommand=cancel("race-cancel",body());
        var held=new java.util.concurrent.CountDownLatch(1);
        var competing=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var sessions=java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        if(cashWins) {
            doAnswer(call->{
                Object result=call.callRealMethod(); sessions.add(db.queryForObject("SELECT @@SPID",Integer.class));
                held.countDown(); assertTrue(release.await(15,java.util.concurrent.TimeUnit.SECONDS)); return result;
            }).when(cash).lockSource(any());
            doAnswer(call->{
                sessions.add(db.queryForObject("SELECT @@SPID",Integer.class)); competing.countDown(); return call.callRealMethod();
            }).when(encounters).lockAppointment(anyLong(),anyLong());
        } else {
            doAnswer(call->{
                Object result=call.callRealMethod(); sessions.add(db.queryForObject("SELECT @@SPID",Integer.class));
                held.countDown(); assertTrue(release.await(15,java.util.concurrent.TimeUnit.SECONDS)); return result;
            }).when(cancellation).lock(encounter,order);
            doAnswer(call->{
                sessions.add(db.queryForObject("SELECT @@SPID",Integer.class)); competing.countDown(); return call.callRealMethod();
            }).when(cash).lockSource(any());
        }
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first=pool.submit(()->client.perform(cashWins?cashCommand:cancelCommand).andReturn().getResponse().getStatus());
            assertTrue(held.await(15,java.util.concurrent.TimeUnit.SECONDS));
            var second=pool.submit(()->client.perform(cashWins?cancelCommand:cashCommand).andReturn().getResponse().getStatus());
            assertTrue(competing.await(15,java.util.concurrent.TimeUnit.SECONDS)); release.countDown();
            assertEquals(200,first.get(20,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(409,second.get(20,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2,sessions.size()); assertEquals(0,requests());
            assertEquals(cashWins?"READY":"CANCELLED",db.queryForObject("SELECT status FROM dbo.ClinicalOrder WHERE id=?",String.class,order));
            assertEquals(cashWins?"ACTIVE":"CANCELLED",db.queryForObject("SELECT status FROM dbo.InvoiceLine WHERE order_id=?",String.class,order));
            assertEquals(cashWins?1:0,db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?",Integer.class,invoice));
        } finally {release.countDown();pool.shutdownNow();reset(cash,encounters,cancellation);}
    }

}
