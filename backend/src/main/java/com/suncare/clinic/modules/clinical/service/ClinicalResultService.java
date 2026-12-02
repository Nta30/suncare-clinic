package com.suncare.clinic.modules.clinical.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.billing.repository.InvoiceRepository;
import com.suncare.clinic.modules.clinical.dto.*;
import com.suncare.clinic.modules.clinical.repository.ClinicalResultRepository;
import com.suncare.clinic.modules.clinical.repository.LabWorkspaceRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Service
public class ClinicalResultService {
    private final ClinicalResultRepository results;
    private final LabWorkspaceRepository lab;
    private final InvoiceRepository commands;
    private final ObjectMapper json;

    public ClinicalResultService(ClinicalResultRepository results,LabWorkspaceRepository lab,
            InvoiceRepository commands,ObjectMapper json) {
        this.results=results; this.lab=lab; this.commands=commands; this.json=json;
    }

    @Transactional
    public ClinicalResultConfigResponse configuration(CurrentAccountResponse account,long orderId,long roomId) {
        var context=owned(account,orderId,roomId);
        return new ClinicalResultConfigResponse(orderId,context.serviceId(),context.resultType(),context.version(),
                "LAB".equals(context.resultType())?results.analytes(context.serviceId()):List.of());
    }

    @Transactional
    public ClinicalResultResponse read(CurrentAccountResponse account,long orderId,long roomId) {
        return response(owned(account,orderId,roomId));
    }

    @Transactional
    public ClinicalResultResponse save(CurrentAccountResponse account,long orderId,String key,ClinicalResultSaveRequest request) {
        long staffId=staff(account);
        Long encounterId=lab.encounterId(orderId);
        if(encounterId==null) throw notFound();
        lab.lock(encounterId,staffId,orderId);
        var context=owned(account,orderId,request.roomId());
        var now=lab.now();
        if(!lab.onDuty(staffId,request.roomId(),now) || !lab.supports(orderId,request.roomId()))
            throw conflict("RESULT_NOT_ON_DUTY","Không đúng phòng hỗ trợ dịch vụ hoặc không còn ca trực hợp lệ.");
        if(key==null || !key.matches("[A-Za-z0-9_-]{1,100}"))
            throw bad("INVALID_IDEMPOTENCY_KEY","Khóa yêu cầu không hợp lệ.");
        String hash=hash(orderId,request);
        commands.lockCommand("CLINICAL_RESULT_DRAFT_SAVE",key);
        var receipt=results.receipt(key);
        var current=results.latest(orderId);
        if(receipt!=null) {
            if(receipt.accountId()!=account.accountId() || !receipt.hash().equals(hash)
                    || current==null || receipt.resultId()!=current.id())
                throw conflict("IDEMPOTENCY_CONFLICT","Khóa yêu cầu đã được dùng cho nội dung khác.");
            return response(context);
        }
        if(!"IN_PROGRESS".equals(context.status()) || !"STARTED".equals(context.queueStatus())
                || !List.of("IN_PROGRESS","WAITING_CLS").contains(context.encounterStatus())
                || context.startedAt()==null || context.expiresAt()==null || context.fullyPaidAt()==null
                || !context.startedAt().isBefore(context.expiresAt()))
            throw conflict("RESULT_ORDER_NOT_STARTED","Chỉ được lưu kết quả cho chỉ định đã bắt đầu hợp lệ và queue đang thực hiện.");
        // The execution deadline limits START; it does not stop an already-started service.
        version(request.orderVersion());
        if(!context.version().equals(request.orderVersion())) throw changed("Chỉ định đã thay đổi. Hãy tải lại dữ liệu.");
        if(!List.of("LAB","IMAGING").contains(context.resultType()==null?"":context.resultType()))
            throw conflict("RESULT_TYPE_NOT_CONFIGURED","Dịch vụ chưa được cấu hình loại kết quả.");
        var catalog=results.analytes(context.serviceId());
        Map<Long,ClinicalResultConfigResponse.Analyte> analytes=new HashMap<>();
        catalog.forEach(analyte->analytes.put(analyte.id(),analyte));
        validateValues(context.resultType(),request.values(),analytes);
        boolean created=current==null;
        if(created) {
            if(request.version()!=null) throw changed("Chưa có kết quả nháp tương ứng. Hãy tải lại dữ liệu.");
            long id=results.create(orderId,account.accountId(),now);
            current=results.latest(orderId);
            if(current==null || current.id()!=id) throw new IllegalStateException("Missing created result");
        } else {
            if(!"DRAFT".equals(current.status()))
                throw conflict("RESULT_NOT_DRAFT","Kết quả đã xác nhận hoặc phát hành, không được sửa bằng lệnh lưu nháp.");
            if(request.version()==null) throw changed("Đã có kết quả nháp. Hãy tải lại trước khi lưu.");
        }
        byte[] expected=version(created?current.version():request.version());
        if(results.update(current.id(),expected,clean(request.description()),clean(request.conclusion()),now)!=1)
            throw changed("Kết quả đã thay đổi. Hãy tải lại trước khi lưu.");
        Set<Long> submitted=new HashSet<>();
        request.values().forEach(value->submitted.add(value.analyteId()));
        Map<Long,ClinicalResultResponse.Value> saved=new HashMap<>();
        int lineNo=current.values().stream().mapToInt(ClinicalResultResponse.Value::lineNo).max().orElse(0);
        for(var value:current.values()) {
            if(value.analyteId()==null || !submitted.contains(value.analyteId())) results.removeValue(current.id(),value.id());
            else saved.put(value.analyteId(),value);
        }
        for(var value:request.values()) {
            var normalized=new ClinicalResultSaveRequest.Value(value.analyteId(),value.numericValue(),clean(value.textValue()));
            var existing=saved.get(value.analyteId());
            if(existing==null) results.insertValue(current.id(),++lineNo,analytes.get(value.analyteId()),normalized,now);
            else results.updateValue(current.id(),existing.id(),normalized,now);
        }
        results.record(account.accountId(),current.id(),key,hash,created,now);
        return response(context);
    }

