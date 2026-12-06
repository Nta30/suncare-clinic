# Kế hoạch chuẩn bị demo CASH — chờ duyệt, chưa thực thi

**Duyệt thực thi mới ngày05/12:** chủ dự án đã cho phép triển khai hỗ trợ Chủ nhật và tạo dữ liệu qua API. Nếu lúc tạo lịch05/12 đã qua14:00 hoặc không đủ điều kiện demo, bỏ lịch hôm nay, ưu tiên06/12; không tự đề xuất/dời ca khác thay quy tắc này. Các ghi chú “chờ duyệt” phía dưới là mốc chuẩn bị lịch sử. Kết quả thực thi thực tế xem PROGRESS.md; chưa có nghĩa dữ liệu đã được tạo.

Ngày chuẩn bị: 2026-12-05, Asia/Saigon. Database duy nhất được phép tạo dữ liệu sau khi có xác nhận: `SuncareClinicMigrationTest`, Flyway V28. Không sử dụng hoặc sao chép hash/mật khẩu từ DB chính. Đây là kế hoạch thực thi một lần, không phải sổ tiến độ thay PROGRESS.md.

## 1. Phương án đã chốt

- Hai khoa: CLINICAL và LAB, mỗi khoa một phòng; một chuyên khoa khám.
- `demo.doctor` phụ trách khoa khám; `demo.labhead` phụ trách khoa LAB; cả hai có DOCTOR + DEPARTMENT_HEAD.
- `demo.lab` chỉ LAB_STAFF; `demo.cashier` chỉ CASHIER; `demo.patient` chỉ PATIENT.
- Giữ Admin DB thử `cls.dev.admin` và mật khẩu hiện có. Nếu không đăng nhập được: dừng, không reset hoặc bootstrap.
- Ưu tiên toàn bộ tạo dữ liệu qua API hiện có. Không cần SQL seed ghi dữ liệu; không có script SQL ghi được chuẩn bị/thực thi trong phương án này.
- Mọi tên, dịch vụ, giá và mật khẩu dưới đây là dữ liệu giả cho local demo, không dùng ở môi trường thật. Không tự commit tài liệu chứa mật khẩu demo.

## 2. Tài khoản dự kiến

| Login | Tên giả | Role | Khoa | Mật khẩu kiểm thử dự kiến |
|---|---|---|---|---|
| demo.patient | Bệnh nhân DEMO | PATIENT | Không | DemoPatient!2026 |
| demo.doctor | Bác sĩ khám DEMO | DOCTOR, DEPARTMENT_HEAD | DEMO_CLINIC | DemoDoctor!2026 |
| demo.labhead | Trưởng khoa CLS DEMO | DOCTOR, DEPARTMENT_HEAD | DEMO_LAB | DemoLabHead!2026 |
| demo.lab | Nhân viên CLS DEMO | LAB_STAFF | DEMO_LAB | DemoLabStaff!2026 |
| demo.cashier | Thu ngân DEMO | CASHIER | Không cần để thu CASH | DemoCashier!2026 |
| cls.dev.admin | Admin hiện có | SYSTEM_ADMIN hiện có | Giữ nguyên | Không biết/không thay đổi |

Không gán LAB_STAFF cho demo.labhead hoặc quyền trưởng khoa cho demo.lab. Không phân chuyên khoa khám hay lịch ONSITE cho demo.labhead. Role DOCTOR của trưởng khoa LAB là yêu cầu cấp quyền hiện tại, không có nghĩa tự được thao tác bệnh án của bác sĩ khám.

Staff API dùng BCryptPasswordEncoder, mật khẩu12–72 ký tự; patient API dùng BCryptPasswordEncoder, mật khẩu8–72 ký tự. Các mật khẩu dự kiến đều trong giới hạn. Không INSERT Account/AccountRole hoặc tự đặt BCrypt hash bằng SQL. Chưa có hash/tài khoản demo nào được tạo bởi kế hoạch này.

