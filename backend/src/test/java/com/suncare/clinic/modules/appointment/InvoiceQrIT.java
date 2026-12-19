package com.suncare.clinic.modules.appointment;

import com.suncare.clinic.modules.billing.service.MomoSandboxClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class InvoiceQrIT extends OnsiteAppointmentBookingIT {
    @Autowired JdbcTemplate db;
    @Autowired MomoSandboxClient gateway;
    Object field(String name) throws Exception {
        var f=OnsiteAppointmentBookingIT.class.getDeclaredField(name); f.setAccessible(true); return f.get(this);
    }
    Object fixture(String name,Class<?>[] types,Object...args) throws Exception {
        var m=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types); m.setAccessible(true); return m.invoke(this,args);
    }
    MockMvc client() throws Exception { return (MockMvc)field("mvc"); }
    String token(String name) throws Exception { return "Bearer "+field(name); }
    long invoice() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        return (long)fixture("cashInvoice",new Class<?>[]{boolean.class},true);
    }
    String path(long invoice) {
        return "/api/doctor/encounters/"+db.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?",Long.class,invoice)+"/invoices/"+invoice;
    }
    void provider() {
        doAnswer(call->{
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            return new MomoSandboxClient.Checkout("https://test-payment.momo.vn/pay","fixture-qr-payload");
        }).when(gateway).createCheckout(anyString(),anyString(),anyLong());
    }
    @Test void qrDoctorOwnershipRetryAndPrintNeverCollectMoney() throws Exception {
        long id=invoice(); provider(); String root=path(id);
        byte[] before=db.queryForObject("SELECT version FROM dbo.Invoice WHERE id=?",byte[].class,id);
        client().perform(post(root+"/momo-checkout")).andExpect(status().isUnauthorized());
        client().perform(post(root+"/momo-checkout").header("Authorization",token("patientOneToken"))).andExpect(status().isForbidden());
        client().perform(post(root+"/momo-checkout").header("Authorization",token("doctorTwoToken"))).andExpect(status().isNotFound());
        verify(gateway,never()).createCheckout(anyString(),anyString(),anyLong());
        for(int n=0;n<2;n++) client().perform(post(root+"/momo-checkout").header("Authorization",token("doctorToken")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.qrCodeData").value("fixture-qr-payload"));
        verify(gateway,times(1)).createCheckout(anyString(),anyString(),eq(500000L));
        client().perform(get(root+"/print-detail").header("Authorization",token("doctorToken")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.payment.qrStatus").value("READY"))
                .andExpect(jsonPath("$.payment.outstandingAmount").value(500000))
                .andExpect(jsonPath("$.payment.qrCodeData").value("fixture-qr-payload"));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.PaymentRequest WHERE invoice_id=?",Integer.class,id));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?",Integer.class,id));
        assertArrayEquals(before,db.queryForObject("SELECT version FROM dbo.Invoice WHERE id=?",byte[].class,id));
    }
    @Test void qrPrintHidesExpiredStaleAndFullyPaidCode() throws Exception {
        long id=invoice();provider();String root=path(id);
        client().perform(post(root+"/momo-checkout").header("Authorization",token("doctorToken"))).andExpect(status().isOk());
        db.update("UPDATE dbo.PaymentRequest SET created_at=DATEADD(minute,-10,SYSUTCDATETIME()),expires_at=DATEADD(minute,-1,SYSUTCDATETIME()) WHERE invoice_id=?",id);
        checkHidden(root,"EXPIRED");
        db.update("UPDATE dbo.PaymentRequest SET expires_at=DATEADD(minute,5,SYSUTCDATETIME()) WHERE invoice_id=?",id);
        String cashier=(String)fixture("cashierToken",new Class<?>[0]);
        // CASH requires the entire balance; partial verified receipts are exercised through MoMo.
        String partial=(String)fixture("momoOrder",new Class<?>[]{long.class,long.class},id,200000L);
        String body=(String)fixture("signedMomoIpn",new Class<?>[]{String.class,String.class,String.class,long.class,int.class,long.class},
                "test-partner",partial,partial,200000L,0,71099L);
        assertEquals(204,((org.springframework.test.web.servlet.MvcResult)fixture("postMomoIpn",new Class<?>[]{String.class},body)).getResponse().getStatus());
        checkHidden(root,"STALE");
        client().perform((org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder)fixture("cashRequest",new Class<?>[]{long.class,String.class,String.class,String.class},id,cashier,field("prefix")+"qr-cash","{\"amount\":300000}"))
                .andExpect(status().isOk());
        checkHidden(root,"PAID");
        assertEquals(500000,db.queryForObject("SELECT amount FROM dbo.PaymentRequest WHERE invoice_id=? AND qr_code_data IS NOT NULL",Integer.class,id));
        assertEquals("fixture-qr-payload",db.queryForObject("SELECT qr_code_data FROM dbo.PaymentRequest WHERE invoice_id=? AND qr_code_data IS NOT NULL",String.class,id));
    }
    void checkHidden(String root,String state) throws Exception {
        client().perform(get(root+"/print-detail").header("Authorization",token("doctorToken")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.payment.qrStatus").value(state))
                .andExpect(jsonPath("$.payment.qrCodeData").isEmpty());
    }
    @Test void qrCashierPrintAndRevokedDoctorStayProtected() throws Exception {
        long id=invoice();provider();String root=path(id);String cashier=(String)fixture("cashierToken",new Class<?>[0]);
        client().perform(get("/api/cashier/invoices/"+id+"/print-detail").header("Authorization","Bearer "+cashier)).andExpect(status().isOk());
        client().perform(get("/api/cashier/invoices/"+id+"/print-detail").header("Authorization",token("doctorToken"))).andExpect(status().isForbidden());
        client().perform(post(root.replace("/encounters/","/encounters/999")+"/momo-checkout").header("Authorization",token("doctorToken"))).andExpect(status().isNotFound());
        db.update("DELETE ar FROM dbo.AccountRole ar JOIN dbo.Account a ON a.id=ar.account_id JOIN dbo.Role r ON r.id=ar.role_id WHERE a.staff_id=? AND r.code='DOCTOR'",field("doctorOneId"));
        client().perform(post(root+"/momo-checkout").header("Authorization",token("doctorToken"))).andExpect(status().isForbidden());
        verify(gateway,never()).createCheckout(anyString(),anyString(),anyLong());
    }
}
