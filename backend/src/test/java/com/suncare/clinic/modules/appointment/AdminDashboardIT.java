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
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={"server.port=8081",
        "spring.flyway.enabled=false","spring.sql.init.mode=never","suncare.bootstrap.admin.enabled=false",
        "suncare.clinical.carryover-enabled=false","suncare.clinical.expiry-enabled=false"})
class AdminDashboardIT extends OnsiteAppointmentBookingIT {
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    private Object field(String name) throws Exception {
        var f=OnsiteAppointmentBookingIT.class.getDeclaredField(name);f.setAccessible(true);return f.get(this);
    }
    private Object fixture(String name,Class<?>[] types,Object... args) throws Exception {
        var m=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(this,args);
    }
    private String admin() throws Exception {
        long id=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorOneId"));
        fixture("grantRole",new Class<?>[]{long.class,String.class},id,"SYSTEM_ADMIN");
        return (String)field("doctorToken");
    }
    private JsonNode read(String token,String query) throws Exception {
        var response=((MockMvc)field("mvc")).perform(get("/api/admin/dashboard"+query).header("Authorization","Bearer "+token))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse();
        return mapper.readTree(response.getContentAsString());
    }
    @Test void realSqlTotalsTimeBoundariesAndMultipleAllocationsAreNotDuplicated() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        String token=admin(),query="?from=2026-11-01&to=2026-11-01";
        var before=read(token,query);
        long encounter=(long)fixture("previousEncounter",new Class<?>[]{long.class,long.class,String.class,String.class},field("patientOneId"),field("doctorTwoId"),"DASH","IN_PROGRESS");
        long assignment=(long)field("assignmentTwoId");
        db.update("UPDATE dbo.WorkAssignment SET work_date='2026-11-01' WHERE id=?",assignment);
        String prefix=(String)field("prefix");
        long actor=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorOneId"));
        long invoice=db.queryForObject("""
                INSERT dbo.Invoice(code,patient_id,encounter_id,status,issuer_type,issued_at,patient_name_snapshot,facility_name_snapshot,facility_address_snapshot,total_amount,currency)
                OUTPUT INSERTED.id VALUES (?,?,?,'ISSUED','SYSTEM','2026-10-31T17:00:00',N'Dashboard fictional patient',N'Test',N'Test',700000,'VND')
                """,Long.class,prefix+"DASHINV",field("patientOneId"),encounter);
        long service=(long)field("serviceId");
        long price=db.queryForObject("SELECT TOP 1 id FROM dbo.ServicePrice WHERE service_id=?",Long.class,service);
        long line=db.queryForObject("""
                INSERT dbo.InvoiceLine(invoice_id,line_no,line_type,service_id,price_id,service_name,unit_name,quantity,unit_price,amount,status)
                OUTPUT INSERTED.id VALUES (?,1,'EXAMINATION',?,?,N'Dashboard fictional exam',N'lượt',1,500000,500000,'ACTIVE')
                """,Long.class,invoice,service,price);
        long cls=(long)fixture("clinicalOrderService",new Class<?>[0]);
        long order=db.queryForObject("""
                INSERT dbo.ClinicalOrder(code,encounter_id,service_id,performing_department_id,ordered_by,indication,status)
                OUTPUT INSERTED.id VALUES (?,?,?,?,?,N'Dashboard synthetic fixture','PENDING_PAYMENT')
                """,Long.class,prefix+"DASHORDER",encounter,cls,field("labDepartmentId"),actor);
        long secondLine=db.queryForObject("""
                INSERT dbo.InvoiceLine(invoice_id,line_no,order_id,line_type,service_id,price_id,service_name,unit_name,quantity,unit_price,amount,status)
                OUTPUT INSERTED.id VALUES (?,2,?,'CLS',?,?,N'Dashboard fictional CLS',N'lượt',1,200000,200000,'ACTIVE')
                """,Long.class,invoice,order,cls,db.queryForObject("SELECT TOP 1 id FROM dbo.ServicePrice WHERE service_id=?",Long.class,cls));
        // One receipt spans two lines and two receipts share one line: avoid fan-out in both directions.
        for (int n=0;n<3;n++) {
            long payment=db.queryForObject("""
                    INSERT dbo.Payment(code,invoice_id,method,amount,currency,status,paid_at,confirmed_by,idempotency_key)
                    OUTPUT INSERTED.id VALUES (?,?,'CASH',?,'VND','CONFIRMED',?,?,?)
                    """,Long.class,prefix+"PAY"+n,invoice,n==0?300000:100000,n==2?"2026-11-01T17:00:00":"2026-10-31T17:00:00",actor,prefix+"KEY"+n);
            if(n<2) db.update("INSERT dbo.PaymentAllocation(payment_id,invoice_line_id,amount) VALUES (?,?,?)",payment,line,n==0?200000:100000);
            if(n==0) db.update("INSERT dbo.PaymentAllocation(payment_id,invoice_line_id,amount) VALUES (?,?,50000)",payment,secondLine);
        }
        var after=read(token,query);
        assertEquals(new BigDecimal("400000"),new BigDecimal(after.get("receivedAmount").asText()).subtract(new BigDecimal(before.get("receivedAmount").asText())));
        assertEquals(new BigDecimal("350000"),new BigDecimal(after.get("allocatedAmount").asText()).subtract(new BigDecimal(before.get("allocatedAmount").asText())));
        assertEquals(new BigDecimal("350000"),new BigDecimal(after.get("outstandingAmount").asText()).subtract(new BigDecimal(before.get("outstandingAmount").asText())));
        assertEquals(before.get("periodEncounters").asLong()+1,after.get("periodEncounters").asLong());
        assertEquals(after.get("periodEncounters").asLong(),after.get("daily").get(0).get("encounters").asLong());
        assertEquals(after.get("receivedAmount"),after.get("daily").get(0).get("receivedAmount"));
        assertEquals(db.queryForObject("SELECT COUNT_BIG(*) FROM dbo.Patient",Long.class),after.get("totalPatients").asLong());
        assertFalse(after.toString().contains("fictional patient"));
        assertEquals(0,read(token,"?from=1900-01-01&to=1900-01-01").get("periodEncounters").asInt());
        var mvc=(MockMvc)field("mvc");
        for(String bad:new String[]{"?from=bad&to=2026-12-06","?from=2026-12-07&to=2026-12-06","?from=2026-01-01&to=2026-12-31","?from=2026-12-06"})
            mvc.perform(get("/api/admin/dashboard"+bad).header("Authorization","Bearer "+token)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/dashboard")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/dashboard").header("Authorization","Bearer "+field("patientOneToken"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/dashboard").header("Authorization","Bearer "+field("doctorTwoToken"))).andExpect(status().isForbidden());
        db.update("DELETE ar FROM dbo.AccountRole ar JOIN dbo.Role r ON r.id=ar.role_id WHERE ar.account_id=? AND r.code='SYSTEM_ADMIN'",actor);
        mvc.perform(get("/api/admin/dashboard").header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
    }

    @Test @EnabledIfSystemProperty(named="suncare.browser",matches="true")
    void realBrowserAdminLandingFiltersAndOtherPortals() throws Exception {
        String token=admin();
        fixture("previousEncounter",new Class<?>[]{long.class,long.class,String.class,String.class},field("patientOneId"),field("doctorTwoId"),"DASHWEB","PLANNED");
        db.update("UPDATE dbo.WorkAssignment SET work_date=CONVERT(date,DATEADD(hour,7,SYSUTCDATETIME())) WHERE id=?",field("assignmentTwoId"));
        String prefix=((String)field("prefix")).toLowerCase();
        var config=Map.of("url","http://127.0.0.1:5179","login","p16.doctor.a."+prefix,"password",field("PASSWORD"),
                "patient","p16.patient.one."+prefix,"doctor","p16.doctor.b."+prefix,"expected",read(token,""));
        var builder=new ProcessBuilder("node",Path.of("../frontend/tests/admin-dashboard.cjs").toAbsolutePath().toString());
        builder.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        builder.environment().put("ADMIN_DASHBOARD_FIXTURE",mapper.writeValueAsString(config));
        builder.redirectErrorStream(true).redirectOutput(Path.of("target/admin-dashboard-browser.log").toFile());
        var process=builder.start();boolean done=process.waitFor(180,java.util.concurrent.TimeUnit.SECONDS);
        if(!done)process.destroyForcibly();assertTrue(done,"Browser timeout");assertEquals(0,process.exitValue(),"See target/admin-dashboard-browser.log");
    }
}
