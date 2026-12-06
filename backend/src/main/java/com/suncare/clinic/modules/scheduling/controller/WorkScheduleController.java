package com.suncare.clinic.modules.scheduling.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.scheduling.dto.*;
import com.suncare.clinic.modules.scheduling.service.ScheduleMutationService;
import com.suncare.clinic.modules.scheduling.service.WorkScheduleService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/head/schedules")
public class WorkScheduleController {
    private final WorkScheduleService service;
    private final ScheduleMutationService commands;

    public WorkScheduleController(WorkScheduleService service,ScheduleMutationService commands) {
        this.service=service; this.commands=commands;
    }

    @GetMapping
    public Object list(@AuthenticationPrincipal CurrentAccountResponse account,
            @RequestParam(required=false) Long departmentId,@RequestParam(required=false) String status,
            @RequestParam(required=false) java.time.LocalDate periodFrom,@RequestParam(required=false) java.time.LocalDate periodTo,
            @RequestParam(required=false) Integer page,@RequestParam(required=false) Integer size) {
        if (departmentId==null && status==null && periodFrom==null && periodTo==null && page==null && size==null)
            return service.list(account);
        return service.page(account,departmentId,status,periodFrom,periodTo,page==null?0:page,size==null?20:size);
    }

    @GetMapping("/{scheduleId}")
    public ResponseEntity<WorkScheduleResponse> get(@AuthenticationPrincipal CurrentAccountResponse account,@PathVariable long scheduleId) {
        var result=service.get(account,scheduleId);
        return ResponseEntity.ok().eTag(result.version()).cacheControl(org.springframework.http.CacheControl.noStore()).body(result);
    }

    @GetMapping("/page")
    public java.util.Map<String,Object> page(@AuthenticationPrincipal CurrentAccountResponse account,
            @RequestParam(required=false) Long departmentId,@RequestParam(required=false) String status,
            @RequestParam(required=false) java.time.LocalDate from,@RequestParam(required=false) java.time.LocalDate to,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return service.page(account,departmentId,status,from,to,page,size);
    }

    @GetMapping("/{scheduleId}/availability")
    public List<java.util.Map<String,Object>> availability(@AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long scheduleId,@RequestParam java.time.LocalDate from,@RequestParam java.time.LocalDate to) {
        return service.availability(account,scheduleId,from,to);
    }

    @GetMapping("/{scheduleId}/constraints")
    public java.util.Map<String,Object> constraints(@AuthenticationPrincipal CurrentAccountResponse account,@PathVariable long scheduleId) {
        return service.constraints(account,scheduleId);
    }

    @PostMapping("/{scheduleId}/validate")
    public java.util.Map<String,Object> preview(@AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long scheduleId,@RequestHeader(value="If-Match",required=false) String version) {
        return service.previewPublication(account,scheduleId,version);
    }

    @GetMapping("/options")
    public ScheduleOptionsResponse options(@AuthenticationPrincipal CurrentAccountResponse account,@RequestParam(required=false) Long departmentId,@RequestParam(required=false) java.time.LocalDate periodStart,@RequestParam(required=false) java.time.LocalDate periodEnd) {
        return service.options(account,departmentId,periodStart,periodEnd);
    }

    @GetMapping("/{scheduleId}/assignments")
    public List<WorkAssignmentResponse> assignments(@AuthenticationPrincipal CurrentAccountResponse account,@PathVariable long scheduleId,@RequestParam(defaultValue="false") boolean includeCancelled) {
        return service.assignments(account,scheduleId,includeCancelled);
    }

    @PostMapping
    public ResponseEntity<Object> create(@AuthenticationPrincipal CurrentAccountResponse account,@Valid @RequestBody DraftScheduleRequest request,
                                         @RequestHeader(value="Idempotency-Key",required=false) String key) {
        return response(commands.execute(account,null,"CREATE",null,request,null,key,null,Boolean.TRUE.equals(request.confirmNonFuture())),HttpStatus.CREATED);
    }

    @PutMapping("/{scheduleId}")
    public ResponseEntity<Object> update(@AuthenticationPrincipal CurrentAccountResponse account,@PathVariable long scheduleId,@Valid @RequestBody DraftScheduleRequest request,
                                         @RequestHeader(value="If-Match",required=false) String version,@RequestHeader(value="Idempotency-Key",required=false) String key) {
        return response(commands.execute(account,scheduleId,"UPDATE",null,request,version,key,null,Boolean.TRUE.equals(request.confirmNonFuture())),HttpStatus.OK);
    }

