package com.suncare.clinic.modules.appointment;

import com.suncare.clinic.modules.billing.repository.CashPaymentRepository;
import com.suncare.clinic.modules.billing.repository.MomoSettlementRepository;
import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository;
import com.suncare.clinic.modules.billing.service.MomoReconciliationService;
import com.suncare.clinic.modules.billing.service.MomoSandboxClient;
import java.math.BigDecimal;
import java.util.Set;
import java.util.concurrent.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class MomoOnsitePolicyIT extends OnsiteAppointmentBookingIT {
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired CashPaymentRepository cash;
    @Autowired MomoSettlementRepository settlement;
    @Autowired MomoSandboxClient gateway;
    @Autowired MomoReconciliationService reconciliation;
    @Autowired MomoPaymentRequestRepository requests;

    private Object field(String name) throws Exception {
        var f=OnsiteAppointmentBookingIT.class.getDeclaredField(name); f.setAccessible(true); return f.get(this);
    }
    private Object fixture(String name,Class<?>[] types,Object...args) throws Exception {
        var method=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types); method.setAccessible(true);
        try { return method.invoke(this,args); }
        catch(java.lang.reflect.InvocationTargetException failure) {
            if(failure.getCause() instanceof Exception cause) throw cause;
            if(failure.getCause() instanceof Error cause) throw cause;
            throw failure;
        }
    }
    private MockMvc client() throws Exception { return (MockMvc)field("mvc"); }
    private String prefix() throws Exception { return (String)field("prefix"); }
    private long invoice() throws Exception { return (long)fixture("cashInvoice",new Class<?>[]{boolean.class},true); }
    private long clsInvoice() throws Exception { return (long)fixture("clsCashInvoice",new Class<?>[0]); }
    private String request(long invoice,long amount) throws Exception {
        return (String)fixture("momoOrder",new Class<?>[]{long.class,long.class},invoice,amount);
    }
    private String signed(String order,String request,long amount,long ref) throws Exception {
        return (String)fixture("signedMomoIpn",new Class<?>[]{String.class,String.class,String.class,long.class,int.class,long.class},
                "test-partner",order,request,amount,0,ref);
    }
    private int ipn(String body) throws Exception {
        return ((MvcResult)fixture("postMomoIpn",new Class<?>[]{String.class},body)).getResponse().getStatus();
    }
    private int count(String table,long invoice) {
        return db.queryForObject("SELECT COUNT(*) FROM dbo."+table+" WHERE invoice_id=?",Integer.class,invoice);
    }
    private int allocated(long invoice) {
        return db.queryForObject("SELECT COALESCE(SUM(a.amount),0) FROM dbo.PaymentAllocation a JOIN dbo.Payment p ON p.id=a.payment_id WHERE p.invoice_id=?",Integer.class,invoice);
    }
    private int received(long invoice) {
        return db.queryForObject("SELECT COALESCE(SUM(amount),0) FROM dbo.Payment WHERE invoice_id=?",Integer.class,invoice);
    }
    private int events(long invoice) {
        return db.queryForObject("SELECT COUNT(*) FROM dbo.PaymentEvent e JOIN dbo.PaymentRequest r ON r.id=e.payment_request_id WHERE r.invoice_id=?",Integer.class,invoice);
    }
    private void noRefund(long invoice) {
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.RefundRequest r JOIN dbo.Payment p ON p.id=r.payment_id WHERE p.invoice_id=?",Integer.class,invoice));
    }
    private void collect(long invoice,long amount) throws Exception {
        String token=(String)fixture("cashierToken",new Class<?>[0]);
        client().perform((MockHttpServletRequestBuilder)fixture("cashRequest",new Class<?>[]{long.class,String.class,String.class,String.class},
                invoice,token,prefix()+"cash","{\"amount\":"+amount+"}")).andExpect(status().isOk());
    }
    private void readyCount(long invoice,int expected) {
        assertEquals(expected,db.queryForObject("""
                SELECT COUNT(*) FROM dbo.ClinicalOrder o JOIN dbo.InvoiceLine l ON l.order_id=o.id
                WHERE l.invoice_id=? AND o.status='READY' AND o.validity_days=10
                  AND o.expires_at=DATEADD(day,10,o.fully_paid_at)
                """,Integer.class,invoice));
    }
    @AfterEach void cleanupUnmatched() throws Exception {
        reset(cash,settlement,gateway);
        db.update("DELETE dbo.PaymentEvent WHERE payment_request_id IS NULL AND JSON_VALUE(redacted_payload,'$.orderId') LIKE ?",prefix()+"%");
    }

    @Test void momoSignedCallbackIsDurableIdempotentAndUsesAllowlistedEvidence() throws Exception {
        long invoice=invoice(); String key=request(invoice,500000); String body=signed(key,key,500000,71001);
        assertEquals(204,ipn(body)); assertEquals(204,ipn(body));
        assertEquals(1,count("Payment",invoice)); assertEquals(1,events(invoice));
        assertEquals(500000,received(invoice)); assertEquals(500000,allocated(invoice)); noRefund(invoice);
        var event=db.queryForMap("SELECT e.* FROM dbo.PaymentEvent e JOIN dbo.PaymentRequest r ON r.id=e.payment_request_id WHERE r.invoice_id=?",invoice);
        var evidence=json.readTree((String)event.get("redacted_payload"));
        assertEquals("500000",evidence.get("amount").asString());
        assertTrue(evidence.get("matchesRequest").asBoolean());
        assertFalse(evidence.has("signature")); assertFalse(evidence.has("partnerUserId"));
        assertFalse(evidence.has("message")); assertFalse(evidence.has("orderInfo"));
        assertEquals("APPLIED",event.get("processing_status"));
        assertEquals(event.get("received_at"),db.queryForObject("SELECT paid_at FROM dbo.Payment WHERE invoice_id=?",java.sql.Timestamp.class,invoice));
    }

    @Test void momoInvalidSignatureAndInvalidTransactionNeverRecordMoney() throws Exception {
        long invoice=invoice(); String key=request(invoice,500000);
        var node=json.readTree(signed(key,key,500000,71002)).deepCopy();
        ((tools.jackson.databind.node.ObjectNode)node).put("signature","0".repeat(64));
        assertEquals(400,ipn(json.writeValueAsString(node)));
        assertEquals(400,ipn(signed(key,key,500000,0)));
        assertEquals(0,count("Payment",invoice)); assertEquals(0,events(invoice));
    }

    @Test void momoSignedMismatchKeepsActualAmountUnallocatedWithoutRefund() throws Exception {
        long invoice=invoice(); String key=request(invoice,500000);
        assertEquals(204,ipn(signed(key,key,300000,71003)));
        assertEquals(300000,received(invoice)); assertEquals(0,allocated(invoice)); noRefund(invoice);
        assertEquals("REVIEW",db.queryForObject("SELECT e.processing_status FROM dbo.PaymentEvent e JOIN dbo.PaymentRequest r ON r.id=e.payment_request_id WHERE r.invoice_id=?",String.class,invoice));
        // Contradictory signed evidence for the same transaction cannot create another payment.
        assertEquals(204,ipn(signed(key,key,500000,71003)));
        assertEquals(1,count("Payment",invoice)); assertEquals(2,events(invoice)); assertEquals(300000,received(invoice));
    }

    @Test void momoUnknownOrderRetainsVerifiedEventWithoutInventingInvoicePayment() throws Exception {
        String key=prefix()+"UNKNOWN";
        assertEquals(204,ipn(signed(key,key,500000,71004)));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.PaymentEvent WHERE payment_request_id IS NULL AND processing_status='REVIEW' AND JSON_VALUE(redacted_payload,'$.orderId')=?",Integer.class,key));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE provider_transaction_ref='71004'",Integer.class));
    }

    @Test void momoWrongRequestKeyCannotAllocateVerifiedReceipt() throws Exception {
        long invoice=invoice(); String key=request(invoice,500000);
        assertEquals(204,ipn(signed(key,"unknown-key",500000,71005)));
        assertEquals(500000,received(invoice)); assertEquals(0,allocated(invoice)); noRefund(invoice);
    }

    @Test void momoPartialThenFullSettlementReadiesOnlyFullyPaidClsWithoutRenewingFirstDeadline() throws Exception {
        long invoice=clsInvoice(); String first=request(invoice,150000);
        assertEquals(204,ipn(signed(first,first,150000,71006))); readyCount(invoice,1);
        var paid=db.queryForMap("SELECT o.id,o.version,o.expires_at FROM dbo.ClinicalOrder o JOIN dbo.InvoiceLine l ON l.order_id=o.id WHERE l.invoice_id=? AND o.status='READY'",invoice);
        String second=request(invoice,300000);
        assertEquals(204,ipn(signed(second,second,300000,71007))); readyCount(invoice,2);
        assertEquals(450000,allocated(invoice)); assertEquals(450000,received(invoice)); noRefund(invoice);
        var after=db.queryForMap("SELECT id,version,expires_at FROM dbo.ClinicalOrder WHERE id=?",paid.get("id"));
        assertArrayEquals((byte[])paid.get("version"),(byte[])after.get("version"));
        assertEquals(paid.get("expires_at"),after.get("expires_at"));
    }

    @Test void momoOverpaymentPreservesFullReceiptAndCapsEachLineAllocation() throws Exception {
        long invoice=clsInvoice(); String key=request(invoice,600000);
        assertEquals(204,ipn(signed(key,key,600000,71008)));
        assertEquals(600000,received(invoice)); assertEquals(450000,allocated(invoice)); readyCount(invoice,2); noRefund(invoice);
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.InvoiceLine l WHERE l.invoice_id=? AND (SELECT SUM(a.amount) FROM dbo.PaymentAllocation a WHERE a.invoice_line_id=l.id)>l.amount",Integer.class,invoice));
    }

    @Test void momoLateExpiredRequestStillPaysEligibleInvoice() throws Exception {
        long invoice=clsInvoice(); String key=request(invoice,450000);
        db.update("UPDATE dbo.PaymentRequest SET status='EXPIRED',created_at=DATEADD(minute,-10,SYSUTCDATETIME()),expires_at=DATEADD(minute,-5,SYSUTCDATETIME()) WHERE merchant_request_key=?",key);
        assertEquals(204,ipn(signed(key,key,450000,71009))); readyCount(invoice,2);
        assertEquals("SUCCEEDED",db.queryForObject("SELECT status FROM dbo.PaymentRequest WHERE merchant_request_key=?",String.class,key));
        noRefund(invoice);
    }

    @Test void momoAfterCashKeepsUnallocatedReceiptAndNoRefund() throws Exception {
        long invoice=invoice(); String key=request(invoice,500000); collect(invoice,500000);
        assertEquals(204,ipn(signed(key,key,500000,71010)));
        assertEquals(1000000,received(invoice)); assertEquals(500000,allocated(invoice)); noRefund(invoice);
    }

    @Test void momoClosedEncounterKeepsReceiptWithoutAllocation() throws Exception {
        long invoice=invoice(); String key=request(invoice,500000);
        db.update("UPDATE dbo.Encounter SET status='COMPLETED' WHERE id=(SELECT encounter_id FROM dbo.Invoice WHERE id=?)",invoice);
        assertEquals(204,ipn(signed(key,key,500000,71011)));
        assertEquals(500000,received(invoice)); assertEquals(0,allocated(invoice)); noRefund(invoice);
    }

    @Test void momoDraftInvoiceKeepsReceiptWithoutAllocation() throws Exception { unavailableInvoice(false,71021); }
    @Test void momoVoidInvoiceKeepsReceiptWithoutAllocation() throws Exception { unavailableInvoice(true,71022); }
    private void unavailableInvoice(boolean voided,long ref) throws Exception {
        long invoice=(long)fixture("cashInvoice",new Class<?>[]{boolean.class},false);
        String key=request(invoice,500000);
        if(voided) db.update("UPDATE dbo.Invoice SET status='VOID' WHERE id=?",invoice);
        assertEquals(204,ipn(signed(key,key,500000,ref)));
        assertEquals(500000,received(invoice)); assertEquals(0,allocated(invoice)); noRefund(invoice);
    }

    @Test void momoAllocationFailureRollsBackMoneyButKeepsEventForRetry() throws Exception { rollback(false); }
    @Test void momoAuditFailureRollsBackReadyOrdersAndAllMoneyBeforeRetry() throws Exception { rollback(true); }
    private void rollback(boolean audit) throws Exception {
        long invoice=clsInvoice(); String key=request(invoice,450000); String body=signed(key,key,450000,audit?71013:71012);
        if(audit) doAnswer(call->{call.callRealMethod();throw new IllegalStateException("fixture audit failure");}).when(settlement).audit(anyString(),anyString(),anyLong());
        else doAnswer(call->{call.callRealMethod();throw new IllegalStateException("fixture allocation failure");}).when(cash).allocate(anyLong(),anyLong(),any());
        assertThrows(jakarta.servlet.ServletException.class,()->ipn(body));
        assertEquals(0,count("Payment",invoice)); assertEquals(0,allocated(invoice)); readyCount(invoice,0);
        assertEquals(1,events(invoice));
        assertEquals("RECEIVED",db.queryForObject("SELECT e.processing_status FROM dbo.PaymentEvent e JOIN dbo.PaymentRequest r ON r.id=e.payment_request_id WHERE r.invoice_id=?",String.class,invoice));
        reset(cash,settlement);
        assertEquals(204,ipn(body)); assertEquals(1,count("Payment",invoice)); assertEquals(1,events(invoice)); readyCount(invoice,2); noRefund(invoice);
    }

    @Test void momoConcurrentDuplicateCallbacksUseIndependentSqlSessionsAndRecordOnce() throws Exception { race(false); }
    @Test void momoCashRaceCapsAllocationsWithoutDiscardingVerifiedReceipt() throws Exception { race(true); }
    private void race(boolean withCash) throws Exception {
        long invoice=invoice(); String key=request(invoice,500000); String body=signed(key,key,500000,withCash?71015:71014);
        MockHttpServletRequestBuilder cashCommand=withCash ? (MockHttpServletRequestBuilder)fixture("cashRequest",new Class<?>[]{long.class,String.class,String.class,String.class},
                invoice,fixture("cashierToken",new Class<?>[0]),prefix()+"race","{\"amount\":500000}") : null;
        var barrier=new CyclicBarrier(2); Set<Integer> sessions=ConcurrentHashMap.newKeySet();
        doAnswer(call->{sessions.add(db.queryForObject("SELECT @@SPID",Integer.class));barrier.await(15,TimeUnit.SECONDS);return call.callRealMethod();}).when(cash).lockSource(any());
        var executor=Executors.newFixedThreadPool(2);
        try {
            var first=executor.submit(()->ipn(body));
            var second=executor.submit(()->withCash?client().perform(cashCommand).andReturn().getResponse().getStatus():ipn(body));
            assertEquals(204,first.get(30,TimeUnit.SECONDS)); int other=second.get(30,TimeUnit.SECONDS);
            assertTrue(withCash ? other==200 || other==409 : other==204);
            assertEquals(2,sessions.size()); assertEquals(500000,allocated(invoice));
            assertEquals(withCash && other==200?1000000:500000,received(invoice)); noRefund(invoice);
        } finally {executor.shutdownNow();reset(cash);}
    }

    @Test void momoReconciliationChecksOldExpiredRequestEvenWhenNewRequestExists() throws Exception {
        long invoice=invoice(); String old=request(invoice,500000), latest=request(invoice,500000);
        db.update("UPDATE dbo.PaymentRequest SET status='EXPIRED' WHERE merchant_request_key=?",old);
        doReturn(new MomoSandboxClient.QueryResult(0,"71016",BigDecimal.valueOf(500000),BigDecimal.valueOf(1795850000000L))).when(gateway).query(old,BigDecimal.valueOf(500000));
        doReturn(new MomoSandboxClient.QueryResult(7000,null,BigDecimal.valueOf(500000),BigDecimal.valueOf(1795850000000L))).when(gateway).query(latest,BigDecimal.valueOf(500000));
        assertEquals("PENDING",reconciliation.reconcile(invoice).status());
        assertEquals(500000,allocated(invoice)); assertEquals(500000,received(invoice)); noRefund(invoice);
        assertEquals(204,ipn(signed(old,old,500000,71016)));
        assertEquals(1,count("Payment",invoice));
        verify(gateway).query(old,BigDecimal.valueOf(500000)); verify(gateway).query(latest,BigDecimal.valueOf(500000));
    }

    @Test void momoPendingAndTerminalQueryDoNotInventPaymentAndLateSuccessStillSettles() throws Exception {
        long invoice=invoice(); String key=request(invoice,500000);
        doReturn(new MomoSandboxClient.QueryResult(7000,null,BigDecimal.valueOf(500000),null)).when(gateway).query(key,BigDecimal.valueOf(500000));
        assertEquals("PENDING",reconciliation.reconcile(invoice).status());
        assertEquals(0,received(invoice));
        doReturn(new MomoSandboxClient.QueryResult(1006,null,BigDecimal.valueOf(500000),null)).when(gateway).query(key,BigDecimal.valueOf(500000));
        assertEquals("FAILED",reconciliation.reconcile(invoice).status());
        assertEquals(0,received(invoice));
        assertEquals(204,ipn(signed(key,key,500000,71018)));
        assertEquals(500000,allocated(invoice)); noRefund(invoice);
    }

    @Test void momoExcessDoesNotBlockActualEncounterCompletion() throws Exception {
        long invoice=invoice(); String key=request(invoice,600000);
        assertEquals(204,ipn(signed(key,key,600000,71019)));
        long encounter=db.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?",Long.class,invoice);
        fixture("completionDiagnosis",new Class<?>[]{long.class},encounter);
        client().perform(post("/api/doctor/encounters/"+encounter+"/complete").header("Authorization","Bearer "+field("doctorToken"))
                .contentType("application/json").content("{\"completionConfirmed\":true}")).andExpect(status().isOk());
        assertEquals(600000,received(invoice)); assertEquals(500000,allocated(invoice)); noRefund(invoice);
    }

    @Test void momoLateReceiptSkipsCancelledClsLineAndNeverRevivesOrder() throws Exception {
        long invoice=clsInvoice(); String key=request(invoice,450000);
        long encounter=db.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?",Long.class,invoice);
        long order=db.queryForObject("SELECT TOP (1) order_id FROM dbo.InvoiceLine WHERE invoice_id=? ORDER BY id",Long.class,invoice);
        String path="/api/doctor/encounters/"+encounter+"/clinical-orders/"+order;
        String token="Bearer "+field("doctorToken");
        var detail=json.readTree(client().perform(get(path+"/cancellation").header("Authorization",token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        client().perform(post(path+"/cancel").header("Authorization",token).header("Idempotency-Key",prefix()+"cancel")
                .contentType("application/json").content(json.writeValueAsString(java.util.Map.of("version",detail.get("version").asString(),"reason","CLINICAL_DECISION","note","R03 unpaid fixture cancellation"))))
                .andExpect(status().isOk());
        assertEquals(204,ipn(signed(key,key,450000,71020)));
        assertEquals("CANCELLED",db.queryForObject("SELECT status FROM dbo.ClinicalOrder WHERE id=?",String.class,order));
        assertEquals(450000,received(invoice)); assertEquals(300000,allocated(invoice)); readyCount(invoice,1); noRefund(invoice);
    }

    @Test void momoQrSchemaStoresAndReadsCheckoutWithoutRecordingPayment() throws Exception {
        long invoice=invoice();
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        assertEquals(1,db.queryForObject("""
                SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID('dbo.PaymentRequest')
                    AND name='qr_code_data' AND max_length=8000 AND is_nullable=1
                    AND TYPE_NAME(user_type_id)='nvarchar'
                """,Integer.class));
        var request=requests.insert(invoice,300000);
        String qr="Q".repeat(4000);
        String url="https://payment.example.test/"+request.key();
        requests.publishCheckout(request.key(),url,qr);
        var stored=requests.unresolved(invoice);
        assertEquals(request.key(),stored.key());
        assertEquals(300000,stored.amount());
        assertEquals(url,stored.payUrl());
        assertEquals(qr,stored.qrCodeData());
        assertEquals("PENDING",db.queryForObject("SELECT status FROM dbo.PaymentRequest WHERE merchant_request_key=?",String.class,request.key()));
        assertEquals(1,count("PaymentRequest",invoice));
        assertEquals(0,count("Payment",invoice));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.PaymentEvent WHERE payment_request_id=(SELECT id FROM dbo.PaymentRequest WHERE merchant_request_key=?)",Integer.class,request.key()));
        noRefund(invoice);
    }

    @Test void momoLegacyHoldReceiptNeverBooksOrRefundsAndOnlinePaymentApisAreGone() throws Exception {
        var transaction=new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.support.JdbcTransactionManager(db.getDataSource()));
        transaction.executeWithoutResult(tx -> {
            try {
                long[] legacy=(long[])fixture("legacyOnlineHoldInvoice",new Class<?>[0]);
                long slot=legacy[0],hold=legacy[1],invoice=legacy[2];
                String token=(String)field("patientOneToken");
                String code=db.queryForObject("SELECT code FROM dbo.BookingHold WHERE id=?",String.class,hold);
                String path="/api/appointments/online/holds/"+code;
                for(String action:new String[]{"momo-checkout","momo-reconciliation"})
                    client().perform(post(path+"/"+action).header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
                client().perform(post("/api/appointments/online/demo-scan").header("Authorization","Bearer "+token)
                        .contentType("application/json").content("{\"key\":\"DEMO-fixture\"}")).andExpect(status().isForbidden());
                var snapshot=db.queryForMap("SELECT status,version FROM dbo.BookingHold WHERE id=?",hold);
                String key=request(invoice,500000);
                assertEquals(204,ipn(signed(key,key,500000,71017))); assertEquals(204,ipn(signed(key,key,500000,71017)));
                var after=db.queryForMap("SELECT status,version FROM dbo.BookingHold WHERE id=?",hold);
                assertEquals(snapshot.get("status"),after.get("status"));
                assertArrayEquals((byte[])snapshot.get("version"),(byte[])after.get("version"));
                assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.Appointment WHERE online_slot_id=?",Integer.class,slot));
                assertEquals(1,count("Payment",invoice)); assertEquals(500000,received(invoice)); assertEquals(0,allocated(invoice)); noRefund(invoice);
            } catch(Exception failure) { throw new RuntimeException(failure); }
            finally { tx.setRollbackOnly(); }
        });
    }
}