## 3. Ràng buộc đã đối chiếu với code

- StaffAssignmentService.assignDepartment: khóa Staff, kiểm active và cấm khoảng phân khoa chồng nhau theo staffId, kể cả khác khoa.
- assignHead: Staff active, khoa CLINICAL/LAB, đủ DOCTOR + DEPARTMENT_HEAD, nhiệm kỳ nằm trọn phân khoa; không có trưởng khoa khác chồng nhiệm kỳ trong cùng khoa.
- WorkScheduleService: người gọi phải là trưởng khoa hiện hành của đúng khoa và nhiệm kỳ bao phủ cả đợt lịch; admin không được dùng thay quyền trưởng khoa.
- ONSITE chỉ ở khoa CLINICAL/phòng CONSULTATION, bác sĩ có phân khoa và chuyên khoa, lịch thứ Hai–thứ Bảy, capacity dương, ca hợp lệ, giá khám bao phủ thời gian ca.
- LAB chỉ ở khoa LAB/phòng LAB có hỗ trợ dịch vụ, nhân viên có LAB_STAFF/phân khoa; specialtyId và capacity phải null. Thời gian lấy từ ShiftDefinition, không truyền startTime/endTime để bỏ qua cấu hình ca.
- Account chỉ liên kết Patient hoặc Staff; login duy nhất. Giá dương; validTo null hoặc lớn hơn validFrom. Các FK/CHECK/UNIQUE phải được giữ nguyên, không disable constraint để tạo fixture.
- Kết quả kiểm tra chỉ đọc trước đó: V28/không failed migration; không FK/CHECK disabled hoặc untrusted; ca MORNING08:00–12:00 active hiện có. Phải xác minh lại trước thực thi vì trạng thái có thể thay đổi.

## 4. Ngày, nhiệm kỳ và dữ liệu giả

**Điều chỉnh ngày05/12/2026, thay thế mọi chỉ dẫn ngày07/12/MORNING phía dưới:** demo chính thứ Bảy05/12 và lịch đặt trước Chủ nhật06/12, cả hai ngày đều ONSITE + LAB. Các template cũ phải áp dụng bảng thay thế mục4a, không gửi nguyên ngày/ca cũ.

- Ngày chính **05/12/2026 thứ Bảy** và ngày đặt trước **06/12/2026 Chủ nhật**; ONSITE/LAB cùng ca AFTERNOON dự kiến14:00–18:00. Capacity ONSITE10 mỗi ngày; LAB không capacity. Chi tiết và điều kiện giờ mục4a.
- StaffDepartment của demo.doctor, demo.labhead, demo.lab: `validFrom=2026-12-04T17:00:00`, `validTo=2026-12-08T17:00:00` (UTC, tương ứng05/12 00:00 đến09/12 00:00 Việt Nam).
- Hai nhiệm kỳ trưởng khoa dùng cùng khoảng trên, mỗi người chỉ đúng một khoa; hiện hiệu lực ngày05/12 và bao phủ cả05–06/12, không vượt khoảng phân khoa.
- Giá bắt đầu cùng UTC2026-12-04T17:00:00, validTo null; khám100000VND, CLS50000VND. Nếu ngày thực thi khác phải tính lại toàn bộ khoảng có liên quan trước duyệt; không tự sửa lịch đã tạo.
- `DEMO_CLINIC`: CLINICAL; `DEMO_LAB`: LAB; `DEMO_GENERAL`: chuyên khoa giả.
- `DEMO_ROOM_EXAM`: CONSULTATION thuộc DEMO_CLINIC; `DEMO_ROOM_LAB`: LAB thuộc DEMO_LAB.
- `DEMO_EXAM`: EXAMINATION, specialtyId DEMO_GENERAL, resultType null.
- `DEMO_CLS`: CLS, resultType LAB, specialtyId null; dùng báo cáo văn bản giả để không cần thêm chỉ số chuyên môn. Không giả danh đây là danh mục xét nghiệm y khoa chuẩn.
- Tận dụng MORNING hiện có, không sửa thời gian ca hoặc dữ liệu danh mục cũ.
- Không tạo sẵn Appointment/Encounter/Invoice/Payment/ResultVersion: các đối tượng này phát sinh khi thao tác demo.