    @DeleteMapping("/{scheduleId}")
    public ResponseEntity<Object> cancel(@AuthenticationPrincipal CurrentAccountResponse account,@PathVariable long scheduleId,
                                         @RequestHeader(value="If-Match",required=false) String version,@RequestHeader(value="Idempotency-Key",required=false) String key,
                                         @RequestParam(required=false) String cancelReason,@RequestParam(defaultValue="false") boolean confirmNonFuture) {
        return response(commands.execute(account,scheduleId,"CANCEL",null,null,version,key,cancelReason,confirmNonFuture),HttpStatus.OK);
    }

    @PostMapping("/{scheduleId}/assignments")
    public ResponseEntity<Object> add(@AuthenticationPrincipal CurrentAccountResponse account,@PathVariable long scheduleId,@Valid @RequestBody WorkAssignmentCreateRequest request,
                                      @RequestHeader(value="If-Match",required=false) String version,@RequestHeader(value="Idempotency-Key",required=false) String key) {
        return response(commands.execute(account,scheduleId,"ADD",null,request,version,key,request.reason(),Boolean.TRUE.equals(request.confirmNonFuture())),HttpStatus.CREATED);
    }

    @PutMapping("/{scheduleId}/assignments/{assignmentId}")
    public ResponseEntity<Object> edit(@AuthenticationPrincipal CurrentAccountResponse account,@PathVariable long scheduleId,@PathVariable long assignmentId,
                                       @Valid @RequestBody ScheduleMutationService.UpdateAssignment request,
                                       @RequestHeader(value="If-Match",required=false) String version,@RequestHeader(value="Idempotency-Key",required=false) String key) {
        return response(commands.execute(account,scheduleId,"EDIT",assignmentId,request.assignment(),version,key,request.reason(),Boolean.TRUE.equals(request.confirmNonFuture())),HttpStatus.OK);
    }

    @DeleteMapping("/{scheduleId}/assignments/{assignmentId}")
    public ResponseEntity<Object> remove(@AuthenticationPrincipal CurrentAccountResponse account,@PathVariable long scheduleId,@PathVariable long assignmentId,
                                         @RequestHeader(value="If-Match",required=false) String version,@RequestHeader(value="Idempotency-Key",required=false) String key,
                                         @RequestParam(required=false) String reason,@RequestParam(defaultValue="false") boolean confirmNonFuture) {
        return response(commands.execute(account,scheduleId,"REMOVE",assignmentId,null,version,key,reason,confirmNonFuture),HttpStatus.OK);
    }

    @PostMapping("/{scheduleId}/assignment-changes")
    public ResponseEntity<Object> changes(@AuthenticationPrincipal CurrentAccountResponse account,@PathVariable long scheduleId,@Valid @RequestBody AssignmentChangeRequest request,
                                          @RequestHeader(value="If-Match",required=false) String version,@RequestHeader(value="Idempotency-Key",required=false) String key) {
        return response(commands.execute(account,scheduleId,"BATCH",null,request,version,key,null,Boolean.TRUE.equals(request.confirmNonFuture())),HttpStatus.OK);
    }

    @PostMapping("/{scheduleId}/publish")
    public ResponseEntity<Object> publish(@AuthenticationPrincipal CurrentAccountResponse account,@PathVariable long scheduleId,
                                          @RequestBody(required=false) ScheduleMutationService.Confirmation request,
                                          @RequestHeader(value="If-Match",required=false) String version,@RequestHeader(value="Idempotency-Key",required=false) String key) {
        return response(commands.execute(account,scheduleId,"PUBLISH",null,request,version,key,null,request!=null && Boolean.TRUE.equals(request.confirmNonFuture())),HttpStatus.OK);
    }

    private ResponseEntity<Object> response(ScheduleMutationService.Result result,HttpStatus status) {
        return ResponseEntity.status(status).eTag(result.version()).header("Idempotency-Replayed",Boolean.toString(result.replayed()))
                .cacheControl(org.springframework.http.CacheControl.noStore()).body(result.body());
    }
}
