package com.suncare.clinic.modules.clinical.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.billing.repository.InvoiceRepository;
import com.suncare.clinic.modules.clinical.dto.*;
import com.suncare.clinic.modules.clinical.repository.ClinicalAttachmentRepository;
import com.suncare.clinic.modules.clinical.repository.ClinicalResultRepository;
import com.suncare.clinic.modules.clinical.repository.ClinicalReviewRepository;
import com.suncare.clinic.modules.encounter.repository.EncounterRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

@Service
public class ClinicalReviewService {
    private final ClinicalReviewRepository reviews;
    private final ClinicalResultRepository results;
    private final ClinicalAttachmentRepository images;
    private final EncounterRepository encounters;
    private final InvoiceRepository commands;
    private final ObjectMapper json;

    public ClinicalReviewService(ClinicalReviewRepository reviews,ClinicalResultRepository results,
            ClinicalAttachmentRepository images,EncounterRepository encounters,InvoiceRepository commands,ObjectMapper json) {
        this.reviews=reviews; this.results=results; this.images=images;
        this.encounters=encounters; this.commands=commands; this.json=json;
    }

    @Transactional
    public List<DoctorClinicalResultSummary> list(CurrentAccountResponse actor,long encounterId) {
        scope(actor,encounterId);
        return reviews.list(encounterId);
    }

    @Transactional
    public DoctorClinicalResultResponse detail(CurrentAccountResponse actor,long encounterId,long resultId) {
        scope(actor,encounterId);
        published(encounterId,resultId);
        var summary=reviews.list(encounterId).stream().filter(item->item.resultId()==resultId).findFirst().orElseThrow(this::notFound);
        return new DoctorClinicalResultResponse(encounterId,summary.orderId(),summary.orderCode(),summary.serviceName(),
                summary.resultType(),summary.current(),results.published(resultId),summary.review(),images.list(resultId));
    }

    @Transactional
    public ClinicalAttachmentRepository.Content image(CurrentAccountResponse actor,long encounterId,long resultId,long fileId) {
        scope(actor,encounterId);
        published(encounterId,resultId);
        var content=images.content(resultId,fileId);
        if(content==null || content.bytes()==null) throw notFound();
        return content;
    }

    @Transactional
    public ClinicalReviewResponse review(CurrentAccountResponse actor,long encounterId,long resultId,
            String key,ClinicalReviewRequest request) {
        var scope=scope(actor,encounterId);
        var result=published(encounterId,resultId);
        if(key==null || !key.matches("[A-Za-z0-9_-]{1,100}"))
            throw bad("INVALID_IDEMPOTENCY_KEY","Khóa yêu cầu không hợp lệ.");
        byte[] version=version(request.version());
        String assessment=request.assessment().strip();
        if(assessment.isBlank() || assessment.length()>2000)
            throw bad("INVALID_REVIEW_ASSESSMENT","Nhận xét review cần từ 1 đến 2000 ký tự.");
        String hash=hash(encounterId,resultId,new ClinicalReviewRequest(request.version(),assessment));
        commands.lockCommand("CLINICAL_RESULT_REVIEW",key);
        var receipt=reviews.receipt(key);
        var existing=reviews.find(encounterId,resultId);
        // Rights and result/Encounter relationship are rechecked even when retrying after completion.
        if(receipt!=null) {
            if(receipt.actorId()!=actor.accountId() || !receipt.hash().equals(hash)
                    || existing==null || existing.id()!=receipt.reviewId())
                throw conflict("IDEMPOTENCY_CONFLICT","Khóa yêu cầu đã được dùng cho nội dung khác.");
            return existing;
        }
        if(!result.version().equals(request.version()))
            throw conflict("RESULT_VERSION_CONFLICT","Phiên bản kết quả đã thay đổi. Hãy tải lại.");
        if(!result.current())
            throw conflict("RESULT_NOT_CURRENT","Đã có kết quả phát hành mới hơn. Hãy đọc và review phiên bản hiện hành.");
        if(!List.of("IN_PROGRESS","WAITING_CLS").contains(scope.encounterStatus()) || !"BOOKED".equals(scope.appointmentStatus())
                || !"COMPLETED".equals(result.orderStatus()))
            throw conflict("REVIEW_NOT_ALLOWED","Chỉ review chỉ định đã hoàn tất khi lượt khám đang diễn ra hoặc chờ CLS.");
        if(existing!=null) {
            if(existing.reviewedBy()!=actor.accountId() || !existing.assessment().equals(assessment))
                throw conflict("REVIEW_ALREADY_RECORDED","Phiên bản này đã được review; không được ghi đè nhận xét.");
            reviews.receipt(actor.accountId(),existing.id(),key,hash);
            return existing;
        }
        long id=reviews.insert(encounterId,resultId,actor.accountId(),version,assessment);
        if(id==0) throw conflict("RESULT_VERSION_CONFLICT","Kết quả hoặc lượt khám không còn hợp lệ. Hãy tải lại.");
        reviews.audit(actor.accountId(),id);
        reviews.receipt(actor.accountId(),id,key,hash);
        return reviews.find(encounterId,resultId);
    }

    private Scope scope(CurrentAccountResponse actor,long encounterId) {
        if(actor==null || actor.staffId()==null || !actor.roles().contains("DOCTOR")
                || !reviews.actorActive(actor.accountId(),actor.staffId()))
            throw new ApiException(HttpStatus.FORBIDDEN,"CLINICAL_REVIEW_ACCESS_DENIED","Cần tài khoản bác sĩ đang hoạt động.");
        Long appointmentId=encounters.appointmentId(encounterId);
        if(appointmentId==null) throw notFound();
        // Same Appointment -> Encounter order as doctor writes/completion; Lab also serializes on Encounter.
        var appointment=encounters.lockAppointment(appointmentId,actor.staffId());
        if(appointment==null) throw notFound();
        String status=encounters.lockStatus(encounterId);
        if(status==null) throw notFound();
        return new Scope(status,appointment.status());
    }

    private ClinicalReviewRepository.Published published(long encounterId,long resultId) {
        var result=reviews.lockPublished(encounterId,resultId);
        if(result==null) throw notFound();
        return result;
    }

    private byte[] version(String value) {
        try {
            byte[] bytes=Base64.getDecoder().decode(value);
            if(bytes.length!=8 || !Base64.getEncoder().encodeToString(bytes).equals(value)) throw new IllegalArgumentException();
            return bytes;
        } catch(IllegalArgumentException exception) {
            throw bad("INVALID_RESULT_VERSION","Phiên bản kết quả không hợp lệ.");
        }
    }

    private String hash(long encounterId,long resultId,ClinicalReviewRequest request) {
        try {
            String content=encounterId+":"+resultId+":"+json.writeValueAsString(request);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch(Exception exception) { throw new IllegalStateException("Cannot hash review command",exception); }
    }

    private ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND,"CLINICAL_RESULT_NOT_FOUND","Không tìm thấy kết quả đã phát hành trong lượt khám phụ trách."); }
    private ApiException bad(String code,String message) { return new ApiException(HttpStatus.BAD_REQUEST,code,message); }
    private ApiException conflict(String code,String message) { return new ApiException(HttpStatus.CONFLICT,code,message); }
    private record Scope(String encounterStatus,String appointmentStatus) { }
}
