package com.suncare.clinic.modules.appointment;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="suncare.browser",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={"server.port=8081",
        "spring.flyway.enabled=false","suncare.clinical.carryover-enabled=false",
        "suncare.billing.facility-name=P20 Test Clinic","suncare.billing.facility-address=P20 fictional address"})
class ClinicalImageBrowserIT extends OnsiteAppointmentBookingIT {
    @Autowired private JdbcTemplate imageJdbc;
    @Autowired private ObjectMapper imageJson;
    private Object field(String name) throws Exception { var field=OnsiteAppointmentBookingIT.class.getDeclaredField(name);field.setAccessible(true);return field.get(this); }
    @Test void browserLabImages() throws Exception { runBrowser("LAB"); }
    @Test void browserImagingImages() throws Exception { runBrowser("IMAGING"); }
    private void runBrowser(String type) throws Exception {
        assertEquals("SuncareClinicMigrationTest",imageJdbc.queryForObject("SELECT DB_NAME()",String.class));
        var setup=OnsiteAppointmentBookingIT.class.getDeclaredMethod("resultSetup");setup.setAccessible(true);
        long orderId=(long)setup.invoke(this);
        if(type.equals("IMAGING")) imageJdbc.update("UPDATE dbo.Service SET result_type='IMAGING' WHERE id=(SELECT service_id FROM dbo.ClinicalOrder WHERE id=?)",orderId);
        for(String format:new String[]{"png","jpg"}) {
            var image=new BufferedImage(320,200,BufferedImage.TYPE_INT_RGB);
            var graphics=image.createGraphics();
            graphics.setColor(new java.awt.Color(255,253,248));graphics.fillRect(0,0,320,200);
            graphics.setColor(new java.awt.Color(244,185,66));graphics.fillOval(24,28,92,92);
            graphics.setColor(new java.awt.Color(38,52,44));graphics.setFont(new java.awt.Font("SansSerif",java.awt.Font.BOLD,20));
            graphics.drawString("DEMO "+format.toUpperCase(),135,82);
            graphics.setFont(new java.awt.Font("SansSerif",java.awt.Font.PLAIN,15));graphics.drawString("P40.a test image",26,156);graphics.dispose();
            ImageIO.write(image,format,Path.of("target/p40a-demo."+format).toFile());
        }
        var process=new ProcessBuilder("node",Path.of("../frontend/tests/clinical-images.cjs").toAbsolutePath().toString());
        process.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        process.environment().put("IMAGE_FIXTURE",imageJson.writeValueAsString(Map.of("token",field("doctorToken"),"orderId",orderId,"roomId",field("labRoom"),"type",type,"url","http://127.0.0.1:5178","output",Path.of("target").toAbsolutePath().toString())));
        process.redirectErrorStream(true).redirectOutput(Path.of("target/p40a-browser-"+type+".log").toFile());
        var running=process.start();boolean finished=running.waitFor(180,TimeUnit.SECONDS);if(!finished) running.destroyForcibly();
        assertTrue(finished,"Browser timeout");assertEquals(0,running.exitValue(),"See target/p40a-browser-"+type+".log");
        assertEquals(5,imageJdbc.queryForObject("SELECT COUNT(*) FROM dbo.ResultAttachment a JOIN dbo.ResultVersion r ON r.id=a.result_version_id WHERE r.order_id=?",Integer.class,orderId));
        assertEquals("DRAFT",imageJdbc.queryForObject("SELECT status FROM dbo.ResultVersion WHERE order_id=?",String.class,orderId));
        assertEquals("IN_PROGRESS",imageJdbc.queryForObject("SELECT status FROM dbo.ClinicalOrder WHERE id=?",String.class,orderId));
    }
}