**Giới hạn thời gian:** demo xuyên suốt05/12 trong ca chiều thực tế; lịch06/12 phục vụ tìm/đặt trước và LAB đúng ngày. Không dùng ca sáng đã qua, không đổi đồng hồ hoặc bỏ kiểm onDuty; nếu trễ ca dự kiến thì dừng duyệt lại theo mục4a.

## 4a. Lịch mới, ca thực tế và thay đổi cần thiết — CHỜ DUYỆT

Thời điểm khảo sát05/12/2026 06:35 UTC = **13:35 Asia/Saigon**. Không thực thi SQL ở lượt cập nhật này. Theo lần kiểm tra DB chỉ đọc trước đó, chỉ có ca MORNING08:00–12:00 active; không coi AFTERNOON đã tồn tại. Ca sáng đã qua, không dùng demo thực tế hôm nay.

| Ngày | Khoa/người công bố | Phân công | Ca dự kiến | Sức chứa |
|---|---|---|---|---|
| 05/12/2026, thứ Bảy | CLINICAL / demo.doctor | demo.doctor, phòng khám, DEMO_GENERAL, ONSITE | AFTERNOON14:00–18:00 | 10 |
| 05/12/2026, thứ Bảy | LAB / demo.labhead | demo.lab, phòng LAB, LAB | AFTERNOON14:00–18:00 | null |
| 06/12/2026, Chủ nhật | CLINICAL / demo.doctor | demo.doctor, phòng khám, DEMO_GENERAL, ONSITE | AFTERNOON14:00–18:00 | 10 |
| 06/12/2026, Chủ nhật | LAB / demo.labhead | demo.lab, phòng LAB, LAB | AFTERNOON14:00–18:00 | null |

- Tạo hai đợt lịch khoa, periodStart05/12/2026 và periodEnd06/12/2026; mỗi đợt hai assignment. Không gán ca LAB cho labhead. Nhân sự/giá/thông tin cơ sở giữ nguyên.
- Phân khoa/nhiệm kỳ UTC2026-12-04T17:00:00 đến2026-12-08T17:00:00 đã bao phủ cả05–06/12 và hiện hiệu lực khi chuẩn bị, không cần chuyển khoa hoặc nới nhiệm kỳ bằng SQL.
- Đề xuất hoàn tất chuẩn bị trước13:45 để còn15 phút trước ca14:00 và khoảng4 giờ thao tác. Trước thực thi phải kiểm lại giờ. Nếu đã trễ: dừng, đề xuất ca bắt đầu sau giờ thực thi ít nhất30 phút, kéo dài tối thiểu3 giờ và kết thúc trong ngày05/12, chờ duyệt thay thế. Nếu không đủ thời gian trong ngày, báo không thể đáp ứng, không đổi đồng hồ/lùi giờ hoặc giả trạng thái.
- ShiftDefinition chỉ có mã MORNING/AFTERNOON và UNIQUE(code). Ca demo riêng phải dùng AFTERNOON nếu chưa có; không tạo mã DEMO_SHIFT trái DTO. GET `/api/admin/scheduling/shifts` trước; nếu chưa có AFTERNOON, dự kiến POST cùng endpoint: `{code:"AFTERNOON",name:"Ca chiều DEMO",localStart:"14:00:00",localEnd:"18:00:00",isActive:true}`. Chưa POST. Nếu đã có ca chiều phù hợp thì dùng nguyên trạng; nếu khác giờ không phù hợp phải xin quyết định, không ghi đè ca cũ. Không gọi init-defaults.
- LAB nhận/start chỉ trong ca thực tế ngày05/12, với đúng nhân viên/phòng/hạn/tiền đã thu đủ. Lịch06/12 cho phép đặt trước nhưng không dùng để thực hiện LAB ngày05/12. Đặt lịch có thể trước ca; không bỏ kiểm onDuty hoặc thời gian thực.

