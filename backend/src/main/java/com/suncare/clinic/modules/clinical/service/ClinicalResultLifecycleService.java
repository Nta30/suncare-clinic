package com.suncare.clinic.modules.clinical.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.billing.repository.InvoiceRepository;
import com.suncare.clinic.modules.clinical.dto.ClinicalResultResponse;
import com.suncare.clinic.modules.clinical.dto.ClinicalResultTransitionRequest;
import com.suncare.clinic.modules.clinical.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Service
public class ClinicalResultLifecycleService {
    private final ClinicalResultService clinical;
    private final ClinicalResultRepository results;
    private final ClinicalResultLifecycleRepository lifecycle;
    private final ClinicalAttachmentRepository images;
    private final LabWorkspaceRepository lab;
    private final InvoiceRepository commands;
    private final ObjectMapper json;

    public ClinicalResultLifecycleService(ClinicalResultService clinical,ClinicalResultRepository results,
            ClinicalResultLifecycleRepository lifecycle,ClinicalAttachmentRepository images,
            LabWorkspaceRepository lab,InvoiceRepository commands,ObjectMapper json) {
        this.clinical=clinical; this.results=results; this.lifecycle=lifecycle; this.images=images;
        this.lab=lab; this.commands=commands; this.json=json;
    }

    @Transactional
    public ClinicalResultResponse confirm(CurrentAccountResponse account,long orderId,long resultId,
            String key,ClinicalResultTransitionRequest request) {
        return transition(account,orderId,resultId,key,request,false);
    }

    @Transactional
    public ClinicalResultResponse publish(CurrentAccountResponse account,long orderId,long resultId,
            String key,ClinicalResultTransitionRequest request) {
        return transition(account,orderId,resultId,key,request,true);
    }

    private ClinicalResultResponse transition(CurrentAccountResponse account,long orderId,long resultId,
            String key,ClinicalResultTransitionRequest request,boolean publish) {
        if(account==null || account.staffId()==null || !account.roles().contains("LAB_STAFF"))
            throw new ApiException(HttpStatus.FORBIDDEN,"LAB_ACCESS_DENIED","Cần quyền nhân viên cận lâm sàng.");
        Long encounterId=lab.encounterId(orderId);
        if(encounterId==null) throw notFound();
        // Same lock order as draft save and image mutations; no external calls in this transaction.
        lab.lock(encounterId,account.staffId(),orderId);
        var response=clinical.read(account,orderId,request.roomId());
        var current=response.result();
        if(current==null || current.id()!=resultId) throw notFound();
        lifecycle.lockResult(resultId);
        if(!images.actorActive(account.accountId(),account.staffId()))
            throw new ApiException(HttpStatus.FORBIDDEN,"LAB_ACCESS_DENIED","Tài khoản không còn quyền nhân viên cận lâm sàng.");
        if(key==null || !key.matches("[A-Za-z0-9_-]{1,100}")) throw bad("INVALID_IDEMPOTENCY_KEY","Khóa yêu cầu không hợp lệ.");
        String type=publish?"CLINICAL_RESULT_PUBLISHED":"CLINICAL_RESULT_CONFIRMED";
        String hash=hash(orderId,resultId,request);
        commands.lockCommand(type,key);
        var receipt=lifecycle.receipt(type,key);
        // Replays still check current account and ownership, but do not require the old shift/version.
        if(receipt!=null) {
            if(receipt.accountId()!=account.accountId() || receipt.resultId()!=resultId || !receipt.hash().equals(hash))
                throw conflict("IDEMPOTENCY_CONFLICT","Khóa yêu cầu đã được dùng cho nội dung khác.");
            return clinical.read(account,orderId,request.roomId());
        }
        var context=results.context(orderId);
        var now=lab.now();
        if(!lab.onDuty(account.staffId(),request.roomId(),now) || !lab.supports(orderId,request.roomId()))
            throw conflict("RESULT_NOT_ON_DUTY","Không đúng phòng hỗ trợ dịch vụ hoặc không còn ca trực hợp lệ.");
        if(!"IN_PROGRESS".equals(context.status()) || !"STARTED".equals(context.queueStatus())
                || !List.of("IN_PROGRESS","WAITING_CLS").contains(context.encounterStatus())
                || context.fullyPaidAt()==null || context.startedAt()==null || context.expiresAt()==null
                || !context.startedAt().isBefore(context.expiresAt()))
            throw conflict("RESULT_ORDER_NOT_STARTED","Chỉ định và queue phải đang thực hiện, đã bắt đầu hợp lệ trong hạn.");
        byte[] orderVersion=version(request.orderVersion()),resultVersion=version(request.version());
        if(!context.version().equals(request.orderVersion()) || !current.version().equals(request.version()))
            throw conflict("RESULT_VERSION_CONFLICT","Chỉ định hoặc kết quả đã thay đổi. Hãy tải lại dữ liệu.");
        if(!(publish?"CONFIRMED":"DRAFT").equals(current.status()) || current.versionNo()!=1)
            throw conflict("RESULT_INVALID_TRANSITION",publish?"Chỉ phát hành kết quả đã xác nhận.":"Chỉ xác nhận kết quả còn DRAFT.");
        validateContent(context,current,!publish);
        int changed=publish?lifecycle.publish(resultId,resultVersion,account.accountId(),now)
                :lifecycle.confirm(resultId,resultVersion,account.accountId(),now);
        if(changed!=1) throw conflict("RESULT_VERSION_CONFLICT","Kết quả không còn ở phiên bản hoặc trạng thái hợp lệ.");
        if(publish) {
            if(lifecycle.completeOrder(orderId,orderVersion,now)!=1 || lifecycle.closeQueue(context.queueId(),orderId,now)!=1)
                throw conflict("RESULT_ORDER_CONFLICT","Chỉ định hoặc hàng chờ đã thay đổi.");
            lab.event(orderId,account.accountId(),"IN_PROGRESS","COMPLETED",now);
        }
        lifecycle.record(account.accountId(),resultId,type,key,hash,now);
        return clinical.read(account,orderId,request.roomId());
    }

