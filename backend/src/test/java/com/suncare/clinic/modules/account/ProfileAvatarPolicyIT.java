package com.suncare.clinic.modules.account;

import com.suncare.clinic.modules.account.repository.PersonalProfileRepository;
import com.suncare.clinic.modules.media.service.CloudinaryAvatarClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.UUID;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ProfileAvatarPolicyIT extends PersonalProfileIT {
    @Autowired JdbcTemplate db;
    @MockitoSpyBean CloudinaryAvatarClient cloud;
    @MockitoSpyBean PersonalProfileRepository repository;
    private CloudinaryAvatarClient.Asset asset;
    private String oldId;

    private Object field(String name) throws Exception {
        var f=PersonalProfileIT.class.getDeclaredField(name); f.setAccessible(true); return f.get(this);
    }
    private long patient() throws Exception { return (long)field("patientId"); }
    private MockMvc client() throws Exception { return (MockMvc)field("mvc"); }
    private String version() throws Exception {
        return Base64.getEncoder().encodeToString(db.queryForObject("SELECT version FROM dbo.Patient WHERE id=?",byte[].class,patient()));
    }
    private MockMultipartFile png() throws Exception {
        var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),"png",bytes);
        return new MockMultipartFile("file","avatar.png","image/png",bytes.toByteArray());
    }
    private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder upload(String version) throws Exception {
        return (org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder)multipart("/api/accounts/profile/avatar")
                .file(png()).param("version",version).header("Authorization","Bearer "+field("token"));
    }
    @BeforeEach void avatarFixture() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        oldId="suncare-avatar-"+UUID.randomUUID();
        asset=new CloudinaryAvatarClient.Asset("suncare-avatar-"+UUID.randomUUID(),"https://res.cloudinary.com/fixture/image/upload/new.png");
        db.update("UPDATE dbo.Patient SET avatar_public_id=?,avatar_url=? WHERE id=?",oldId,"https://res.cloudinary.com/fixture/image/upload/old.png",patient());
        doAnswer(call->{
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            return asset;
        }).when(cloud).upload(any(byte[].class),anyString());
        doAnswer(call->{assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());return null;})
                .when(cloud).destroy(anyString());
    }
    @Test void avatarOwnProfileChecksVersionAndDeletesOldOnlyAfterCommit() throws Exception {
        String previous=version();
        doAnswer(call->{
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            assertEquals(asset.publicId(),db.queryForObject("SELECT avatar_public_id FROM dbo.Patient WHERE id=?",String.class,patient()));
            return null;
        }).when(cloud).destroy(oldId);
        client().perform(upload(previous)).andExpect(status().isOk()).andExpect(jsonPath("$.avatarUrl").value(asset.url()));
        assertNotEquals(previous,version());
        verify(cloud).destroy(oldId);verify(cloud,never()).destroy(asset.publicId());
        client().perform(upload(previous)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROFILE_CHANGED"));
        verify(cloud,times(1)).upload(any(byte[].class),anyString());
    }
    @Test void avatarDatabaseFailureKeepsOldImageAndRollsBackProfile() throws Exception {
        String previous=version();
        doAnswer(call->{call.callRealMethod();throw new org.springframework.dao.DataAccessResourceFailureException("fixture rollback");})
                .when(repository).replaceAvatar(anyLong(),anyString(),any(byte[].class),any(CloudinaryAvatarClient.Asset.class));
        client().perform(upload(previous)).andExpect(status().isInternalServerError());
        assertEquals(oldId,db.queryForObject("SELECT avatar_public_id FROM dbo.Patient WHERE id=?",String.class,patient()));
        assertEquals(previous,version());
        verify(cloud,never()).destroy(anyString());
    }
    @Test void avatarConcurrentProfileChangeDiscardsOnlyUnusedNewImage() throws Exception {
        doAnswer(call->{
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            db.update("UPDATE dbo.Patient SET phone='0900000000' WHERE id=?",patient());
            return asset;
        }).when(cloud).upload(any(byte[].class),anyString());
        client().perform(upload(version())).andExpect(status().isConflict());
        assertEquals(oldId,db.queryForObject("SELECT avatar_public_id FROM dbo.Patient WHERE id=?",String.class,patient()));
        verify(cloud).destroy(asset.publicId());verify(cloud,never()).destroy(oldId);
    }
    @Test void avatarRejectsInvalidOversizedUnauthenticatedAndAdminRequests() throws Exception {
        String current=version();
        client().perform(multipart("/api/accounts/profile/avatar").file(png()).param("version",current)).andExpect(status().isUnauthorized());
        client().perform(multipart("/api/accounts/profile/avatar").file(new MockMultipartFile("file","fake.png","image/png",new byte[]{1,2,3}))
                .param("version",current).header("Authorization","Bearer "+field("token"))).andExpect(status().isBadRequest());
        client().perform(multipart("/api/accounts/profile/avatar").file(new MockMultipartFile("file","huge.png","image/png",new byte[5*1024*1024+1]))
                .param("version",current).header("Authorization","Bearer "+field("token"))).andExpect(status().isPayloadTooLarge());
        client().perform(multipart("/api/admin/staff/"+field("accountId")+"/avatar").file(png()).param("version",current)
                .header("Authorization","Bearer "+field("token"))).andExpect(status().isForbidden());
        verify(cloud,never()).upload(any(byte[].class),anyString());
        assertEquals(oldId,db.queryForObject("SELECT avatar_public_id FROM dbo.Patient WHERE id=?",String.class,patient()));
    }
}
