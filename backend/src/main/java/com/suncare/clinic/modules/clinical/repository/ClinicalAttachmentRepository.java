package com.suncare.clinic.modules.clinical.repository;

import com.suncare.clinic.modules.clinical.dto.ClinicalAttachmentsResponse.Attachment;
import com.suncare.clinic.modules.media.service.ClinicalImageValidator.Image;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.UUID;

@Repository
public class ClinicalAttachmentRepository {
    private final JdbcTemplate jdbc;
    public ClinicalAttachmentRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public boolean actorActive(long accountId,long staffId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Account a JOIN dbo.AccountRole ar ON ar.account_id=a.id JOIN dbo.Role r ON r.id=ar.role_id WHERE a.id=? AND a.staff_id=? AND a.status='ACTIVE' AND r.code='LAB_STAFF'",Integer.class,accountId,staffId)>0;
    }
    public List<Attachment> list(long resultId) {
        return jdbc.query("""
                SELECT f.id,f.original_name,f.media_type,f.byte_size FROM dbo.ResultAttachment a
                JOIN dbo.FileObject f ON f.id=a.file_id WHERE a.result_version_id=? AND f.status='ACTIVE'
                AND f.access_class='MEDICAL' AND f.delivery_type='database' ORDER BY f.id
                """,(rs,n) -> new Attachment(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getLong(4)),resultId);
    }
    public boolean attached(long resultId,long fileId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ResultAttachment a JOIN dbo.FileObject f ON f.id=a.file_id WHERE a.result_version_id=? AND a.file_id=? AND f.status='ACTIVE' AND f.delivery_type='database' AND f.access_class='MEDICAL'",Integer.class,resultId,fileId)>0;
    }
    public Content content(long resultId,long fileId) {
        return jdbc.query("SELECT f.media_type,f.binary_data FROM dbo.FileObject f JOIN dbo.ResultAttachment a ON a.file_id=f.id WHERE a.result_version_id=? AND f.id=? AND f.status='ACTIVE' AND f.access_class='MEDICAL' AND f.delivery_type='database'",
                (rs,n) -> new Content(rs.getString(1),rs.getBytes(2)),resultId,fileId).stream().findFirst().orElse(null);
    }
    public long insert(long actor,long resultId,Image image) {
        long id=jdbc.queryForObject("""
                INSERT dbo.FileObject(cloudinary_public_id,url,resource_type,delivery_type,original_name,media_type,
                    byte_size,sha256,uploaded_by,access_class,status,binary_data)
                OUTPUT INSERTED.id VALUES (NULL,NULL,'IMAGE','database',?,?,?,?,?,'MEDICAL','ACTIVE',?)
                """,Long.class,image.name(),image.mime(),image.bytes().length,image.hash(),actor,image.bytes());
        jdbc.update("INSERT dbo.ResultAttachment(result_version_id,file_id) VALUES (?,?)",resultId,id);
        return id;
    }
    public int touchResult(long resultId,byte[] version) {
        return jdbc.update("UPDATE dbo.ResultVersion SET updated_at=SYSUTCDATETIME() WHERE id=? AND status='DRAFT' AND version=?",resultId,version);
    }
    public void delete(long resultId,long fileId) {
        jdbc.update("DELETE dbo.ResultAttachment WHERE result_version_id=? AND file_id=?",resultId,fileId);
        // Retain the receipt: replay after removal must not silently recreate the deleted image.
        jdbc.update("DELETE dbo.FileObject WHERE id=? AND delivery_type='database' AND NOT EXISTS(SELECT 1 FROM dbo.ResultAttachment WHERE file_id=?)",fileId,fileId);
    }
    public Receipt receipt(String key) {
        return jdbc.query("SELECT account_id,resource_id,request_hash FROM dbo.CommandReceipt WHERE command_type='CLINICAL_IMAGE_UPLOAD' AND idempotency_key=?",
                (rs,n) -> new Receipt(rs.getLong(1),rs.getLong(2),rs.getString(3)),key).stream().findFirst().orElse(null);
    }
    public void receipt(long actor,long fileId,String key,String hash) {
        jdbc.update("INSERT dbo.CommandReceipt(account_id,command_type,idempotency_key,request_hash,resource_type,resource_id) VALUES (?,'CLINICAL_IMAGE_UPLOAD',?,?,'FileObject',?)",actor,key,hash,fileId);
    }
    public void audit(long actor,long resultId,String action) {
        jdbc.update("INSERT dbo.AuditEvent(actor_id,actor_type,action,entity_type,entity_id,occurred_at,correlation_id) VALUES (?,'USER',?,'ResultVersion',?,SYSUTCDATETIME(),?)",actor,action,resultId,UUID.randomUUID().toString());
    }
    public record Receipt(long actorId,long fileId,String hash) { }
    public record Content(String mime,byte[] bytes) { }
}
