package com.suncare.clinic.modules.appointment;

import com.suncare.clinic.modules.clinical.service.ClinicalOrderExpiryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfSystemProperty(named="suncare.browser", matches="true")
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT, properties={
        "server.port=8081", "spring.flyway.enabled=false", "spring.sql.init.mode=never",
        "suncare.bootstrap.admin.enabled=false", "suncare.clinical.carryover-enabled=false",
        "suncare.clinical.expiry-enabled=false", "suncare.billing.facility-name=R02 Test Clinic",
        "suncare.billing.facility-address=Fictional test address"})
class OnsiteWorkspaceBrowserIT extends OnsiteAppointmentBookingIT {
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    @Autowired ClinicalOrderExpiryService expiry;

    private Object field(String name) throws Exception {
        var field=OnsiteAppointmentBookingIT.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(this);
    }
    private Object fixture(String name, Class<?>[] types, Object...args) throws Exception {
        var method=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types);
        method.setAccessible(true);
        return method.invoke(this,args);
    }

    @Test void onsiteUnpaidWorkspaceBrowser() throws Exception { runBrowser("UNPAID"); }
    @Test void onsitePaidWorkspaceBrowser() throws Exception { runBrowser("PAID"); }
    @Test void onsitePartialWorkspaceBrowser() throws Exception { runBrowser("PARTIAL"); }
    @Test void onsiteExpiredCompletionBrowser() throws Exception { runBrowser("EXPIRED"); }

    @Test void prescriptionDraftAndIssueOnWeb() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        long encounter=(long)fixture("startedEncounter",new Class<?>[]{String.class},"web-prescription");
        long drug=(long)fixture("prescriptionDrug",new Class<?>[]{String.class,boolean.class},"WEB",true);
        var config=new HashMap<String,Object>();
        config.put("encounterId",encounter);config.put("token",field("doctorToken"));
        config.put("date",field("workDate").toString());
        config.put("code",db.queryForObject("SELECT code FROM dbo.Encounter WHERE id=?",String.class,encounter));
        config.put("drugCode",db.queryForObject("SELECT code FROM dbo.Drug WHERE id=?",String.class,drug));
        config.put("url","http://127.0.0.1:5178");config.put("output",Path.of("target").toAbsolutePath().toString());
        var process=new ProcessBuilder("node",Path.of("../frontend/tests/prescription-issue.cjs").toAbsolutePath().toString());
        process.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        process.environment().put("PRESCRIPTION_FIXTURE",mapper.writeValueAsString(config));
        process.redirectErrorStream(true).redirectOutput(Path.of("target/r08webi-browser.log").toFile());
        var running=process.start();boolean done=running.waitFor(240,TimeUnit.SECONDS);if(!done)running.destroyForcibly();
        assertTrue(done,"Browser timed out");assertEquals(0,running.exitValue(),"See target/r08webi-browser.log");
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.Prescription WHERE encounter_id=? AND status='ISSUED'",Integer.class,encounter));
        assertEquals("IN_PROGRESS",db.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,encounter));
    }

    @Test void labReceivesAndStartsPaidOrderOnWeb() throws Exception {
        assertEquals("SuncareClinicMigrationTest", db.queryForObject("SELECT DB_NAME()", String.class));
        long[] orders = (long[]) fixture("labSetup", new Class<?>[]{boolean.class}, true);
        long encounter = db.queryForObject("SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?", Long.class, orders[0]);
        String money = financialState(encounter);
        String deadlines = db.queryForObject("SELECT (SELECT fully_paid_at,expires_at,validity_days FROM dbo.ClinicalOrder WHERE id=? FOR JSON PATH)", String.class, orders[0]);
        var config = new HashMap<String,Object>();
        config.put("orderId", orders[0]); config.put("roomId", field("labRoom"));
        config.put("orderCode", db.queryForObject("SELECT code FROM dbo.ClinicalOrder WHERE id=?", String.class, orders[0]));
        config.put("token", field("doctorToken")); config.put("otherToken", field("doctorTwoToken"));
        config.put("patientToken", field("patientOneToken"));
        config.put("url", "http://127.0.0.1:5178"); config.put("output", Path.of("target").toAbsolutePath().toString());
        var process = new ProcessBuilder("node", Path.of("../frontend/tests/lab-reception-start.cjs").toAbsolutePath().toString());
        process.environment().put("SUNCARE_PLAYWRIGHT_TEST", Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        process.environment().put("LAB_RECEPTION_FIXTURE", mapper.writeValueAsString(config));
        process.redirectErrorStream(true).redirectOutput(Path.of("target/r08webd-browser.log").toFile());
        var running = process.start();
        boolean done = running.waitFor(240, TimeUnit.SECONDS);
        if (!done) running.destroyForcibly();
        assertTrue(done, "Browser timed out");
        assertEquals(0, running.exitValue(), "See target/r08webd-browser.log");
        assertEquals(money, financialState(encounter));
        assertEquals(deadlines, db.queryForObject("SELECT (SELECT fully_paid_at,expires_at,validity_days FROM dbo.ClinicalOrder WHERE id=? FOR JSON PATH)", String.class, orders[0]));
        assertEquals("IN_PROGRESS", db.queryForObject("SELECT status FROM dbo.ClinicalOrder WHERE id=?", String.class, orders[0]));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=? AND accepted_by=? AND status='STARTED'", Integer.class, orders[0], field("doctorOneId")));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrderEvent WHERE order_id=? AND to_status='IN_PROGRESS'", Integer.class, orders[0]));
        assertEquals("READY", db.queryForObject("SELECT status FROM dbo.ClinicalOrder WHERE id=?", String.class, orders[1]));
    }

    @Test void clinicalSupplementCashBecomesReadyOnWeb() throws Exception {
        assertEquals("SuncareClinicMigrationTest", db.queryForObject("SELECT DB_NAME()", String.class));
        long fee = (long) fixture("cashInvoice", new Class<?>[]{boolean.class}, true);
        long encounter = db.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?", Long.class, fee);
        String cashier = (String) fixture("cashierToken", new Class<?>[0]);
        ((MockMvc) field("mvc")).perform((MockHttpServletRequestBuilder) fixture("cashRequest", new Class<?>[]{long.class,String.class,String.class,String.class},
                fee, cashier, field("prefix") + "fee-paid", "{\"amount\":500000}")).andExpect(status().isOk());
        long service = (long) fixture("clinicalOrderService", new Class<?>[0]);
        long department = (long) field("labDepartmentId");
        long room = db.queryForObject("SELECT room_id FROM dbo.RoomService WHERE service_id=?", Long.class, service);
        long staff = (long) field("doctorTwoId");
        long account = (long) fixture("accountIdForStaff", new Class<?>[]{long.class}, staff);
        fixture("grantRole", new Class<?>[]{long.class,String.class}, account, "LAB_STAFF");
        db.update("INSERT dbo.StaffDepartment(staff_id,department_id,valid_from) VALUES (?,?,DATEADD(day,-1,SYSUTCDATETIME()))", staff, department);
        long schedule = db.queryForObject("INSERT dbo.WorkSchedule(department_id,period_start,period_end,status) OUTPUT INSERTED.id VALUES (?,CAST(GETDATE() AS date),CAST(GETDATE() AS date),'PUBLISHED')", Long.class, department);
        db.update("INSERT dbo.WorkAssignment(schedule_id,staff_id,room_id,work_date,mode,starts_at,ends_at) VALUES (?,?,?,CAST(GETDATE() AS date),'LAB',DATEADD(hour,-1,SYSUTCDATETIME()),DATEADD(hour,1,SYSUTCDATETIME()))", schedule, staff, room);
        var config = new HashMap<String,Object>();
        config.put("encounterId",encounter); config.put("feeInvoice",fee); config.put("roomId",room);
        config.put("serviceCode",db.queryForObject("SELECT code FROM dbo.Service WHERE id=?",String.class,service));
        config.put("code",db.queryForObject("SELECT code FROM dbo.Encounter WHERE id=?",String.class,encounter));
        config.put("date",field("workDate").toString()); config.put("doctorToken",field("doctorToken")); config.put("cashierToken",cashier);
        config.put("url","http://127.0.0.1:5178"); config.put("output",Path.of("target").toAbsolutePath().toString());
        var process = new ProcessBuilder("node",Path.of("../frontend/tests/onsite-cls-cash.cjs").toAbsolutePath().toString());
        process.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        process.environment().put("CLS_CASH_FIXTURE",mapper.writeValueAsString(config));
        process.redirectErrorStream(true).redirectOutput(Path.of("target/r08webc-browser.log").toFile());
        var running=process.start(); boolean done=running.waitFor(240,TimeUnit.SECONDS); if(!done) running.destroyForcibly();
        assertTrue(done,"Browser timed out"); assertEquals(0,running.exitValue(),"See target/r08webc-browser.log");
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE encounter_id=? AND status='READY' AND validity_days=10 AND expires_at=DATEADD(day,10,fully_paid_at) AND started_at IS NULL",Integer.class,encounter));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=? AND l.line_type='EXAMINATION'",Integer.class,encounter));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM dbo.Invoice WHERE encounter_id=? AND status='ISSUED'",Integer.class,encounter));
        assertEquals(new java.math.BigDecimal("650000"),db.queryForObject("SELECT SUM(p.amount) FROM dbo.Payment p JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=?",java.math.BigDecimal.class,encounter));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry q JOIN dbo.ClinicalOrder o ON o.id=q.order_id WHERE o.encounter_id=?",Integer.class,encounter));
    }

    @Test void finalInvoiceCashAndCompletionWithoutClsOnWeb() throws Exception {
        assertEquals("SuncareClinicMigrationTest", db.queryForObject("SELECT DB_NAME()", String.class));
        long encounter = (long) fixture("startedEncounter", new Class<?>[]{String.class}, "web-cash-completion");
        String snapshot = db.queryForObject("SELECT (SELECT * FROM dbo.EncounterHistorySnapshot WHERE encounter_id=? FOR JSON PATH)", String.class, encounter);
        var config = new HashMap<String, Object>();
        config.put("encounterId", encounter);
        config.put("code", db.queryForObject("SELECT code FROM dbo.Encounter WHERE id=?", String.class, encounter));
        config.put("date", field("workDate").toString());
        config.put("doctorToken", field("doctorToken"));
        config.put("patientToken", field("patientOneToken"));
        config.put("cashierToken", fixture("cashierToken", new Class<?>[0]));
        config.put("diagnosisCode", db.queryForObject("SELECT code FROM dbo.DiagnosisConcept WHERE id=?", String.class, field("diagnosisConceptId")));
        config.put("url", "http://127.0.0.1:5178");
        config.put("output", Path.of("target").toAbsolutePath().toString());
        var process = new ProcessBuilder("node", Path.of("../frontend/tests/onsite-cash-completion.cjs").toAbsolutePath().toString());
        process.environment().put("SUNCARE_PLAYWRIGHT_TEST", Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        process.environment().put("CASH_COMPLETION_FIXTURE", mapper.writeValueAsString(config));
        process.redirectErrorStream(true).redirectOutput(Path.of("target/r08webb-browser.log").toFile());
        var running = process.start();
        boolean done = running.waitFor(240, TimeUnit.SECONDS);
        if (!done) running.destroyForcibly();
        assertTrue(done, "Browser timed out");
        assertEquals(0, running.exitValue(), "See target/r08webb-browser.log");
        assertEquals("COMPLETED", db.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?", String.class, encounter));
        assertEquals("COMPLETED", db.queryForObject("SELECT a.status FROM dbo.Appointment a JOIN dbo.Encounter e ON e.appointment_id=a.id WHERE e.id=?", String.class, encounter));
        assertEquals(snapshot, db.queryForObject("SELECT (SELECT * FROM dbo.EncounterHistorySnapshot WHERE encounter_id=? FOR JSON PATH)", String.class, encounter));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dbo.Invoice WHERE encounter_id=? AND status='ISSUED'", Integer.class, encounter));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dbo.Payment p JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=? AND p.method='CASH' AND p.amount=500000", Integer.class, encounter));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dbo.PaymentAllocation a JOIN dbo.Payment p ON p.id=a.payment_id JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=? AND a.amount=500000", Integer.class, encounter));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE encounter_id=?", Integer.class, encounter));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM dbo.Prescription WHERE encounter_id=?", Integer.class, encounter));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='Encounter' AND entity_id=? AND action='ENCOUNTER_COMPLETED'", Integer.class, encounter));
    }

    @Test void createIssueAndPrintExaminationInvoiceBrowser() throws Exception {
        assertEquals("SuncareClinicMigrationTest", db.queryForObject("SELECT DB_NAME()", String.class));
        long encounter = (long) fixture("startedEncounter", new Class<?>[]{String.class}, "invoice-browser");
        var config = new HashMap<String, Object>();
        config.put("encounterId", encounter);
        config.put("code", db.queryForObject("SELECT code FROM dbo.Encounter WHERE id=?", String.class, encounter));
        config.put("date", field("workDate").toString());
        config.put("token", field("doctorToken"));
        config.put("url", "http://127.0.0.1:5178");
        config.put("output", Path.of("target").toAbsolutePath().toString());
        var process = new ProcessBuilder("node", Path.of("../frontend/tests/invoice-issuance.cjs").toAbsolutePath().toString());
        process.environment().put("SUNCARE_PLAYWRIGHT_TEST", Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        process.environment().put("INVOICE_ISSUANCE_FIXTURE", mapper.writeValueAsString(config));
        process.redirectErrorStream(true).redirectOutput(Path.of("target/r07b3a-browser.log").toFile());
        var running = process.start();
        boolean done = running.waitFor(180, TimeUnit.SECONDS);
        if (!done) running.destroyForcibly();
        assertTrue(done, "Browser timed out");
        assertEquals(0, running.exitValue(), "See target/r07b3a-browser.log");
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dbo.Invoice WHERE encounter_id=? AND status='ISSUED'", Integer.class, encounter));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=? AND l.line_type='EXAMINATION'", Integer.class, encounter));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM dbo.Payment p JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=?", Integer.class, encounter));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM dbo.PaymentRequest p JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=?", Integer.class, encounter));
    }

    private void runBrowser(String scenario) throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        boolean paid=scenario.equals("PAID") || scenario.equals("EXPIRED");
        long[] orders=(long[])fixture("labSetup",new Class<?>[]{boolean.class},paid);
        long encounter=db.queryForObject("SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?",Long.class,orders[0]);
        long invoice=db.queryForObject("SELECT invoice_id FROM dbo.InvoiceLine WHERE order_id=?",Long.class,orders[0]);
        String prefix=(String)field("prefix");
        if(scenario.equals("PARTIAL")) {
            // Legacy partial collection fixture; no frontend-fabricated payment status.
            long actor=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorTwoId"));
            long payment=db.queryForObject("""
                    INSERT dbo.Payment(code,invoice_id,method,amount,currency,status,paid_at,confirmed_by,idempotency_key)
                    OUTPUT INSERTED.id VALUES (?,?,'CASH',50000,'VND','CONFIRMED',SYSUTCDATETIME(),?,?)
                    """,Long.class,prefix+"partial",invoice,actor,prefix+"partial");
            db.update("INSERT dbo.PaymentAllocation(payment_id,invoice_line_id,amount) SELECT ?,id,50000 FROM dbo.InvoiceLine WHERE order_id=?",payment,orders[0]);
        }
        if(scenario.equals("EXPIRED")) {
            long fee=db.queryForObject("SELECT i.id FROM dbo.Invoice i JOIN dbo.InvoiceLine l ON l.invoice_id=i.id WHERE i.encounter_id=? AND l.line_type='EXAMINATION'",Long.class,encounter);
            ((MockMvc)field("mvc")).perform((MockHttpServletRequestBuilder)fixture("cashRequest",
                    new Class<?>[]{long.class,String.class,String.class,String.class},fee,field("doctorTwoToken"),prefix+"fee","{\"amount\":500000}"))
                    .andExpect(status().isOk());
            fixture("completionDiagnosis",new Class<?>[]{long.class},encounter);
            // Advance only fixture timestamps, then invoke the actual expiry transaction.
            db.update("UPDATE dbo.ClinicalOrder SET fully_paid_at=DATEADD(day,-11,SYSUTCDATETIME()),validity_days=10,expires_at=DATEADD(day,-1,SYSUTCDATETIME()) WHERE encounter_id=?",encounter);
            String before=financialState(encounter);
            for(long order:orders) assertTrue(expiry.expireOne(order));
            assertEquals(before,financialState(encounter));
        }
        String money=financialState(encounter);
        var config=new HashMap<String,Object>();
        config.put("scenario",scenario); config.put("encounterId",encounter); config.put("orderId",orders[0]);
        config.put("invoiceId",invoice);
        config.put("serviceCode",db.queryForObject("SELECT s.code FROM dbo.Service s JOIN dbo.ClinicalOrder o ON o.service_id=s.id WHERE o.id=?",String.class,orders[0]));
        config.put("orderCode",db.queryForObject("SELECT code FROM dbo.ClinicalOrder WHERE id=?",String.class,orders[0]));
        config.put("code",db.queryForObject("SELECT code FROM dbo.Encounter WHERE id=?",String.class,encounter));
        config.put("date",db.queryForObject("SELECT CONVERT(varchar(10),wa.work_date,23) FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id JOIN dbo.WorkAssignment wa ON wa.id=a.onsite_assignment_id WHERE e.id=?",String.class,encounter));
        config.put("token",field("doctorToken")); config.put("otherToken",field("doctorTwoToken"));
        config.put("url","http://127.0.0.1:5178"); config.put("output",Path.of("target").toAbsolutePath().toString());
        var process=new ProcessBuilder("node",Path.of("../frontend/tests/onsite-workspace.cjs").toAbsolutePath().toString());
        process.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        process.environment().put("ONSITE_WORKSPACE_FIXTURE",mapper.writeValueAsString(config));
        process.redirectErrorStream(true).redirectOutput(Path.of("target/r02c-browser-"+scenario+".log").toFile());
        var running=process.start();
        boolean done=running.waitFor(240,TimeUnit.SECONDS);
        if(!done) running.destroyForcibly();
        assertTrue(done,"Browser timed out");
        assertEquals(0,running.exitValue(),"See target/r02c-browser-"+scenario+".log");
        if(!scenario.equals("UNPAID")) assertEquals(money,financialState(encounter));
        assertEquals(scenario.equals("EXPIRED")?"COMPLETED":"IN_PROGRESS",db.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,encounter));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.RefundRequest rr JOIN dbo.PaymentAllocation a ON a.id=rr.allocation_id JOIN dbo.InvoiceLine l ON l.id=a.invoice_line_id JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=?",Integer.class,encounter));
    }

    private String financialState(long encounter) {
        return db.queryForObject("""
                SELECT (SELECT
                  (SELECT * FROM dbo.Invoice WHERE encounter_id=? ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES) AS invoices,
                  (SELECT l.* FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=? ORDER BY l.id FOR JSON PATH,INCLUDE_NULL_VALUES) AS lines,
                  (SELECT p.* FROM dbo.Payment p JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=? ORDER BY p.id FOR JSON PATH,INCLUDE_NULL_VALUES) AS payments,
                  (SELECT a.* FROM dbo.PaymentAllocation a JOIN dbo.Payment p ON p.id=a.payment_id JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=? ORDER BY a.id FOR JSON PATH,INCLUDE_NULL_VALUES) AS allocations
                FOR JSON PATH,WITHOUT_ARRAY_WRAPPER)
                """,String.class,encounter,encounter,encounter,encounter);
    }
}
