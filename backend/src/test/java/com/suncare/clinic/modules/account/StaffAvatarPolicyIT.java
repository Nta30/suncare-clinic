package com.suncare.clinic.modules.account;

import com.suncare.clinic.modules.account.repository.StaffManagementRepository;
import com.suncare.clinic.modules.media.service.CloudinaryAvatarClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.UUID;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class StaffAvatarPolicyIT extends StaffManagementIT {
    @Autowired JdbcTemplate db;
    @Autowired StaffManagementRepository staffRepository;
    @MockitoSpyBean CloudinaryAvatarClient cloud;
    private Object field(String name) throws Exception {
        var f=StaffManagementIT.class.getDeclaredField(name);f.setAccessible(true);return f.get(this);
    }
    private MockMvc client() throws Exception { return (MockMvc)field("mvc"); }
    private String auth() throws Exception { return "Bearer "+field("token"); }
    private MockMultipartFile png() throws Exception {
        var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),"png",bytes);
        return new MockMultipartFile("file","avatar.png","image/png",bytes.toByteArray());
    }
    @Test void avatarAdminUploadAndAuditKeepAccountFields() throws Exception { replace(false); }
    @Test void avatarAdminAuditFailureKeepsOldImage() throws Exception { replace(true); }
    private void replace(boolean failAudit) throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        var method=StaffManagementIT.class.getDeclaredMethod("request",String.class);method.setAccessible(true);
        String body=(String)method.invoke(this,"[\"DOCTOR\"]");
        client().perform(post("/api/admin/staff").header("Authorization",auth()).contentType("application/json").content(body)).andExpect(status().isCreated());
        long id=db.queryForObject("SELECT id FROM dbo.Account WHERE login_name=?",Long.class,field("staffLogin"));
        String old="suncare-avatar-"+UUID.randomUUID();
        var asset=new CloudinaryAvatarClient.Asset("suncare-avatar-"+UUID.randomUUID(),"https://res.cloudinary.com/fixture/image/upload/new.png");
        db.update("UPDATE s SET avatar_public_id=?,avatar_url=? FROM dbo.Staff s JOIN dbo.Account a ON a.staff_id=s.id WHERE a.id=?",old,"https://res.cloudinary.com/fixture/image/upload/old.png",id);
        byte[] before=db.queryForObject("SELECT s.version FROM dbo.Staff s JOIN dbo.Account a ON a.staff_id=s.id WHERE a.id=?",byte[].class,id);
        doAnswer(call->{assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());return asset;})
                .when(cloud).upload(any(byte[].class),anyString());
        doAnswer(call->{assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());return null;})
                .when(cloud).destroy(anyString());
        if(failAudit) doThrow(new org.springframework.dao.DataAccessResourceFailureException("fixture audit rollback")).when(staffRepository).audit(anyLong(),eq("STAFF_AVATAR_UPDATED"),eq(id),anyString());
        client().perform(multipart("/api/admin/staff/"+field("adminAccountId")+"/avatar").file(png()).param("version",Base64.getEncoder().encodeToString(before))
                .header("Authorization",auth())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PROTECTED_ADMIN"));
        verify(cloud,never()).upload(any(byte[].class),anyString());
        client().perform(multipart("/api/admin/staff/"+id+"/avatar").file(png()).param("version",Base64.getEncoder().encodeToString(before))
                .header("Authorization",auth())).andExpect(failAudit?status().isInternalServerError():status().isOk());
        assertEquals(failAudit?old:asset.publicId(),db.queryForObject("SELECT s.avatar_public_id FROM dbo.Staff s JOIN dbo.Account a ON a.staff_id=s.id WHERE a.id=?",String.class,id));
        if(failAudit) {
            assertArrayEquals(before,db.queryForObject("SELECT s.version FROM dbo.Staff s JOIN dbo.Account a ON a.staff_id=s.id WHERE a.id=?",byte[].class,id));
            verify(cloud,never()).destroy(anyString());
        } else {
            verify(cloud).destroy(old);
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.AccountRole ar JOIN dbo.Role r ON r.id=ar.role_id WHERE ar.account_id=? AND r.code='DOCTOR'",Integer.class,id));
        }
    }
}
