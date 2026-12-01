package com.suncare.clinic.modules.appointment;

import com.suncare.clinic.modules.clinical.repository.ClinicalOrderCancellationRepository;
import com.suncare.clinic.modules.clinical.repository.ClinicalOrderExpiryRepository;
import com.suncare.clinic.modules.clinical.repository.LabWorkspaceRepository;
import com.suncare.clinic.modules.clinical.service.ClinicalOrderExpiryJob;
import com.suncare.clinic.modules.clinical.service.ClinicalOrderExpiryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties={"spring.flyway.enabled=false","suncare.clinical.carryover-enabled=false",
        "suncare.clinical.expiry-enabled=true","suncare.clinical.expiry-initial-delay-ms=3600000",
        "suncare.billing.facility-name=P20 Test Clinic","suncare.billing.facility-address=P20 fictional address"})
class ClinicalOrderExpiryIT extends OnsiteAppointmentBookingIT {
    @Autowired JdbcTemplate db;
    @Autowired ClinicalOrderExpiryService expiry;
    @Autowired ClinicalOrderExpiryJob job;
    @MockitoSpyBean ClinicalOrderExpiryRepository repository;
    @MockitoSpyBean ClinicalOrderCancellationRepository cancellation;
    private long order,other,encounter,invoice;
    private String token,prefix;
    private MockMvc client;

