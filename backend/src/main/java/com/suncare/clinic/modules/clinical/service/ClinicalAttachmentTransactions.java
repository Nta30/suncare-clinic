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
    public ClinicalAttachmentTransactions(ClinicalResultService clinical,ClinicalResultRepository results,
            LabWorkspaceRepository lab,ClinicalAttachmentRepository files,InvoiceRepository commands,ClinicalMediaPolicy policy) {
        this.clinical=clinical; this.results=results; this.lab=lab; this.files=files; this.commands=commands; this.policy=policy;
    }
    private void readable(CurrentAccountResponse account,long orderId,long resultId,long roomId) {
        var current=clinical.read(account,orderId,roomId);
        if (current.result()==null || current.result().id()!=resultId) throw notFound();
    }
    @Transactional
    public ClinicalAttachmentsResponse list(CurrentAccountResponse account,long orderId,long resultId,long roomId) {
        readable(account,orderId,resultId,roomId);
        return new ClinicalAttachmentsResponse(resultId,results.latest(orderId).version(),true,policy.maxBytes,policy.maxImages,0,files.list(resultId));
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
    private void touch(long resultId,String version) {
        byte[] bytes;
        try { bytes=Base64.getDecoder().decode(version); if (bytes.length!=8) throw new IllegalArgumentException(); }
        catch (RuntimeException failure) { throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_RESULT_VERSION","Version kết quả không hợp lệ."); }
        if (files.touchResult(resultId,bytes)!=1) throw conflict("RESULT_VERSION_CONFLICT","Kết quả đã thay đổi. Hãy tải lại trước khi xử lý ảnh.");
    }
    @Transactional
    public ClinicalAttachmentsResponse upload(CurrentAccountResponse account,long orderId,long resultId,long roomId,String version,String key,Image image) {
        writable(account,orderId,resultId,roomId);
        if (key==null || !key.matches("[A-Za-z0-9_-]{1,100}")) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_IDEMPOTENCY_KEY","Khóa upload không hợp lệ.");
        String hash=hash(resultId+":"+image.hash()+":"+image.name());
        commands.lockCommand("CLINICAL_IMAGE_UPLOAD",key);
        var receipt=files.receipt(key);
        if (receipt!=null) {
            if (receipt.actorId()!=account.accountId() || !hash.equals(receipt.hash())) throw conflict("IDEMPOTENCY_CONFLICT","Khóa upload đã dùng cho ảnh khác.");
            if (!files.attached(resultId,receipt.fileId())) throw conflict("IMAGE_ALREADY_REMOVED","Ảnh của yêu cầu này không còn trong kết quả.");
            return list(account,orderId,resultId,roomId);
        }
        if (files.list(resultId).size()>=policy.maxImages) throw conflict("RESULT_IMAGE_LIMIT","Mỗi kết quả chỉ được tối đa 5 ảnh.");
        touch(resultId,version);
        long id=files.insert(account.accountId(),resultId,image);
        files.receipt(account.accountId(),id,key,hash);
        files.audit(account.accountId(),resultId,"CLINICAL_IMAGE_ATTACHED");
        return list(account,orderId,resultId,roomId);
    }
    @Transactional
    public ClinicalAttachmentsResponse delete(CurrentAccountResponse account,long orderId,long resultId,long roomId,long fileId,String version) {
        writable(account,orderId,resultId,roomId);
        if (!files.attached(resultId,fileId)) throw notFound();
        touch(resultId,version);
        files.delete(resultId,fileId);
        files.audit(account.accountId(),resultId,"CLINICAL_IMAGE_REMOVED");
        return list(account,orderId,resultId,roomId);
    }
    private String hash(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception failure) { throw new IllegalStateException(failure); }
    }
    private ApiException conflict(String code,String message) { return new ApiException(HttpStatus.CONFLICT,code,message); }
    private ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND,"RESULT_IMAGE_NOT_FOUND","Không tìm thấy ảnh trong phạm vi được phép."); }
}
