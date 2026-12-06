package com.suncare.clinic.modules.clinical.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.billing.repository.InvoiceRepository;
import com.suncare.clinic.modules.clinical.dto.CancelClinicalOrderRequest;
import com.suncare.clinic.modules.clinical.dto.ClinicalOrderCancellationResponse;
import com.suncare.clinic.modules.clinical.repository.ClinicalOrderCancellationRepository;
import com.suncare.clinic.modules.encounter.repository.EncounterRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

@Service
public class ClinicalOrderCancellationService {
    private final ClinicalOrderCancellationRepository orders;
    private final EncounterRepository encounters;
    private final InvoiceRepository commands;
    public ClinicalOrderCancellationService(ClinicalOrderCancellationRepository orders,
            EncounterRepository encounters,InvoiceRepository commands) {
        this.orders=orders; this.encounters=encounters; this.commands=commands;
    }

    private String lockOwner(CurrentAccountResponse account,long encounterId) {
        if(account.staffId()==null || !account.roles().contains("DOCTOR")
                || !encounters.activeDoctor(account.accountId(),account.staffId())) throw notFound();
        Long appointmentId=encounters.appointmentId(encounterId);
        if(appointmentId==null) throw notFound();
        var appointment=encounters.lockAppointment(appointmentId,account.staffId());
        if(appointment==null || !"ONSITE".equals(appointment.visitMode())) throw notFound();
        String state=encounters.lockStatus(encounterId);
        return "BOOKED".equals(appointment.status()) ? state : "READ_ONLY";
    }

    @Transactional
    public ClinicalOrderCancellationResponse detail(CurrentAccountResponse account,long encounterId,long orderId) {
        lockOwner(account,encounterId);
        if(orders.lock(encounterId,orderId)==null) throw notFound();
        return orders.detail(orderId,false);
    }

    @Transactional
    public ClinicalOrderCancellationResponse cancel(CurrentAccountResponse account,long encounterId,long orderId,
            String key,CancelClinicalOrderRequest request) {
        String encounterStatus=lockOwner(account,encounterId);
        var order=orders.lock(encounterId,orderId);
        if(order==null) throw notFound();
        if(key==null || !key.matches("[A-Za-z0-9_-]{1,100}"))
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_IDEMPOTENCY_KEY","Khóa yêu cầu không hợp lệ.");
        String hash=hash(encounterId+":"+orderId+":"+request.version()+":"+request.reason()+":"+request.note().strip());
        commands.lockCommand("CLINICAL_ORDER_CANCEL",key);
        var receipt=commands.receipt("CLINICAL_ORDER_CANCEL",key);
        if(receipt!=null) {
            if(receipt.accountId()!=account.accountId() || receipt.invoiceId()!=orderId || !receipt.hash().equals(hash))
                throw conflict("IDEMPOTENCY_CONFLICT","Khóa yêu cầu đã dùng cho nội dung khác.");
            return orders.detail(orderId,true);
        }
        if(!List.of("IN_PROGRESS","WAITING_CLS").contains(encounterStatus))
            throw conflict("ENCOUNTER_NOT_IN_PROGRESS","Lượt khám không còn cho phép hủy chỉ định.");
        if(!order.version().equals(request.version()))
            throw conflict("CLINICAL_ORDER_VERSION_CONFLICT","Chỉ định đã thay đổi. Hãy tải lại dữ liệu.");
        if(order.started() || !List.of("PENDING_PAYMENT","READY","QUEUED").contains(order.status()) || orders.hasWork(orderId))
            throw conflict("CLINICAL_ORDER_NOT_CANCELLABLE","Chỉ được hủy chỉ định trước khi Lab tiếp nhận.");
        Long invoice=orders.invoice(orderId);
        if(invoice==null || !List.of("DRAFT","ISSUED").contains(orders.lockInvoice(invoice))
                || !orders.validLine(orderId,encounterId,invoice))
            throw conflict("CLINICAL_INVOICE_INVALID","Không tìm thấy hóa đơn hợp lệ của chỉ định.");
        if(orders.hasPayments(orderId))
            throw conflict("CLINICAL_ORDER_ALREADY_PAID","Không được chủ động hủy chỉ định đã thu tiền, kể cả đã thu một phần.");
        if(!"PENDING_PAYMENT".equals(order.status()))
            throw conflict("CLINICAL_ORDER_NOT_CANCELLABLE","Chỉ được hủy chỉ định chưa thu tiền và chưa bắt đầu.");
        orders.cancel(orderId,account.accountId(),order.status(),request.reason(),request.note().strip());
        orders.receipt(account.accountId(),key,hash,orderId);
        return orders.detail(orderId,false);
    }

    private String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
    }
    private ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND,"CLINICAL_ORDER_NOT_FOUND","Không tìm thấy chỉ định trong lượt khám phụ trách."); }
    private ApiException conflict(String code,String message) { return new ApiException(HttpStatus.CONFLICT,code,message); }
}
