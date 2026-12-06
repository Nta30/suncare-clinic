package com.suncare.clinic.modules.scheduling.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.scheduling.dto.DraftScheduleRequest;
import com.suncare.clinic.modules.scheduling.dto.ScheduleOptionsResponse;
import com.suncare.clinic.modules.scheduling.dto.WorkAssignmentCreateRequest;
import com.suncare.clinic.modules.scheduling.dto.WorkAssignmentResponse;
import com.suncare.clinic.modules.scheduling.dto.WorkScheduleResponse;
import com.suncare.clinic.modules.scheduling.repository.WorkScheduleRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class WorkScheduleService {
    private static final DateTimeFormatter DATE_TIME_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private final WorkScheduleRepository repository;

    private record AssignmentSlot(LocalDate workDate, Long shiftId) { }

    public WorkScheduleService(WorkScheduleRepository repository) {
        this.repository = repository;
    }

    public List<WorkScheduleResponse> list(CurrentAccountResponse account) {
        requireSchedulePermission(account);
        return repository.listForHead(account.staffId());
    }

    public Map<String, Object> page(CurrentAccountResponse account, Long department, String status,
                                     LocalDate from, LocalDate to, int page, int size) {
        requireSchedulePermission(account);
        if (page<0 || page>100000 || size<1 || size>50 || (from!=null && to!=null && to.isBefore(from))
                || (from!=null && (from.getYear()<1 || from.isAfter(LocalDate.of(9999,12,30))))
                || (to!=null && (to.getYear()<1 || to.isAfter(LocalDate.of(9999,12,30))))
                || (status!=null && !List.of("DRAFT","PUBLISHED","CANCELLED").contains(status)))
            throw bad("INVALID_FILTER", "Bộ lọc không hợp lệ: page từ0, size1–50, trạng thái DRAFT/PUBLISHED/CANCELLED, ngày kết thúc không trước ngày bắt đầu.");
        if (department!=null && !repository.currentHeadOf(account.staffId(),department))
            throw forbidden("DEPARTMENT_SCOPE", "Bạn không phụ trách khoa đã lọc. Chọn khoa thuộc nhiệm kỳ hiện tại.");
        return repository.pageForHead(account.staffId(),department,status,from,to,page,size);
    }

    public List<Map<String, Object>> availability(CurrentAccountResponse account,long schedule,LocalDate from,LocalDate to) {
        var current=get(account,schedule);
        if (from.getYear()<1 || to.isAfter(LocalDate.of(9999,12,30)) || to.isBefore(from)
                || java.time.temporal.ChronoUnit.DAYS.between(from,to)>61)
            throw bad("INVALID_PERIOD", "Khoảng tra cứu sức chứa phải từ1 đến62 ngày. Chọn lại khoảng ngày.");
        return repository.availability(schedule,current.departmentId(),from,to);
    }

    public Map<String,Object> constraints(CurrentAccountResponse account,long id) {
        var current=get(account,id);
        boolean authority=repository.headCoversPeriod(account.staffId(),current.departmentId(),
                LocalDate.parse(current.periodStart()),LocalDate.parse(current.periodEnd()));
        return Map.of("canEditPeriod",authority && "DRAFT".equals(current.status()),
                "canEditAssignments",authority && List.of("DRAFT","PUBLISHED").contains(current.status()),
                "dependencies",repository.dependentAssignments(id,null));
    }

    public ScheduleOptionsResponse options(CurrentAccountResponse account, Long departmentId,LocalDate periodStart,LocalDate periodEnd) {
        requireSchedulePermission(account);
        List<ScheduleOptionsResponse.DepartmentOption> departments = repository.headDepartments(account.staffId());
        if (departmentId == null) {
            return new ScheduleOptionsResponse(departments, List.of(), List.of(), List.of(), repository.activeShiftOptions());
        }
        if (!repository.currentHeadOf(account.staffId(), departmentId) || !repository.schedulableDepartment(departmentId)) {
            throw forbidden("DEPARTMENT_SCOPE", "Bạn chỉ có thể xem dữ liệu trong khoa đang phụ trách.");
        }
        LocalDate from=periodStart==null?repository.now().plusHours(7).toLocalDate():periodStart;
        LocalDate to=periodEnd==null?from:periodEnd;
        if (to.isBefore(from) || from.getYear()<1 || to.isAfter(LocalDate.of(9999,12,30))) throw bad("INVALID_PERIOD","Khoảng options không hợp lệ. Chọn lại ngày bắt đầu/kết thúc.");
        return new ScheduleOptionsResponse(departments, repository.staffOptions(departmentId,from,to),
                repository.roomOptions(departmentId), repository.specialtyOptions(departmentId), repository.activeShiftOptions());
    }

    @Transactional
    public WorkScheduleResponse createDraft(CurrentAccountResponse account, DraftScheduleRequest request) {
        requireSchedulePermission(account);
        repository.lockMutation();
        if (request.periodStart().getYear()<1 || request.periodEnd().isAfter(LocalDate.of(9999,12,30))) throw bad("INVALID_PERIOD","Ngày đợt nằm ngoài khoảng SQL Server hỗ trợ (0001-01-01 đến9999-12-30). Chọn lại ngày.");
        if (request.periodEnd().isBefore(request.periodStart())) {
            throw bad("INVALID_PERIOD", "Ngày kết thúc phải từ ngày bắt đầu trở đi.");
        }
        if (!repository.schedulableDepartment(request.departmentId())
                || !repository.currentHeadOf(account.staffId(), request.departmentId())) {
            throw forbidden("DEPARTMENT_SCOPE", "Bạn chưa có nhiệm kỳ trưởng khoa đang hiệu lực tại khoa đã chọn. Hãy nhờ quản trị viên kiểm tra phân công khoa và thời hạn nhiệm kỳ.");
        }
        if (!repository.headCoversPeriod(account.staffId(), request.departmentId(), request.periodStart(), request.periodEnd())) {
            throw forbidden("HEAD_TERM_OUTSIDE_PERIOD", periodScopeMessage(account.staffId(), request.departmentId(), request.periodStart(), request.periodEnd()));
        }
        long id = repository.insertSchedule(request.departmentId(), request.periodStart(), request.periodEnd());
        repository.audit(account.accountId(), "WORK_SCHEDULE_DRAFT_CREATED", "WorkSchedule", id,
                "department_id=" + request.departmentId() + ", period=" + request.periodStart() + ".." + request.periodEnd());
        return repository.findSchedule(id);
    }

    public List<WorkAssignmentResponse> assignments(CurrentAccountResponse account, long scheduleId) {
        requireSchedulePermission(account);
        ensureScheduleAccess(account, scheduleId);
        return repository.listAssignments(scheduleId);
    }

    public List<WorkAssignmentResponse> assignments(CurrentAccountResponse account,long scheduleId,boolean includeCancelled) {
        get(account,scheduleId);
        return repository.listAssignments(scheduleId,includeCancelled);
    }

    @Transactional
    public List<WorkAssignmentResponse> addAssignment(CurrentAccountResponse account, long scheduleId,
                                                      WorkAssignmentCreateRequest request) {
        return writeAssignments(account,scheduleId,request,null,false);
    }

    private List<WorkAssignmentResponse> writeAssignments(CurrentAccountResponse account,long scheduleId,WorkAssignmentCreateRequest request,Long updatingId,boolean published) {
        requireSchedulePermission(account);
        repository.lockMutation();
        WorkScheduleRepository.ScheduleIdentity schedule = lockEditableSchedule(account, scheduleId, published);
        String mode = request.mode() == null ? "ONSITE" : request.mode();
        boolean lab = "LAB".equals(repository.departmentType(schedule.departmentId()));
        if (!(lab ? "LAB".equals(mode) : "ONSITE".equals(mode))) {
            throw bad("INVALID_ASSIGNMENT_MODE", "Khoa CLS chỉ nhận phân công LAB; khoa khám nhận ONSITE.");
        }
        if (lab && (request.specialtyId()!=null || request.capacity()!=null))
            throw bad("INVALID_LAB_ASSIGNMENT", "Phân công LAB không nhận chuyên khoa hoặc sức chứa.");
        List<AssignmentSlot> selectedSlots = resolveWorkSlots(request);
        if (updatingId!=null && selectedSlots.size()!=1) throw bad("INVALID_WORK_SLOTS","Sửa một phân công chỉ nhận đúng một ô ngày/ca. Dùng batch để sửa nhiều phân công.");
        List<LocalDate> workDates = selectedSlots.stream().map(AssignmentSlot::workDate).distinct().toList();
        List<Long> shiftIds = selectedSlots.stream().map(AssignmentSlot::shiftId).distinct().toList();
        if (request.startTime() != null || request.endTime() != null) {
            throw bad("INVALID_ASSIGNMENT", "Thời gian phân công phải lấy từ ca do quản trị viên cấu hình.");
        }
        if ("ONSITE".equals(mode) && (request.capacity() == null || request.capacity() < 1)) {
            throw bad("INVALID_ASSIGNMENT", "capacity="+request.capacity()+" không hợp lệ. Nhập số bệnh nhân/ca là số nguyên lớn hơn0, không dùng X nhân viên/phòng.");
        }

        WorkScheduleRepository.StaffIdentity staff = repository.staff(request.staffId());
        if (staff == null || !staff.active()) {
            throw bad("STAFF_OUTSIDE_DEPARTMENT", "Nhân viên #"+request.staffId()+" không tồn tại hoặc đã ngừng hoạt động. Chọn nhân viên đang hoạt động trong khoa.");
        }
        for (LocalDate date : workDates) {
            if (date.isBefore(schedule.periodStart()) || date.isAfter(schedule.periodEnd())) {
                throw bad("DATE_OUTSIDE_SCHEDULE", "Ngày "+date+" ngoài đợt "+schedule.periodStart()+"–"+schedule.periodEnd()+". Chọn ngày trong đợt hoặc sửa khoảng nháp.");
            }
            if (!repository.hasDepartmentMembership(staff.id(), schedule.departmentId(), date)) {
                throw bad("STAFF_OUTSIDE_DEPARTMENT", "Nhân viên "+staff.code()+" thiếu phân khoa #"+schedule.departmentId()+" phủ trọn ngày "+date+". Chọn ngày khác hoặc nhờ admin bổ sung phân khoa.");
            }
        }
        if (!repository.hasRole(staff.id(), lab ? "LAB_STAFF" : "DOCTOR")) {
            throw bad("INVALID_STAFF_ROLE", "Nhân viên "+staff.code()+" thiếu role hoạt động "+(lab?"LAB_STAFF":"DOCTOR")+" hoặc account bị khóa. Chọn người hợp lệ hoặc nhờ admin kiểm quyền.");
        }
        if (!lab && (request.specialtyId()==null || !repository.hasSpecialty(staff.id(), schedule.departmentId(), request.specialtyId()))) {
            throw bad("INVALID_SPECIALTY", "Chuyên khoa #"+request.specialtyId()+" chưa được gán hoạt động cho bác sĩ "+staff.code()+" hoặc chưa liên kết khoa #"+schedule.departmentId()+". Chọn chuyên khoa phù hợp hoặc nhờ admin kiểm liên kết.");
        }

        WorkScheduleRepository.RoomIdentity room = repository.lockRoom(request.roomId());
        String expectedRoomType = lab ? "LAB" : "CONSULTATION";
        if (room == null || !room.active() || room.departmentId() != schedule.departmentId()
                || !expectedRoomType.equals(room.type()) || ("LAB".equals(mode) && !repository.labRoomSupportsService(room.id()))) {
            throw bad("INVALID_ROOM", "Phòng #"+request.roomId()+" không đủ điều kiện: cần hoạt động, thuộc khoa #"+schedule.departmentId()+", loại "+expectedRoomType+(lab?" và có RoomService CLS hoạt động":"")+". Chọn phòng phù hợp hoặc nhờ admin kiểm danh mục.");
        }
        Map<Long, WorkScheduleRepository.ShiftIdentity> shifts = new LinkedHashMap<>();
        for (Long shiftId : shiftIds.stream().sorted().toList()) {
            WorkScheduleRepository.ShiftIdentity shift = repository.lockShift(shiftId);
            if (shift == null || !shift.active()) {
                throw bad("INVALID_SHIFT", "Ca #"+shiftId+" không tồn tại hoặc ngừng hoạt động. Chọn ca sáng/chiều đang hoạt động.");
            }
            if (!List.of("MORNING", "AFTERNOON").contains(shift.code())) {
                throw bad("INVALID_SHIFT", "Phân công chỉ dùng ca sáng hoặc ca chiều đã cấu hình.");
            }
            shifts.put(shiftId, shift);
        }

        for (AssignmentSlot selectedSlot : selectedSlots) {
            LocalDate date = selectedSlot.workDate();
            Long shiftId = selectedSlot.shiftId();
            WorkScheduleRepository.ShiftIdentity shift = shifts.get(shiftId);
            // Giờ ca nhập theo giờ Saigon; datetime2 lưu UTC.
            LocalDateTime startsAt = date.atTime(LocalTime.parse(shift.localStart())).minusHours(7);
            LocalDateTime endsAt = date.atTime(LocalTime.parse(shift.localEnd())).minusHours(7);
            if (repository.staffConflict(scheduleId, staff.id(), startsAt, endsAt)) {
                throw new ApiException(HttpStatus.CONFLICT,"STAFF_TIME_CONFLICT",
                        "Nhân viên "+staff.code()+" đã có lịch giao ca "+date+" "+shift.localStart()+"–"+shift.localEnd()+". Chọn nhân viên/ca khác hoặc sửa phân công đang vướng.",
                        Map.of("staffId",staff.id(),"resourceCode",staff.code(),"workDate",date.toString(),"conflicts",repository.conflictDetails(scheduleId,staff.id(),true,startsAt,endsAt),"suggestedActions",List.of("Chọn nhân viên hoặc ca khác","Điều chỉnh phân công đang vướng")));
            }

            long id = updatingId==null ? repository.insertAssignment(scheduleId, request, mode, shiftId,
                    "ONSITE".equals(mode) ? request.capacity() : null, date, startsAt, endsAt)
                    : repository.updateAssignment(updatingId,request,mode,shiftId,date,startsAt,endsAt);
            repository.audit(account.accountId(), updatingId==null ? "WORK_ASSIGNMENT_ADDED" : "WORK_ASSIGNMENT_UPDATED", "WorkAssignment", id,
                    "schedule_id=" + scheduleId + ", staff_id=" + staff.id() + ", mode=" + mode
                            + ", work_date=" + date + ", shift_id=" + shiftId);
        }
        return repository.listAssignments(scheduleId);
    }

    private List<AssignmentSlot> resolveWorkSlots(WorkAssignmentCreateRequest request) {
        List<AssignmentSlot> slots;
        if (request.workSlots() != null) {
            if (request.workDate() != null || request.workDates() != null
                    || request.shiftId() != null || request.shiftIds() != null) {
                throw bad("INVALID_WORK_SLOTS", "Chỉ gửi workSlots hoặc cặp trường ngày/ca cũ, không gửi cả hai.");
            }
            slots = request.workSlots().stream()
                    .map(slot -> new AssignmentSlot(slot.workDate(), slot.shiftId()))
                    .toList();
        } else {
            List<LocalDate> dates = resolveWorkDates(request);
            List<Long> shiftIds = resolveShiftIds(request);
            List<AssignmentSlot> expandedSlots = new ArrayList<>();
            for (LocalDate date : dates) {
                for (Long shiftId : shiftIds) expandedSlots.add(new AssignmentSlot(date, shiftId));
            }
            slots = expandedSlots;
        }

        if (slots.isEmpty() || slots.size() > 124 || new HashSet<>(slots).size() != slots.size()) {
            throw bad("INVALID_WORK_SLOTS", "Hãy chọn từ 1 đến 124 ô ngày/ca, không chọn trùng.");
        }
        return slots;
    }

    private List<LocalDate> resolveWorkDates(WorkAssignmentCreateRequest request) {
        if (request.workDate() != null && request.workDates() != null) {
            throw bad("INVALID_WORK_DATES", "Chỉ gửi workDate hoặc workDates, không gửi cả hai.");
        }
        List<LocalDate> dates = request.workDates() != null
                ? request.workDates()
                : request.workDate() != null ? List.of(request.workDate()) : List.of();
        if (dates.isEmpty() || dates.size() > 62 || new HashSet<>(dates).size() != dates.size()) {
            throw bad("INVALID_WORK_DATES", "Hãy chọn từ 1 đến 62 ngày không trùng nhau.");
        }
        return dates;
    }

    private List<Long> resolveShiftIds(WorkAssignmentCreateRequest request) {
        if (request.shiftId() != null && request.shiftIds() != null) {
            throw bad("INVALID_SHIFT", "Chỉ gửi shiftId hoặc shiftIds, không gửi cả hai.");
        }
        List<Long> shiftIds = request.shiftIds() != null
                ? request.shiftIds()
                : request.shiftId() != null ? List.of(request.shiftId()) : List.of();
        if (shiftIds.isEmpty() || shiftIds.size() > 2 || new HashSet<>(shiftIds).size() != shiftIds.size()) {
            throw bad("INVALID_SHIFT", "Chọn một hoặc hai ca đã cấu hình trong cùng một hình thức.");
        }
        return shiftIds;
    }

    @Transactional
    public WorkScheduleResponse publish(CurrentAccountResponse account, long scheduleId) {
        return validatePublication(account, scheduleId, true);
    }

    @Transactional
    public Map<String, Object> previewPublication(CurrentAccountResponse account, long scheduleId, String version) {
        requireSchedulePermission(account);
        if (version==null || version.isBlank())
            throw new ApiException(HttpStatus.PRECONDITION_REQUIRED,"IF_MATCH_REQUIRED","Thiếu If-Match. Tải đợt lịch để lấy version trước khi kiểm tra công bố.");
        try {
            if (version.length()<3 || !version.startsWith("\"") || !version.endsWith("\"")
                    || java.util.Base64.getDecoder().decode(version.substring(1,version.length()-1)).length!=8)
                throw new IllegalArgumentException();
        } catch (IllegalArgumentException invalid) {
            throw bad("INVALID_VERSION","If-Match phải là version8 byte base64 trong dấu ngoặc kép. Tải lại đợt lịch.");
        }
        var schedule = validatePublication(account, scheduleId, false);
        if (!("\"" + schedule.version() + "\"").equals(version))
            throw conflict("SCHEDULE_CHANGED", "Phiên bản đợt không khớp. Tải lại lịch rồi kiểm tra lại trước khi công bố.");
        var now = repository.now();
        var warnings = repository.listAssignments(scheduleId).stream()
                .filter(a -> !LocalDateTime.parse(a.startsAt().replace("Z", "")).isAfter(now))
                .map(a -> Map.of("assignmentId", a.id(), "workDate", a.workDate(), "startsAt", a.startsAt(), "endsAt", a.endsAt())).toList();
        return Map.of("valid", true, "version", schedule.version(), "warnings", warnings);
    }

    private WorkScheduleResponse validatePublication(CurrentAccountResponse account, long scheduleId, boolean write) {
        requireSchedulePermission(account);
        repository.lockMutation();
        WorkScheduleRepository.ScheduleIdentity schedule = repository.lockSchedule(scheduleId);
        if (schedule == null) throw missing("SCHEDULE_NOT_FOUND", "Không tìm thấy đợt lịch.");
        if (!repository.currentHeadOf(account.staffId(), schedule.departmentId())
                || !repository.schedulableDepartment(schedule.departmentId())) {
            throw forbidden("DEPARTMENT_SCOPE", "Chỉ trưởng khoa đang phụ trách mới được công bố lịch của khoa hiện tại.");
        }
        if (!repository.headCoversPeriod(account.staffId(), schedule.departmentId(), schedule.periodStart(), schedule.periodEnd())) {
            throw forbidden("HEAD_TERM_OUTSIDE_PERIOD", periodScopeMessage(account.staffId(), schedule.departmentId(), schedule.periodStart(), schedule.periodEnd()));
        }
        if ("PUBLISHED".equals(schedule.status())) return repository.findSchedule(scheduleId);
        if (!"DRAFT".equals(schedule.status())) {
            throw conflict("SCHEDULE_LOCKED", "Đợt lịch không còn ở trạng thái bản nháp.");
        }

        List<WorkScheduleRepository.AssignmentIdentity> assignments = repository.lockAssignments(scheduleId);
        if (assignments.isEmpty()) throw bad("SCHEDULE_EMPTY", "Cần có ít nhất một phân công trước khi công bố lịch.");
        repository.lockAssignmentResources(assignments);
        for (WorkScheduleRepository.AssignmentIdentity assignment : assignments) {
            validateAssignmentForPublish(schedule, assignment);

        }
        if (repository.scheduleHasOverlappingAssignments(scheduleId) || repository.overlapsPublishedSchedule(scheduleId)) {
            throw new ApiException(HttpStatus.CONFLICT,"SCHEDULE_TIME_CONFLICT",
                    "Đợt #"+scheduleId+" có phân công giao giờ của cùng nhân viên với các phân công được liệt kê. Sửa nhân viên/ca đang vướng rồi công bố lại.",
                    Map.of("scheduleId",scheduleId,"conflicts",repository.publicationConflicts(scheduleId),"suggestedActions",List.of("Sửa nhân viên/phòng/ca đang vướng","Tải lại lịch đã công bố")));
        }

        if (!write) return repository.findSchedule(scheduleId);
        if (repository.publishSchedule(scheduleId, account.accountId()) != 1) {
            throw conflict("SCHEDULE_CHANGED", "Đợt lịch đã thay đổi. Hãy tải lại trước khi công bố.");
        }
        repository.audit(account.accountId(), "WORK_SCHEDULE_PUBLISHED", "WorkSchedule", scheduleId,
                "assignment_count=" + assignments.size());
        return repository.findSchedule(scheduleId);
    }

    private void validateAssignmentForPublish(WorkScheduleRepository.ScheduleIdentity schedule,
                                              WorkScheduleRepository.AssignmentIdentity assignment) {
        String mode = assignment.mode();
        boolean lab = "LAB".equals(repository.departmentType(schedule.departmentId()));
        if (!(lab ? "LAB".equals(mode) : "ONSITE".equals(mode))
                || assignment.workDate().isBefore(schedule.periodStart())
                || assignment.workDate().isAfter(schedule.periodEnd())) {
            throw conflict("INVALID_ASSIGNMENT", "Phân công #"+assignment.id()+" ngày "+assignment.workDate()+"/mode "+mode+" không khớp đợt "+schedule.periodStart()+"–"+schedule.periodEnd()+" hoặc loại khoa. Sửa phân công trước công bố.");
        }

        WorkScheduleRepository.StaffIdentity staff = repository.staff(assignment.staffId());
        if (staff == null || !staff.active()
                || !repository.hasDepartmentMembership(staff.id(), schedule.departmentId(), assignment.workDate())
                || !repository.hasRole(staff.id(), lab ? "LAB_STAFF" : "DOCTOR")) {
            throw conflict("INVALID_STAFF", "Phân công #"+assignment.id()+", nhân viên #"+assignment.staffId()+" không còn đủ hoạt động/role/phân khoa ngày "+assignment.workDate()+". Nhờ admin kiểm quyền/phân khoa hoặc chọn nhân viên khác.");
        }
        if (!lab && (assignment.specialtyId() == null
                || !repository.hasSpecialty(staff.id(), schedule.departmentId(), assignment.specialtyId()))) {
            throw conflict("INVALID_SPECIALTY", "Phân công #"+assignment.id()+", chuyên khoa #"+assignment.specialtyId()+" không còn liên kết hợp lệ với bác sĩ/khoa. Chọn chuyên khoa đúng hoặc sửa danh mục.");
        }

        WorkScheduleRepository.RoomIdentity room = assignment.roomId() == null
                ? null : repository.lockRoom(assignment.roomId());
        String expectedRoomType = lab ? "LAB" : "CONSULTATION";
        if (room == null || !room.active() || room.departmentId() != schedule.departmentId()
                || !expectedRoomType.equals(room.type()) || ("LAB".equals(mode) && !repository.labRoomSupportsService(room.id()))) {
            throw conflict("INVALID_ROOM", "Phân công #"+assignment.id()+", phòng #"+assignment.roomId()+" không đủ hoạt động/khoa/loại hoặc RoomService. Chọn phòng phù hợp rồi công bố lại.");
        }

        if (assignment.shiftId() == null) {
            throw conflict("INVALID_SHIFT", "Phân công phải gắn với ca làm việc đã cấu hình.");
        }
        WorkScheduleRepository.ShiftIdentity shift = repository.lockShift(assignment.shiftId());
        if (shift == null || !shift.active()) {
            throw conflict("INVALID_SHIFT", "Phân công #"+assignment.id()+", ca #"+assignment.shiftId()+" đã ngừng hoặc không tồn tại. Chọn ca hoạt động.");
        }
        if (!List.of("MORNING", "AFTERNOON").contains(shift.code())) {
            throw conflict("INVALID_SHIFT", "Phân công chỉ dùng ca sáng hoặc ca chiều.");
        }
        if ("ONSITE".equals(mode)
                ? assignment.capacity() == null || assignment.capacity() < 1
                : assignment.capacity() != null) {
            throw conflict("INVALID_ASSIGNMENT", "Sức chứa chỉ áp dụng cho phân công ONSITE và phải lớn hơn 0.");
        }
        LocalDateTime expectedStart = assignment.workDate().atTime(LocalTime.parse(shift.localStart())).minusHours(7);
        LocalDateTime expectedEnd = assignment.workDate().atTime(LocalTime.parse(shift.localEnd())).minusHours(7);
        if (!assignment.startsAt().equals(expectedStart) || !assignment.endsAt().equals(expectedEnd)) {
            throw conflict("INVALID_SHIFT_TIME", "Phân công #"+assignment.id()+" đang lưu "+assignment.startsAt()+"Z–"+assignment.endsAt()+"Z khác ca #"+assignment.shiftId()+" hiện tại. Sửa bản nháp theo giờ ca trước công bố; lịch sử không tự đổi.");
        }

        if (lab && assignment.specialtyId()!=null)
            throw conflict("INVALID_LAB_ASSIGNMENT", "Phân công LAB không có chuyên khoa.");
        if (!lab && !repository.hasExaminationPrice(staff.id(), assignment.specialtyId(),
                assignment.startsAt(), assignment.endsAt())) {
            throw conflict("EXAMINATION_PRICE_UNAVAILABLE", "Bác sĩ "+staff.code()+", chuyên khoa #"+assignment.specialtyId()+" thiếu giá ONSITE phủ ca "+assignment.workDate()+" "+shift.localStart()+"–"+shift.localEnd()+". Cấu hình giá phủ toàn ca hoặc đổi phân công.");
        }
    }

    @Transactional
    public List<WorkAssignmentResponse> removeAssignment(CurrentAccountResponse account, long scheduleId, long assignmentId, String reason) {
        requireSchedulePermission(account);
        repository.lockMutation();
        lockEditableSchedule(account, scheduleId);
        if (repository.cancelAssignment(scheduleId, assignmentId, account.accountId(), reason) != 1) {
            throw missing("ASSIGNMENT_NOT_FOUND", "Không tìm thấy phân công trong đợt lịch này.");
        }
        repository.audit(account.accountId(), "WORK_ASSIGNMENT_REMOVED", "WorkAssignment", assignmentId,
                "schedule_id=" + scheduleId);
        return repository.listAssignments(scheduleId);
    }

    public WorkScheduleResponse get(CurrentAccountResponse account,long scheduleId) {
        requireSchedulePermission(account);
        ensureScheduleAccess(account,scheduleId);
        return repository.findSchedule(scheduleId);
    }

    @Transactional
    public List<WorkAssignmentResponse> updateAssignment(CurrentAccountResponse account,long scheduleId,long assignmentId,WorkAssignmentCreateRequest request,String reason) {
        requireSchedulePermission(account);
        repository.lockMutation();
        lockEditableSchedule(account,scheduleId);
        if (repository.cancelAssignment(scheduleId,assignmentId,account.accountId(),reason)!=1)
            throw missing("ASSIGNMENT_NOT_FOUND","Không tìm thấy phân công đang hoạt động trong đợt nháp. Tải lại danh sách.");
        return writeAssignments(account,scheduleId,request,assignmentId,false);
    }

    List<WorkAssignmentResponse> writeReleasedAssignment(CurrentAccountResponse account,long scheduleId,long assignmentId,WorkAssignmentCreateRequest request) {
        return writeAssignments(account,scheduleId,request,assignmentId,false);
    }

    List<WorkAssignmentResponse> addPublishedAssignment(CurrentAccountResponse account,long scheduleId,WorkAssignmentCreateRequest request) {
        return writeAssignments(account,scheduleId,request,null,true);
    }

    void validatePublishedAssignments(CurrentAccountResponse account,long scheduleId,java.util.Set<Long> changed) {
        var schedule=lockEditableSchedule(account,scheduleId,true);
        var rows=repository.lockAssignments(scheduleId).stream().filter(a -> changed.contains(a.id())).toList();
        repository.lockAssignmentResources(rows);
        for(var row:rows) {
            validateAssignmentForPublish(schedule,row);

        }
    }

    private WorkScheduleRepository.ScheduleIdentity lockEditableSchedule(CurrentAccountResponse account,long scheduleId) {
        return lockEditableSchedule(account,scheduleId,false);
    }

    private WorkScheduleRepository.ScheduleIdentity lockEditableSchedule(CurrentAccountResponse account, long scheduleId,boolean published) {
        WorkScheduleRepository.ScheduleIdentity schedule = repository.lockSchedule(scheduleId);
        if (schedule == null) throw missing("SCHEDULE_NOT_FOUND", "Không tìm thấy đợt lịch.");
        if (!repository.currentHeadOf(account.staffId(), schedule.departmentId())
                || !repository.schedulableDepartment(schedule.departmentId())) {
            throw forbidden("DEPARTMENT_SCOPE", "Chỉ trưởng khoa đang phụ trách mới được sửa lịch của khoa hiện tại.");
        }
        if (!repository.headCoversPeriod(account.staffId(), schedule.departmentId(), schedule.periodStart(), schedule.periodEnd())) {
            throw forbidden("HEAD_TERM_OUTSIDE_PERIOD", periodScopeMessage(account.staffId(), schedule.departmentId(), schedule.periodStart(), schedule.periodEnd()));
        }
        if (!(published ? "PUBLISHED" : "DRAFT").equals(schedule.status())) throw conflict("SCHEDULE_LOCKED", "Trạng thái đợt không phù hợp thao tác. Tải lại lịch trước khi thay đổi.");
        return schedule;
    }

    private void ensureScheduleAccess(CurrentAccountResponse account, long scheduleId) {
        WorkScheduleRepository.ScheduleIdentity schedule = repository.lockSchedule(scheduleId);
        if (schedule == null) throw missing("SCHEDULE_NOT_FOUND", "Không tìm thấy đợt lịch.");
        if (!repository.currentHeadOf(account.staffId(), schedule.departmentId())
                || !repository.schedulableDepartment(schedule.departmentId())) {
            throw forbidden("DEPARTMENT_SCOPE", "Chỉ trưởng khoa đang phụ trách mới được xem lịch sử của khoa này.");
        }
    }

    private void requireSchedulePermission(CurrentAccountResponse account) {
        if (account == null || account.staffId() == null || !account.roles().containsAll(List.of("DOCTOR","DEPARTMENT_HEAD")) || account.permissions() == null
                || !account.permissions().contains("SCHEDULE_PUBLISH_DEPARTMENT")) {
            throw forbidden("SCHEDULE_PERMISSION_REQUIRED", "Tài khoản chưa được cấp quyền điều phối lịch khoa.");
        }
        var actor=repository.staff(account.staffId());
        if (actor==null || !actor.active()) throw forbidden("STAFF_INACTIVE","Hồ sơ nhân viên điều phối đã ngừng hoạt động. Liên hệ quản trị viên hoặc dùng trưởng khoa đang hoạt động đúng phạm vi.");
    }

    private String periodScopeMessage(long staffId, long departmentId, LocalDate start, LocalDate end) {
        WorkScheduleRepository.HeadTerm term = repository.currentHeadTerm(staffId, departmentId);
        if (term == null) {
            return "Bạn không có nhiệm kỳ trưởng khoa đang hiệu lực tại khoa này. Hãy nhờ quản trị viên kiểm tra phân công và thời hạn nhiệm kỳ.";
        }
        LocalDateTime validFrom = LocalDateTime.parse(term.validFrom());
        String validTo = term.validTo() == null ? "chưa xác định" : formatVietnamese(LocalDateTime.parse(term.validTo()));
        return "Nhiệm kỳ trưởng khoa hiện tại: " + formatVietnamese(validFrom) + " đến " + validTo
                + ". Đợt lịch cần nằm trọn từ " + start.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                + " đến " + end.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                + " (giờ Việt Nam). Hãy chọn khoảng phù hợp hoặc nhờ quản trị viên gia hạn nhiệm kỳ.";
    }

    private String formatVietnamese(LocalDateTime utc) {
        return utc.plusHours(7).format(DATE_TIME_FORMAT);
    }

    private ApiException bad(String code, String message) { return new ApiException(HttpStatus.BAD_REQUEST, code, message); }
    private ApiException conflict(String code, String message) { return new ApiException(HttpStatus.CONFLICT, code, message); }
    private ApiException forbidden(String code, String message) { return new ApiException(HttpStatus.FORBIDDEN, code, message); }
    private ApiException missing(String code, String message) { return new ApiException(HttpStatus.NOT_FOUND, code, message); }
}
