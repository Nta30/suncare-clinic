package com.suncare.clinic.modules.clinical.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.billing.repository.InvoiceRepository;
import com.suncare.clinic.modules.clinical.dto.ClinicalAttachmentsResponse;
import com.suncare.clinic.modules.clinical.repository.ClinicalAttachmentRepository;
import com.suncare.clinic.modules.clinical.repository.ClinicalResultRepository;
import com.suncare.clinic.modules.clinical.repository.LabWorkspaceRepository;
import com.suncare.clinic.modules.media.service.ClinicalImageValidator.Image;
import com.suncare.clinic.modules.media.service.ClinicalMediaPolicy;
import com.suncare.clinic.modules.media.service.CloudinaryClinicalClient.Asset;
import com.suncare.clinic.modules.media.service.CloudinaryClinicalClient;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

@Service
public class ClinicalAttachmentTransactions {
    private final ClinicalResultService clinical;
    private final ClinicalResultRepository results;
    private final LabWorkspaceRepository lab;
    private final ClinicalAttachmentRepository files;
    private final InvoiceRepository commands;
    private final ClinicalMediaPolicy policy;
    private final CloudinaryClinicalClient cloudinary;
    public ClinicalAttachmentTransactions(ClinicalResultService clinical,ClinicalResultRepository results,
            LabWorkspaceRepository lab,ClinicalAttachmentRepository files,InvoiceRepository commands,ClinicalMediaPolicy policy,CloudinaryClinicalClient cloudinary) {
        this.clinical=clinical; this.results=results; this.lab=lab; this.files=files; this.commands=commands; this.policy=policy;
        this.cloudinary=cloudinary;
    }
    private void readable(CurrentAccountResponse account,long orderId,long resultId,long roomId) {
        var current=clinical.read(account,orderId,roomId);
        if (current.result()==null || current.result().id()!=resultId) throw notFound();
    }
    @Transactional
    public ClinicalAttachmentsResponse list(CurrentAccountResponse account,long orderId,long resultId,long roomId) {
        readable(account,orderId,resultId,roomId);
        return new ClinicalAttachmentsResponse(resultId,results.latest(orderId).version(),cloudinary.available(),policy.maxBytes,policy.maxImages,0,files.list(resultId));
    }
    @Transactional
    public ClinicalAttachmentRepository.Content content(CurrentAccountResponse account,long orderId,long resultId,long roomId,long fileId) {
        readable(account,orderId,resultId,roomId);
        var content=files.content(resultId,fileId);
        if (content==null) throw notFound();
        return content;
    }
    private void writable(CurrentAccountResponse account,long orderId,long resultId,long roomId) {
        Long encounter=lab.encounterId(orderId);
        if (encounter==null || account.staffId()==null) throw notFound();
        lab.lock(encounter,account.staffId(),orderId);
        readable(account,orderId,resultId,roomId);
        if (!results.latest(orderId).status().equals("DRAFT")) throw conflict("RESULT_NOT_DRAFT","Ảnh chỉ được thay đổi khi kết quả còn DRAFT.");
        var context=results.context(orderId);
        if (!files.actorActive(account.accountId(),account.staffId()) || !lab.onDuty(account.staffId(),roomId,lab.now()) || !lab.supports(orderId,roomId))
            throw conflict("RESULT_NOT_ON_DUTY","Không còn quyền hoặc ca trực hợp lệ tại phòng thực hiện.");
        if (!context.status().equals("IN_PROGRESS") || !"STARTED".equals(context.queueStatus())
                || !List.of("IN_PROGRESS","WAITING_CLS").contains(context.encounterStatus()) || context.fullyPaidAt()==null
                || context.startedAt()==null || context.expiresAt()==null || !context.startedAt().isBefore(context.expiresAt()))
            throw conflict("RESULT_ORDER_NOT_STARTED","Chỉ định và queue chưa ở trạng thái thực hiện hợp lệ.");
    }
    private byte[] decodeVersion(String version) {
        byte[] bytes;
        try { bytes=Base64.getDecoder().decode(version); if (bytes.length!=8) throw new IllegalArgumentException(); }
        catch (RuntimeException failure) { throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_RESULT_VERSION","Version kết quả không hợp lệ."); }
        return bytes;
    }
    private void touch(long resultId,String version) {
        byte[] bytes=decodeVersion(version);
        if (files.touchResult(resultId,bytes)!=1) throw conflict("RESULT_VERSION_CONFLICT","Kết quả đã thay đổi. Hãy tải lại trước khi xử lý ảnh.");
    }
    private ClinicalAttachmentsResponse replay(CurrentAccountResponse account,long orderId,long resultId,long roomId,String key,Image image) {
        if (key==null || !key.matches("[A-Za-z0-9_-]{1,100}")) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_IDEMPOTENCY_KEY","Khóa upload không hợp lệ.");
        commands.lockCommand("CLINICAL_IMAGE_UPLOAD",key);
        var receipt=files.receipt(key);
        if (receipt==null) return null;
        if (receipt.actorId()!=account.accountId() || !hash(resultId+":"+image.hash()+":"+image.name()).equals(receipt.hash()))
            throw conflict("IDEMPOTENCY_CONFLICT","Khóa upload đã dùng cho ảnh khác.");
        if (!files.attached(resultId,receipt.fileId())) throw conflict("IMAGE_ALREADY_REMOVED","Ảnh của yêu cầu này không còn trong kết quả.");
        return list(account,orderId,resultId,roomId);
    }
    @Transactional
    public ClinicalAttachmentsResponse prepare(CurrentAccountResponse account,long orderId,long resultId,long roomId,String version,String key,Image image,String publicId) {
        writable(account,orderId,resultId,roomId);
        var previous=replay(account,orderId,resultId,roomId,key,image);
        if (previous!=null) return previous;
        decodeVersion(version);
        if (!results.latest(orderId).version().equals(version)) throw conflict("RESULT_VERSION_CONFLICT","Kết quả đã thay đổi. Hãy tải lại trước khi xử lý ảnh.");
        if (files.list(resultId).size()>=policy.maxImages) throw conflict("RESULT_IMAGE_LIMIT","Mỗi kết quả chỉ được tối đa 5 ảnh.");
        // Commit the intended asset ID before the provider call, including timeout/crash cases.
        files.assetAudit(account.accountId(),resultId,"CLINICAL_CLOUD_UPLOAD_PENDING",publicId);
        return null;
    }
    @Transactional
    public ClinicalAttachmentsResponse upload(CurrentAccountResponse account,long orderId,long resultId,long roomId,String version,String key,Image image,Asset asset) {
        writable(account,orderId,resultId,roomId);
        var previous=replay(account,orderId,resultId,roomId,key,image);
        if (previous!=null) return previous;
        String hash=hash(resultId+":"+image.hash()+":"+image.name());
        if (files.list(resultId).size()>=policy.maxImages) throw conflict("RESULT_IMAGE_LIMIT","Mỗi kết quả chỉ được tối đa 5 ảnh.");
        touch(resultId,version);
        long id=files.insert(account.accountId(),resultId,image,asset);
        files.receipt(account.accountId(),id,key,hash);
        files.audit(account.accountId(),resultId,"CLINICAL_IMAGE_ATTACHED");
        files.assetAudit(account.accountId(),resultId,"CLINICAL_CLOUD_UPLOAD_ATTACHED",asset.publicId());
        return list(account,orderId,resultId,roomId);
    }
    @Transactional
    public Removal delete(CurrentAccountResponse account,long orderId,long resultId,long roomId,long fileId,String version) {
        writable(account,orderId,resultId,roomId);
        if (!files.attached(resultId,fileId)) throw notFound();
        var content=files.content(resultId,fileId);
        touch(resultId,version);
        files.delete(resultId,fileId);
        files.audit(account.accountId(),resultId,"CLINICAL_IMAGE_REMOVED");
        return new Removal(list(account,orderId,resultId,roomId),content);
    }
    @Transactional(readOnly=true)
    public boolean referenced(String publicId) { return files.referenced(publicId); }
    @Transactional(readOnly=true)
    public boolean deletionCandidate(long fileId,String publicId) { return files.deletionCandidate(fileId,publicId); }
    @Transactional
    public void cleaned(long actor,long resultId,String publicId) {
        files.assetAudit(actor,resultId,"CLINICAL_CLOUD_ASSET_CLEANED",publicId);
    }
    @Transactional
    public void purged(long actor,long resultId,long fileId,String publicId) {
        files.purged(fileId,publicId);
        files.assetAudit(actor,resultId,"CLINICAL_CLOUD_ASSET_CLEANED",publicId);
    }
    public record Removal(ClinicalAttachmentsResponse response,ClinicalAttachmentRepository.Content content) { }
    private String hash(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception failure) { throw new IllegalStateException(failure); }
    }
    private ApiException conflict(String code,String message) { return new ApiException(HttpStatus.CONFLICT,code,message); }
    private ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND,"RESULT_IMAGE_NOT_FOUND","Không tìm thấy ảnh trong phạm vi được phép."); }
}