### Hiện trạng cuối tuần và công việc code dự kiến

- Thứ Bảy đã được hỗ trợ, không cần nới điều kiện. LAB Chủ nhật đã được hỗ trợ. ONSITE Chủ nhật hiện bị hard-code chặn, không phải chỉ thiếu lịch công bố.
- `WorkScheduleService.addAssignment` và kiểm tra assignment khi publish: bỏ riêng điều kiện chặn dayOfWeek==7 cho ONSITE; giữ role/head/membership/phòng/ca/giá/capacity và xung đột lịch.
- `OnsiteAppointmentSearchService` và `OnsiteAppointmentBookingService`: bỏ phần chặn Chủ nhật, giữ ngày không quá khứ và toàn bộ lịch công bố/giá/phân công/sức chứa/transaction/idempotency; sửa thông báo thứ Hai–thứ Bảy.
- `DepartmentScheduleManagement.jsx`: visibleDays hiện `isLab ? 7 : 6`, cần hiện/cho chọn đủ7 ngày ONSITE và sửa caption. Kiểm các caller/calendar khác để không còn chặn client; không thiết kế lại UI.
- Đồng bộ chính sách nghiệp vụ/AGENTS có giới hạn cũ trong bước triển khai riêng. Yêu cầu mới của người dùng là ONSITE cả thứ Bảy/Chủ nhật; các mô tả thứ Hai–thứ Bảy ở mục3 và tài liệu cũ hiện là hiện trạng cần sửa, không còn chính sách đích.
- Tests dự kiến: sửa assertion Chủ nhật đang mong bị từ chối trong OnsiteAppointmentSearchIT/OnsiteAppointmentBookingIT; thêm create→publish→search→book ONSITE Chủ nhật thành công, hồi quy thứ Bảy/ngày quá khứ/unpublished/hết chỗ/giá hết hạn/sai role/khoa/giao ca/LAB Chủ nhật và cạnh tranh chỗ cuối. Chạy default/package/SQL IT trên DB thử; frontend lint/build và calendar browser sau khi được duyệt triển khai.
- **Chưa sửa code/test, chưa chạy test hoặc SQL trong lượt này.** Giới hạn chỉ khảo sát/cập nhật kế hoạch được ưu tiên; phải hoàn thành thay đổi hỗ trợ Chủ nhật và kiểm chứng trước khi tạo/công bố dữ liệu06/12.

### Thay thế template và thứ tự thực thi sau khi được duyệt

1. Duyệt giờ ca/ngày và thay đổi Chủ nhật → triển khai code/test tối thiểu → build/kiểm chứng trên DB thử khi được cho phép. Không coi kế hoạch là code đã hoạt động.
2. Preflight đúng DB V28, Flyway/bootstrap/job tắt; kiểm hiện trạng login/code/ca và giờ; đăng nhập Admin hiện có, không reset.
3. Tạo tài khoản/tổ chức/phân khoa/nhiệm kỳ/chuyên khoa/dịch vụ/giá theo mục5B–D, giữ nguyên giá100000/50000 và thông tin cơ sở giả.
4. Kiểm hoặc tạo ca AFTERNOON bằng API nêu trên, tuyệt đối không sửa MORNING cũ.
5. Trong mục5E thay periodStart bằng `2026-12-05`, periodEnd bằng `2026-12-06`, `<morningShiftId>` bằng `<afternoonShiftId>`; mỗi payload assignment gửi một lần workDate05/12 và một lần06/12. ID là JSON number lấy từ response, không chuỗi placeholder.
6. Trước publish: kiểm đủ4 assignment, khoa/phòng/role/membership/head hiện hành và bao phủ cả hai ngày, ca bắt đầu/kết thúc đúng giờ Việt Nam→UTC, giá khám bao phủ từng ca, capacity10 mỗi ngày, LAB có RoomService/giá CLS hiệu lực, không trùng giờ/phòng/nhân viên. Giờ thực tế vẫn còn đủ để demo05/12; nếu không, dừng xin duyệt ca mới.
7. Hai trưởng khoa publish đúng khoa mình. Đọc lại lịch/giá/sức chứa và kiểm bệnh nhân tìm được cả05/12,06/12; chỉ bắt đầu luồng ghi booking/CASH/CLS sau phê duyệt thực thi và trong ca phù hợp. Không tự seed Appointment/Payment/Result bằng SQL.