    private Object field(String name) throws Exception {
        var f=OnsiteAppointmentBookingIT.class.getDeclaredField(name); f.setAccessible(true); return f.get(this);
    }
    private Object fixture(String name,Class<?>[] types,Object...args) throws Exception {
        var m=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types); m.setAccessible(true); return m.invoke(this,args);
    }
    private void ready() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        long[] ids=(long[])fixture("labSetup",new Class<?>[]{boolean.class},true);
        order=ids[0]; other=ids[1]; init();
    }
    private void init() throws Exception {
        client=(MockMvc)field("mvc"); token=(String)field("doctorToken"); prefix=(String)field("prefix");
        encounter=db.queryForObject("SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?",Long.class,order);
        invoice=db.queryForObject("SELECT invoice_id FROM dbo.InvoiceLine WHERE order_id=?",Long.class,order);
    }
    private void expired(long id) {
        // Fake paid dates only on test fixtures; production never modifies paid/deadline snapshots.
        db.update("""
                UPDATE dbo.ClinicalOrder SET fully_paid_at=DATEADD(day,-11,SYSUTCDATETIME()),
                  expires_at=SYSUTCDATETIME() WHERE id=?
                """,id);
    }
    private String state(String table,long id) {
        return db.queryForObject("SELECT status FROM dbo."+table+" WHERE id=?",String.class,id);
    }
    private int requests(long id) {
        return db.queryForObject("""
                SELECT COUNT(*) FROM dbo.RefundRequest r JOIN dbo.PaymentAllocation a ON a.id=r.allocation_id
                JOIN dbo.InvoiceLine l ON l.id=a.invoice_line_id WHERE l.order_id=?
                """,Integer.class,id);
    }
    private MockHttpServletRequestBuilder lab(String action,String key) throws Exception {
        String body=(String)fixture("labBody",new Class<?>[]{long.class,boolean.class},order,true);
        return (MockHttpServletRequestBuilder)fixture("labRequest",new Class<?>[]{long.class,String.class,String.class,String.class,String.class},
                order,action,token,prefix+key,body);
    }
    private void accept() throws Exception { client.perform(lab("accept","accept")).andExpect(status().isOk()); }

    @AfterEach void cleanExpiry() {
        reset(repository,cancellation);
        if(encounter!=0) db.update("""
                DELETE dbo.RefundRequest WHERE allocation_id IN (SELECT a.id FROM dbo.PaymentAllocation a
                JOIN dbo.InvoiceLine l ON l.id=a.invoice_line_id JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=?)
                """,encounter);
    }

    @Test void expiryBoundaryRepeatAndSystemMetadataKeepOtherCharges() throws Exception {
        ready(); expired(order);
        var dates=db.queryForMap("SELECT fully_paid_at,expires_at FROM dbo.ClinicalOrder WHERE id=?",order);
        assertTrue(repository.candidates().contains(order));
        for(int i=0;i<3;i++) job.refresh();
        assertEquals("CANCELLED",state("ClinicalOrder",order));
        assertEquals("READY",state("ClinicalOrder",other));
        assertEquals(1,requests(order)); assertEquals(0,requests(other));
        assertEquals(dates,db.queryForMap("SELECT fully_paid_at,expires_at FROM dbo.ClinicalOrder WHERE id=?",order));
        assertEquals("EXPIRED",db.queryForObject("SELECT cancel_reason FROM dbo.ClinicalOrder WHERE id=?",String.class,order));
        assertEquals("ORDER_EXPIRED",db.queryForObject("SELECT cancel_reason FROM dbo.InvoiceLine WHERE order_id=?",String.class,order));
        assertNull(db.queryForObject("SELECT cancelled_by FROM dbo.InvoiceLine WHERE order_id=?",Long.class,order));
        assertEquals(150000,db.queryForObject("SELECT amount FROM dbo.InvoiceLine WHERE order_id=?",Integer.class,order));
        assertEquals(450000,db.queryForObject("SELECT total_amount FROM dbo.Invoice WHERE id=?",Integer.class,invoice));
        assertEquals("IN_PROGRESS",state("Encounter",encounter));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrderEvent WHERE order_id=? AND to_status='CANCELLED' AND actor_id IS NULL",Integer.class,order));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='ClinicalOrder' AND entity_id=? AND action='CLINICAL_ORDER_EXPIRED' AND actor_type='SYSTEM' AND actor_id IS NULL",Integer.class,order));
        assertFalse(repository.candidates().contains(order)); assertFalse(expiry.expireOne(order));
    }

    @Test void expiryClosesAcceptedQueueAndBlocksStart() throws Exception {
        ready(); accept(); expired(order);
        assertTrue(expiry.expireOne(order));
        assertEquals("EXPIRED",db.queryForObject("SELECT status FROM dbo.ClinicalQueueEntry WHERE order_id=?",String.class,order));
        client.perform(lab("start","late-start")).andExpect(status().isConflict());
        assertEquals(1,requests(order));
    }

    @Test void expiryWaitingQueueKeepsEncounterAndAppointmentWaiting() throws Exception {
        ready();
        long actor=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorOneId"));
        db.update("""
                INSERT dbo.ClinicalQueueEntry(order_id,room_id,checked_in_by,checked_in_at,status)
                VALUES (?,?,?,SYSUTCDATETIME(),'WAITING')
                """,order,field("labRoom"),actor);
        db.update("UPDATE dbo.ClinicalOrder SET status='QUEUED' WHERE id=?",order);
        db.update("UPDATE dbo.Encounter SET status='WAITING_CLS' WHERE id=?",encounter);
        expired(order); assertTrue(expiry.expireOne(order));
        assertEquals("EXPIRED",db.queryForObject("SELECT status FROM dbo.ClinicalQueueEntry WHERE order_id=?",String.class,order));
        assertEquals("WAITING_CLS",state("Encounter",encounter));
        assertEquals("BOOKED",db.queryForObject("SELECT a.status FROM dbo.Appointment a JOIN dbo.Encounter e ON e.appointment_id=a.id WHERE e.id=?",String.class,encounter));
        assertEquals(1,requests(order));
    }

    @Test void expirySkipsFutureUnpaidAndAlreadyStartedButAllowsDraftAfterDeadline() throws Exception {
        order=(long)fixture("resultSetup",new Class<?>[0]); init();
        expired(order);
        assertFalse(expiry.expireOne(order));
        assertEquals("IN_PROGRESS",state("ClinicalOrder",order));
        long numeric=(long)fixture("resultAnalyte",new Class<?>[]{long.class,String.class},order,"N");
        Object body=fixture("resultBody",new Class<?>[]{long.class,String.class,java.util.List.class},order,null,
                java.util.List.of(java.util.Map.of("analyteId",numeric,"numericValue",new java.math.BigDecimal("12.34"))));
        fixture("resultSave",new Class<?>[]{long.class,String.class,Object.class},order,"after-expiry",body);
        long future=db.queryForObject("SELECT id FROM dbo.ClinicalOrder WHERE encounter_id=? AND id<>?",Long.class,encounter,order);
        assertFalse(expiry.expireOne(future));
        db.update("UPDATE dbo.ClinicalOrder SET status='PENDING_PAYMENT',fully_paid_at=NULL,expires_at=NULL,validity_days=NULL WHERE id=?",future);
        assertFalse(expiry.expireOne(future));
        assertEquals(0,requests(order)); assertEquals(0,requests(future));
    }

    @Test void expiryAuditFailureRollsBackThenRetriesAndBatchContinues() throws Exception {
        ready(); accept(); expired(order); expired(other);
        doThrow(new IllegalStateException("P29 expiry audit rollback fixture")).when(cancellation).expiryAudit(order);
        assertThrows(IllegalStateException.class,()->expiry.expireOne(order));
        assertEquals("ACCEPTED",state("ClinicalOrder",order));
        assertEquals("ACTIVE",db.queryForObject("SELECT status FROM dbo.InvoiceLine WHERE order_id=?",String.class,order));
        assertEquals("ACCEPTED",db.queryForObject("SELECT status FROM dbo.ClinicalQueueEntry WHERE order_id=?",String.class,order));
        assertEquals(0,requests(order));
        var batch=expiry.refresh(); assertEquals(1,batch.failed()); assertEquals(1,batch.expired());
        assertEquals("CANCELLED",state("ClinicalOrder",other));
        reset(cancellation);
        assertTrue(expiry.expireOne(order)); assertEquals(1,requests(order));
    }

    @Test void expiryMultipleAllocationsPreserveFullPaidAmount() throws Exception {
        ready();
        var source=db.queryForMap("SELECT a.id,a.payment_id,a.invoice_line_id FROM dbo.PaymentAllocation a JOIN dbo.InvoiceLine l ON l.id=a.invoice_line_id WHERE l.order_id=?",order);
        db.update("UPDATE dbo.PaymentAllocation SET amount=100000 WHERE id=?",source.get("id"));
        db.update("UPDATE dbo.Payment SET amount=amount-50000 WHERE id=?",source.get("payment_id"));
        long payment=db.queryForObject("""
                INSERT dbo.Payment(code,invoice_id,method,amount,currency,status,paid_at,confirmed_by,idempotency_key)
                OUTPUT INSERTED.id SELECT ?,invoice_id,'CASH',50000,'VND','CONFIRMED',paid_at,confirmed_by,?
                FROM dbo.Payment WHERE id=?
                """,Long.class,prefix+"split",prefix+"split",source.get("payment_id"));
        db.update("INSERT dbo.PaymentAllocation(payment_id,invoice_line_id,amount) VALUES (?,?,50000)",payment,source.get("invoice_line_id"));
        expired(order); assertTrue(expiry.expireOne(order));
        assertEquals(2,requests(order));
        assertEquals(150000,db.queryForObject("SELECT SUM(r.amount) FROM dbo.RefundRequest r JOIN dbo.PaymentAllocation a ON a.id=r.allocation_id JOIN dbo.InvoiceLine l ON l.id=a.invoice_line_id WHERE l.order_id=?",Integer.class,order));
        assertFalse(expiry.expireOne(order)); assertEquals(2,requests(order));
    }

    @Test void expiryOnlyOneOfThreeOrdersLeavesUsedServicesAndExaminationUntouched() throws Exception {
        ready();
        long first=order,second=other;
        long service=db.queryForObject("SELECT service_id FROM dbo.ClinicalOrder WHERE id=?",Long.class,order);
        var third=(tools.jackson.databind.JsonNode)fixture("clsDraft",new Class<?>[]{long.class,long.class,String.class},encounter,service,"third");
        order=third.get("id").asLong(); invoice=third.get("invoiceId").asLong();
        String version=db.queryForObject("SELECT version FROM dbo.Invoice WHERE id=?",(rs,n)->java.util.Base64.getEncoder().encodeToString(rs.getBytes(1)),invoice);
        client.perform((MockHttpServletRequestBuilder)fixture("clsIssue",new Class<?>[]{long.class,long.class,String.class,String.class},encounter,invoice,version,prefix+"issue-third"))
                .andExpect(status().isOk());
        client.perform((MockHttpServletRequestBuilder)fixture("cashRequest",new Class<?>[]{long.class,String.class,String.class,String.class},
                invoice,field("doctorTwoToken"),prefix+"pay-third","{\"amount\":300000}")).andExpect(status().isOk());
        // Published result fixtures represent the two already used services; publication itself is tested in P27.
        long actor=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorOneId"));
        for(long used:new long[]{first,second}) {
            db.update("UPDATE dbo.ClinicalOrder SET status='COMPLETED',started_at=SYSUTCDATETIME(),completed_at=SYSUTCDATETIME() WHERE id=?",used);
            db.update("""
                    INSERT dbo.ResultVersion(order_id,version_no,status,description,authored_by,confirmed_by,confirmed_at,published_by,published_at)
                    VALUES (?,1,'PUBLISHED',N'P29 used service fixture',?,?,SYSUTCDATETIME(),?,SYSUTCDATETIME())
                    """,used,actor,actor,actor);
        }
        var before=db.queryForList("SELECT l.id,l.status,l.amount FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=? AND (l.order_id IS NULL OR l.order_id<>?) ORDER BY l.id",encounter,order);
        expired(order); job.refresh();
        assertEquals(before,db.queryForList("SELECT l.id,l.status,l.amount FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=? AND (l.order_id IS NULL OR l.order_id<>?) ORDER BY l.id",encounter,order));
        assertEquals("COMPLETED",state("ClinicalOrder",first)); assertEquals("COMPLETED",state("ClinicalOrder",second));
        assertEquals(0,requests(first)); assertEquals(0,requests(second)); assertEquals(1,requests(order));
    }

    @Test void expiryTwoWorkersCreateOnlyOneCancellationAndRefund() throws Exception {
        ready(); expired(order);
        var sessions=ConcurrentHashMap.<Integer>newKeySet();
        var arrivals=new CountDownLatch(2);
        doAnswer(invocation->{
            sessions.add(db.queryForObject("SELECT @@SPID",Integer.class));
            arrivals.countDown(); assertTrue(arrivals.await(15,TimeUnit.SECONDS)); return invocation.callRealMethod();
        }).when(repository).lock(encounter,order);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->expiry.expireOne(order)); var b=pool.submit(()->expiry.expireOne(order));
            assertNotEquals(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));
            assertEquals(2,sessions.size()); assertEquals(1,requests(order));
        } finally {pool.shutdownNow(); reset(repository);}
    }

    @Test void expiryWinsRaceAgainstStartWithTwoSqlSessions() throws Exception {
        ready(); accept(); expired(order);
        var command=lab("start","race-start");
        var held=new CountDownLatch(1); var competing=new CountDownLatch(1); var release=new CountDownLatch(1);
        var sessions=ConcurrentHashMap.<Integer>newKeySet();
        var lab=(LabWorkspaceRepository)field("labRepository");
        doAnswer(invocation->{
            Object result=invocation.callRealMethod(); sessions.add(db.queryForObject("SELECT @@SPID",Integer.class));
            held.countDown(); assertTrue(release.await(15,TimeUnit.SECONDS)); return result;
        }).when(repository).lock(encounter,order);
        doAnswer(invocation->{
            sessions.add(db.queryForObject("SELECT @@SPID",Integer.class)); competing.countDown(); return invocation.callRealMethod();
        }).when(lab).lock(anyLong(),anyLong(),anyLong());
        var pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->expiry.expireOne(order)); assertTrue(held.await(15,TimeUnit.SECONDS));
            var b=pool.submit(()->client.perform(command).andReturn().getResponse().getStatus());
            assertTrue(competing.await(15,TimeUnit.SECONDS)); release.countDown();
            assertTrue(a.get(20,TimeUnit.SECONDS)); assertEquals(409,b.get(20,TimeUnit.SECONDS));
            assertEquals(2,sessions.size()); assertEquals(1,requests(order));
            assertNull(db.queryForObject("SELECT started_at FROM dbo.ClinicalOrder WHERE id=?",java.sql.Timestamp.class,order));
        } finally {release.countDown();pool.shutdownNow();reset(lab,repository);}
    }

    @Test void expiryRechecksAfterStartWinsAcrossRealDeadline() throws Exception {
        ready(); accept();
        db.update("UPDATE dbo.ClinicalOrder SET expires_at=DATEADD(second,5,SYSUTCDATETIME()) WHERE id=?",order);
        var command=lab("start","start-wins");
        var held=new CountDownLatch(1); var competing=new CountDownLatch(1); var release=new CountDownLatch(1);
        var sessions=ConcurrentHashMap.<Integer>newKeySet();
        var lab=(LabWorkspaceRepository)field("labRepository");
        doAnswer(invocation->{
            sessions.add(db.queryForObject("SELECT @@SPID",Integer.class)); held.countDown();
            assertTrue(release.await(20,TimeUnit.SECONDS)); return invocation.callRealMethod();
        }).when(lab).start(anyLong(),anyLong(),org.mockito.ArgumentMatchers.any());
        doAnswer(invocation->{
            sessions.add(db.queryForObject("SELECT @@SPID",Integer.class)); competing.countDown(); return invocation.callRealMethod();
        }).when(repository).lock(encounter,order);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->client.perform(command).andReturn().getResponse().getStatus());
            assertTrue(held.await(10,TimeUnit.SECONDS));
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
            while(db.queryForObject("SELECT CASE WHEN expires_at<=SYSUTCDATETIME() THEN 1 ELSE 0 END FROM dbo.ClinicalOrder WHERE id=?",Integer.class,order)==0) {
                assertTrue(System.nanoTime()<deadline); Thread.sleep(20);
            }
            assertTrue(repository.candidates().contains(order));
            var b=pool.submit(()->expiry.expireOne(order));
            assertTrue(competing.await(10,TimeUnit.SECONDS)); release.countDown();
            assertEquals(200,a.get(20,TimeUnit.SECONDS)); assertFalse(b.get(20,TimeUnit.SECONDS));
            assertEquals(2,sessions.size()); assertEquals("IN_PROGRESS",state("ClinicalOrder",order)); assertEquals(0,requests(order));
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE id=? AND started_at<expires_at",Integer.class,order));
        } finally {release.countDown();pool.shutdownNow();reset(lab,repository);}
    }
}