    private void validateValues(String resultType,List<ClinicalResultSaveRequest.Value> values,
            Map<Long,ClinicalResultConfigResponse.Analyte> analytes) {
        if("IMAGING".equals(resultType) && !values.isEmpty())
            throw bad("IMAGING_VALUES_NOT_ALLOWED","Kết quả hình ảnh dùng mô tả và kết luận, không nhận dòng chỉ số.");
        Set<Long> seen=new HashSet<>();
        for(var value:values) {
            if(!seen.add(value.analyteId())) throw bad("DUPLICATE_ANALYTE","Một chỉ số chỉ được xuất hiện một lần.");
            var analyte=analytes.get(value.analyteId());
            if(analyte==null) throw bad("INVALID_SERVICE_ANALYTE","Chỉ số không thuộc dịch vụ hoặc chưa được kích hoạt.");
            boolean numeric=value.numericValue()!=null;
            boolean text=clean(value.textValue())!=null;
            if(numeric==text || (numeric && value.textValue()!=null)
                    || ("NUMERIC".equals(analyte.valueType()) && !numeric)
                    || ("TEXT".equals(analyte.valueType()) && !text))
                throw bad("RESULT_VALUE_TYPE_MISMATCH","Giá trị chỉ số phải đúng kiểu NUMERIC/TEXT đã cấu hình.");
        }
    }

    private ClinicalResultRepository.Context owned(CurrentAccountResponse account,long orderId,long roomId) {
        long staffId=staff(account);
        var context=results.context(orderId);
        if(context==null || !context.staffActive() || context.acceptedBy()==null || context.acceptedBy()!=staffId
                || context.roomId()==null || context.roomId()!=roomId
                || !List.of("ACCEPTED","STARTED","DONE").contains(context.queueStatus()==null?"":context.queueStatus()))
            throw notFound();
        return context;
    }

    private long staff(CurrentAccountResponse account) {
        if(account==null || account.staffId()==null || !account.roles().contains("LAB_STAFF"))
            throw new ApiException(HttpStatus.FORBIDDEN,"LAB_ACCESS_DENIED","Cần quyền nhân viên cận lâm sàng.");
        return account.staffId();
    }

    private ClinicalResultResponse response(ClinicalResultRepository.Context context) {
        return new ClinicalResultResponse(context.id(),context.serviceId(),context.resultType(),context.version(),results.latest(context.id()));
    }

    private String clean(String value) { return value==null || value.isBlank()?null:value.strip(); }
    private byte[] version(String value) {
        try {
            byte[] bytes=Base64.getDecoder().decode(value);
            if(bytes.length!=8) throw new IllegalArgumentException();
            return bytes;
        } catch(IllegalArgumentException failure) { throw bad("INVALID_RESULT_VERSION","Version kết quả không hợp lệ."); }
    }
    private String hash(long orderId,ClinicalResultSaveRequest request) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsString(List.of(orderId,request)).getBytes(StandardCharsets.UTF_8)));
        } catch(java.security.NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
    }
    private ApiException bad(String code,String message) { return new ApiException(HttpStatus.BAD_REQUEST,code,message); }
    private ApiException conflict(String code,String message) { return new ApiException(HttpStatus.CONFLICT,code,message); }
    private ApiException changed(String message) { return conflict("RESULT_VERSION_CONFLICT",message); }
    private ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND,"LAB_RESULT_NOT_FOUND","Không tìm thấy kết quả trong phạm vi phụ trách."); }
}