## 5. Quy trình API dự kiến — chưa gọi

Các biến `<...Id>` phải lấy từ response/GET đối chiếu code, không hardcode số identity. Các JSON dưới đây là template duyệt, không phải script tự chạy.

### A. Preflight và Admin

1. SELECT DB_NAME(), lịch sử Flyway phải đúng DB thử/V28; kiểm bảng/cột cần thiết, FK/CHECK/UNIQUE. Chỉ đọc, không Flyway validate/repair/migrate.
2. Chạy Backend bằng cấu hình mục7, xác minh datasource thực tế đúng DB thử trước bất kỳ POST nào. `/api/health` không tự chứng minh DB kết nối đúng.
3. Admin đăng nhập bằng mật khẩu hiện có qua `POST /api/auth/login`, token chỉ giữ trong bộ nhớ/local an toàn, không ghi vào tài liệu/log. Đây cũng là thao tác ghi token nên chưa làm ở bước chuẩn bị.
4. GET `/api/auth/me`, catalog và staff; xác nhận permission ACCOUNT_MANAGE/CATALOG_MANAGE.
5. Kiểm login demo và code DEMO_* chưa tồn tại. Nếu có: không ghi đè/reset/PUT cập nhật tự động. Đối chiếu toàn bộ cấu hình, dừng để duyệt khác biệt; không tạo bản sao cùng tên.

### B. Tài khoản

`POST /api/accounts/register` (công khai):

```json
{"loginName":"demo.patient","password":"DemoPatient!2026","fullName":"Bệnh nhân DEMO","sex":"UNKNOWN"}
```

`POST /api/admin/staff` bằng Admin, lần lượt bốn payload:

```json
{"loginName":"demo.doctor","password":"DemoDoctor!2026","fullName":"Bác sĩ khám DEMO","sex":"UNKNOWN","roles":["DOCTOR","DEPARTMENT_HEAD"]}
```
```json
{"loginName":"demo.labhead","password":"DemoLabHead!2026","fullName":"Trưởng khoa CLS DEMO","sex":"UNKNOWN","roles":["DOCTOR","DEPARTMENT_HEAD"]}
```
```json
{"loginName":"demo.lab","password":"DemoLabStaff!2026","fullName":"Nhân viên CLS DEMO","sex":"UNKNOWN","roles":["LAB_STAFF"]}
```
```json
{"loginName":"demo.cashier","password":"DemoCashier!2026","fullName":"Thu ngân DEMO","sex":"UNKNOWN","roles":["CASHIER"]}
```

Response tạo staff trả accountId/staffCode; tra GET danh sách staff để lấy đúng staffId theo accountId/login, không nhầm Account ID với Staff ID. Gán role có granted_by là Admin theo service.

### C. Tổ chức, phân khoa, nhiệm kỳ

