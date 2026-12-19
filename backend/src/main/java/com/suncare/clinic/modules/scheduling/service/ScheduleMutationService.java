package com.suncare.clinic.modules.scheduling.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.scheduling.dto.*;
import com.suncare.clinic.modules.scheduling.repository.WorkScheduleRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/** Command boundary for draft CRUD and publication. Published replacement is a separate P14.f slice. */
@Service
public class ScheduleMutationService {
    private final WorkScheduleService service;
    private final WorkScheduleRepository schedules;
    private final ObjectMapper json;

    public ScheduleMutationService(WorkScheduleService service,WorkScheduleRepository schedules,ObjectMapper json) {
        this.service=service; this.schedules=schedules; this.json=json;
    }

    public record Result(Object body,String version,boolean replayed) { }
    public record Confirmation(Boolean confirmNonFuture) { }
    public record UpdateAssignment(@jakarta.validation.Valid @jakarta.validation.constraints.NotNull WorkAssignmentCreateRequest assignment,
                                   @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=1000) String reason,
                                   Boolean confirmNonFuture) { }

    @Transactional
    public Result execute(CurrentAccountResponse account,Long scheduleId,String action,Long assignmentId,
                          Object payload,String ifMatch,String key,String reason,boolean confirmed) {
        // Same lock as publication/room X. Drafts cannot receive booking or LAB queue entries.
        schedules.lockMutation();
        if (scheduleId==null) service.list(account); else service.get(account,scheduleId);
        if (key==null || !key.matches("[A-Za-z0-9_-]{1,100}"))
            throw bad("INVALID_IDEMPOTENCY_KEY","Thiếu hoặc sai Idempotency-Key (1–100 ký tự chữ/số/_/-). Tạo khóa riêng cho yêu cầu và giữ khóa khi thử lại.");
        String type="SCHEDULE_"+action;
        String hash=hash(json.writeValueAsString(Arrays.asList(scheduleId,assignmentId,payload,ifMatch,reason,confirmed)));
        var receipts=schedules.commandReceipt(type,key);
        String correlation=hash(type+":"+key);
        if (!receipts.isEmpty()) {
            var receipt=receipts.getFirst();
            if (((Number)receipt.get("account_id")).longValue()!=account.accountId() || !hash.equals(receipt.get("request_hash"))
                    || (scheduleId!=null && ((Number)receipt.get("resource_id")).longValue()!=scheduleId))
                throw conflict("IDEMPOTENCY_CONFLICT","Khóa đã dùng cho tài khoản/đợt/nội dung khác. Kiểm tra kết quả lệnh cũ hoặc dùng khóa mới.");
            long resource=((Number)receipt.get("resource_id")).longValue();
            var replayScope=service.get(account,resource);
            if (!schedules.headCoversPeriod(account.staffId(),replayScope.departmentId(),LocalDate.parse(replayScope.periodStart()),LocalDate.parse(replayScope.periodEnd())))
                throw new ApiException(HttpStatus.FORBIDDEN,"HEAD_TERM_OUTSIDE_PERIOD","Nhiệm kỳ hiện tại không còn phủ đợt của lệnh cũ. Nhờ trưởng khoa đúng phạm vi kiểm tra kết quả; không thực hiện lại lệnh.");
            String stored=schedules.commandResponse(correlation,account.accountId(),resource);
            var root=json.readTree(stored);
            return new Result(root.get("response"),root.get("version").asText(),true);
        }
        WorkScheduleResponse before=scheduleId==null ? null : service.get(account,scheduleId);
        List<WorkAssignmentResponse> beforeAssignments=scheduleId==null ? List.of() : schedules.listAssignments(scheduleId);
        if (before!=null) {
            requireVersion(before,ifMatch);
            if (!schedules.headCoversPeriod(account.staffId(),before.departmentId(),LocalDate.parse(before.periodStart()),LocalDate.parse(before.periodEnd())))
                throw new ApiException(HttpStatus.FORBIDDEN,"HEAD_TERM_OUTSIDE_PERIOD","Nhiệm kỳ hiện tại không phủ trọn đợt #"+scheduleId+" ("+before.periodStart()+"–"+before.periodEnd()+"). Chọn khoảng phù hợp hoặc nhờ admin kiểm nhiệm kỳ; xác nhận thời gian không bỏ qua điều kiện này.");
            if (!"PUBLISH".equals(action) && !"DRAFT".equals(before.status())
                    && !("PUBLISHED".equals(before.status()) && List.of("ADD","EDIT","REMOVE","BATCH").contains(action)))
                throw conflict("SCHEDULE_LOCKED","Đợt #"+scheduleId+" đang "+before.status()+"; lệnh CRUD này chỉ nhận DRAFT. Chọn đợt nháp hoặc dùng điều chỉnh đã được triển khai riêng.");
        }
        var warnings=warnings(action,payload,assignmentId,before,beforeAssignments);
        if (!warnings.isEmpty() && !confirmed)
            throw new ApiException(HttpStatus.CONFLICT,"SCHEDULE_CONFIRMATION_REQUIRED",
                    "Yêu cầu tác động lịch quá khứ hoặc ca đã bắt đầu/kết thúc. Kiểm tra các thời điểm và xác nhận vẫn thực hiện; quyền, sức chứa và dữ liệu phụ thuộc vẫn được kiểm.",
                    Map.of("warnings",warnings,"suggestedActions",List.of("Xem ngày/giờ các phân công", "Gửi lại với confirmNonFuture=true")));
        Object response;
        long resource;
        boolean published=before!=null && "PUBLISHED".equals(before.status()) && !"PUBLISH".equals(action);
        if(published) {
            resource=scheduleId;
            var adjustment=adjustPublished(account,resource,action,assignmentId,payload,reason,beforeAssignments);
            response="BATCH".equals(action) ? adjustment : adjustment.get("assignments");
        } else switch (action) {
            case "CREATE" -> { var created=service.createDraft(account,(DraftScheduleRequest)payload); resource=created.id(); response=created; }
            case "UPDATE" -> {
                resource=scheduleId;
                var request=(DraftScheduleRequest)payload;
                validateDraftUpdate(account,resource,request);
                schedules.updateDraft(resource,request.departmentId(),request.periodStart(),request.periodEnd());
                response=schedules.findSchedule(resource);
            }
            case "CANCEL" -> {
                resource=scheduleId; requireReason(reason);
                ensureNoDependencies(resource,null);
                schedules.cancelDraft(resource,account.accountId(),reason);
                response=schedules.findSchedule(resource);
            }
            case "ADD" -> { resource=scheduleId; response=service.addAssignment(account,resource,(WorkAssignmentCreateRequest)payload); }
            case "EDIT" -> {
                resource=scheduleId; requireReason(reason); ensureNoDependencies(resource,assignmentId);
                response=service.updateAssignment(account,resource,assignmentId,(WorkAssignmentCreateRequest)payload,reason);
            }
            case "REMOVE" -> {
                resource=scheduleId; requireReason(reason); ensureNoDependencies(resource,assignmentId);
                response=service.removeAssignment(account,resource,assignmentId,reason);
            }
            case "BATCH" -> {
                resource=scheduleId;
                var request=(AssignmentChangeRequest)payload;
                var refs=new HashSet<String>(); var ids=new HashSet<Long>(); int slots=0;
                for (var op:request.operations()) {
                    if (!refs.add(op.clientRef()) || (op.assignmentId()!=null && !ids.add(op.assignmentId())))
                        throw bad("DUPLICATE_CHANGE","Batch có clientRef hoặc assignmentId trùng. Mỗi phân công chỉ được đổi một lần.");
                    if (!"REMOVE".equals(op.operation())) { if (op.assignment()==null) throw bad("INVALID_CHANGE","Thiếu assignment tại "+op.clientRef()+". Bổ sung dữ liệu phân công."); slots+=slotCount(op.assignment()); }
                    if ("ADD".equals(op.operation()) ? op.assignmentId()!=null : op.assignmentId()==null)
                        throw bad("INVALID_CHANGE","Sai assignmentId tại "+op.clientRef()+". ADD không nhận ID, UPDATE/REMOVE bắt buộc ID.");
                }
                if (slots>124) throw bad("INVALID_WORK_SLOTS","Batch vượt124 ô. Chia thành batch nhỏ hơn.");
                // Release all edited rows first, so swaps do not conflict with their original positions.
                for (var op:request.operations()) if (!"ADD".equals(op.operation())) {
                    requireReason(op.reason()); ensureNoDependencies(resource,op.assignmentId());
                    if (schedules.cancelAssignment(resource,op.assignmentId(),account.accountId(),op.reason())!=1)
                        throw bad("ASSIGNMENT_NOT_FOUND","Không tìm thấy phân công ACTIVE #"+op.assignmentId()+" tại "+op.clientRef()+". Tải lại đợt.");
                }
                var mapping=new ArrayList<Map<String,Object>>();
                for (int index=0;index<request.operations().size();index++) {
                    var op=request.operations().get(index);
                    try {
                        if ("ADD".equals(op.operation())) {
                            var oldIds=new HashSet<>(schedules.listAssignments(resource).stream().map(WorkAssignmentResponse::id).toList());
                            var added=service.addAssignment(account,resource,op.assignment()).stream().map(WorkAssignmentResponse::id).filter(id->!oldIds.contains(id)).toList();
                            mapping.add(Map.of("clientRef",op.clientRef(),"assignmentIds",added));
                        } else {
                            if ("UPDATE".equals(op.operation())) service.writeReleasedAssignment(account,resource,op.assignmentId(),op.assignment());
                            mapping.add(Map.of("clientRef",op.clientRef(),"assignmentIds",List.of(op.assignmentId())));
                        }
                    } catch(ApiException failure) {
                        var details=new LinkedHashMap<String,Object>(failure.getDetails());
                        details.put("clientRef",op.clientRef()); details.put("operationIndex",index);
                        throw new ApiException(failure.getStatus(),failure.getCode(),failure.getMessage(),details);
                    }
                }
                response=Map.of("assignments",schedules.listAssignments(resource),"mapping",mapping);
            }
            case "PUBLISH" -> { resource=scheduleId; response=service.publish(account,resource); }
            default -> throw bad("INVALID_COMMAND","Lệnh phân lịch không được hỗ trợ.");
        }
        if (List.of("ADD","EDIT","REMOVE","BATCH").contains(action))
            schedules.touchSchedule(resource);
        WorkScheduleResponse after=schedules.findSchedule(resource);
        if ("BATCH".equals(action)) response=Map.of("schedule",after,"assignments",schedules.listAssignments(resource),"mapping",((Map<?,?>)response).get("mapping"));
        var audit=new LinkedHashMap<String,Object>();
        audit.put("before",before); audit.put("beforeAssignments",beforeAssignments);
        audit.put("after",after); audit.put("afterAssignments",schedules.listAssignments(resource));
        audit.put("request",payload); audit.put("reason",reason); audit.put("response",response); audit.put("version",after.version()); audit.put("confirmNonFuture",confirmed); audit.put("warnings",warnings);
        schedules.saveCommand(account.accountId(),type,key,hash,resource,correlation,reason,json.writeValueAsString(audit));
        return new Result(response,after.version(),false);
    }

    private Map<String,Object> adjustPublished(CurrentAccountResponse actor,long schedule,String action,Long assignmentId,
                                                Object payload,String reason,List<WorkAssignmentResponse> before) {
        List<AssignmentChangeRequest.Operation> operations;
        if("BATCH".equals(action)) operations=((AssignmentChangeRequest)payload).operations();
        else operations=List.of(new AssignmentChangeRequest.Operation(
                "EDIT".equals(action)?"UPDATE":action,"single",assignmentId,
                payload instanceof WorkAssignmentCreateRequest request?request:null,reason));
        var references=new HashSet<String>();
        var touched=new HashSet<Long>();
        int count=0;
        for(var op:operations) {
            requireReason(op.reason());
            if(!references.add(op.clientRef()) || (op.assignmentId()!=null && !touched.add(op.assignmentId())))
                throw bad("DUPLICATE_CHANGE","Mỗi phân công và clientRef chỉ được đổi một lần trong batch. Tách thao tác trùng.");
            if("ADD".equals(op.operation()) ? op.assignmentId()!=null : op.assignmentId()==null)
                throw bad("INVALID_CHANGE","ADD không nhận ID cũ; UPDATE/REMOVE cần assignmentId. Kiểm tra "+op.clientRef());
            if(!"REMOVE".equals(op.operation())) {
                if(op.assignment()==null) throw bad("INVALID_CHANGE","Thiếu phân công mới tại "+op.clientRef()+". Bổ sung nhân viên/phòng/ngày/ca.");
                int slots=slotCount(op.assignment()); count+=slots;
                if("UPDATE".equals(op.operation()) && slots!=1)
                    throw bad("INVALID_WORK_SLOTS","Thay một phân công chỉ nhận một ô. Dùng nhiều operation cho nhiều ô.");
            }
            if(!"ADD".equals(op.operation())) {
                if(before.stream().noneMatch(a -> a.id()==op.assignmentId()))
                    throw bad("ASSIGNMENT_NOT_FOUND","Phân công #"+op.assignmentId()+" không ACTIVE trong đợt #"+schedule+". Tải lại lịch.");
                ensureNoDependencies(schedule,op.assignmentId());
            }
        }
        if(count>124) throw bad("INVALID_WORK_SLOTS","Batch vượt124 ô. Chia thành yêu cầu nhỏ hơn.");
        // Release all predecessors before inserting successors: an atomic swap must not conflict with itself.
        for(var op:operations) if(!"ADD".equals(op.operation())) {
            if(schedules.cancelAssignment(schedule,op.assignmentId(),actor.accountId(),op.reason())!=1)
                throw conflict("SCHEDULE_CHANGED","Phân công đã đổi. Tải lại trước khi điều chỉnh.");
        }
        var changed=new HashSet<Long>();
        var mapping=new ArrayList<Map<String,Object>>();
        for(int index=0;index<operations.size();index++) {
            var op=operations.get(index);
            try {
                List<Long> added=List.of();
                if(!"REMOVE".equals(op.operation())) {
                    var oldIds=schedules.listAssignments(schedule).stream().map(WorkAssignmentResponse::id).collect(java.util.stream.Collectors.toSet());
                    added=service.addPublishedAssignment(actor,schedule,op.assignment()).stream().map(WorkAssignmentResponse::id).filter(id -> !oldIds.contains(id)).toList();
                    changed.addAll(added);
                    if("UPDATE".equals(op.operation())) schedules.linkReplacement(added.getFirst(),op.assignmentId());
                }
                var item=new LinkedHashMap<String,Object>();
                item.put("clientRef",op.clientRef()); item.put("assignmentId",op.assignmentId()); item.put("assignmentIds",added);
                mapping.add(item);
            } catch(ApiException failure) {
                var details=new LinkedHashMap<String,Object>(failure.getDetails());
                details.put("operationIndex",index); details.put("clientRef",op.clientRef());
                throw new ApiException(failure.getStatus(),failure.getCode(),failure.getMessage(),details);
            }
        }
        service.validatePublishedAssignments(actor,schedule,changed);
        return Map.of("assignments",schedules.listAssignments(schedule),"mapping",mapping);
    }

    private void validateDraftUpdate(CurrentAccountResponse account,long id,DraftScheduleRequest request) {
        if (request.periodStart().getYear()<1 || request.periodEnd().isAfter(LocalDate.of(9999,12,30))) throw bad("INVALID_PERIOD","Ngày đợt nằm ngoài khoảng SQL Server hỗ trợ. Chọn ngày trong0001-01-01 đến9999-12-30.");
        if (request.periodEnd().isBefore(request.periodStart())) throw bad("INVALID_PERIOD","Ngày kết thúc trước ngày bắt đầu. Chọn lại khoảng đợt.");
        if (!schedules.currentHeadOf(account.staffId(),request.departmentId()) || !schedules.schedulableDepartment(request.departmentId())
                || !schedules.headCoversPeriod(account.staffId(),request.departmentId(),request.periodStart(),request.periodEnd()))
            throw new ApiException(HttpStatus.FORBIDDEN,"HEAD_TERM_OUTSIDE_PERIOD","Không đủ phạm vi khoa/nhiệm kỳ phủ khoảng "+request.periodStart()+" đến "+request.periodEnd()+". Chọn khoa/ngày phù hợp hoặc nhờ admin kiểm nhiệm kỳ.");
        long current=schedules.lockSchedule(id).departmentId();
        if (current!=request.departmentId() && schedules.historicalAssignmentCount(id)>0)
            throw conflict("SCHEDULE_DEPARTMENT_FIXED","Đợt đã từng có phân công, kể cả đã bỏ. Tạo đợt mới để đổi khoa và giữ lịch sử.");
        var outside=schedules.outsideAssignments(id,request.periodStart(),request.periodEnd());
        if (!outside.isEmpty()) throw new ApiException(HttpStatus.CONFLICT,"DATE_OUTSIDE_SCHEDULE","Khoảng mới không chứa mọi phân công ACTIVE. Mở rộng khoảng hoặc sửa phân công trước.",Map.of("conflicts",outside));
    }

    private void ensureNoDependencies(long scheduleId,Long assignmentId) {
        var rows=schedules.dependentAssignments(scheduleId,assignmentId);
        if (!rows.isEmpty()) throw new ApiException(HttpStatus.CONFLICT,"ASSIGNMENT_HAS_DEPENDENCIES","Phân công #"+rows.getFirst().get("assignmentId")+" thuộc đợt #"+scheduleId+" đã có "+rows.getFirst().get("dependencyType")+" tại phòng #"+rows.getFirst().get("roomId")+" (UTC "+rows.getFirst().get("startsAt")+" đến "+rows.getFirst().get("endsAt")+"). Giữ nguyên phân công; chỉ thêm người/ca khác không xung đột. Không chuyển bệnh nhân/queue để né chặn.",Map.of("conflicts",rows,"suggestedActions",List.of("Giữ nguyên phân công", "Kiểm tra dữ liệu nghiệp vụ liên quan")));
    }

    private List<Map<String,Object>> warnings(String action,Object payload,Long assignmentId,WorkScheduleResponse before,List<WorkAssignmentResponse> rows) {
        LocalDateTime now=schedules.now();
        var result=new ArrayList<Map<String,Object>>();
        if (payload instanceof DraftScheduleRequest draft && draft.periodStart().isBefore(now.plusHours(7).toLocalDate()))
            result.add(Map.of("code","ASSIGNMENT_IN_PAST","periodStart",draft.periodStart().toString(),"message","Đợt chứa ngày quá khứ; xác nhận vẫn thực hiện."));
        if (payload instanceof WorkAssignmentCreateRequest request) warnRequest(request,now,result);
        if (payload instanceof AssignmentChangeRequest batch) for (var op:batch.operations()) if (op.assignment()!=null) warnRequest(op.assignment(),now,result);
        var touched=new HashSet<Long>();
        if (assignmentId!=null) touched.add(assignmentId);
        if (payload instanceof AssignmentChangeRequest batch) for(var op:batch.operations()) if(op.assignmentId()!=null) touched.add(op.assignmentId());
        for(var row:rows) if (List.of("PUBLISH","CANCEL").contains(action) || touched.contains(row.id())) {
            LocalDateTime start=LocalDateTime.parse(row.startsAt().replace("Z",""));
            if (!start.isAfter(now)) result.add(Map.of("code",LocalDateTime.parse(row.endsAt().replace("Z","")).isAfter(now)?"ASSIGNMENT_IN_PROGRESS":"ASSIGNMENT_ENDED","assignmentId",row.id(),"startsAt",row.startsAt(),"endsAt",row.endsAt()));
        }
        if (List.of("CANCEL","UPDATE").contains(action) && before!=null && LocalDate.parse(before.periodStart()).isBefore(now.plusHours(7).toLocalDate()))
            result.add(Map.of("code","ASSIGNMENT_IN_PAST","periodStart",before.periodStart()));
        return result;
    }

    private void warnRequest(WorkAssignmentCreateRequest request,LocalDateTime now,List<Map<String,Object>> output) {
        var dates=request.workDates()!=null ? request.workDates() : request.workDate()!=null ? List.of(request.workDate()) : List.<LocalDate>of();
        var shifts=request.shiftIds()!=null ? request.shiftIds() : request.shiftId()!=null ? List.of(request.shiftId()) : List.<Long>of();
        if (request.workSlots()!=null) for(var slot:request.workSlots()) warnSlot(slot.workDate(),slot.shiftId(),now,output);
        else for(var date:dates) for(var shift:shifts) warnSlot(date,shift,now,output);
    }

    private void warnSlot(LocalDate date,Long shift,LocalDateTime now,List<Map<String,Object>> output) {
        var times=schedules.shiftTimes(shift);
        if (times.isEmpty()) return;
        var start=date.atTime(times.getFirst().getFirst()).minusHours(7); var end=date.atTime(times.getFirst().get(1)).minusHours(7);
        if (!start.isAfter(now)) output.add(Map.of("code",end.isAfter(now)?"ASSIGNMENT_IN_PROGRESS":"ASSIGNMENT_ENDED","workDate",date.toString(),"shiftId",shift,"startsAt",start+"Z","endsAt",end+"Z"));
    }

    private int slotCount(WorkAssignmentCreateRequest request) {
        return request.workSlots()!=null ? request.workSlots().size() : (request.workDates()!=null?request.workDates().size():1)*(request.shiftIds()!=null?request.shiftIds().size():1);
    }

    private void requireVersion(WorkScheduleResponse schedule,String value) {
        if (value==null) throw new ApiException(HttpStatus.PRECONDITION_REQUIRED,"SCHEDULE_VERSION_REQUIRED","Thiếu If-Match. Tải đợt và gửi version đã xem trong dấu ngoặc kép.");
        try { if(value.length()<2 || !value.startsWith("\"") || !value.endsWith("\"") || Base64.getDecoder().decode(value.substring(1,value.length()-1)).length!=8) throw new IllegalArgumentException(); }
        catch (IllegalArgumentException ex) { throw bad("INVALID_VERSION","If-Match phải là version8 byte base64 có dấu ngoặc kép. Tải lại đợt."); }
        if(!value.equals("\""+schedule.version()+"\"")) throw new ApiException(HttpStatus.CONFLICT,"SCHEDULE_CHANGED","Đợt #"+schedule.id()+" đã thay đổi. Tải lại và đối chiếu trước khi lưu.",Map.of("scheduleId",schedule.id(),"currentVersion",schedule.version()));
    }

    private void requireReason(String reason) { if(reason==null || reason.isBlank() || reason.length()>1000) throw bad("CHANGE_REASON_REQUIRED","Nhập lý do thay đổi từ1 đến1000 ký tự để giữ dấu vết lịch sử."); }
    private String hash(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch(java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
    private ApiException bad(String code,String message) { return new ApiException(HttpStatus.BAD_REQUEST,code,message); }
    private ApiException conflict(String code,String message) { return new ApiException(HttpStatus.CONFLICT,code,message); }
}
