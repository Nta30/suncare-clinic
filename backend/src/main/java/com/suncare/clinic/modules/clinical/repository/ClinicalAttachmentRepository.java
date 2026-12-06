package com.suncare.clinic.modules.clinical.repository;

import com.suncare.clinic.modules.clinical.dto.ClinicalAttachmentsResponse.Attachment;
import com.suncare.clinic.modules.media.service.ClinicalImageValidator.Image;
import com.suncare.clinic.modules.media.service.CloudinaryClinicalClient.Asset;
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
                AND f.access_class='MEDICAL' AND f.delivery_type IN ('database','authenticated') ORDER BY f.id
                """,(rs,n) -> new Attachment(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getLong(4)),resultId);
    }
    public boolean attached(long resultId,long fileId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ResultAttachment a JOIN dbo.FileObject f ON f.id=a.file_id WHERE a.result_version_id=? AND a.file_id=? AND f.status='ACTIVE' AND f.delivery_type IN ('database','authenticated') AND f.access_class='MEDICAL'",Integer.class,resultId,fileId)>0;
    }
    public Content content(long resultId,long fileId) {
        return jdbc.query("SELECT f.media_type,f.binary_data,f.cloudinary_public_id,f.sha256,f.byte_size FROM dbo.FileObject f JOIN dbo.ResultAttachment a ON a.file_id=f.id WHERE a.result_version_id=? AND f.id=? AND f.status='ACTIVE' AND f.access_class='MEDICAL' AND f.delivery_type IN ('database','authenticated')",
                (rs,n) -> new Content(rs.getString(1),rs.getBytes(2),rs.getString(3),rs.getString(4),rs.getLong(5)),resultId,fileId).stream().findFirst().orElse(null);
    }
    public long insert(long actor,long resultId,Image image,Asset asset) {
        long id=jdbc.queryForObject("""
                INSERT dbo.FileObject(cloudinary_public_id,url,resource_type,delivery_type,original_name,media_type,
                    byte_size,sha256,uploaded_by,access_class,status,binary_data)
                OUTPUT INSERTED.id VALUES (?,?,'IMAGE','authenticated',?,?,?,?,?,'MEDICAL','ACTIVE',NULL)
                """,Long.class,asset.publicId(),asset.url(),image.name(),image.mime(),image.bytes().length,image.hash(),actor);
        jdbc.update("INSERT dbo.ResultAttachment(result_version_id,file_id) VALUES (?,?)",resultId,id);
        return id;
    }
    public int touchResult(long resultId,byte[] version) {
        return jdbc.update("UPDATE dbo.ResultVersion SET updated_at=SYSUTCDATETIME() WHERE id=? AND status='DRAFT' AND version=?",resultId,version);
    }
    public void delete(long resultId,long fileId) {
        jdbc.update("DELETE dbo.ResultAttachment WHERE result_version_id=? AND file_id=?",resultId,fileId);
        // Retain remote metadata durably until Cloudinary deletion is confirmed.
        jdbc.update("UPDATE dbo.FileObject SET status='QUARANTINED',updated_at=SYSUTCDATETIME() WHERE id=? AND delivery_type='authenticated' AND NOT EXISTS(SELECT 1 FROM dbo.ResultAttachment WHERE file_id=?)",fileId,fileId);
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
    public void assetAudit(long actor,long resultId,String action,String publicId) {
        jdbc.update("INSERT dbo.AuditEvent(actor_id,actor_type,action,entity_type,entity_id,occurred_at,correlation_id,reason) VALUES (?,'USER',?,'ResultVersion',?,SYSUTCDATETIME(),?,?)",actor,action,resultId,UUID.randomUUID().toString(),publicId);
    }
    public boolean referenced(String publicId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.FileObject WHERE cloudinary_public_id=?",Integer.class,publicId)>0;
    }
    public void purged(long fileId,String publicId) {
        jdbc.update("DELETE dbo.FileObject WHERE id=? AND cloudinary_public_id=? AND delivery_type='authenticated' AND status='QUARANTINED' AND NOT EXISTS(SELECT 1 FROM dbo.ResultAttachment WHERE file_id=?)",fileId,publicId,fileId);
    }
    public boolean deletionCandidate(long fileId,String publicId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.FileObject f WHERE f.id=? AND f.cloudinary_public_id=? AND f.status='QUARANTINED' AND f.delivery_type='authenticated' AND NOT EXISTS(SELECT 1 FROM dbo.ResultAttachment a WHERE a.file_id=f.id)",Integer.class,fileId,publicId)==1;
    }
    public record Receipt(long actorId,long fileId,String hash) { }
    public record Content(String mime,byte[] bytes,String publicId,String hash,long byteSize) {
        public Content(String mime,byte[] bytes) { this(mime,bytes,null,null,bytes==null?0:bytes.length); }
    }
}