    private void validateContent(ClinicalResultRepository.Context context,ClinicalResultResponse.Result result,boolean confirming) {
        if("IMAGING".equals(context.resultType())) {
            if(blank(result.conclusion()) || !result.values().isEmpty())
                throw bad("RESULT_CONTENT_REQUIRED","Kết quả hình ảnh cần kết luận và không được có dòng chỉ số xét nghiệm.");
        } else if("LAB".equals(context.resultType())) {
            if(result.values().isEmpty() && blank(result.description()))
                throw bad("RESULT_CONTENT_REQUIRED","Kết quả LAB cần ít nhất một chỉ số hợp lệ hoặc báo cáo văn bản.");
            Set<Long> seen=new HashSet<>();
            for(var value:result.values()) {
                if(value.analyteId()==null || !seen.add(value.analyteId()) || blank(value.analyteName())
                        || (value.numericValue()==null && blank(value.textValue())))
                    throw bad("INVALID_RESULT_VALUES","Chỉ số đã lưu thiếu thông tin hoặc bị trùng.");
            }
            // Confirmation checks active configuration. Publication preserves already-confirmed snapshots.
            if(!lifecycle.validAnalytes(result.id(),context.serviceId(),confirming))
                throw bad("INVALID_SERVICE_ANALYTE","Chỉ số đã lưu không thuộc cấu hình hợp lệ của dịch vụ.");
        } else throw conflict("RESULT_TYPE_NOT_CONFIGURED","Dịch vụ chưa được cấu hình loại kết quả.");
    }

    private boolean blank(String text) { return text==null || text.isBlank(); }
    private byte[] version(String text) {
        try { byte[] bytes=Base64.getDecoder().decode(text); if(bytes.length!=8) throw new IllegalArgumentException(); return bytes; }
        catch(RuntimeException failure) { throw bad("INVALID_RESULT_VERSION","Version không hợp lệ."); }
    }
    private String hash(long orderId,long resultId,ClinicalResultTransitionRequest request) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(List.of(orderId,resultId,request)).getBytes(StandardCharsets.UTF_8))); }
        catch(java.security.NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
    }
    private ApiException bad(String code,String message) { return new ApiException(HttpStatus.BAD_REQUEST,code,message); }
    private ApiException conflict(String code,String message) { return new ApiException(HttpStatus.CONFLICT,code,message); }
    private ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND,"LAB_RESULT_NOT_FOUND","Không tìm thấy kết quả trong phạm vi phụ trách."); }
}