- POST `/api/admin/organization/departments`: `{code,name,departmentType,isActive:true}` cho hai khoa đã liệt kê.
- POST `/api/admin/organization/specialties`: `{code:"DEMO_GENERAL",name:"Chuyên khoa DEMO",isActive:true}`.
- PUT `/api/admin/organization/departments/<clinicId>/specialties/<specialtyId>` không body: liên kết khoa khám–chuyên khoa.
- POST `/api/admin/organization/rooms`: `{code,name,roomType,departmentId,isActive:true}` cho từng phòng.
- POST `/api/admin/staff-assignments/departments`, ba lần: `{staffId,departmentId,validFrom:"2026-12-04T17:00:00",validTo:"2026-12-08T17:00:00",primary:true}`. doctor→clinic, labhead→lab, lab→lab. Không thêm phân khoa thứ hai cho cùng nhân viên.
- PUT `/api/admin/staff-assignments/specialties`: `{staffId:<doctorStaffId>,specialtyId:<specialtyId>,active:true}`.
- POST `/api/admin/staff-assignments/heads`, hai lần: `{staffId,departmentId,validFrom:"2026-12-04T17:00:00",validTo:"2026-12-08T17:00:00"}`. doctor→clinic, labhead→lab, đúng các phân khoa trên.
- GET đọc lại phân khoa và nhiệm kỳ, đảm bảo không chồng hoặc sai Staff ID; chưa tạo lịch nếu bước này không đạt.

### D. Dịch vụ và giá

- POST `/api/admin/services`: `{code:"DEMO_EXAM",name:"Phí khám DEMO",serviceType:"EXAMINATION",resultType:null,specialtyId:<specialtyId>,isActive:true}`.
- POST `/api/admin/services`: `{code:"DEMO_CLS",name:"Dịch vụ CLS DEMO",serviceType:"CLS",resultType:"LAB",specialtyId:null,isActive:true}`.
- POST `/api/admin/services/<examId>/consultation-prices`: `{doctorId:<doctorStaffId>,visitMode:"ONSITE",amount:100000,validFrom:"2026-12-04T17:00:00",validTo:null}`.
- POST `/api/admin/services/<clsId>/prices`: `{amount:50000,validFrom:"2026-12-04T17:00:00",validTo:null}`.
- PUT `/api/admin/services/<clsId>/rooms/<labRoomId>`: `{active:true}`.
- GET đọc lại giá/room mapping và ca MORNING; không tạo giá khám cho labhead vì không nhận lịch khám.

### E. Lịch

Đăng nhập demo.doctor, POST `/api/head/schedules`:

```json
{"departmentId":"<clinicId dạng số>","periodStart":"2026-12-05","periodEnd":"2026-12-06"}
```

POST `/api/head/schedules/<clinicScheduleId>/assignments`:

```json
{"staffId":"<doctorStaffId dạng số>","roomId":"<examRoomId dạng số>","specialtyId":"<specialtyId dạng số>","shiftId":"<afternoonShiftId dạng số>","workDate":"2026-12-05","capacity":10,"mode":"ONSITE"}
```

Đăng nhập demo.labhead, POST `/api/head/schedules` cho labId/cùng khoảng ngày; POST assignments:

```json
{"staffId":"<labStaffId dạng số>","roomId":"<labRoomId dạng số>","specialtyId":null,"shiftId":"<afternoonShiftId dạng số>","workDate":"2026-12-05","capacity":null,"mode":"LAB"}
```

Lặp hai payload assignment cho workDate `2026-12-06`: tổng cộng4 assignment trên2 đợt lịch. Khi gửi thật, thay placeholder bằng JSON number, không giữ chuỗi minh họa. Mỗi trưởng khoa POST `/api/head/schedules/<scheduleId>/publish` cho đúng khoa mình, chỉ sau checklist mục4a. Không gán lịch thực hiện CLS cho labhead hoặc cho Admin publish thay.

## 6. An toàn, retry và nghiệm thu sau khi được duyệt

