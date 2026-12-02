package com.suncare.clinic.modules.appointment;

import com.suncare.clinic.modules.billing.repository.CashRefundRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.flyway.enabled=false","suncare.clinical.carryover-enabled=false",
        "suncare.clinical.expiry-enabled=false","suncare.billing.facility-name=P20 Test Clinic",
        "suncare.billing.facility-address=P20 fictional address"})
class CashRefundIT extends OnsiteAppointmentBookingIT {
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    @MockitoSpyBean CashRefundRepository refunds;
    private MockMvc client;
    private String token,doctor,prefix;
    private long encounter,request,order,otherOrder,payment,actor;

    private Object field(String name) throws Exception {
        var f=OnsiteAppointmentBookingIT.class.getDeclaredField(name); f.setAccessible(true); return f.get(this);
    }
    private Object fixture(String name,Class<?>[] types,Object...args) throws Exception {
        var m=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types); m.setAccessible(true); return m.invoke(this,args);
    }
    private String version(String table,long id) {
        return db.queryForObject("SELECT version FROM dbo."+table+" WHERE id=?",
                (rs,n)->Base64.getEncoder().encodeToString(rs.getBytes(1)),id);
    }
    private void ready() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        long[] ids=(long[])fixture("labSetup",new Class<?>[]{boolean.class},true);
        order=ids[0]; otherOrder=ids[1];
        client=(MockMvc)field("mvc"); token=(String)field("doctorTwoToken"); doctor=(String)field("doctorToken"); prefix=(String)field("prefix");
        encounter=db.queryForObject("SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?",Long.class,order);
        actor=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorTwoId"));
        request=cancel(order,"cancel-first");
        payment=db.queryForObject("SELECT payment_id FROM dbo.RefundRequest WHERE id=?",Long.class,request);
    }
    private long cancel(long id,String key) throws Exception {
        client.perform(post("/api/doctor/encounters/"+encounter+"/clinical-orders/"+id+"/cancel")
                .header("Authorization","Bearer "+doctor).header("Idempotency-Key",prefix+key)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(Map.of("version",version("ClinicalOrder",id),
                        "reason","CLINICAL_DECISION","note","P30 fictional cancellation")))).andExpect(status().isOk());
        return db.queryForObject("SELECT rr.id FROM dbo.RefundRequest rr JOIN dbo.PaymentAllocation a ON a.id=rr.allocation_id JOIN dbo.InvoiceLine l ON l.id=a.invoice_line_id WHERE l.order_id=?",Long.class,id);
    }
    private MockHttpServletRequestBuilder command(long id,String action,String key,Object body) throws Exception {
        return post("/api/cashier/refund-requests/"+id+"/"+action).header("Authorization","Bearer "+token)
                .header("Idempotency-Key",prefix+key).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body));
    }
    private Map<String,Object> body(long id,int amount,String reference) {
        return new HashMap<>(Map.of("version",version("RefundRequest",id),"amount",amount,"method","CASH",
                "externalReference",reference,"paidConfirmed",true));
    }
    private void start(long id) throws Exception {
        client.perform(command(id,"start","start-"+id,Map.of("version",version("RefundRequest",id))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.request.status").value("PROCESSING"));
    }
    private int count() { return db.queryForObject("SELECT COUNT(*) FROM dbo.Refund WHERE request_id=?",Integer.class,request); }

    @AfterEach void cleanupRefund() {
        reset(refunds);
        if(encounter!=0) {
            db.update("""
                    DELETE dbo.CommandReceipt WHERE command_type IN ('CASH_REFUND_START','CASH_REFUND_RECORD')
                      AND account_id IN (?,?)
                    """,actor,db.queryForObject("SELECT id FROM dbo.Account WHERE staff_id=?",Long.class,fieldUnchecked("doctorOneId")));
            db.update("DELETE dbo.AuditEvent WHERE entity_type IN ('Refund','RefundRequest') AND actor_id IN (?,?)",actor,
                    db.queryForObject("SELECT id FROM dbo.Account WHERE staff_id=?",Long.class,fieldUnchecked("doctorOneId")));
            db.update("""
                    DELETE f FROM dbo.Refund f JOIN dbo.RefundRequest rr ON rr.id=f.request_id JOIN dbo.Payment p ON p.id=rr.payment_id
                    JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=?
                    """,encounter);
            db.update("DELETE rr FROM dbo.RefundRequest rr JOIN dbo.Payment p ON p.id=rr.payment_id JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=?",encounter);
        }
    }
    private Object fieldUnchecked(String name) { try { return field(name); } catch(Exception e) { throw new IllegalStateException(e); } }

    @Test void refundListsStartsPartialCompletesAndReplaysImmutableRows() throws Exception {
        ready();
        BigDecimal cashBefore=new BigDecimal(mapper.readTree(client.perform(get("/api/cashier/invoices/search")
                .header("Authorization","Bearer "+token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("statistics").get("receivedToday").asString());
        client.perform(get("/api/cashier/refund-requests").header("Authorization","Bearer "+token)
                .param("search",db.queryForObject("SELECT code FROM dbo.RefundRequest WHERE id=?",String.class,request)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].remainingAmount").value(150000));
        var start=Map.of("version",version("RefundRequest",request));
        client.perform(command(request,"refunds","too-early",body(request,1,"P30-early"))).andExpect(status().isConflict());
        client.perform(command(request,"start","start",start)).andExpect(status().isOk());
        client.perform(command(request,"start","start",start)).andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true));
        var partial=body(request,50000,"P30-PARTIAL");
        var response=client.perform(command(request,"refunds","partial",partial)).andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.request.remainingAmount").value(100000))
                .andExpect(jsonPath("$.detail.request.status").value("PROCESSING")).andReturn();
        long id=mapper.readTree(response.getResponse().getContentAsString()).get("refund").get("id").asLong();
        var immutable=db.queryForMap("SELECT * FROM dbo.Refund WHERE id=?",id);
        for(int i=0;i<3;i++) client.perform(command(request,"refunds","partial",partial)).andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true));
        assertEquals(1,count());
        client.perform(command(request,"refunds","reference-duplicate",body(request,1,"P30-PARTIAL")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REFUND_REFERENCE_USED"));
        client.perform(command(request,"refunds","stale",partial)).andExpect(status().isConflict());
        var changed=new HashMap<>(partial); changed.put("amount",40000);
        client.perform(command(request,"refunds","partial",changed)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        client.perform(command(request,"refunds","complete",body(request,100000,"P30-FINAL"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.request.status").value("COMPLETED")).andExpect(jsonPath("$.detail.request.remainingAmount").value(0));
        client.perform(command(request,"refunds","partial",partial)).andExpect(status().isOk()).andExpect(jsonPath("$.refund.id").value(id));
        client.perform(command(request,"refunds","over-complete",body(request,1,"P30-EXTRA"))).andExpect(status().isConflict());
        assertEquals(2,count()); assertEquals(immutable,db.queryForMap("SELECT * FROM dbo.Refund WHERE id=?",id));
        assertEquals("CANCELLED",db.queryForObject("SELECT status FROM dbo.ClinicalOrder WHERE id=?",String.class,order));
        assertEquals(150000,db.queryForObject("SELECT amount FROM dbo.InvoiceLine WHERE order_id=?",Integer.class,order));
        assertEquals("IN_PROGRESS",db.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,encounter));
        long invoice=db.queryForObject("SELECT invoice_id FROM dbo.Payment WHERE id=?",Long.class,payment);
        client.perform(get("/api/cashier/invoices/"+invoice+"/detail").header("Authorization","Bearer "+token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.invoice.totalAmount").value(450000))
                .andExpect(jsonPath("$.paymentAmount").value("0")).andExpect(jsonPath("$.canCollect").value(false));
        client.perform(get("/api/cashier/invoices/"+invoice).header("Authorization","Bearer "+token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outstanding").value(0));
        BigDecimal cashAfter=new BigDecimal(mapper.readTree(client.perform(get("/api/cashier/invoices/search")
                .header("Authorization","Bearer "+token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("statistics").get("receivedToday").asString());
        assertEquals(0,cashBefore.subtract(new BigDecimal("150000")).compareTo(cashAfter));
    }

    @Test void refundRejectsInvalidInputsUnsupportedChannelsFilesAndOverpayment() throws Exception {
        ready(); start(request);
        for(var change:List.of(Map.of("amount",0),Map.of("amount",new BigDecimal("1.5")),Map.of("method","MANUAL_TRANSFER"),
                Map.of("externalReference","   "),Map.of("externalReference","X".repeat(151)),Map.of("paidConfirmed",false),
                Map.of("version","bad"),Map.of("evidenceFileId",123))) {
            var invalid=body(request,100,"P30-invalid"); invalid.putAll(change);
            client.perform(command(request,"refunds","invalid",invalid)).andExpect(status().isBadRequest());
        }
        client.perform(command(request,"refunds","over",body(request,150001,"P30-over")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REFUND_EXCEEDS_REMAINING"));
        client.perform(get("/api/cashier/refund-requests").param("pageSize","100").header("Authorization","Bearer "+token)).andExpect(status().isBadRequest());
        client.perform(get("/api/cashier/refund-requests/999999999").header("Authorization","Bearer "+token)).andExpect(status().isNotFound());
        assertEquals(0,count());
    }

    @Test void refundRechecksRolesStaffAccountAndActorOnReplay() throws Exception {
        ready(); start(request);
        var body=body(request,50000,"P30-role");
        client.perform(command(request,"refunds","role",body)).andExpect(status().isOk());
        String cashier=token; token=doctor;
        client.perform(command(request,"refunds","role",body)).andExpect(status().isForbidden());
        long otherActor=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorOneId"));
        db.update("INSERT dbo.AccountRole(account_id,role_id,granted_at) SELECT ?,id,SYSUTCDATETIME() FROM dbo.Role WHERE code='CASHIER'",otherActor);
        client.perform(command(request,"refunds","role",body)).andExpect(status().isConflict());
        token=cashier;
        db.update("UPDATE dbo.Staff SET is_active=0 WHERE id=?",field("doctorTwoId"));
        client.perform(command(request,"refunds","role",body)).andExpect(status().isForbidden());
        db.update("UPDATE dbo.Staff SET is_active=1 WHERE id=?",field("doctorTwoId"));
        db.update("UPDATE dbo.Account SET status='LOCKED' WHERE id=?",actor);
        client.perform(command(request,"refunds","role",body)).andExpect(status().isUnauthorized());
        db.update("UPDATE dbo.Account SET status='ACTIVE' WHERE id=?",actor);
        db.update("DELETE dbo.AccountRole WHERE account_id=? AND role_id=(SELECT id FROM dbo.Role WHERE code='CASHIER')",actor);
        client.perform(command(request,"refunds","role",body)).andExpect(status().isForbidden());
        assertEquals(1,count());
    }

    @Test @org.springframework.transaction.annotation.Transactional
    void refundPermissionIsRequiredEvenForCashierAndAdminHasNoAutomaticWrite() throws Exception {
        ready(); start(request);
        db.update("DELETE dbo.RolePermission WHERE role_id=(SELECT id FROM dbo.Role WHERE code='CASHIER') AND permission_id=(SELECT id FROM dbo.Permission WHERE code='REFUND_PROCESS')");
        client.perform(command(request,"refunds","missing-permission",body(request,100,"P30-no-permission"))).andExpect(status().isForbidden());
        db.update("INSERT dbo.AccountRole(account_id,role_id,granted_at) SELECT ?,id,SYSUTCDATETIME() FROM dbo.Role WHERE code='SYSTEM_ADMIN'",actor);
        db.update("DELETE dbo.AccountRole WHERE account_id=? AND role_id=(SELECT id FROM dbo.Role WHERE code='CASHIER')",actor);
        db.update("""
                INSERT dbo.RolePermission(role_id,permission_id)
                SELECT r.id,p.id FROM dbo.Role r CROSS JOIN dbo.Permission p
                WHERE r.code='SYSTEM_ADMIN' AND p.code='REFUND_PROCESS'
                  AND NOT EXISTS (SELECT 1 FROM dbo.RolePermission rp WHERE rp.role_id=r.id AND rp.permission_id=p.id)
                """);
        client.perform(command(request,"refunds","admin",body(request,100,"P30-admin")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("REFUND_ACCESS_DENIED"));
        assertEquals(0,count());
    }

    @Test void refundRejectsInvalidAllocationAndPaymentReservationsWithoutWriting() throws Exception {
        ready(); start(request);
        db.update("UPDATE dbo.RefundRequest SET amount=150001 WHERE id=?",request);
        client.perform(command(request,"refunds","bad-allocation",body(request,1,"P30-allocation")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REFUND_SOURCE_INVALID"));
        db.update("UPDATE dbo.RefundRequest SET amount=150000 WHERE id=?",request);
        db.update("UPDATE dbo.Payment SET amount=100000 WHERE id=?",payment);
        client.perform(command(request,"refunds","bad-payment",body(request,1,"P30-payment"))).andExpect(status().isConflict());
        db.update("UPDATE dbo.Payment SET amount=450000 WHERE id=?",payment);
        db.update("UPDATE dbo.InvoiceLine SET status='ACTIVE',cancelled_at=NULL,cancelled_by=NULL,cancel_reason=NULL WHERE order_id=?",order);
        client.perform(command(request,"refunds","active-line",body(request,1,"P30-active"))).andExpect(status().isConflict());
        assertEquals(0,count());
    }

    @Test void refundReceiptFailureRollsBackRefundStatusAuditAndAllowsSameRetry() throws Exception {
        ready(); start(request);
        var body=body(request,150000,"P30-rollback"); String before=version("RefundRequest",request);
        doThrow(new IllegalStateException("P30 rollback receipt fixture")).when(refunds).receipt(anyLong(),eq("CASH_REFUND_RECORD"),anyString(),anyString(),anyString(),anyLong());
        assertThrows(jakarta.servlet.ServletException.class,()->client.perform(command(request,"refunds","rollback",body)));
        assertEquals(0,count()); assertEquals(before,version("RefundRequest",request));
        assertEquals("PROCESSING",db.queryForObject("SELECT status FROM dbo.RefundRequest WHERE id=?",String.class,request));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE actor_id=? AND action='CASH_REFUND_RECORDED'",Integer.class,actor));
        reset(refunds);
        client.perform(command(request,"refunds","rollback",body)).andExpect(status().isOk()); assertEquals(1,count());
    }

    @Test void refundAllocationMustBelongToRequestPayment() throws Exception {
        ready(); start(request);
        long invoice=db.queryForObject("SELECT invoice_id FROM dbo.Payment WHERE id=?",Long.class,payment);
        long otherPayment=db.queryForObject("""
                INSERT dbo.Payment(code,invoice_id,method,amount,currency,status,paid_at,confirmed_by,idempotency_key)
                OUTPUT INSERTED.id VALUES (?,?,'CASH',50000,'VND','CONFIRMED',SYSUTCDATETIME(),?,?)
                """,Long.class,prefix+"foreign-source",invoice,actor,prefix+"foreign-source");
        long allocation=db.queryForObject("""
                INSERT dbo.PaymentAllocation(payment_id,invoice_line_id,amount) OUTPUT INSERTED.id
                SELECT ?,id,50000 FROM dbo.InvoiceLine WHERE order_id=?
                """,Long.class,otherPayment,order);
        db.update("UPDATE dbo.RefundRequest SET allocation_id=? WHERE id=?",allocation,request);
        client.perform(command(request,"refunds","wrong-payment",body(request,1,"P30-wrong-source")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REFUND_SOURCE_INVALID"));
        assertEquals(0,count());
    }

    @Test void refundUnallocatedOverpaymentIsBoundedAndReservesOtherRequests() throws Exception {
        ready();
        // Legacy excess cash receipt fixture; the current collection API requires full outstanding only.
        db.update("UPDATE dbo.Payment SET amount=600000 WHERE id=?",payment);
        long credit=db.queryForObject("""
                INSERT dbo.RefundRequest(code,payment_id,reason,amount,status,requested_at,requested_by,idempotency_key)
                OUTPUT INSERTED.id VALUES (?,?,'OVERPAYMENT',100000,'REQUESTED',SYSUTCDATETIME(),?,?)
                """,Long.class,prefix+"excess",payment,actor,prefix+"excess");
        start(credit);
        client.perform(command(credit,"refunds","excess",body(credit,100000,"P30-excess"))).andExpect(status().isOk());
        long extra=db.queryForObject("""
                INSERT dbo.RefundRequest(code,payment_id,reason,amount,status,requested_at,requested_by,idempotency_key)
                OUTPUT INSERTED.id VALUES (?,?,'OVERPAYMENT',100000,'REQUESTED',SYSUTCDATETIME(),?,?)
                """,Long.class,prefix+"too-much-excess",payment,actor,prefix+"too-much-excess");
        client.perform(command(extra,"start","bad-excess",Map.of("version",version("RefundRequest",extra))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REFUND_SOURCE_INVALID"));
        assertEquals(0,count());
        assertEquals(100000,db.queryForObject("SELECT SUM(f.amount) FROM dbo.Refund f JOIN dbo.RefundRequest rr ON rr.id=f.request_id WHERE rr.payment_id=?",Integer.class,payment));
    }

    @Test void refundStartAuditFailureRollsBackProcessingAndReceipt() throws Exception {
        ready(); var body=Map.of("version",version("RefundRequest",request));
        doThrow(new IllegalStateException("P30 start audit rollback fixture")).when(refunds).audit(actor,"REFUND_PROCESSING_STARTED","RefundRequest",request);
        assertThrows(jakarta.servlet.ServletException.class,()->client.perform(command(request,"start","rollback-start",body)));
        assertEquals("REQUESTED",db.queryForObject("SELECT status FROM dbo.RefundRequest WHERE id=?",String.class,request));
        reset(refunds); client.perform(command(request,"start","rollback-start",body)).andExpect(status().isOk());
    }

    @Test void refundAfterEncounterCompletedDoesNotReopenClinicalRecords() throws Exception {
        ready();
        db.update("UPDATE dbo.Encounter SET status='COMPLETED',completed_at=SYSUTCDATETIME() WHERE id=?",encounter);
        db.update("UPDATE dbo.Appointment SET status='COMPLETED' WHERE id=(SELECT appointment_id FROM dbo.Encounter WHERE id=?)",encounter);
        start(request);
        client.perform(command(request,"refunds","after-completion",body(request,150000,"P30-completed"))).andExpect(status().isOk());
        assertEquals("COMPLETED",db.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,encounter));
    }

    @Test void refundConcurrentRetryUsesTwoSqlConnectionsAndOneRefund() throws Exception { race(false,false); }
    @Test void refundConcurrentDifferentKeysCannotSpendSameRequestTwice() throws Exception { race(true,false); }
    @Test void refundConcurrentRequestsSharePaymentAndPreserveTotalLimit() throws Exception { race(true,true); }

    private void race(boolean differentKeys,boolean siblings) throws Exception {
        ready(); long second=siblings?cancel(otherOrder,"cancel-second"):request;
        start(request); if(siblings) start(second);
        var first=body(request,150000,"P30-race-first");
        var next=siblings?body(second,300000,"P30-race-second"):first;
        var sessions=ConcurrentHashMap.<Integer>newKeySet(); var arrivals=new CountDownLatch(2);
        doAnswer(invocation->{
            sessions.add(db.queryForObject("SELECT @@SPID",Integer.class));
            arrivals.countDown(); assertTrue(arrivals.await(15,TimeUnit.SECONDS)); return invocation.callRealMethod();
        }).when(refunds).lockSource(any());
        var pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->client.perform(command(request,"refunds","race-a",first)).andReturn().getResponse().getStatus());
            var b=pool.submit(()->client.perform(command(second,"refunds",differentKeys?"race-b":"race-a",next)).andReturn().getResponse().getStatus());
            int left=a.get(25,TimeUnit.SECONDS),right=b.get(25,TimeUnit.SECONDS);
            if(differentKeys && !siblings) assertTrue((left==200 && right==409)||(left==409 && right==200));
            else {assertEquals(200,left);assertEquals(200,right);}
            assertEquals(2,sessions.size()); assertEquals(1,count());
            assertEquals(siblings?450000:150000,db.queryForObject("SELECT SUM(f.amount) FROM dbo.Refund f JOIN dbo.RefundRequest rr ON rr.id=f.request_id WHERE rr.payment_id=?",Integer.class,payment));
        } finally {pool.shutdownNow();reset(refunds);}
    }
}
