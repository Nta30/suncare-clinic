package com.suncare.clinic.modules.appointment;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={"server.port=8081",
        "spring.flyway.enabled=false","spring.sql.init.mode=never","suncare.bootstrap.admin.enabled=false",
        "suncare.clinical.carryover-enabled=false","suncare.clinical.expiry-enabled=false"})
class CashierDashboardIT extends OnsiteAppointmentBookingIT {
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    private Object field(String name) throws Exception { var f=OnsiteAppointmentBookingIT.class.getDeclaredField(name);f.setAccessible(true);return f.get(this); }
    private Object fixture(String name,Class<?>[] types,Object... args) throws Exception {
        var m=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(this,args);
    }
    private MockMvc client() throws Exception { return (MockMvc)field("mvc"); }
    private String cashier() throws Exception { return (String)fixture("cashierToken",new Class<?>[0]); }
    private JsonNode read(String token,String query) throws Exception {
        return mapper.readTree(client().perform(get("/api/cashier/dashboard"+query).header("Authorization","Bearer "+token))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
    }
    private long setup(boolean current) throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        long invoice=(long)fixture("clsCashInvoice",new Class<?>[0]);
        var lines=db.queryForList("SELECT id FROM dbo.InvoiceLine WHERE invoice_id=? ORDER BY line_no",Long.class,invoice);
        long actor=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorTwoId"));
        for(int n=0;n<2;n++) {
            long payment=db.queryForObject("""
                    INSERT dbo.Payment(code,invoice_id,method,amount,currency,status,paid_at,confirmed_by,idempotency_key)
                    OUTPUT INSERTED.id VALUES (?,?,?,200000,'VND','CONFIRMED',CASE WHEN ?=1 THEN SYSUTCDATETIME() ELSE CAST('2026-10-31T17:00:00' AS datetime2) END,?,?)
                    """,Long.class,field("prefix")+"DASHPAY"+n,invoice,n==0?"CASH":"MOMO",current?1:0,actor,field("prefix")+"DASHKEY"+n);
            if(n==0) db.update("INSERT dbo.PaymentAllocation(payment_id,invoice_line_id,amount) VALUES (?,?,100000)",payment,lines.get(0));
            db.update("INSERT dbo.PaymentAllocation(payment_id,invoice_line_id,amount) VALUES (?,?,?)",payment,lines.get(1),n==0?50000:100000);
        }
        return invoice;
    }
    @Test void realSqlReceiptsAllocationsDebtBoundariesAndPagination() throws Exception {
        String token=cashier(),query="?from=2026-11-01&to=2026-11-01";var before=read(token,query);
        long invoice=setup(false);var data=read(token,query);
        assertEquals(new BigDecimal("400000"),new BigDecimal(data.get("received").asText()).subtract(new BigDecimal(before.get("received").asText())));
        assertEquals(new BigDecimal("250000"),new BigDecimal(data.get("allocated").asText()).subtract(new BigDecimal(before.get("allocated").asText())));
        assertEquals(new BigDecimal("700000"),new BigDecimal(data.get("outstanding").asText()).subtract(new BigDecimal(before.get("outstanding").asText())));
        assertEquals(before.get("pendingCount").asLong()+2,data.get("pendingCount").asLong());
        assertEquals(before.get("partialCount").asLong()+1,data.get("partialCount").asLong());
        assertEquals(before.get("todayReceived"),data.get("todayReceived"));
        assertEquals(data.get("received").asText(),db.queryForObject("""
                SELECT COALESCE(SUM(p.amount),0) FROM dbo.Payment p JOIN dbo.Invoice i ON i.id=p.invoice_id
                JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment ap ON ap.id=e.appointment_id
                WHERE p.status='CONFIRMED' AND p.currency='VND' AND ap.visit_mode='ONSITE' AND p.paid_at>='2026-10-31T17:00:00' AND p.paid_at<'2026-11-01T17:00:00'
                """,BigDecimal.class).toPlainString());
        assertEquals(new BigDecimal(data.get("received").asText()),data.get("methods").valueStream().map(m->new BigDecimal(m.get("received").asText())).reduce(BigDecimal.ZERO,BigDecimal::add));
        // A receipt at the next VN midnight belongs to the next day, with no allocation.
        db.update("UPDATE dbo.Payment SET paid_at='2026-11-01T17:00:00' WHERE code=?",field("prefix")+"DASHPAY1");
        assertEquals(new BigDecimal(data.get("received").asText()).subtract(new BigDecimal("200000")),new BigDecimal(read(token,query).get("received").asText()));
        assertEquals(0,read(token,"?from=1900-01-01&to=1900-01-01").get("transactionCount").asLong());
        assertEquals(0,read(token,"?from=1900-01-01&to=1900-01-01").get("methods").size());
        for(int n=0;n<12;n++) db.update("""
                INSERT dbo.Payment(code,invoice_id,method,amount,currency,status,paid_at,confirmed_by,idempotency_key)
                SELECT ?,?,'CASH',1000,'VND','CONFIRMED','2026-10-31T18:00:00',id,? FROM dbo.Account WHERE staff_id=?
                """,field("prefix")+"PAGE"+n,invoice,field("prefix")+"PAGEKEY"+n,field("doctorTwoId"));
        var first=read(token,query);var second=read(token,query+"&page=2");
        assertEquals(10,first.get("transactions").size());assertTrue(second.get("transactions").size()>0);
        var ids=new HashSet<Long>();first.get("transactions").forEach(r->ids.add(r.get("id").asLong()));
        second.get("transactions").forEach(r->assertFalse(ids.contains(r.get("id").asLong())));
        assertFalse(data.toString().contains("indication"));
    }
    @Test void validationRoleRevocationAndCurrentAccountAreEnforced() throws Exception {
        String token=cashier();
        client().perform(get("/api/cashier/dashboard")).andExpect(status().isUnauthorized());
        client().perform(get("/api/cashier/dashboard").header("Authorization","Bearer "+field("patientOneToken"))).andExpect(status().isForbidden());
        client().perform(get("/api/cashier/dashboard").header("Authorization","Bearer "+field("doctorToken"))).andExpect(status().isForbidden());
        for(String query:List.of("?from=bad&to=2026-12-06","?from=2026-12-07&to=2026-12-06","?from=2026-01-01&to=2026-12-31","?from=2026-12-06","?page=0"))
            client().perform(get("/api/cashier/dashboard"+query).header("Authorization","Bearer "+token)).andExpect(status().isBadRequest());
        db.update("UPDATE dbo.Staff SET is_active=0 WHERE id=?",field("doctorTwoId"));
        client().perform(get("/api/cashier/dashboard").header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
        db.update("UPDATE dbo.Staff SET is_active=1 WHERE id=?",field("doctorTwoId"));
        db.update("DELETE ar FROM dbo.AccountRole ar JOIN dbo.Account a ON a.id=ar.account_id JOIN dbo.Role r ON r.id=ar.role_id WHERE a.staff_id=? AND r.code='CASHIER'",field("doctorTwoId"));
        client().perform(get("/api/cashier/dashboard").header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
        db.update("UPDATE dbo.Account SET status='LOCKED' WHERE staff_id=?",field("doctorTwoId"));
        client().perform(get("/api/cashier/dashboard").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
    }
    @Test @EnabledIfSystemProperty(named="suncare.browser",matches="true")
    void browserDefaultFiltersNavigationAndRecovery() throws Exception {
        String token=cashier();long invoice=setup(true);
        // This browser account enters only Cashier Portal, not the pre-existing DOCTOR role.
        db.update("DELETE ar FROM dbo.AccountRole ar JOIN dbo.Account a ON a.id=ar.account_id JOIN dbo.Role r ON r.id=ar.role_id WHERE a.staff_id=? AND r.code='DOCTOR'",field("doctorTwoId"));
        var builder=new ProcessBuilder("node",Path.of("../frontend/tests/cashier-dashboard.cjs").toAbsolutePath().toString());
        builder.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        builder.environment().put("CASHIER_DASHBOARD_FIXTURE",mapper.writeValueAsString(Map.of("url","http://127.0.0.1:5184","login","p16.doctor.b."+field("prefix").toString().toLowerCase(),"password",field("PASSWORD"),"expected",read(token,""),"invoice",invoice)));
        builder.redirectErrorStream(true).redirectOutput(Path.of("target/cashier-dashboard-browser.log").toFile());
        var process=builder.start();boolean done=process.waitFor(180,java.util.concurrent.TimeUnit.SECONDS);
        if(!done)process.destroyForcibly();assertTrue(done,"Browser timeout");assertEquals(0,process.exitValue(),"See target/cashier-dashboard-browser.log");
    }
}