- Không có transaction chung cho chuỗi API. Mỗi service giữ transaction riêng. Ghi nhận mã/ID và bước thành công; gặp lỗi dừng, không tự DELETE/rollback bằng SQL.
- Không blind retry POST khi mất response; đọc lại theo login/code/đợt lịch/assignment để xác minh đã commit chưa. Nếu API không có idempotency thì không coi gửi lại là an toàn.
- Chỉ tạo mới code DEMO_*; không sửa bản ghi cũ, mật khẩu Admin, ca MORNING hoặc dữ liệu DB chính. Không đặt token/secret thật vào repo.
- Sau tạo: kiểm mỗi account đúng role và liên kết; phân khoa/nhiệm kỳ đúng thời gian; đủ giá/phòng/ca; hai lịch PUBLISHED, ONSITE còn10 chỗ; LAB đúng nhân viên/phòng/ca. Đăng nhập từng tài khoản kiểm /auth/me; không in password_hash/token.
- Không gọi booking/thu CASH hoặc tạo kết quả trong bước chuẩn bị dữ liệu, trừ khi được duyệt thêm kịch bản demo. Không báo UI/luồng end-to-end PASS từ việc seed thành công.

## 7. Cấu hình khởi chạy dự kiến

Tên/địa chỉ sau là giả, cần người duyệt chấp thuận để in trên hóa đơn demo. Giữ provider MoMo ngoài luồng demo; không gọi checkout/IPN.

```powershell
$env:JAVA_HOME='C:/Users/ADMIN/.jdks/openjdk-21.0.2'
$env:SUNCARE_BILLING_FACILITY_NAME='Suncare Clinic - DEMO'
$env:SUNCARE_BILLING_FACILITY_ADDRESS='Dia chi gia phuc vu demo do an'
& "$env:JAVA_HOME/bin/java.exe" '-Djava.library.path=D:/Nam_4/Project_1/jdbc-auth/13.4.0' `
  -jar target/backend-0.0.1-SNAPSHOT.jar `
  '--server.port=8081' '--spring.profiles.active=' `
  '--spring.config.location=classpath:/application.properties' `
  '--spring.datasource.url=jdbc:sqlserver://127.0.0.1:1433;databaseName=SuncareClinicMigrationTest;integratedSecurity=true;authenticationScheme=NativeAuthentication;encrypt=true;trustServerCertificate=true' `
  '--spring.flyway.enabled=false' '--spring.sql.init.mode=never' `
  '--suncare.bootstrap.admin.enabled=false' `
  '--suncare.clinical.carryover-enabled=false' '--suncare.clinical.expiry-enabled=false' `
  '--debug=false' '--logging.level.root=ERROR'
```

Chạy từ backend/, chỉ sau khi được phép. Không dùng profile migrationtest. Job expiry/carryover tắt để tránh ghi tự động ngoài kế hoạch; demo hoàn tất có CLS thực hiện đầy đủ không cần job hết hạn. JWT/default/config khác phải được kiểm trước đăng nhập; không bổ sung secret vào tài liệu. Lệnh không seed/migrate, nhưng khởi động thực tế vẫn cần duyệt vì các bước tiếp theo tạo token/dữ liệu.

## 8. Điểm duyệt cuối

Chấp thuận bộ5 tài khoản mới (thêm demo.labhead), hai khoa/hai phòng, giá giả, ONSITE/LAB ngày05–06/12 ca chiều dự kiến14:00–18:00, thay đổi hỗ trợ ONSITE Chủ nhật, thông tin cơ sở giả và cách đăng nhập Admin hiện có. Nếu chưa có mật khẩu Admin hoặc giờ thực thi không còn phù hợp: giữ chờ, không tự reset hoặc đổi ca. **Toàn bộ nội dung trên mới là kế hoạch; chưa sửa code/test, chưa có POST/PUT hoặc SQL nào được thực hiện trong lượt cập nhật này.**
