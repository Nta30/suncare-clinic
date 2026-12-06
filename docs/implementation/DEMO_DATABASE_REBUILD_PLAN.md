## DEMO.REBUILD.04 — 2026-12-06 — COMMITTED / SQL + PORTAL BROWSER PASS

Đã thực thi trên **SuncareClinicMigrationTest**, instance nguồn `LAPTOP-LB9NCPGI\SQLEXPRESS` (`127.0.0.1,1433`), theo phê duyệt rõ ràng của chủ dự án. **Manifest được duyệt giữ nguyên**, SHA-256 `de102af09569353ea077174060ad74ca402069363d7595261c0d1196cd403a58`; không tái tạo manifest baseline sau commit để che drift. Các trạng thái REBUILD.03 bên dưới và trong manifest là snapshot chuẩn bị; mục04 này và PROGRESS ghi trạng thái thực thi hiện tại.

### Điều kiện trước ghi — PASS

- Kiểm hash canonical manifest, fingerprint dữ liệu64 bảng, schema/Flyway30, seed-plan hash và các tool nghiệp vụ: đều khớp bản duyệt. Writer chỉ thêm constructor nhận target guard; khôi phục đúng hai dòng constructor cho kết quả hash bytes trùng bản nghiệp vụ đã kiểm thử. Không sửa clone guard, validation hoặc schema.
- Adapter `backend/scripts/demo_rebuild/execute_rebuild04.py` kết nối literal Test DB/source instance, kiểm DB_NAME/server/database GUID trước ghi. Guard nguồn được thử từ chối clone trước DML; guard clone mặc định vẫn hoạt động. Không kết nối/ghi DB chính.
- Dừng đúng backend Test PID9148/cổng18081 có connection URL chỉ rõ Test; không dừng hoặc dùng backend IDE cổng8080 để nghiệm thu. Không có phiên ghi Test khác khi bắt đầu; transaction giữ TABLOCKX/HOLDLOCK trên64 bảng, application lock import và kiểm lại drift sau backup/dưới khóa. SePay/webhook và job nền của backend Test đã tắt trước đó và tiếp tục tắt khi chạy nghiệm thu.
- Backup **mới**, COPY_ONLY/CHECKSUM và VERIFYONLY PASS trước business DML: `D:\Nam_4\Project_1\SuncareDemoValidation\Rebuild03-20261206\rebuild04-before-20261206T100815Z.bak` (17:08:15 giờ VN). SHA256 `7ae794717228d3e559161c3f2db2327cdba2f6a967a08e3271a6566ac3282528`. Không ghi đè backup chuẩn bị cũ.

### Kết quả transaction và dữ liệu — PASS

- **DELETE284 dòng/25 bảng; UPDATE11 dòng/2 bảng; INSERT3654 dòng/35 bảng**, khớp chính xác manifest. Từng bảng đều đạt `after = before - delete + insert`; UPDATE đối chiếu riêng. Full invariants và replay chạy trước commit; fingerprint toàn bộ bảng sau commit khớp ảnh trạng thái đã kiểm tra trong transaction. Không migration/V31/schema changes.
-36 đợt/460 phân công;30 bệnh nhân trong cohort;60 Appointment và60 Encounter mới, mã `DR03APT00..59`, `DR03ENC00..59`, Encounter IDs2789–2848. Trạng thái38 COMPLETED,10 IN_PROGRESS,2 WAITING_CLS,10 PLANNED.
-30 CLS trên12 Encounter,30 queue (29 DONE/1 STARTED),29 PUBLISHED/1 DRAFT,28 review;30 đơn ISSUED/30 item,10 FileObject SQL/10 attachment gắn đúng result version. EMR scope SQL38 COMPLETED; Patient demo.patient có2 lượt đã hoàn tất và mở được hồ sơ giàu CLS `DR03ENC00` trên browser.
-50 Invoice (48 ISSUED/2 DRAFT),80 InvoiceLine,40 Payment CASH CONFIRMED/70 Allocation; thu **7.200.000đ** của cohort mới, nợ **1.000.000đ** thuộc lượt đang mở. Các lượt COMPLETED/WAITING_CLS đạt điều kiện hết nợ. Có sẵn1 Payment SePay500.000đ được giữ, vì vậy tổng Payment toàn DB sau rebuild là7.700.000đ; không nhầm số này với riêng cohort mới hoặc KPI theo kỳ/người thu. Không tạo thực thu SePay mới.
-Giữ35 dòng P16/SePay, toàn bộ AuditEvent cũ và mọi dòng ngoài reset/11 UPDATE đã duyệt. AuditEvent16114→17668, đúng1554 audit import mới, không xóa/sửa audit cũ. Giữ danh mục/thuốc/CLS/chỉ số/giá cũ/tài khoản/nhân viên/Admin/config/role;9 giá mới chỉ append theo phạm vi đã duyệt.11 UPDATE nhiệm kỳ/phân khoa giữ nguyên ID/valid_to/các dòng kế tiếp.
-FK/receipt không mồ côi, giá/allocation, hạn/duty LAB, phiên bản/review, clinical notes/Complete và snapshot PASS. Admin demo.admin và hai trưởng khoa demo.doctor/demo.labhead ACTIVE, đúng role; đăng nhập browser thực tế PASS.

### Browser Portal — PASS (smoke/read-only)

Backend Test đã khởi động lại PID16584 trên18081, Flyway/SQL init/bootstrap/job nền/SePay vẫn tắt. Frontend nghiệm thu riêng `http://127.0.0.1:5190` proxy cố định vào18081; không dùng8080. Không bật webhook hoặc bật LIVE. Test không gửi business POST/PUT/DELETE; chỉ login và GET dữ liệu thật sau rebuild, không mock/route.fulfill/fixture SQL.

7 phiên PASS: Admin demo.admin; bác sĩ demo.doctor; trưởng khoa khám demo.doctor; trưởng khoa LAB demo.labhead; bệnh nhân demo.patient; LAB demo.rebuild.lab01; thu ngân demo.rebuild.cashier01. Dashboard tải KPI không lỗi API/JS; viewport1365 và smoke375px PASS. Patient EMR: danh sách2 lượt mới, chi tiết DR03ENC00, kết quả CLS/ảnh và đơn DR03RX00 PASS. Lần đầu có hai lỗi selector test (Admin dùng kpi-* và tiêu đề “Lịch sử khám bệnh”); sửa test theo DOM thực tế, không sửa sản phẩm/dữ liệu để vượt test. Báo cáo cuối7/7 PASS.

Sau browser, fingerprint mọi bảng nghiệp vụ vẫn khớp commit; chỉ Account.last_login_at/AuthToken đổi bởi login hợp lệ. AuditEvent vẫn17668. Đây không phải phát sinh INSERT rebuild ngoài3654 dòng. Tài khoản mới dùng credential riêng đã chuẩn bị ngoài Git: `%LOCALAPPDATA%\SuncareClinicDemo\rebuild03\clone-credentials.local.json` (tên artifact cũ, mật khẩu này đã dùng khi tạo account nguồn). Mật khẩu tài khoản cũ giữ nguyên, không đưa secret vào báo cáo.

**BLOCKED/chưa làm:** STT hiển thị ngày/phòng chưa tích hợp API/UI; không tuyên bố STT lưu bền vững, không V31. Browser ở lượt này là smoke + đọc EMR, không thay toàn bộ kiểm thử ghi booking/payment/LAB, in ấn, race nghiệp vụ hoặc mọi permission negative. Không thay frontend/runtime Backend nên không chạy lại lint/build/Maven; Python compile và diff-check của phần thay đổi PASS.

### Bằng chứng và rollback

- `backend/target/rebuild04-execution.json`: backup/identity, counts64 bảng, IDs, invariants, fingerprint sau commit, COMMITTED_POSTCHECK_PASS.
- `backend/target/rebuild04-postchecks.json`: tài khoản/role, FK và counts nghiệp vụ; `rebuild04-post-browser-db.json`: kiểm không đổi bảng nghiệp vụ sau browser.
- `backend/target/rebuild04-browser/report.json` và ảnh7 Portal; test `frontend/tests/rebuild04-portals.cjs`.
- Transaction đã commit; không tự restore backup sau khi có browser/login hoặc phát sinh sử dụng mới. Nếu cần rollback: dừng writer/webhook Test, đối chiếu backup/identity và dữ liệu phát sinh, lập kế hoạch restore đúng Test instance và xin duyệt riêng. Không dùng restore clone tool để restore nguồn.

### Việc tiếp theo duy nhất — DEMO.REBUILD.05: tích hợp STT hiển thị API/UI

Lý do: dữ liệu đã rebuild và Portal đọc được, thiếu STT hiển thị đã được chủ dự án chấp nhận thay cho STT lưu bền vững. Điều kiện: không schema/V31/ledger; giữ ID/mã, chỉ thêm projection hiển thị trong scope được phép; tính trước pagination, theo ngày VN/thời gian tiếp nhận và ID; LAB theo ngày/phòng; làm rõ scope khi filter. Không renumber ID hoặc sửa dữ liệu khám/thanh toán.

Prompt: “DEMO.REBUILD.05 — Tích hợp STT hiển thị theo ngày vào API và UI Dashboard/hàng đợi DEMO. Không V31/schema/Reservation Ledger, không thay ID/mã hoặc dữ liệu nghiệp vụ. Tính STT bằng thứ tự thời gian tiếp nhận rồi ID, ngày Asia/Saigon, LAB theo phòng; giữ phân quyền và đúng scope trước pagination. Hiển thị nhãn STT riêng, giải thích số có thể đổi khi tập hàng đổi và không phải số lưu bền vững. Khảo sát code trước, chỉ sửa phần thiếu. Kiểm thử Test DB/API/browser, lint/build/backend tests phù hợp; không ghi DB chính. Cập nhật PROGRESS và báo PASS/FAIL/BLOCKED, đề xuất đúng một việc tiếp theo rồi dừng chờ duyệt.”

### Đối chiếu từng bảng tại commit

| Table | Before | DELETE | UPDATE | INSERT | After |
| --- | ---: | ---: | ---: | ---: | ---: |
| Account | 15 | 0 | 0 | 36 | 51 |
| AccountRole | 22 | 0 | 0 | 36 | 58 |
| Allergen | 0 | 0 | 0 | 0 | 0 |
| Appointment | 5 | 4 | 0 | 60 | 61 |
| AppointmentEvent | 7 | 6 | 0 | 98 | 99 |
| AuditEvent | 16114 | 0 | 0 | 1554 | 17668 |
| AuthToken | 158 | 0 | 0 | 0 | 158 |
| BookingHold | 0 | 0 | 0 | 0 | 0 |
| ClinicalOrder | 6 | 4 | 0 | 30 | 32 |
| ClinicalOrderEvent | 18 | 16 | 0 | 179 | 181 |
| ClinicalQueueEntry | 2 | 2 | 0 | 30 | 30 |
| ClinicalReview | 2 | 2 | 0 | 28 | 28 |
| CommandReceipt | 75 | 69 | 0 | 1 | 7 |
| Department | 6 | 0 | 0 | 0 | 6 |
| DepartmentHeadAssignment | 6 | 0 | 4 | 0 | 6 |
| DepartmentSpecialty | 2 | 0 | 0 | 0 | 2 |
| Diagnosis | 2 | 2 | 0 | 50 | 50 |
| DiagnosisConcept | 15845 | 0 | 0 | 0 | 15845 |
| Drug | 400 | 0 | 0 | 0 | 400 |
| Encounter | 5 | 4 | 0 | 60 | 61 |
| EncounterEvent | 14 | 12 | 0 | 170 | 172 |
| EncounterHistorySnapshot | 4 | 3 | 0 | 50 | 51 |
| EncounterSymptom | 0 | 0 | 0 | 0 | 0 |
| FileObject | 1 | 1 | 0 | 10 | 10 |
| Invoice | 5 | 3 | 0 | 50 | 52 |
| InvoiceLine | 10 | 7 | 0 | 80 | 83 |
| OnlineSlot | 0 | 0 | 0 | 0 | 0 |
| Patient | 3 | 0 | 0 | 29 | 32 |
| PatientAllergy | 0 | 0 | 0 | 30 | 30 |
| PatientHistory | 0 | 0 | 0 | 30 | 30 |
| Payment | 4 | 3 | 0 | 40 | 41 |
| PaymentAllocation | 8 | 7 | 0 | 70 | 71 |
| PaymentEvent | 4 | 0 | 0 | 0 | 4 |
| PaymentRequest | 2 | 0 | 0 | 0 | 2 |
| Permission | 14 | 0 | 0 | 0 | 14 |
| Prescription | 1 | 1 | 0 | 30 | 30 |
| PrescriptionItem | 1 | 1 | 0 | 30 | 30 |
| PrevisitResponse | 3 | 3 | 0 | 60 | 60 |
| Refund | 0 | 0 | 0 | 0 | 0 |
| RefundRequest | 0 | 0 | 0 | 0 | 0 |
| ResultAttachment | 1 | 1 | 0 | 10 | 10 |
| ResultValue | 20 | 20 | 0 | 200 | 200 |
| ResultVersion | 2 | 2 | 0 | 30 | 30 |
| Role | 6 | 0 | 0 | 0 | 6 |
| RolePermission | 14 | 0 | 0 | 0 | 14 |
| Room | 10 | 0 | 0 | 0 | 10 |
| RoomService | 38 | 0 | 0 | 0 | 38 |
| Service | 36 | 0 | 0 | 0 | 36 |
| ServiceAnalyte | 72 | 0 | 0 | 0 | 72 |
| ServicePrice | 37 | 0 | 0 | 9 | 46 |
| ShiftDefinition | 2 | 0 | 0 | 0 | 2 |
| SlotReservation | 0 | 0 | 0 | 0 | 0 |
| Specialty | 2 | 0 | 0 | 0 | 2 |
| Staff | 12 | 0 | 0 | 7 | 19 |
| StaffDepartment | 14 | 0 | 7 | 6 | 20 |
| StaffSpecialty | 3 | 0 | 0 | 5 | 8 |
| Symptom | 250 | 0 | 0 | 0 | 250 |
| SystemSetting | 0 | 0 | 0 | 0 | 0 |
| VideoParticipation | 0 | 0 | 0 | 0 | 0 |
| VideoSession | 0 | 0 | 0 | 0 | 0 |
| VitalSign | 1 | 1 | 0 | 50 | 50 |
| WorkAssignment | 96 | 92 | 0 | 460 | 464 |
| WorkSchedule | 20 | 18 | 0 | 36 | 38 |
| flyway_schema_history | 30 | 0 | 0 | 0 | 30 |

---

## DEMO.REBUILD.03 — COMPLETE WRITER WITHOUT V31 — 2026-12-06

**Phạm vi hiện hành:** chủ dự án đã duyệt hoãn STT lưu bền vững. Không03A, không V31/schema/runtime Backend changes. Giữ mã/ID hiện hành; STT chỉ là projection hiển thị theo ngày VN, thời điểm tiếp nhận tăng dần rồi ID. Các phần bên dưới là snapshot các giai đoạn trước, không dùng blocker cũ để ghi đè quyết định mới.

### Kết quả full writer trên clone sạch

- Restore backup COPY_ONLY/CHECKSUM đã VERIFYONLY vào đúng clone `localhost\\MSSQLSERVER01`, catalog `SuncareClinicMigrationTest`; xác minh server/GUID trước khi ghi. RESTORE WITH REPLACE chỉ dùng cho clone disposable đã nhận diện, không DROP schema và không chạy trên nguồn. Schema clone khớp fingerprint nguồn64 bảng/Flyway30, không có counter/ledger/cột STT V31. Clone Test khác instance với nguồn `127.0.0.1,1433`.
- Full writer tạo **60 Appointment +60 Encounter**,30 bệnh nhân (29 mới +demo.patient giữ nguyên),7 staff mới/36 account mới,36 đợt/460 assignment. Trạng thái:38 COMPLETED,10 IN_PROGRESS,2 WAITING_CLS,10 PLANNED. PLANNED chưa có started_at/khám;50 lượt đã bắt đầu có clinical notes, sinh hiệu/snapshot/chẩn đoán.
-30 CLS trên12 Encounter,29 ResultVersion PUBLISHED và1 DRAFT,28 review đúng phiên bản của10 lượt COMPLETED có CLS. Một lượt WAITING_CLS chờ review, một lượt còn thực hiện. LAB30 queue (29 DONE,1 STARTED), nhiều nhân viên/phòng hỗ trợ đúng dịch vụ; không giả xếp hàng SePay.
-30 đơn ISSUED/30 item dùng template DEMO309/Drug85; không tạo thuốc/dịch vụ/chỉ số mới.10 ảnh sao chép đúng bytes/metadata template File219 đã được duyệt vào FileObject SQL, gắn ResultVersion qua ResultAttachment; không có upload file ngoài mới trong task này.
-50 hóa đơn/80 dòng,40 Payment CASH/70 Allocation. Thu7.200.000đ; tổng công nợ1.000.000đ ở10 lượt IN_PROGRESS (2 hóa đơn DRAFT,8 ISSUED chưa trả).38 COMPLETED và2 WAITING_CLS đã hết nợ. Không tạo PaymentEvent/PaymentRequest SePay giả hoặc giao dịch ngân hàng.
-FK/receipt không mồ côi, đúng giá/snapshot/allocation/điều kiện Complete, hạn CLS10 ngày, duty LAB, kết quả/review và snapshot PASS. EMR SQL theo scope COMPLETED Appointment/Encounter ONSITE:38 lượt,28 kết quả PUBLISHED và30 đơn ISSUED; không lộ kết quả của lượt WAITING/DRAFT. Kiểm tra dữ liệu Dashboard theo ngày VN và thứ tự STT SQL PASS. Không gọi đây là kiểm thử HTTP authorization hoặc browser.
-Full transaction rollback, lỗi ngay sau reset và giữa lượt30 đều PASS: fingerprint mọi bảng clone khôi phục trước thử. Replay trong transaction PASS. Hai writer SQL thật cạnh tranh: một tạo60 lượt, một replay tạo0; commit clone rồi kết nối mới replay PASS, payload khác bị từ chối. Sau phép thử commit, restore clone từ backup nguồn và kiểm fingerprint mọi bảng PASS. Khóa import là application lock theo transaction, không thay booking API.
-Đã áp dụng trên clone **11 UPDATE được duyệt** (head141/142/703/704 và StaffDepartment5168/5169/5170/7628/7629/7630/7631), chỉ mở rộng valid_from về05/10/2026 17:00 UTC. ID/valid_to/các term kế tiếp giữ nguyên, không overlap, một dòng phủ toàn kỳ; không xóa nhiệm kỳ hay nhân viên cũ. Thử xong rollback/restore, nguồn chưa thay đổi.

### Manifest SQL cuối theo bảng

**DELETE284 dòng/25 bảng; UPDATE11 dòng/2 bảng; INSERT3.654 dòng/35 bảng.** INSERT bao gồm1.554 audit mới ghi rõ lịch sử DEMO/import; toàn bộ AuditEvent cũ giữ nguyên. UPDATE không cộng vào INSERT. Không có bảng STT/Reservation hoặc schema mới. Reset IDs/composite keys vẫn đúng manifest baseline; không mở rộng xóa ngoài284 dòng.

| Bảng INSERT | Số dòng |
| --- | ---: |
| Account | 36 |
| AccountRole | 36 |
| Appointment | 60 |
| AppointmentEvent | 98 |
| AuditEvent | 1554 |
| ClinicalOrder | 30 |
| ClinicalOrderEvent | 179 |
| ClinicalQueueEntry | 30 |
| ClinicalReview | 28 |
| CommandReceipt | 1 |
| Diagnosis | 50 |
| Encounter | 60 |
| EncounterEvent | 170 |
| EncounterHistorySnapshot | 50 |
| FileObject | 10 |
| Invoice | 50 |
| InvoiceLine | 80 |
| Patient | 29 |
| PatientAllergy | 30 |
| PatientHistory | 30 |
| Payment | 40 |
| PaymentAllocation | 70 |
| Prescription | 30 |
| PrescriptionItem | 30 |
| PrevisitResponse | 60 |
| ResultAttachment | 10 |
| ResultValue | 200 |
| ResultVersion | 30 |
| ServicePrice | 9 |
| Staff | 7 |
| StaffDepartment | 6 |
| StaffSpecialty | 5 |
| VitalSign | 50 |
| WorkAssignment | 460 |
| WorkSchedule | 36 |

Giữ nguyên35 dòng P16/SePay, toàn bộ audit cũ và mọi dòng ngoài reset/11 UPDATE được duyệt, gồm schema/Flyway, danh mục/thuốc/CLS/chỉ số/phòng/khoa/giá cũ, staff/account/role/Admin/config cũ.9 ServicePrice chỉ append khoảng còn thiếu và giá bác sĩ DEMO mới theo số tiền mẫu, không sửa giá cũ. Không kết nối/ghi DB chính. Nguồn chỉ SELECT, fingerprint64 bảng/schema khớp baseline; backup nguồn đã có được VERIFYONLY/restore lại trong lượt này.

### STT và giới hạn kiểm chứng

Encounter: partition ngày VN của Appointment.booked_at, ORDER BY booked_at,e.id. LAB: partition ngày VN của checked_in_at và room_id, ORDER BY checked_in_at,id. Tính trên toàn tập hàng của scope trước lọc/pagination để không đánh số lại mỗi trang. STT hiển thị là trường riêng, không đổi ID/mã Encounter hoặc PK/FK. Thêm/bớt bản ghi có thể đổi số; không bảo đảm không tái dùng/giữ số sau rollback hay đổi quần thể. V31 và các test ledger cũ chỉ là artifact lịch sử, không được thực thi trong phương án này.

Task này cung cấp/kiểm chứng SQL read-model dữ liệu DEMO; **chưa thay UI/API Dashboard hoặc hàng đợi để hiển thị cột STT mới**. Không tuyên bố đã tích hợp STT lưu bền vững hay nghiệm thu giao diện. Browser/API kiểm quyền và in ấn vẫn phải nghiệm thu trên môi trường chạy đúng clone/Test khi bước thực thi được duyệt. Các tool writer hiện chỉ nhận clone GUID; bước04 phải chuẩn bị/review adapter nguồn với guard riêng, không tắt guard clone.

13 model tests PASS, Python compile/diff-check PASS. Không thay frontend/runtime Backend nên không chạy lint/build/Maven/browser trong gói công cụ dữ liệu này. Bằng chứng: `backend/target/demo-full-without-v31.json`, `demo-full-concurrency.json`, và2 báo cáo `demo-without-v31-first.json`/`demo-without-v31-replay.json`. Hash cuối: **de102af09569353ea077174060ad74ca402069363d7595261c0d1196cd403a58**. Đây là hai dry-run SELECT-only kết hợp bằng chứng full SQL clone, không phải hai reset nguồn.

### Việc tiếp theo duy nhất — DEMO.REBUILD.04

Lý do: writer dữ liệu đầy đủ đã được kiểm chứng trên clone đúng schema nguồn; cần phê duyệt thực thi DB Test. Điều kiện trước bất kỳ ghi nguồn: người dùng duyệt04/manifest/hash; xác minh server/DB_NAME/schema/hash không drift; freeze app/writer/webhook Test; backup mới COPY_ONLY/CHECKSUM +VERIFYONLY và rollback cụ thể; adapter nguồn có guard riêng được review; recheck giờ thật/ca của lượt mở (không đổi giờ ca hoặc đồng hồ), quyền/template/capacity. Nguồn chưa được reset và chưa được tự cấp quyền ghi qua task03.

Prompt: “DEMO.REBUILD.04 — Tôi duyệt thực thi reset/rebuild DB Test theo manifest de102af09569353ea077174060ad74ca402069363d7595261c0d1196cd403a58, DELETE284/UPDATE11/INSERT3654. Chỉ SuncareClinicMigrationTest trên instance nguồn đã xác minh, không ghi DB chính. Chuẩn bị adapter có guard riêng và dry-run trước; không bypass guard clone hoặc validation. Freeze Test writers/webhook, kiểm hash/schema/giờ thật, tạo backup mới VERIFYONLY; có drift/thiếu điều kiện thì dừng. Thực thi transaction đúng manifest, giữ35 P16/SePay và toàn bộ AuditEvent/danh mục/tài khoản cũ, không SePay giả. Kiểm60 lượt/tiền/CLS/review/EMR/Dashboard và browser theo quyền; ghi rõ STT chỉ là hiển thị, không lưu bền. Không V31/schema changes. Cập nhật PLAN/MANIFEST/PROGRESS và báo PASS/FAIL/BLOCKED; dừng chờ duyệt.”

---

## DEMO.REBUILD.03 — SIMPLIFIED TENURE SOLUTION — 2026-12-06

**Quyết định mới thay thế đề xuất03A:** không triển khai03A; giữ contract/validation/Backend/schema hiện tại, không tạo V31. Chỉ điều chỉnh dữ liệu DEMO trên clone để kiểm chứng, chưa ghi DB Test nguồn. Các phần trước bên dưới là lịch sử bàn giao.

### Phương án dữ liệu nhiệm kỳ

Giữ nguyên ID và ngày kết thúc, chỉ đưa `valid_from` của các dòng đầu tiên về **06/10/2026 00:00 giờ VN = 05/10/2026 17:00 UTC**. Đây là mở rộng hiệu lực về trước trong kỳ DEMO được duyệt, không xóa dòng, không thu hẹp khoảng hiệu lực cũ hoặc thay đổi hiệu lực sau kỳ DEMO. Không cần gộp dòng kế tiếp. Một dòng đầu tiên sẽ phủ toàn bộ06/10–06/12, đúng validation hiện tại.

| Account | Staff | Khoa | Nhiệm kỳ cập nhật | Giữ ngày kết thúc, giờ VN | Phân khoa cập nhật |
| --- | --- | --- | --- | --- | --- |
| demo.doctor (8201) | 4402 | DEMO_CLINIC3077 | 141 | 09/12/2026 00:00 | 5168 |
| demo.labhead (8202) | 4403 | DEMO_LAB3078 | 142 | 09/12/2026 00:00 | 5169 |
| demo.task01.xn.head (11668) | 7140 | XN503 | 703 | 01/01/2027 00:00 | 7629 |
| demo.task01.cdha.head (11670) | 7142 | CDHA502 | 704 | 01/01/2027 00:00 | 7631 |

Phân khoa LAB thực hiện cần mở rộng tương tự: IDs5170 (Staff4404/DEMO_LAB),7628 (7139/XN),7630 (7141/CDHA). Tổng đề xuất **4 UPDATE nhiệm kỳ +7 UPDATE phân khoa**, không DELETE/INSERT nhiệm kỳ. Giữ nguyên nhiệm kỳ kế tiếp677/678 và phân khoa6895–6897, tài khoản/nhân viên/role, mọi khoảng sau06/12. Login trong bảng đã đối chiếu DB.

Không có FK trực tiếp trỏ DepartmentHeadAssignment; phụ thuộc theo khoảng thời gian vẫn được xét. Lịch DEMO18 đợt thuộc reset và các khoảng cũ vẫn được phủ sau mở rộng; kiểm tra overlap theo khoa cho nhiệm kỳ và theo staff cho phân khoa trước UPDATE. P16/SePay/AuditEvent không được sửa. Đây là đề xuất UPDATE có phạm vi ID rõ ràng, chưa cho phép áp dụng nguồn.

### Blocker còn lại: writer/STT phụ thuộc schema đã bị loại

DB nguồn hiện không có `Encounter.business_day/daily_number`, `ClinicalQueueEntry.business_day/daily_number` hoặc ledger/counter STT của V31. `sql_writer.py` hiện gọi reserve/attach và ghi các cột này; các bằng chứng cũ được tạo trên clone đã có schema thử nghiệm V31. Vì quyết định mới cấm đổi schema/V31/Backend, **không được chạy full writer cũ rồi coi PASS là tương thích nguồn**. Lượt này không áp dụng hay tạo V31; file đề xuất cũ chỉ là artifact lịch sử, không thuộc phương án thực thi.

STT mỗi ngày bắt đầu1, bất biến và không tái sử dụng sau rollback chưa được API nguồn triển khai. IDENTITY/id hiện tại không chứng minh các yêu cầu STT ngày/phòng đó. Không thay bằng ROW_NUMBER tính lại hoặc tắt kiểm tra để báo PASS. Cần chốt lại phạm vi STT trước khi hoàn thiện full writer theo schema hiện tại.

### Bàn giao và việc tiếp theo

Chưa reset/rebuild nguồn, không ghi DB chính, không sửa contract/validation/Backend/migration/giờ ca. Xóa dự kiến vẫn284 dòng/25 bảng; UPDATE đề xuất11 dòng/2 bảng; INSERT đầy đủ chưa chốt. Mẫu2274 INSERT trước đây không phải tổng bộ60 lượt.

**Kết quả lượt này:** clone SQL kiểm36/36 khoảng đợt đều có đúng một nhiệm kỳ và một phân khoa trưởng khoa phủ trọn; role DOCTOR/DEPARTMENT_HEAD và account/staff ACTIVE PASS.7 phân khoa nhân viên cũ phủ toàn kỳ PASS. Không phát sinh overlap; chỉ11 dòng được phép đổi valid_from và rowversion, các payload khác giữ nguyên. Rollback xong fingerprint mọi bảng clone khớp trước thử, gồm AuditEvent/P16/SePay. Đây là predicate SQL giống repository hiện tại, **chưa phải** nghiệm thu HTTP publish/toàn bộ phân công nhân viên mới/full workflow. Phương án đã gỡ blocker nhiệm kỳ trên clone, chưa áp dụng nguồn.

Hai dry-run read-only của phương án nhiệm kỳ khớp byte/hash: **`96e153e63c88f445ce92143217cdd459fe708a1f4d9909b7e9226bd5d1814110`**, parent `513c6e8a0e7da9adfd77bec8389ad26ce7d24d1f22a7f35ce32331d5405c1a39`. Evidence: `backend/target/demo-simplified-tenure.json`, `demo-simplified-first.json`, `demo-simplified-replay.json`. Không gọi đây là full-writer dry-run. Source64 bảng/schema không drift. Backup đã xác minh ở lượt cũ giữ nguyên, chưa restore clone sạch hoặc VERIFYONLY lại trong lượt này.

**Việc tiếp theo duy nhất: DEMO.REBUILD.03 — chốt STT và hoàn thiện writer theo schema hiện tại.** Chưa đề xuất04 vì chưa đủ PASS. Điều kiện: xác nhận tạm hoãn yêu cầu STT ngày/phòng và giữ ID hiện hành trong đợt rebuild (nếu vẫn giữ lệnh cấm schema/Backend), hoặc cung cấp quyết định khác giải quyết mâu thuẫn; chưa được thay scope tự động.

Prompt trình duyệt: “Tiếp tục DEMO.REBUILD.03 theo phương án11 UPDATE nhiệm kỳ/phân khoa DEMO đã kiểm thử. Tôi duyệt tạm hoãn STT ngày/phòng, giữ mã/ID hiện hành trong đợt rebuild; không V31, không schema/Backend/validation/contract changes. Hoàn thiện writer tương thích schema nguồn, kiểm full60 Appointment/Encounter trên clone sạch khôi phục backup nguồn, kiểm FK/tiền/CLS/review/queue/EMR/rollback/idempotency và các ID hiện hành; dry-run2 lần, chốt số DELETE/UPDATE/INSERT và hash. Không reset/rebuild DB nguồn hoặc ghi DB chính. Chỉ đề xuất04 nếu mọi điều kiện trong phạm vi được duyệt PASS; dừng chờ duyệt.”

---

## DEMO.REBUILD.03 FINALIZATION — 2026-12-06 — STOP: cần quyết định nhiệm kỳ

Đã đối chiếu lại DB Test bằng SELECT-only: fingerprint dữ liệu64 bảng khớp manifest hiện tại. Chưa chạy writer, migration, reset hoặc ghi dữ liệu trong lượt finalization này. Các kết quả SQL clone bên dưới thuộc lượt REBUILD.03 trước, không phải kiểm thử lại ở lượt này.

### Bốn đợt bị chặn và nhiệm kỳ thực tế

Khoảng cần phủ cho mọi đợt: **[30/11/2026 00:00, 07/12/2026 00:00) Asia/Saigon**, tương ứng **[29/11 17:00, 06/12 17:00) UTC**. Ngày kết thúc06/12 bao gồm cả ngày.

| Đợt symbolic | Khoa | Staff trưởng khoa | Nhiệm kỳ cũ ID | Khoảng nhiệm kỳ cũ (giờ VN, đầu gồm/cuối loại) | Phần có thể bổ sung không chồng lấn |
| --- | --- | --- | --- | --- | --- |
| week:8:department:3077 | DEMO_CLINIC | 4402 | 141 | 05/12 00:00–09/12 00:00 | 06/10 00:00–05/12 00:00 |
| week:8:department:3078 | DEMO_LAB | 4403 | 142 | 05/12 00:00–09/12 00:00 | 06/10 00:00–05/12 00:00 |
| week:8:department:503 | XN | 7140 | 703 | 06/12 00:00–01/01/2027 00:00 | 06/10 00:00–06/12 00:00 |
| week:8:department:502 | CDHA | 7142 | 704 | 06/12 00:00–01/01/2027 00:00 | 06/10 00:00–06/12 00:00 |

Các khoảng bổ sung là đề xuất, chưa INSERT. Phân khoa StaffDepartment cũng cần khoảng bổ sung tương ứng và phải thỏa validation; không chỉ bổ sung DepartmentHeadAssignment.

**Không có phương án chỉ INSERT nhiệm kỳ mà thỏa đồng thời tất cả ràng buộc hiện hành.** `WorkScheduleRepository.headCoversPeriod` yêu cầu một dòng nhiệm kỳ của actor phủ toàn khoảng đợt. `StaffAssignmentService` kiểm overlap theo department_id, nên thay staff khác vẫn không được tạo nhiệm kỳ chồng khoảng. Bất cứ dòng mới nào phủ cả30/11–06/12 đều giao với nhiệm kỳ cũ trong bảng trên; dòng mới kết thúc ở biên nhiệm kỳ cũ thì không phủ trọn tuần. Nhiệm kỳ nối tiếp của4402/4403 IDs677/678 từ09/12 được giữ nguyên và không giải quyết tuần này. Contract phân lịch mục quyền cũng giữ yêu cầu nhiệm kỳ phủ trọn đợt; không tự đổi validation để khớp dữ liệu.

### Phương án trình duyệt, chưa triển khai

Đề xuất giữ36 đợt và mọi dòng lịch sử, nhưng **thay đổi hợp đồng nghiệp vụ có chủ đích**: cho phép các khoảng nhiệm kỳ liền kề, không gap, cùng staff/khoa hợp lại phủ trọn đợt; tương tự phân khoa nếu cần. Vẫn yêu cầu actor có nhiệm kỳ hiện tại, đúng role/permission, khóa chống race và kiểm lại khi ghi; không cho nhiệm kỳ của nhiều staff ghép quyền. Khi được duyệt, cập nhật contract, các caller/guard quản lý lịch và catalog, UI nếu có giả định liên quan, tests biên UTC/VN, gap/overlap, thu hồi quyền/concurrency, rồi mới thêm các khoảng DEMO trên clone. Đây là thay đổi nghiệp vụ, không phải bỏ kiểm tra để chạy seeder.

Nếu không duyệt thay đổi hợp đồng này, giữ36 đợt + nhiệm kỳ cũ + một nhiệm kỳ/đợt đồng nghĩa rebuild tiếp tục BLOCKED. Không tự tách40 đợt hoặc sửa ngày lịch sử.

### Trạng thái bàn giao finalization

- Writer: có kế hoạch60 Appointment/Encounter, nhưng **chưa nghiệm thu full60**; không khẳng định đủ mọi clinical note/EMR/invariants cho toàn cohort. Mẫu8 Encounter/24 CLS trước đây PASS trên clone.
- STT: **chưa tích hợp API booking/Encounter thực tế**. Proposal V31 và allocator chỉ đã thử clone ở lượt trước; chưa áp dụng DB nguồn.
- Xóa dự kiến284 dòng/25 bảng; tổng INSERT đầy đủ **chưa xác định**, không dùng2274 dòng mẫu làm tổng cuối.
- Nguồn dữ liệu không drift ở kiểm tra lượt này; manifest bổ sung bằng chứng blocker và có hash mới, parent giữ hash cũ. Reset scope, dữ liệu bảo toàn, migration và backup không thay đổi; chưa VERIFYONLY backup lại trong lượt này.
- Hash finalization: `513c6e8a0e7da9adfd77bec8389ad26ce7d24d1f22a7f35ce32331d5405c1a39`; parent REBUILD.03: `7dc1dc41d36fcf571d8273c70764cb2a13fe2efa7a9978c8e59edefcf3026027`. Không gọi đây là dry-run full writer hai lần; đây là cập nhật manifest sau kiểm chứng read-only và điều kiện dừng.
- Không chạy full writer, kiểm thử ứng dụng hay migration khi đã gặp điều kiện dừng do người dùng quy định. Không đề xuất thực thi DEMO.REBUILD.04 khi chưa đủ PASS.

**Việc tiếp theo duy nhất: DEMO.REBUILD.03A — duyệt và triển khai hợp đồng nhiệm kỳ liên tục.** Lý do: giải quyết mâu thuẫn mà vẫn giữ36 đợt và lịch sử. Điều kiện: chủ dự án duyệt rõ thay đổi từ một dòng sang hợp các dòng liền kề cùng staff/khoa; chưa cho phép source reset/migration.

Prompt trình duyệt: “DEMO.REBUILD.03A — Tôi duyệt cho phép các nhiệm kỳ/phân khoa liền kề cùng staff và khoa, không gap, hợp lại phủ trọn đợt; giữ nguyên36 đợt và mọi nhiệm kỳ cũ. Cập nhật contract và validation nhất quán, giữ quyền hiện tại và kiểm dưới khóa; không bypass. Kiểm thử gap/biên UTC-VN/overlap/race trên clone, bổ sung các khoảng DEMO không chồng lấn trên clone để kiểm chứng. Không reset/rebuild hoặc áp dụng migration DB Test nguồn, không ghi DB chính. Cập nhật PLAN/MANIFEST/PROGRESS, báo kết quả và dừng chờ duyệt.”

---

## DEMO.REBUILD.03 — 2026-12-06: SQL độc lập PASS; rebuild BLOCKED

Quyết định người dùng: **Giữ đúng 36 đợt và nguyên nhiệm kỳ cũ; báo BLOCKED phần rebuild, chỉ hoàn tất các kiểm thử độc lập.**
Không reset/rebuild/migration DB Test nguồn; không kết nối DB chính. Các mục REBUILD.02 bên dưới là snapshot cũ; phần này thay thế kết luận về writer và kiểm thử SQL.

- Writer lịch sử riêng đã triển khai và kiểm thử trên clone SQL2022 `localhost\MSSQLSERVER01`, catalog `SuncareClinicMigrationTest`, có chặn DB_NAME/server/GUID trước DML. DB Test nguồn chỉ SELECT và backup COPY_ONLY/CHECKSUM.
- Giữ nguyên 36 đợt/9 nhóm tuần. 32 đợt đầu được kiểm thử SQL; 4 đợt 30/11–06/12 BLOCKED vì `WorkScheduleRepository.headCoversPeriod` yêu cầu **một nhiệm kỳ phủ trọn đợt**. Không gộp nhiệm kỳ, không sửa term cũ, không tách thành40 đợt. Phân khoa/nhiệm kỳ/giá bổ sung chỉ thử append trên clone rồi rollback.
- Mục tiêu model:30 bệnh nhân,60 Appointment/Encounter,30 CLS trên12 Encounter;38 COMPLETED,10 IN_PROGRESS,2 WAITING_CLS,10 PLANNED. 36 đợt/460 assignment chỉ là kế hoạch; toàn bộ60 lượt chưa nghiệm thu SQL.
- Manifest xóa chính xác: **284 dòng/25 bảng**. Tạo SQL đầy đủ: **chưa chốt**, do blocker. Mẫu độc lập thực tế: **2274 dòng/36 bảng**,32 đợt/408 assignment,8 Encounter COMPLETED/24 CLS; tất cả dữ liệu nghiệp vụ rollback. Không dùng số dòng virtual model làm manifest INSERT cuối.
- Bảo toàn35 dòng nghiệp vụ P16/SePay theo reset.protectedRoots v? t?ng b?ng reset.tables; giữ toàn bộ AuditEvent cũ, PaymentEvent, schema/Flyway V30, danh mục thuốc/CLS/chỉ số/dịch vụ/giá/phòng/khoa, account/staff/role/permission/Admin/cấu hình. Hash64 bảng nguồn và schema khớp baseline REBUILD.02.
- PatientAllergy dùng nhánh `allergen_id=NULL`, `other_note`, severity UNKNOWN; không tạo danh mục dị ứng. Mẫu có30 history/30 allergy cho cohort; không sửa bệnh sử cũ. Rx/CBC/ảnh dùng lại dữ liệu DEMO đã duyệt; phải kiểm lại quyền tái dùng cohort trước source apply.
- SQL mẫu PASS: FK và receipt không mồ côi; giữ nguyên các dòng ngoài reset; hóa đơn/giá/allocation/tiền mặt3.360.000đ, công nợ0; kết quả PUBLISHED và review đúng version; điều kiện Complete và duty LAB. Không tạo giao dịch ngân hàng giả. Đây là kiểm thử writer lịch sử, chưa thay nghiệm thu API/browser.
- PASS rollback sau reset, giữa transaction, thiếu review, sai allocation, sửa STT; hash dữ liệu nghiệp vụ clone phục hồi. Replay trong transaction và receipt qua kết nối mới PASS. Bộ runner dùng attempt mới mỗi lần vì reservation VOID không được tái dùng.
- STT: đề xuất `backend/scripts/demo_rebuild/proposed_V31__daily_number_reservations.sql`, ngoài thư mục Flyway. DDL rollback và áp dụng clone PASS;24 request đồng thời unique1..24, replay ổn định, VOID không tái dùng, số tiếp25; LAB tách ngày/phòng, trigger khóa STT đã cấp. Reservation commit riêng nên rollback nghiệp vụ vẫn giữ số đã cấp. Chưa tích hợp booking API/UI, chưa áp dụng nguồn; không sửa V1–V30.
- Backup mới: `D:\Nam_4\Project_1\SuncareDemoValidation\Rebuild03-20261206\source-copy-only.bak`; SHA256 `23c42723e32d49ce5e14f132fc2fe455a787a31a64cb823ef26d16c507dfd8f2`. COPY_ONLY/CHECKSUM, VERIFYONLY và restore clone PASS. Clone giữ lại để xem; reservation/VOID kiểm thử còn trên clone. Rollback transaction nguồn là phương án đầu tiên khi chưa commit; sau commit muốn restore phải dừng writer/webhook, xác nhận đúng server/Test, kiểm backup và được duyệt riêng. Không có lệnh restore đè tự động.
- Dry-run cuối2 lần SELECT-only giống byte/hash: **`7dc1dc41d36fcf571d8273c70764cb2a13fe2efa7a9978c8e59edefcf3026027`**; parent baseline `15f9b8da4f1d18cc9b3e788ada636c4159c4d7ce4e10017f5af1ded452c2ea83`. Trạng thái `INDEPENDENT_SQL_PASS_FULL_REBUILD_BLOCKED`, `readyForSourceExecution=false`. Đây là manifest phạm vi xóa + bằng chứng mẫu, chưa phải manifest SQL tạo đầy đủ được phép thực thi.
-13 model tests PASS. Không sửa frontend/backend runtime nên không chạy lint/build/Maven/browser cho gói công cụ SQL này. Xem bằng chứng `backend/target/demo-rebuild03-*.json`; report đầy đủ nằm trong compact manifest đã cập nhật.

### Mapping36 đợt (ID là symbolic key, chưa INSERT nguồn)

| STT | Đợt/khoa | Từ | Đến | SQL |
| --- | --- | --- | --- | --- |
| 1 | week:0:department:3077 | 2026-10-06 | 2026-10-11 | CLONE_SAMPLE_PASS |
| 2 | week:0:department:3078 | 2026-10-06 | 2026-10-11 | CLONE_SAMPLE_PASS |
| 3 | week:0:department:503 | 2026-10-06 | 2026-10-11 | CLONE_SAMPLE_PASS |
| 4 | week:0:department:502 | 2026-10-06 | 2026-10-11 | CLONE_SAMPLE_PASS |
| 5 | week:1:department:3077 | 2026-10-12 | 2026-10-18 | CLONE_SAMPLE_PASS |
| 6 | week:1:department:3078 | 2026-10-12 | 2026-10-18 | CLONE_SAMPLE_PASS |
| 7 | week:1:department:503 | 2026-10-12 | 2026-10-18 | CLONE_SAMPLE_PASS |
| 8 | week:1:department:502 | 2026-10-12 | 2026-10-18 | CLONE_SAMPLE_PASS |
| 9 | week:2:department:3077 | 2026-10-19 | 2026-10-25 | CLONE_SAMPLE_PASS |
| 10 | week:2:department:3078 | 2026-10-19 | 2026-10-25 | CLONE_SAMPLE_PASS |
| 11 | week:2:department:503 | 2026-10-19 | 2026-10-25 | CLONE_SAMPLE_PASS |
| 12 | week:2:department:502 | 2026-10-19 | 2026-10-25 | CLONE_SAMPLE_PASS |
| 13 | week:3:department:3077 | 2026-10-26 | 2026-11-01 | CLONE_SAMPLE_PASS |
| 14 | week:3:department:3078 | 2026-10-26 | 2026-11-01 | CLONE_SAMPLE_PASS |
| 15 | week:3:department:503 | 2026-10-26 | 2026-11-01 | CLONE_SAMPLE_PASS |
| 16 | week:3:department:502 | 2026-10-26 | 2026-11-01 | CLONE_SAMPLE_PASS |
| 17 | week:4:department:3077 | 2026-11-02 | 2026-11-08 | CLONE_SAMPLE_PASS |
| 18 | week:4:department:3078 | 2026-11-02 | 2026-11-08 | CLONE_SAMPLE_PASS |
| 19 | week:4:department:503 | 2026-11-02 | 2026-11-08 | CLONE_SAMPLE_PASS |
| 20 | week:4:department:502 | 2026-11-02 | 2026-11-08 | CLONE_SAMPLE_PASS |
| 21 | week:5:department:3077 | 2026-11-09 | 2026-11-15 | CLONE_SAMPLE_PASS |
| 22 | week:5:department:3078 | 2026-11-09 | 2026-11-15 | CLONE_SAMPLE_PASS |
| 23 | week:5:department:503 | 2026-11-09 | 2026-11-15 | CLONE_SAMPLE_PASS |
| 24 | week:5:department:502 | 2026-11-09 | 2026-11-15 | CLONE_SAMPLE_PASS |
| 25 | week:6:department:3077 | 2026-11-16 | 2026-11-22 | CLONE_SAMPLE_PASS |
| 26 | week:6:department:3078 | 2026-11-16 | 2026-11-22 | CLONE_SAMPLE_PASS |
| 27 | week:6:department:503 | 2026-11-16 | 2026-11-22 | CLONE_SAMPLE_PASS |
| 28 | week:6:department:502 | 2026-11-16 | 2026-11-22 | CLONE_SAMPLE_PASS |
| 29 | week:7:department:3077 | 2026-11-23 | 2026-11-29 | CLONE_SAMPLE_PASS |
| 30 | week:7:department:3078 | 2026-11-23 | 2026-11-29 | CLONE_SAMPLE_PASS |
| 31 | week:7:department:503 | 2026-11-23 | 2026-11-29 | CLONE_SAMPLE_PASS |
| 32 | week:7:department:502 | 2026-11-23 | 2026-11-29 | CLONE_SAMPLE_PASS |
| 33 | week:8:department:3077 | 2026-11-30 | 2026-12-06 | BLOCKED_HEAD_TERM |
| 34 | week:8:department:3078 | 2026-11-30 | 2026-12-06 | BLOCKED_HEAD_TERM |
| 35 | week:8:department:503 | 2026-11-30 | 2026-12-06 | BLOCKED_HEAD_TERM |
| 36 | week:8:department:502 | 2026-11-30 | 2026-12-06 | BLOCKED_HEAD_TERM |

### Manifest xóa và INSERT mẫu SQL theo bảng

```json
{
  "delete": {
    "fkBeforeAfter": "PASS",
    "protectedRoots": [
      [
        "PaymentEvent",
        305
      ],
      [
        "PaymentEvent",
        306
      ],
      [
        "PaymentEvent",
        307
      ],
      [
        "PaymentEvent",
        315
      ],
      [
        "WorkSchedule",
        3569
      ],
      [
        "WorkSchedule",
        3570
      ]
    ],
    "receiptBeforeAfter": "PASS",
    "selfReferencePolicy": "successors first, never disable FK or null references",
    "simulationOnly": true,
    "tables": [
      {
        "currentRows": 15,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 15,
        "protectedOperationalIds": [],
        "table": "Account"
      },
      {
        "currentRows": 22,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 22,
        "protectedOperationalIds": [],
        "table": "AccountRole"
      },
      {
        "currentRows": 0,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "Allergen"
      },
      {
        "currentRows": 5,
        "deleteIds": [
          2211,
          2212,
          2828,
          2829
        ],
        "deleteRowHashes": {
          "2211": "99ca0773875adcca03b7342c33e8cccc2c42bc4cf497e01bcd85ee54b486be8f",
          "2212": "4b989b847ac85a42d6163877650237dfaf54cb83c21abc9cef6b3460ad6ceb6f",
          "2828": "523fd79878d3c797d0005dddd92df34007a6bd09c38199ff2617f7950287806c",
          "2829": "f41c4e42caa0462fc595be1081cfa15b5cce8b652a68dff52e35cb9745264520"
        },
        "deleteRows": 4,
        "keepRows": 1,
        "protectedOperationalIds": [
          2820
        ],
        "table": "Appointment"
      },
      {
        "currentRows": 7,
        "deleteIds": [
          2224,
          2225,
          2597,
          2598,
          2599,
          2600
        ],
        "deleteRowHashes": {
          "2224": "a83370e5c21d1c16cc0d03dd0ba19118b52f56d18b10abff44e1928e8b361bd7",
          "2225": "7b7579b6aaea9ea04488d7ecfad48f76dcd04e101e110024f0360c6229310fd0",
          "2597": "8ba08681f988f1993283e55b5b6473721e9c96358295e33e1d76a8d230166fb1",
          "2598": "bed760bd63485c7171209a40b80d92043b4303fb7e9642ee7f38b8424d46dc82",
          "2599": "95e567ca5b62071029414268c7e85f3c79e84acd13f8cfc5164fa079032c84c0",
          "2600": "cedf67bee3152c3c2fbe07f1d8afc1af55d631ad43e14fbba4003c8be0e0d9d2"
        },
        "deleteRows": 6,
        "keepRows": 1,
        "protectedOperationalIds": [
          2589
        ],
        "table": "AppointmentEvent"
      },
      {
        "currentRows": 16114,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 16114,
        "protectedOperationalIds": [],
        "table": "AuditEvent"
      },
      {
        "currentRows": 158,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 158,
        "protectedOperationalIds": [],
        "table": "AuthToken"
      },
      {
        "currentRows": 0,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "BookingHold"
      },
      {
        "currentRows": 6,
        "deleteIds": [
          1977,
          1978,
          2345,
          2346
        ],
        "deleteRowHashes": {
          "1977": "2a43620b4a39a8b2994504e5be3f44ecf6157a6a6691580b7e173f48732a73f6",
          "1978": "451e9b6f767d43d8e43328dd06967eaf8edca9ef7decab4cd9e29ea8dc7974f8",
          "2345": "4be53eab4857cb53df2f889bff192c50f0adc737ca845776913e0434a7b262ca",
          "2346": "08b9ea507a7c4b9af3af61c207b21e35732016e4533fbc93dafe944fab1c3708"
        },
        "deleteRows": 4,
        "keepRows": 2,
        "protectedOperationalIds": [
          2343,
          2344
        ],
        "table": "ClinicalOrder"
      },
      {
        "currentRows": 18,
        "deleteIds": [
          4690,
          4691,
          4692,
          4693,
          5546,
          5547,
          5548,
          5549,
          5550,
          5551,
          5552,
          5553,
          5554,
          5555,
          5556,
          5557
        ],
        "deleteRowHashes": {
          "4690": "ef30cc7a80e2d4eadd6738496b95a5818c7ea397345b0e82bcfd03dd8f0439da",
          "4691": "a25abfeddd85f709da2b36f5c6d194f874054715e2e0a79b4d83a236fb2ce4b2",
          "4692": "4776df133cb043f1282ec7658934812b4b9108c5592709b1fe7b7e6f8411c652",
          "4693": "7bf9b8216c109427467edfc3f26ea522b6bff564d62cd62c3f1c62c13fde72e0",
          "5546": "e2d0b2105c6ec602834aece1b93146afe76bd298e1d1b1bb16f2b9e6320f33f5",
          "5547": "6b206874fbd2d9551027795028afb93a1e69d7e911a9404a619a79585b676b64",
          "5548": "e4bf72663b0af9cc063449bbc0f5ac989e9a76e562178381d15182be7ea69b34",
          "5549": "d17eac69989687bfc53c1decb80d2d86643c7f1b4b89867bdf07d9ed1a0b9a10",
          "5550": "bb2c0030d2f3e2c2555af5b1f949fd5cb3ba24b7a8235b3777a6cf2546bc2a23",
          "5551": "74cd4b3c8f22fcd7ff34fefc0297244c8e1827d23e6a812725875b9be9389c5b",
          "5552": "92a0fc3fbc943c918fd38063bd51e1a0a61865b4d036026603ccdd073d92bd37",
          "5553": "5b5177ee1ac06a8d623a652a564cefe53ec131215a6715267f49b97a974e31b2",
          "5554": "6210105c5b8cd7ea3ab4141b427a8974a786440b8a327ca143652178f0792a85",
          "5555": "82c23b5ac442e45b4506c48aa3bbdd7f906ba5ad084100be5071bd8f7745880e",
          "5556": "387808f35c823690198c28807e83a168e047e687a79eb9cbf4df4a21e84664a1",
          "5557": "ce6c741c53822bacf98d0c0e1af577847168b96792937c87e9934cbe139a6136"
        },
        "deleteRows": 16,
        "keepRows": 2,
        "protectedOperationalIds": [
          5544,
          5545
        ],
        "table": "ClinicalOrderEvent"
      },
      {
        "currentRows": 2,
        "deleteIds": [
          546,
          547
        ],
        "deleteRowHashes": {
          "546": "b7f664734728837d5c798995509f92d30347d5eccf6f81bfd4f458e064004ec8",
          "547": "90cc8dac872d9eef916d98dd61ee23cf9eea424dd2bb7cf9e0a136de77067d38"
        },
        "deleteRows": 2,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "ClinicalQueueEntry"
      },
      {
        "currentRows": 2,
        "deleteIds": [
          274,
          275
        ],
        "deleteRowHashes": {
          "274": "30051e8922633be5863154f16db45efeff2b094f366931c88afc2b5d594fb1d5",
          "275": "ee1c0a23a15dc1e5cf445db0856d5ae894efd0d06f031e1399bb9c43c0a714f6"
        },
        "deleteRows": 2,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "ClinicalReview"
      },
      {
        "currentRows": 75,
        "deleteIds": [
          9804,
          9805,
          9806,
          9807,
          9808,
          11691,
          11692,
          11693,
          11694,
          11695,
          11696,
          11697,
          11698,
          11699,
          11700,
          11701,
          11702,
          11703,
          11704,
          11705,
          11706,
          11707,
          11708,
          11709,
          11710,
          11711,
          11712,
          11713,
          11714,
          11715,
          11716,
          11717,
          11718,
          11719,
          11720,
          12986,
          12987,
          12988,
          12989,
          12990,
          12991,
          12992,
          12993,
          12994,
          12995,
          12996,
          12997,
          12998,
          12999,
          13000,
          13001,
          13002,
          13003,
          13004,
          13005,
          13006,
          13007,
          13008,
          13009,
          13010,
          13011,
          13012,
          13013,
          13014,
          13015,
          13016,
          13017,
          13018,
          13019
        ],
        "deleteRowHashes": {
          "11691": "dafc48799c742ecfbd8712df6b19ced513d2f0ef3740240c6c1ed0174581ee81",
          "11692": "61f549c99613bb421b1d6251ace436ba5e99e36d23d1025e9c16c76d8bbc7f28",
          "11693": "66988de91f19593220e01d6700a77c5c513de27c10ff8c71467655f37e89c46b",
          "11694": "4d1e93da08476048a0e088bc167a148b9d8ea44d2e09bf3f25840a6534e28c26",
          "11695": "4a02c0d41ea9b75fada93149324ff9fba38f35a9f582c4be652ce3bc3ad1d85f",
          "11696": "4c5bacdf9ee5a8f884fabd6c88b8dd1e85e1c1c013c0551247809b2481b8e3ea",
          "11697": "9d4622c584ca48547627f7fc9e22348f75c46944a5c080e8b05f9b65f062ac6b",
          "11698": "3ce59dba8f1236a4dbc7d9a5e4912654968238ae5e0297e20e1b3ae25b5ad72e",
          "11699": "fa9692a29c2c008463d4e6293991e814382df291fc980afd7b11a2f3b132f4b1",
          "11700": "27ca8b9ac47b595c0ab00348f075a2d69be36171ca29fc8fab3e913334c917c5",
          "11701": "14494f7c51f698c6abb0198d142852b224bd608a67554b81eec19d86a0e64641",
          "11702": "8af1134f7479d4338ef44847f8f5db4e5f5e2178556290298daf4a120760ba71",
          "11703": "dfc70831a6ecfa8bdf15f66eb15da2cc4d4ba84ca0974b4e8574935c5873c3fb",
          "11704": "ca683d27e2795a3dc2198a2d08b6425f596dc007cd7065271c5c154c0c55e0d6",
          "11705": "901aa9c8c79d50bf7d98132cda68fe90e7b3210150452a1af122e4e441ee131a",
          "11706": "2b70f29d4850d35c411ecc194dd4c428c01bf6d648c00c895c8d9ae66d856390",
          "11707": "e6bcbd662e6827a4bfb815cf33f9c54e034a16342b240723ac3def99f457c4bf",
          "11708": "07e97749971b1e5e40da37c11eee7accac4c20000137551519cae7253deb0675",
          "11709": "3edb756489ac092aa8a5c3ca5416d57400ee07b23a0e89166dba436ab761aa68",
          "11710": "bc0d0b2228f5c0d9ad131fd236693ab629d00be75049a156fec1036e6add1b58",
          "11711": "5b4b30c7c9b39cb3e7913c15f999ea789bf2971eabe606f9f69aa49f0293e752",
          "11712": "f07114f34a2961832ad16401f7f1d619f6cbf21f8df63e336952df2b69432d43",
          "11713": "2b3e850367133fcc527fb7ebe557f32d53ec92326568cc80d9057e865cfec6e0",
          "11714": "d4f31360d57a7788af3cb3c06214936bc06bba70bdf1ef6bcc282a2287f48c4b",
          "11715": "75aa19abec4509d121bfde77762c97145d972516039f668d3c5860a3eed8e22a",
          "11716": "581fb5a08144fedabfc8bd689d8524d368ead547a29a7cc3749b8a0d04912321",
          "11717": "88925cfc8033360047c1cd0202704292a3654872c51e04afdf1832f2d672e6dc",
          "11718": "b4d8c66734a71edf19240a09a677476236dac5639f36af64bf31004ca393acd9",
          "11719": "f330e30223ec0e8ba571705335a9a260af37cea59904f4bed3d85759d9af46dc",
          "11720": "b4e4de22ef73e8b5d8ac878f9877256ac0ad01e104b5b724199e13ba58763bbd",
          "12986": "ff9ad598dc5b6afa1b5c085bd6a221ec42fae860366073331143e12ab74ad08c",
          "12987": "6f5e4622a243975356aeca6daab31dd4a6833ae2fafee8e4b797f23b44d01509",
          "12988": "31c6a9d221eb8061ee043d02914ab9d3820201fb1d4674be994f6f8c44edf65e",
          "12989": "261855898b9883e54418994aa74619a45799cbd84a2059e318bd937a2f4c384f",
          "12990": "c6acb4cc9c6ac800508682e7feabc5746be8db63dffc7d78d187118390b4c4f6",
          "12991": "d14c0e584a9f73ad6a38044d68163a6ddbde0557cbf9b1270258092e0ddc76c7",
          "12992": "c91b14c59f7b1b4c5c270d50ab2aa403afa11459f05cea40c1a2a698b596c2a1",
          "12993": "c3898b6de8e1ed820bd5cbcb81596a5311972faa08dd3e012e85da3d4e86f7c5",
          "12994": "a42e2794e5be0db01b54044e72e02c8a9f67b79d3a9e459383d02e3e1462ccfb",
          "12995": "4a9fe0994819433109b8b2dc4dedbf6e26fa0f8f090dcd0fba7dd98338d1468b",
          "12996": "0f92d5e0011569a5d8e4c64fd02e90de1208842b14e3703d3165fa1de381ecde",
          "12997": "684b33de1c9882a649535fe086380f01f6e1997937b220197335c1cfe5c14a52",
          "12998": "2c453f6f65c6fd455f6063bfee4f40eb06628c276031d11f9860a5a00f77200f",
          "12999": "5644fbfac700e57ec0eb742d0d1d2687832877b2b6dd8e982416216ee9eb388b",
          "13000": "8fb40914f14ea919e2bba7ed554a2be006d0f46e505557b1f85463f7f7109e87",
          "13001": "aa5db599fbac4aad1200e6d1c86941da9b78679f8284f47e561b63af181d8466",
          "13002": "b9d0f755a9deca1429e28390684d27e96dd5f121c2c4d06baec6396f7166c144",
          "13003": "69aa34ba45a870cc1fc5f885f6dca1fe1cb42be638da234944f7a96b539315b5",
          "13004": "45a2132a12b825cb32a4f8aeedafd2a30b97f20a942613bca41d3abb71566c30",
          "13005": "50b74f81405dc1762bbe76c7898af21037bab270b98f62b46b3f7fc980c9352e",
          "13006": "be585c3fcb8b2bf23cf26302939ac1afd8bdc3bfa5a43893f3dd953a7966b057",
          "13007": "acfdaa7273b9dbce2bdacd6b9fbe9802630ce1e45c8edbc9160ab3aa73c70509",
          "13008": "7ffe360776005b99ffb1439a5ab2f946cdc6729e2ac5211e0ed8cd46259b8977",
          "13009": "8021703cc399a5f6b9cdcbe6b297cb95f159ccf5644eaa1346a6d79efb3d5ddb",
          "13010": "bb7dafeec78732801cb38d9f4f300663dd95ed06eaeae50832b8d6a2c7d1110a",
          "13011": "a41f8209b62687b7ea0154657d6704a68457921e56ff923bf5c00558b67e2bb0",
          "13012": "462882eaed726ea2e1bb58ac0280c0c45286a49915bcb461478366e26a829f74",
          "13013": "a367405c8971e51655d3cc8956cfc8283e0ddf28f1cf16d95150bb22e813cfc6",
          "13014": "f51842b74249c8d685c016ae3dfb6e19643322889d4e7ba16e2f796de21ab643",
          "13015": "b43cfdb3e25d86b929b36b99727e489bd3a984046e6d643ff3c5bb5b5ee604e2",
          "13016": "5886e0446c2b08be9ebcf92640526f7494c8ed71b2c5f100aadbd21635af994f",
          "13017": "28a85a17d027bb7ab3800274f5089327174af585d33d791ea5f772a3c0c6f0d8",
          "13018": "7a5580ce66570741d13e746a6386fb6cb594309433b3228816fe120176a88e18",
          "13019": "346a7246508c7f5e15617826187add9d10eb7c8ce07c4fe54fcab9b0e2ae6d9b",
          "9804": "54bd37992f287201877461ee4cedcb72e26e430e956cdf4e68655df9199fef1d",
          "9805": "d34b8ffd96981865b9021c852065c210ccf33e2823c663078fc00dc928edc437",
          "9806": "700d1a163c912adf9f5c58ac0e780feb49c88c5e7879828076cbe40291e10336",
          "9807": "1824d9886f605be1f7d78a2c7816259839aab1cf4fc9d90b8af8ee8b386ab950",
          "9808": "ebbc470614365b732613c8c02601213cabe7977bd0083302bff9e49a09b96a12"
        },
        "deleteRows": 69,
        "keepRows": 6,
        "protectedOperationalIds": [
          12959,
          12960,
          12961,
          12962,
          12963,
          12964
        ],
        "table": "CommandReceipt"
      },
      {
        "currentRows": 6,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 6,
        "protectedOperationalIds": [],
        "table": "Department"
      },
      {
        "currentRows": 6,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 6,
        "protectedOperationalIds": [],
        "table": "DepartmentHeadAssignment"
      },
      {
        "currentRows": 2,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 2,
        "protectedOperationalIds": [],
        "table": "DepartmentSpecialty"
      },
      {
        "currentRows": 2,
        "deleteIds": [
          384,
          385
        ],
        "deleteRowHashes": {
          "384": "c53eda22d411b7a9371286d2d74d597fb980e239b699a17a977b030f1fe84029",
          "385": "b0696edbc0109c869440f0cde2a342346362f1da4af24ef42cdb693c57104020"
        },
        "deleteRows": 2,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "Diagnosis"
      },
      {
        "currentRows": 15845,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 15845,
        "protectedOperationalIds": [],
        "table": "DiagnosisConcept"
      },
      {
        "currentRows": 400,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 400,
        "protectedOperationalIds": [],
        "table": "Drug"
      },
      {
        "currentRows": 5,
        "deleteIds": [
          2193,
          2194,
          2787,
          2788
        ],
        "deleteRowHashes": {
          "2193": "6755dc28ce7b27c20d52cbd00dc71678f038011ff9d5f3a4494ea60689fdab51",
          "2194": "44824d45e48487bf46bad271fbe6e416529f1b247deb9aaaf7df33f547c8eeee",
          "2787": "e019b3353f04efb18da788924d25785594e5bc0c68b8db9190ac0ef9ab1af6ae",
          "2788": "873fa652d7931dd1bcf54e87344791dffc53b80a32fdfff3b7a3b88040951af3"
        },
        "deleteRows": 4,
        "keepRows": 1,
        "protectedOperationalIds": [
          2779
        ],
        "table": "Encounter"
      },
      {
        "currentRows": 14,
        "deleteIds": [
          4183,
          4184,
          4185,
          4909,
          4910,
          4911,
          4912,
          4913,
          4914,
          4915,
          4916,
          4917
        ],
        "deleteRowHashes": {
          "4183": "50f3d983219707553684ef5f03a74cee83ff93f3796b8d54e8144b052441deee",
          "4184": "30b7f5d1a780803faacf961dd8d5b2040e35cceab8e23da412086641de34ac78",
          "4185": "27f90e4b6eabe7f16c9f7b1ee1cf57b46db70cdbfb5c6bd17a8a1b92293a9789",
          "4909": "045774ede974fc09845f7db505eb838267aa568443eee5f7f8104f23df5cc880",
          "4910": "e249b12b2efddd55055f08811a3cbd67f6330d2a3c6495268c30ee2ea0d5fe53",
          "4911": "8d2383e821ceaf68034de18fbb37c269b888b0d55727d794e527e6bbfbde3988",
          "4912": "433f94b960cb2aac08ec037db7c2e39ec9872aa899cce19745b91c70c0aae388",
          "4913": "2bc980bc90f390962720cd1c78d50adbc6af484f826feb0722065f8d34240160",
          "4914": "02780829eaf61ceb9d29e0b466901f1a8abbfcd50183046fa8e93e0f9671e575",
          "4915": "98cf4c4208b05c49d5cb4587124ab9e551809a0d3a2530a61e0cc4dfa0b55dac",
          "4916": "422d570001dee7044c9af1a36a347a504bcecca931c89946ce1cc5e7446161fd",
          "4917": "f5aebc649d48b33adec6e1b3d5255ff5f89935ebc6c43ea646a6105c25e15f69"
        },
        "deleteRows": 12,
        "keepRows": 2,
        "protectedOperationalIds": [
          4893,
          4894
        ],
        "table": "EncounterEvent"
      },
      {
        "currentRows": 4,
        "deleteIds": [
          1909,
          2188,
          2189
        ],
        "deleteRowHashes": {
          "1909": "e8b064d0e9a85eeb55b0ebba4ff6d10bdd442bd184f0f334911113a61cb2fd7d",
          "2188": "dae1564e55a9c27d75837b0dd618375a421198ed2dbc7c0f8c1d1026af0a82fe",
          "2189": "38f74c35663a0da278238d70f3a7fe5db1ffba8ec6232f577f457bedb262a7fd"
        },
        "deleteRows": 3,
        "keepRows": 1,
        "protectedOperationalIds": [
          2180
        ],
        "table": "EncounterHistorySnapshot"
      },
      {
        "currentRows": 0,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "EncounterSymptom"
      },
      {
        "currentRows": 1,
        "deleteIds": [
          219
        ],
        "deleteRowHashes": {
          "219": "578e47cf9d95c9b6fb784c52070782e4f0a61c92e06c74586b622a31d0004e31"
        },
        "deleteRows": 1,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "FileObject"
      },
      {
        "currentRows": 5,
        "deleteIds": [
          2339,
          2746,
          2747
        ],
        "deleteRowHashes": {
          "2339": "c5395f50c1bee7c885fc13593f4d271222e343146249ec7fea6eb59b584cc7e7",
          "2746": "f1f6ed4806b73832fe6191e710e95535d96d4e5e1766466f3a78da47af208837",
          "2747": "c3cd1c0d3c22e00fab294cb8ffeaad2eab892ef6d814e2c108933e663957cdcf"
        },
        "deleteRows": 3,
        "keepRows": 2,
        "protectedOperationalIds": [
          2737,
          2738
        ],
        "table": "Invoice"
      },
      {
        "currentRows": 10,
        "deleteIds": [
          3422,
          3423,
          3424,
          3970,
          3971,
          3972,
          3973
        ],
        "deleteRowHashes": {
          "3422": "2a7391bcf5ad297e9a9fbee43bf894b1068cd3cddfa847d11f2f801998d99606",
          "3423": "ef53e8fafa7cd3a7badadd01e27c42763a24e3f2427cde9e53993e13f2702695",
          "3424": "64df7a4aa477e11098d9416e05a4b0120f6444831c90d05a6c0515f3a27d0ff2",
          "3970": "b35df0dbe0eeb0aab4c58c38a4dff03ecbd74e95889fdf7afaab956412453c86",
          "3971": "4369ad9735ed0b15d332821396359fb4737de0102542b0a23c6551869da52505",
          "3972": "7127dde2fa1e753ebb222dc3ed842193bed070924a14a45997634a37743b34da",
          "3973": "262efe342735f7556809260421594f2f570340a27f94880cdb1029d121400ac1"
        },
        "deleteRows": 7,
        "keepRows": 3,
        "protectedOperationalIds": [
          3960,
          3961,
          3962
        ],
        "table": "InvoiceLine"
      },
      {
        "currentRows": 0,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "OnlineSlot"
      },
      {
        "currentRows": 3,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 3,
        "protectedOperationalIds": [],
        "table": "Patient"
      },
      {
        "currentRows": 0,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "PatientAllergy"
      },
      {
        "currentRows": 0,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "PatientHistory"
      },
      {
        "currentRows": 4,
        "deleteIds": [
          1295,
          1650,
          1651
        ],
        "deleteRowHashes": {
          "1295": "b42d297a758cc81761c10f53174d52fbc59f5181555d7ac5dd61c8193c4172d4",
          "1650": "7e9e92a56a629d3768041262a236659897514e5a3b0296e13cbd39997ab54a89",
          "1651": "8cd36196b72830f639dcab349e1aa16fb23330e1334aabf120e7a040c7e2703e"
        },
        "deleteRows": 3,
        "keepRows": 1,
        "protectedOperationalIds": [
          1642
        ],
        "table": "Payment"
      },
      {
        "currentRows": 8,
        "deleteIds": [
          2084,
          2085,
          2086,
          2539,
          2540,
          2541,
          2542
        ],
        "deleteRowHashes": {
          "2084": "3870c492fb5491558fe9805d799b12b862974d18fbce701f9575b36a4288e6bf",
          "2085": "5c11f65ce3788d88bde447b31f885297a32cc1c2498c712fab1523c48b67cd30",
          "2086": "820393e2415a674f9ef6f0ecb984e8e363a019eb1c93043a2cea5d91238aeff4",
          "2539": "fce1bdd3890128cb15ecf74b0c0cffc6073b1e2b61166479270eb0334c91797c",
          "2540": "fc583407e92cf962cc7c662c537f4d6a683db71a1e90749a97b93d47fa94df4d",
          "2541": "58d1e2f27ac737a9b1c762a06d142d4169e1eba18bd2c82d72743863cc9ddd70",
          "2542": "84036bc33fe06a8a079fbc1b153c4eb0f4b3c9b86c461d02ab9270726017a2d3"
        },
        "deleteRows": 7,
        "keepRows": 1,
        "protectedOperationalIds": [
          2531
        ],
        "table": "PaymentAllocation"
      },
      {
        "currentRows": 4,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 4,
        "protectedOperationalIds": [
          305,
          306,
          307,
          315
        ],
        "table": "PaymentEvent"
      },
      {
        "currentRows": 2,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 2,
        "protectedOperationalIds": [
          283,
          284
        ],
        "table": "PaymentRequest"
      },
      {
        "currentRows": 14,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 14,
        "protectedOperationalIds": [],
        "table": "Permission"
      },
      {
        "currentRows": 1,
        "deleteIds": [
          309
        ],
        "deleteRowHashes": {
          "309": "6de860984bf7f021b2e7f396ac7de7d718993dc986164dd914172111defaae4b"
        },
        "deleteRows": 1,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "Prescription"
      },
      {
        "currentRows": 1,
        "deleteIds": [
          358
        ],
        "deleteRowHashes": {
          "358": "fe2ca694adbf2f76f406ce4c4b82b77a6a129602d8d387572dd6a9f56dd4c45c"
        },
        "deleteRows": 1,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "PrescriptionItem"
      },
      {
        "currentRows": 3,
        "deleteIds": [
          20,
          21,
          22
        ],
        "deleteRowHashes": {
          "20": "d3098f466603b8182971c345e587621917c33b13b05069ca5810b71ae6dce56a",
          "21": "9ae5b4b6ea94ae3e9b69339108bde771e7874e7b0a69b2e953187c88009d6e2d",
          "22": "73bd166752e1298f412a4861937e0ade1dac869fea9cbef45b440d69476d57a3"
        },
        "deleteRows": 3,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "PrevisitResponse"
      },
      {
        "currentRows": 0,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "Refund"
      },
      {
        "currentRows": 0,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "RefundRequest"
      },
      {
        "currentRows": 1,
        "deleteIds": [
          [
            596,
            219
          ]
        ],
        "deleteRowHashes": {
          "(596, 219)": "5466d39e72f41e2186828da520ab4113d576864d0eab5e7cdccf24fbf3be32b7"
        },
        "deleteRows": 1,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "ResultAttachment"
      },
      {
        "currentRows": 20,
        "deleteIds": [
          227,
          228,
          229,
          230,
          231,
          232,
          233,
          234,
          235,
          236,
          237,
          238,
          239,
          240,
          241,
          242,
          243,
          244,
          245,
          246
        ],
        "deleteRowHashes": {
          "227": "758f3cee01b3b992403ce70187c6c89fd794827582da8d48531e6b3de7c9294a",
          "228": "518b79d6958d80e2eb845dc4065c2ad5d46758b483f74f1c7d4d9200146e007a",
          "229": "377698ad11fc14060d8f4a69714f78bc1649c78514b03793808edd71597f36c1",
          "230": "313869de069be22b0014151a7dbf21e48e0dac81d32a002becce08ce85d2d8a5",
          "231": "b130772fdfe0118e1150edc65571646c620902751f423c8c0164cda7c0bf6f02",
          "232": "0a8270603db0e8e03cec03f784d888c4ce4d9953146115c51f9caa7b8823edf9",
          "233": "ca4a0892ef3eb2d5cfbe082b773e010ed367747b00e3ad5f8a4fb0d1004101e6",
          "234": "d826c36197beff36d2ef3328fd4266bf011a95218a6ba3c2452c27ccc4e723da",
          "235": "17c1fa2c62815fcedb8cc3ec0f61e0a59ead4c71ce582ca093e19fd8a7f74e87",
          "236": "573418c08eee3e09d51233ba845c3b066f8452b0779677c7dea0221eff17c781",
          "237": "74a17501a7fe852fc59d4fa1b3eb3fb8da3fc5dc1c8133ed478b3be762e5e731",
          "238": "94a180d14ca2b208d9953d00f285efb8c2a218af051778e2601a6356830a8da9",
          "239": "bc955741fe08ec5ef434c8afa837fdac8bd4d5f6325e1c33be520da21ba47761",
          "240": "ac49340188a69be2140f8a17a5eee8b550032d982027e544527ca5f8dd4a7700",
          "241": "6868069905be746584d5f059a94073939764c9337943ec966abe95602474f199",
          "242": "fd280c1d0cd06c2d429f81b48930873a5ac93601cb629ec2e27c33a25252e7df",
          "243": "01e8656fd5af8818f6a59622fc1394cde2b5734d226567468adf13ea17e179b1",
          "244": "eb621d0795563cce97fe460d7f1a96740404e560ae94312acbf95ecaa924bed3",
          "245": "7ad7139cc40a40f507791abafe50854dfea4e29ef9b6b1a51b08566275c2c04b",
          "246": "5179b15f54451f84f68ccfd8b3044264fc7d968e1ae97e1f00525bfa644a7f06"
        },
        "deleteRows": 20,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "ResultValue"
      },
      {
        "currentRows": 2,
        "deleteIds": [
          595,
          596
        ],
        "deleteRowHashes": {
          "595": "4952a354491f22c83a41a219b68dcd09afcafe42fa19e1dfea9e2152c59d255d",
          "596": "4e524bdf218244eb4e801cbdf77c796a7be656fa28fa72d3eb8b0ed693c95d5f"
        },
        "deleteRows": 2,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "ResultVersion"
      },
      {
        "currentRows": 6,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 6,
        "protectedOperationalIds": [],
        "table": "Role"
      },
      {
        "currentRows": 14,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 14,
        "protectedOperationalIds": [],
        "table": "RolePermission"
      },
      {
        "currentRows": 10,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 10,
        "protectedOperationalIds": [],
        "table": "Room"
      },
      {
        "currentRows": 38,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 38,
        "protectedOperationalIds": [],
        "table": "RoomService"
      },
      {
        "currentRows": 36,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 36,
        "protectedOperationalIds": [],
        "table": "Service"
      },
      {
        "currentRows": 72,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 72,
        "protectedOperationalIds": [],
        "table": "ServiceAnalyte"
      },
      {
        "currentRows": 37,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 37,
        "protectedOperationalIds": [],
        "table": "ServicePrice"
      },
      {
        "currentRows": 2,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 2,
        "protectedOperationalIds": [],
        "table": "ShiftDefinition"
      },
      {
        "currentRows": 0,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "SlotReservation"
      },
      {
        "currentRows": 2,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 2,
        "protectedOperationalIds": [],
        "table": "Specialty"
      },
      {
        "currentRows": 12,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 12,
        "protectedOperationalIds": [],
        "table": "Staff"
      },
      {
        "currentRows": 14,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 14,
        "protectedOperationalIds": [],
        "table": "StaffDepartment"
      },
      {
        "currentRows": 3,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 3,
        "protectedOperationalIds": [],
        "table": "StaffSpecialty"
      },
      {
        "currentRows": 250,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 250,
        "protectedOperationalIds": [],
        "table": "Symptom"
      },
      {
        "currentRows": 0,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "SystemSetting"
      },
      {
        "currentRows": 0,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "VideoParticipation"
      },
      {
        "currentRows": 0,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "VideoSession"
      },
      {
        "currentRows": 1,
        "deleteIds": [
          19
        ],
        "deleteRowHashes": {
          "19": "932595e4e62ad21976ed603b2e0d4fbe2f5773bfd4df248874def230113e4094"
        },
        "deleteRows": 1,
        "keepRows": 0,
        "protectedOperationalIds": [],
        "table": "VitalSign"
      },
      {
        "currentRows": 96,
        "deleteIds": [
          4929,
          4930,
          4931,
          4932,
          4933,
          4934,
          5932,
          5933,
          5934,
          5935,
          5936,
          5937,
          5938,
          5939,
          5940,
          5941,
          5942,
          5943,
          5944,
          5945,
          5946,
          5947,
          5948,
          5949,
          5950,
          5951,
          5952,
          5953,
          5954,
          5955,
          5956,
          5957,
          5958,
          5959,
          5960,
          5961,
          5962,
          5963,
          5964,
          5965,
          5966,
          5967,
          5968,
          5969,
          5970,
          5971,
          5972,
          5973,
          5974,
          5975,
          5976,
          5977,
          5978,
          5979,
          5980,
          5981,
          5982,
          5983,
          5984,
          5985,
          5986,
          5987,
          5988,
          5989,
          5990,
          5991,
          5992,
          5993,
          5994,
          5995,
          5996,
          5997,
          5998,
          5999,
          6000,
          6001,
          6002,
          6003,
          6004,
          6005,
          6006,
          6007,
          6008,
          6009,
          6010,
          6011,
          6012,
          6013,
          6014,
          6015,
          6730,
          6731
        ],
        "deleteRowHashes": {
          "4929": "a1eca7078b34be5c2e49f33437ac702c05af4c832e6b59635f14c5d2512203e1",
          "4930": "ca678eff3358372752041c4ea247c5c7da32e0df07d0a14d6a86965144417aec",
          "4931": "fe52833a1fbd40851be7812d7a5499120d6281aedb52f2f739a0c4e69895f15b",
          "4932": "69f8ad6bc953f2b4948f1cc930d03e97676cb352f7af9a8d9b22eec8d632cda0",
          "4933": "57cf117a2e9d189f66bb3425f21a86753cd571aa91ace9c1ae0b4919b1cab3af",
          "4934": "19c2c31138e72b22bd825923d8572f594dceffe104f886216be21dc92bddeff6",
          "5932": "5434a8e77fae4eed6c9198024c6d33769b8c0188d6178ffa5d47219f1210cd91",
          "5933": "a841095a954bed3e109a166f81a34c644e130410e8d5b35c116898c9a5f1716b",
          "5934": "bfbed4c2bf93caa73a008b34b01bd1efcbd5caf73e30b71c7b920767cb2776ba",
          "5935": "dbb2ca99a5cdc9daa5a7f950995fd561ba0ad7c462d88cfc4d60fcb546771eec",
          "5936": "24409173e975dad4eb69d4da7d357dc5d54826a6ce857f843e00a34f7198ba7f",
          "5937": "65dd8c77052e70791b044b6bc7fde3566cffe324faa7d674cd0441707ab66444",
          "5938": "4e98a0c589058cc5e9a0a1c3a753a9d1bfca3aaa1dec46aea626a2d1a016cc0c",
          "5939": "c9cbb50f977bc3bbc83ae25be005af030f343602886919fd2b7e06219a3739dd",
          "5940": "18c6077b1aaff9f1adb02b96dcbade93dad3c22bd9e34c0c989e8bfce6196d34",
          "5941": "42f0e3df47a7cdd334de03596edc0512a8c7ca2844590f8b058799fddfdf451a",
          "5942": "08807b42e0350bedd485f170a86f8756a5f34abc3fd49f6cc167a5148b69bd87",
          "5943": "9d447ab267a670334b30694d200ea6f1a02d72e2efd3f5d6b37090980e3d6df4",
          "5944": "7d0a9362672796325920b0c6b391b26dc23b47d0cb2f3e72bd478a7a9d1315ed",
          "5945": "631fbebc30d48334743b67d447c7682ad9c8249ef8a4bb3ee800a6dbfae46456",
          "5946": "cd4809d55ba77158aad51c346c97e078f0f6e8aa64c3e069d608e0aa0b653a1e",
          "5947": "a43b820877318050cd0dd3929135487e52ca43a2d4c17a49152750f4793072de",
          "5948": "dd143ada6c7ca0b953366e0cc8760ffa87b8ea9750b69f5196c86ba5e75c4af6",
          "5949": "a6a4030759d1066ddc4d5b2f484628ef4e8c93aed004359f80dad69460f52314",
          "5950": "fee7307b689ab5d74606e345319becbb7c4b233d93de5a2c2785f26dd9d67b92",
          "5951": "4606e12db05468f2d66e414eb2ae435e6a46a1cf9b8736b11a0d6337a4662975",
          "5952": "2401c7bd81c7dc36c044f813339864575277b125e4cc8b486eb302d610f3415c",
          "5953": "67e74ba01c7ca48b883e55e59136c37f2d10c3b63673cdbb1106b2fb6aa5299a",
          "5954": "0ff7ca32f35cc0a04e3cf579bb90220bcbf6e0e7a4a6d934e6336b7b389cfefb",
          "5955": "fa6197dd8c04296a1eed9072d4358513d4574f7b7cb762d0c475ea8ae0a0d11f",
          "5956": "0fc6a59f40d1e6d6f67ac9d6f046acb0a4908026d621510a95820ce5b7436be6",
          "5957": "842231408aa866935a33ef473b2987794e5aba3442d5504d38e04e0e8a97bbca",
          "5958": "9d1455f3a7f27a7c2a06e0b4c759d35cbad2ae0e613ba99efc9cdb67e5a07ffe",
          "5959": "051a8734cc8265d682c7a0e341a687074896a16ea31f3ee08d9fd4d1fafdc1cc",
          "5960": "1303c8d33404846d8f955f3b19b9ae4d22ea46d472a25759582fc30a8f632cf9",
          "5961": "b6323cf19a51b3664199e57694acdc707ef520041a097abe3b0a294031241ca1",
          "5962": "c35cc8685845c07d8aa361248e47b8acbda0312fa3a62ed230520e6acd38abb0",
          "5963": "ea616f75d93877f1682cd66ff505cc2914f51613729914ca757f66db96fade11",
          "5964": "0ed12d89f0dce39d39a0818ba5321263120848e3cf17a27cb1cba5da6b0913d7",
          "5965": "0cb40483ce24b264b723e95110fd0592cfd4f0d275c7c82bcb53855c4a7e19e2",
          "5966": "bf6d1216db6728576523936ca4d84caf6b55eadbe1365ac6074daaf28a902945",
          "5967": "2c99652f4abab6ea8294f4b59cebdd97405188fc2437297f7487d72868923d6f",
          "5968": "3bf351ef920300e23d51fb08766a26f869f718f65d7b9fccd892dcb9adba0879",
          "5969": "448bd855554e165c39f4a7b3e979ee3cd27f919b277c4c60cd13a463210b23d9",
          "5970": "837d09a884ec49059d3ab2042e5ea9eafb68cdf17d2e7b30559e5a01dd90d693",
          "5971": "3b7e7927a50a5be30bff62ddf1ed13f73faf45613673809428e8363eceef82a6",
          "5972": "59bac3f3c7d33a978da8a56d1ab2f62b64e4e5dcd844dccc1b96e48528dc9d36",
          "5973": "3a728f3aa56505983ef230e8bff5a2be1cee9e61eafd0c12b5854b8eac54d187",
          "5974": "037436178637774289e75b6d2533fdb1246ca193afe7d64d7faca0f9d00b43d1",
          "5975": "7ae3266381483cefab487f4b062fa6cc3103fa1191d1565bf92d7fcd420465d6",
          "5976": "9264ad352a6515a13d97f47627ad238d1fc2a4947885722d2b3656133a5d28e4",
          "5977": "8284e867b84d2adc31105559393b783b79807d0c33ce904e292d3378e447998a",
          "5978": "75c13aa3529efdc6fcd90aa628a1bab22c23148ec5601b8393c9ed946e15cf4c",
          "5979": "5f3db3b30e5c60f32302326a1b3f2831c9ab021ed3335151f8fbe5476fe6039d",
          "5980": "e61227bc3c6c486c62322401b1ebac8c1eea2316fde0f206b1bb5000824520f4",
          "5981": "ef56498af29de57da2c24f828ead5dffa5b41a34e34cb2b7095678910df6da00",
          "5982": "d724ad8c71e3e2f939bd314bdf3fbe246ee5c724ab424cf3fc182b2483141d48",
          "5983": "0c780138e1e3a551fe893d0e80ef4eda6c863f173e750e890889bc97ae3bf5dd",
          "5984": "2eadebc21222e15087209293cc495b506e77a428b6c851969be8211c12ef443e",
          "5985": "50d153da74080a9427dbff21caff1e7afc5a0832a867a8869e04363bcb7b6a0b",
          "5986": "08c87c7d93b52200b9c4b5461a880408522c4439eaa2e9ace46e91d91f20ad0b",
          "5987": "d9634896fe68fa39c3523c8a487aa856274c8039e05b476c6042e78471ec1966",
          "5988": "bb927c3a9aaccca74b6f33009f7e1a65df0ac3a6b55b8e500bc84cabd825fcf2",
          "5989": "437050f3c61bbcd863030b03427cd4e38f57c313a2fa9a4dce9279fc27249c55",
          "5990": "ec1f2d332acf7ed0f39684ce876ee04fb4d95dd94017adcb393e166fa8814726",
          "5991": "a8e65666faab5349b5f679f30b94e550e6d480624b981991c5162bdc164f6d39",
          "5992": "0c254835e7cfea456ac590347d0c813f6a7c69c1b6548e268f145fe902f77e49",
          "5993": "cb9bad88642754f7e794f31020da18e0e918a3aadc04979e590f7e0d5a9e0a71",
          "5994": "5680b82258e3dbabbf5ad3911780bfd0c2306f7cb22dfda5d60a29948e868181",
          "5995": "b90d8691490233a2d897bc0a76ce1ccadb7eb61c6db3dfb20e302c5572e8db84",
          "5996": "cd2071e2a4ded9a787f3bf16691189c8d7c05992436529ea6e2f98697355eb72",
          "5997": "f6f332a7a117a23937f23645e6e6aaa5db197e0fc3cd8e7423ee68e9be022cd8",
          "5998": "3bdc4045c0c0cb96c3a17dfd9157c2afcfe886c77896e08a8acd100c3cc9a54a",
          "5999": "fac01e35465161a1d0a182527d71d67dcf7f9ea9aab561803a6494cdb5d499aa",
          "6000": "0efd02643042b627ff62a4ee87b0185a32dab0c081a4116feda5cf0a10165387",
          "6001": "c07b633d0f92756d727d82e1856ab46bd290eaf36c41e698ef4f3d7d38cfca4c",
          "6002": "e00497d5cc830cd2e271215f46319ebb58f5888433a14a30e01e4dfc21bf2fce",
          "6003": "7f5534f7349859e74466dbf2f403b316f2c2218f36cd9d776a3bc3c0888e304e",
          "6004": "7080912beccb8c7044f208df607dcda540321e90b6b11326a4f84950467d1c69",
          "6005": "053aee7f0190e76890c797f70ed282f621d5813367ea0df94d6b84960756a104",
          "6006": "bddee485e4975318ea04bb3fd106bc317670437aa1fb83a206a682cce1911d5a",
          "6007": "702a562e3773c0d5148e0e3cae89ec6fc1243ca122079169dea9898b902fbb91",
          "6008": "63687842eb1d76e748b2a4e5b693d7743974957290c2543e68ca168d925d502e",
          "6009": "d17758e7f4f0d3d9a53faeb84c1788542b04b0215dd3cd8a3b987f76b090e1ab",
          "6010": "88f61ca6e5083285fa41a3f09924bd44aa0897809b12512c7d1b7531feba1bf7",
          "6011": "e4f04006c6a307ecffe141ffbae7eca609c34437cf0d8323af529d45b11dbd1e",
          "6012": "cd96229efa66bd725fc2b4d266860e76cacdd2ed08ebd4ab19dc63b081d9a0f2",
          "6013": "3d3d556526bed7dee446d3910bb9753cbb6d5f11d1e1cb73243d55b2846ac397",
          "6014": "c549e76a5dd68c2fff2a11958889a9ba8356a6cb8810cd7ce9185ff8f803caea",
          "6015": "08e095fdb90d83cefae7d1385d5daa2cde94522b1297f9ebf1e854db3c2b5f6a",
          "6730": "ad1c5681555d9c0bd7cd1460982036be6347f9ca76b462bccacba699da29206f",
          "6731": "006441fc0509d83360363fc120521be9a83e36149f26d6139a7a83a78393d862"
        },
        "deleteRows": 92,
        "keepRows": 4,
        "protectedOperationalIds": [
          6712,
          6713,
          6714,
          6715
        ],
        "table": "WorkAssignment"
      },
      {
        "currentRows": 20,
        "deleteIds": [
          2516,
          2517,
          2518,
          2519,
          2520,
          2521,
          3202,
          3203,
          3204,
          3205,
          3206,
          3207,
          3208,
          3209,
          3210,
          3211,
          3578,
          3579
        ],
        "deleteRowHashes": {
          "2516": "c257b31d4b44116d9cd8db49c3d1c72594daced32e3b3d43d5df5a317b6a1d18",
          "2517": "746728066aafce27242eb1cad9e095d76114338bbd5e611fd8174a0314110508",
          "2518": "5260c7f2b822f454fb9c3e5c841e6c389848a5358a04b1cf4ec6cc8dccee5344",
          "2519": "cd080f82511af409246d99428fdde601ca1b5359e29277eb75657cddfd0a8f01",
          "2520": "595ee808710dbd4d74bfafa8c7da2e900a6d1f4d037dd04f47c4cc66d2c1cb75",
          "2521": "f9fe29159a39ccf5605591ec6bc6808ac88edcc9099d14e1c52f208c42573d9e",
          "3202": "db5144024fd704e4bd4270d2c87f04ae04c67b15db9fe61f445310df76888370",
          "3203": "9bb57126682086513f25a42492390ea4f6c74f68e2885fd32a1d0d609391d997",
          "3204": "933c01f8fc6fabfd10b374cffcc0cc0e4b65db2c2aa56062c542ec6b78e0b3f1",
          "3205": "6409b666f5814c01cfeb20ffb7f6431b0797d25cefe99ae960809d8a92a4ffcd",
          "3206": "e2c8ae6a49dce6c1e21cf2a930ad3a0e80d31ce982ae6f7bca38c795fefc1847",
          "3207": "4fb9ec5723053e1fdd38ab639503b4615fba999a4ae28944c51ac53feb138f84",
          "3208": "a72e3e975bdff4cc05eb719de79b4409abbe002f54d9dbd16041b8bc2c95fc0f",
          "3209": "a08725aad024f5d33ef307ae77c1e9c4493ef79b8c6567d5c2e475944bafe031",
          "3210": "2586e61c3f0a81948607709f36e36a92ec7a2116dfd20a15be8bc725057f9942",
          "3211": "b839cfcf0a3f34ddafeb73468b4b1c424bed4eab2d0b1329387e430ea1509a98",
          "3578": "b1837152053edc9f7041db8682f86cc29579a737712a8f2921f0f20983a20235",
          "3579": "51994788533d2addab3b62c71ced810860f9ddfea14bb2a1d1fc31231f5570a5"
        },
        "deleteRows": 18,
        "keepRows": 2,
        "protectedOperationalIds": [
          3569,
          3570
        ],
        "table": "WorkSchedule"
      },
      {
        "currentRows": 30,
        "deleteIds": [],
        "deleteRowHashes": {},
        "deleteRows": 0,
        "keepRows": 30,
        "protectedOperationalIds": [],
        "table": "flyway_schema_history"
      }
    ],
    "tablesWithDeletes": 25,
    "totalDeleteRows": 284,
    "unknownScheduleIds": []
  },
  "sampleCreate": {
    "Account": 36,
    "AccountRole": 36,
    "Appointment": 8,
    "AppointmentEvent": 16,
    "AuditEvent": 1018,
    "ClinicalOrder": 24,
    "ClinicalOrderEvent": 144,
    "ClinicalQueueEntry": 24,
    "ClinicalReview": 24,
    "CommandReceipt": 1,
    "DepartmentHeadAssignment": 4,
    "Diagnosis": 8,
    "Encounter": 8,
    "EncounterEvent": 40,
    "EncounterHistorySnapshot": 8,
    "FileObject": 8,
    "Invoice": 8,
    "InvoiceLine": 32,
    "Patient": 29,
    "PatientAllergy": 30,
    "PatientHistory": 30,
    "Payment": 8,
    "PaymentAllocation": 32,
    "Prescription": 8,
    "PrescriptionItem": 8,
    "PrevisitResponse": 8,
    "ResultAttachment": 8,
    "ResultValue": 160,
    "ResultVersion": 24,
    "ServicePrice": 9,
    "Staff": 7,
    "StaffDepartment": 13,
    "StaffSpecialty": 5,
    "VitalSign": 8,
    "WorkAssignment": 408,
    "WorkSchedule": 32
  }
}
```

### Việc tiếp theo duy nhất — DEMO.REBUILD.04

Lý do: chỉ thực thi sau khi gỡ xung đột36 đợt/nhiệm kỳ bằng quyết định nghiệp vụ mới và nghiệm thu writer đầy đủ trên clone. Hiện quyết định giữ nguyên cả hai đồng nghĩa chưa đủ điều kiện thực thi.

Điều kiện: có quyết định giải quyết head-term được duyệt (không bypass); manifest SQL đầy đủ60 lượt và hash2 lần; STT được duyệt/tích hợp/kiểm thử; duyệt template/capacity; recheck lịch theo giờ thật; freeze app/webhook Test; source hash không drift; backup mới VERIFYONLY; quyền reset rõ ràng. Hash thay đổi bất ngờ phải dừng. Không ghi DB chính.

Prompt: “DEMO.REBUILD.04 — thực thi reset/rebuild trên DB Test. Đọc PLAN/MANIFEST/PROGRESS; trước tiên xác nhận blocker head-term đã có quyết định được duyệt. Nếu vẫn giữ36 đợt và nguyên nhiệm kỳ như REBUILD.03 thì dừng BLOCKED, không ghi. Chỉ sau khi writer đầy đủ60 Encounter PASS trên clone, manifest/hash được duyệt, STT hoàn tất và backup/freeze/giờ thật hợp lệ, mới thực thi trong transaction trên SuncareClinicMigrationTest. Bảo toàn AuditEvent/35 dòng P16-SePay/catalog/account/config, không tạo giao dịch ngân hàng giả; kiểm invariants và EMR, báo từng PASS/FAIL/BLOCKED, cập nhật PROGRESS; dừng chờ duyệt.”

---

# Kế hoạch reset và rebuild dữ liệu DEMO Suncare Clinic

Ngày lập/cập nhật: 06/12/2026. Trạng thái: **DEMO.REBUILD.02 — dry-run chỉ đọc PASS; thực thi BLOCKED, chưa được phép ghi/xóa**.

## 0. Manifest chốt phạm vi REBUILD.02 — thay thế số liệu reset/tạo ở preflight bên dưới

Yêu cầu mới giữ chứng cứ P16/SePay, vì vậy **không còn dùng phương án xóa319 dòng**. Các mục1–11 và phụ lục cuối file là snapshot preflight lịch sử, giữ để truy vết; bảng/mục0 này và JSON manifest mới là phạm vi chuẩn bị hiện hành. Đây là manifest cuối của **phạm vi reset và mô hình dry-run**, chưa phải phê duyệt thi hành hoặc manifest SQL insert-ready.

### 0.1. Công cụ và kết quả thực chạy

- Công cụ mới: `backend/scripts/demo_rebuild/dry_run.py`, `seed_plan.py`, `test_dry_run.py`, README và .gitignore cục bộ. Không sửa backend/frontend ứng dụng, migration, cấu hình hoặc API validation.
- `dry_run.py` chỉ cho literal DB `SuncareClinicMigrationTest`, server cố định127.0.0.1:1433. Từ chối main/tên DB khác trước connect; DB_NAME phải đúng trước inventory. Không có DSN/env override, không có --apply, không có writer/commit hoặc câu lệnh DML/DDL. ODBC access mode/intent ReadOnly, SQL boundary chỉ nhận một SELECT, cấm cross-DB/SELECT INTO/NEXT VALUE/EXEC/comment/multi-statement. Tất cả read transaction rollback/close cả khi lỗi. Các rào chắn thuộc công cụ này, không kiểm soát các chương trình/admin khác ngoài công cụ.
- Seeder đã chuẩn bị là **bộ sinh scenario trong bộ nhớ**, symbolic keys, transition recipes và virtual transaction/replay. **Chưa có writer lịch sử SQL**; không mô tả các dòng này như dữ liệu SQL hợp lệ đã sẵn sàng INSERT. Còn thiếu giá/membership/adapter và schema STT, nên không được tự chuyển sang execute.
- Dry-run trên SQL Test thực chạy2 lần với cùng full manifest hash `15f9b8da4f1d18cc9b3e788ada636c4159c4d7ce4e10017f5af1ded452c2ea83`;full report ở ignored `backend/target/demo-rebuild02-first.json`/`demo-rebuild02-replay.json`. Hai report giống nhau hoàn toàn. So hash dữ liệu toàn64 bảng trước/sau mỗi lần đọc: không drift;không có SQL ghi ứng dụng nào được gửi.
- Bản gọn review được lưu `DEMO_DATABASE_REBUILD_MANIFEST.json`: PK/hash từng dòng reset,PK giữ nghiệp vụ,số lượng từng bảng,hash tool/schema/Flyway/dữ liệu,template DEMO đã loại thông tin định danh và blockers. Full report có symbolic create graph/command recipes;không chứa password/provider payload. SHA file đầy đủ ghi trong JSON gọn;seed plan hash giúp tái sinh chính xác.
- 13 tests Python PASS: chặn main trước connection,chặn SQL ghi/DDL/cross-DB/sequence,lưu closure chứng cứ,replay không trùng,rollback giả lập khi lỗi giữa chừng,conflict payload,review sai Encounter/thiếu review,queue chưa đủ tiền,thiếu phân bổ,trùng phòng/nhân viên. Không fixture DB,không mock API,không login hoặc tạo tài khoản.
- Đã chạy CLI `--database SuncareClinic`: exit2 trước connect,không tạo report. Kiểm SQL write rollback/concurrency **NOT EXECUTED** vì task cấm DML/migration;PASS của virtual rollback không được dùng thay bằng chứng transaction SQL thực. Tiền hiện là price references,chưa có mức giá hợp lệ nên kiểm số tiền **BLOCKED**,không tuyên bố Payment/Allocation thực đã chính xác chỉ từ cấu trúc graph.
- Không chạy lại lint/build/backend/browser ứng dụng: phiên này chỉ thêm tool Python/tài liệu;kiểm liên quan là13 tests,SQL read-only dry-run,replay/hash và git diff --check. Các kiểm ứng dụng từ TASK01 là lịch sử,không tính thành kết quả phiên này.

Lệnh tái lập từ root:

```powershell
python -m unittest discover -s backend/scripts/demo_rebuild -p test_dry_run.py -v
python backend/scripts/demo_rebuild/dry_run.py --output backend/target/demo-rebuild02-first.json
python backend/scripts/demo_rebuild/dry_run.py --output backend/target/demo-rebuild02-replay.json
```

### 0.2. Reset chính xác: 284 dòng / 25 bảng có dòng xóa

Giữ thêm35 dòng nghiệp vụ so preflight319. Tất cả18 đợt DEMO cũ và92 phân công DEMO vào manifest reset;2 đợt/4 phân công P16 giữ theo quyết định bảo toàn chứng cứ mới. Root protected: WorkSchedule3569/3570 và **mọi** PaymentEvent hiện có. Tính connected component theo FK vận hành,đúng đủ cột composite và quan hệ đa hình CommandReceipt;không lan từ danh mục/account giữ chung sang mọi bệnh án. Root DEMO là danh sách18 schedule đã khảo sát,các dòng chưa nhận diện mặc định KEEP. Nếu có overlap protected/reset,FK mồ côi,receipt thiếu đích hoặc drift thì tool dừng.

| Bảng | Hiện có | Reset | Giữ |
|---|---:|---:|---:|
| Appointment | 5 | 4 | 1 |
| AppointmentEvent | 7 | 6 | 1 |
| ClinicalOrder | 6 | 4 | 2 |
| ClinicalOrderEvent | 18 | 16 | 2 |
| ClinicalQueueEntry | 2 | 2 | 0 |
| ClinicalReview | 2 | 2 | 0 |
| CommandReceipt | 75 | 69 | 6 |
| Diagnosis | 2 | 2 | 0 |
| Encounter | 5 | 4 | 1 |
| EncounterEvent | 14 | 12 | 2 |
| EncounterHistorySnapshot | 4 | 3 | 1 |
| FileObject | 1 | 1 | 0 |
| Invoice | 5 | 3 | 2 |
| InvoiceLine | 10 | 7 | 3 |
| Payment | 4 | 3 | 1 |
| PaymentAllocation | 8 | 7 | 1 |
| PaymentEvent | 4 | 0 | 4 |
| PaymentRequest | 2 | 0 | 2 |
| Prescription | 1 | 1 | 0 |
| PrescriptionItem | 1 | 1 | 0 |
| PrevisitResponse | 3 | 3 | 0 |
| ResultAttachment | 1 | 1 | 0 |
| ResultValue | 20 | 20 | 0 |
| ResultVersion | 2 | 2 | 0 |
| VitalSign | 1 | 1 | 0 |
| WorkAssignment | 96 | 92 | 4 |
| WorkSchedule | 20 | 18 | 2 |

PK đầy đủ trong JSON manifest,không dùng LIKE prefix để xóa. ResultAttachment dùng PK composite `[result_version_id,file_id]`,cụ thể `[596,219]`;không giả có cột id. WorkAssignment/ResultVersion successor phải xóa trước predecessor;FK không bị disable hoặc SET NULL. AuditEvent giữ nguyên16114 dòng,không xóa audit resource cũ,không reset identity.

**Các dòng bắt buộc bảo toàn riêng:**

- P16 WorkSchedule3569/3570,WorkAssignment6712–6715;Appointment2820;Encounter2779;HistorySnapshot2180;ClinicalOrder2343/2344;Invoice2737/2738,InvoiceLine3960–3962;và event/receipt của chuỗi này.
- Payment1642,Allocation2531;PaymentRequest283/284;PaymentEvent305/306/307/315,bao gồm3 REVIEW không có request. Giữ nguyên chứng cứ provider dù có marker test,không giả giao dịch thay thế,không sửa reference/payload/hash để ghép lại sau reset.
- CommandReceipt12959–12964 giữ vì trỏ resource được giữ;69 receipt còn lại thuộc resource reset mới được đề xuất xóa. Không giữ receipt cũ trỏ resource sẽ mất.
- Tất cả3 Patient/15 Account/12 Staff hiện hữu;AccountRole22,4 head accounts,6 nhiệm kỳ,14 phân khoa/3 specialty memberships;mọi catalog/Role/Permission/schema/Flyway/V30/cấu hình vàAuditEvent. AuthToken không đổi trong dry-run. Toàn bộ dòng ngoài danh sách xóa cụ thể được giữ,bao gồm legacy0 dòng.

Số tổng sau rebuild phải phân biệt **cohort mới** với dữ liệu P16 giữ lại:60 Appointment/60 Encounter mới cộng1/1 P16 còn lại;30 CLS mới cộng2 CLS P16;30 bệnh nhân cohort (demo.patient+29 mới) cộng2 Patient P16. Không báo tổng DB61 Encounter/32 orders thành sai chỉ tiêu DEMO;chỉ tiêu áp dụng cohort.

### 0.3. Mô hình tạo: 4608 dòng ảo / 33 bảng; chưa là số ghi SQL cuối

30 bệnh nhân cohort;6 bác sĩ khám (1 DEMO hiện hữu+5 mới),4 LAB (3 hiện hữu+1 mới),2 cashier (1+1),2 trưởng khoa chính demo.doctor/demo.labhead. Giữ head XN/CDHA và các account P16 ngoài cohort;không thu hồi role để ép tổng DB về2 head/6 doctor. Tạo36 account (=29 patient+7 staff),credentials chỉ phát sinh tại thực thi và lưu ngoài repo tại LOCALAPPDATA/SuncareClinicDemo/rebuild-<runId>;không tạo credentials trong task này.

Encounter:38 COMPLETED,10 IN_PROGRESS,2 WAITING_CLS,10 PLANNED. Mỗi bệnh nhân có ít nhất1 Encounter hoàn tất và1 Rx ISSUED;8 lượt completed tái khám không bắt buộc thêm Rx. Chỉ tạo trạng thái ngoài4 trạng thái này nếu có API onsite hợp lệ;schema có CANCELLED/NO_SHOW không đồng nghĩa được SQL gán để làm demo.

30 CLS:10 CTM/Service544,10 X-quang568,10 DEMO_CLS3048;28 ở completed encounter đã review đúng bản,1 published chờ review và1 draft đang thực hiện thuộc2 WAITING_CLS.29 result PUBLISHED+1 DRAFT,28 review,10 ảnh X-quang từ ảnh chủ dự án,SQL storage. LAB DEMO_CLS hiện chưa có cấu hình chỉ số nên dùng mô tả/kết luận theo khả năng API hiện hữu;không tự tạo chỉ số/thuốc/dịch vụ.

| Bảng | Dòng ảo dự kiến |
|---|---:|
| Account | 36 |
| AccountRole | 36 |
| Appointment | 60 |
| AppointmentEvent | 98 |
| AuditEvent | 1244 |
| ClinicalOrder | 30 |
| ClinicalOrderEvent | 179 |
| ClinicalQueueEntry | 30 |
| ClinicalReview | 28 |
| CommandReceipt | 1244 |
| Diagnosis | 50 |
| Encounter | 60 |
| EncounterEvent | 206 |
| EncounterHistorySnapshot | 50 |
| FileObject | 10 |
| Invoice | 50 |
| InvoiceLine | 80 |
| Patient | 29 |
| PatientAllergy | 30 |
| PatientHistory | 30 |
| Payment | 40 |
| PaymentAllocation | 70 |
| Prescription | 30 |
| PrescriptionItem | 30 |
| PrevisitResponse | 60 |
| ResultAttachment | 10 |
| ResultValue | 200 |
| ResultVersion | 30 |
| Staff | 7 |
| StaffSpecialty | 5 |
| VitalSign | 50 |
| WorkAssignment | 460 |
| WorkSchedule | 36 |

4608 bao gồm **1244 AuditEvent và1244 CommandReceipt ảo** theo quy ước1 import receipt/audit cho mỗi command mô hình;không phải đếm đã xác minh API hiện hành sẽ sinh đúng1244 dòng.2120 dòng còn lại là domain graph dự kiến. Khi writer dùng API phải tính lại audit/receipt tự sinh,provisioning và foundation rows để tránh nhân đôi;không INSERT receipt giả cho lệnh API không dùng receipt. StaffDepartment/DepartmentHeadAssignment/ServicePrice còn chưa thể chốt và không nằm trong4608. Vì vậy **số dòng tạo SQL cuối cùng chưa được chốt;0 dòng được phép ghi ở bước này**.

Kết quả structure/review/payment-line mapping/room/staff consistency trên graph là PASS;giá trị tiền không suy diễn,kế hoạch chưa vượt được blocker giá. Các event có transition recipes nhưng chưa được đối chiếu execution adapter lịch sử;không gọi4608 là dataset đạt mọi invariant SQL.

### 0.4. Dị ứng và template lâm sàng

Allergen hiện0;PatientAllergy0. Đã đối chiếu `PatientAllergyRequest` và `EncounterHistoryService.saveAllergy`:cho phép `allergenId=null`,`otherNote` có nội dung,severity UNKNOWN/MILD/MODERATE/SEVERE,isActive,không cần thêm catalog. Đề xuất30 PatientAllergy dùng **otherNote mô phỏng,nghi dị nguyên môi trường tự khai,chưa xác minh**,severity UNKNOWN;30 PatientHistory riêng,không tự suy ra “không dị ứng” từ catalog rỗng. Doctor API chỉ cho sửa đúng owner/Encounter đang khám,trong khi snapshot được chốt ở start và không tự refresh. Adapter lịch sử phải thiết kế cách import profile trước start theo timeline mô phỏng được duyệt,hoặc có lượt trước để khai hồ sơ rồi lượt sau chốt snapshot;không sửa snapshot đã chốt hoặc SQL chèn profile rồi gọi đó là API đã kiểm. Đây là phụ thuộc chưa được kiểm chứng ở writer.

Có sẵn `Import-AllergenCatalog.ps1` và common-allergens.json nhưng script cũ cho phép cả DB chính,nên **không gọi** và không coi cần import mới để chạy nhánh otherNote. Không thêm Allergen hoặc đổi danh mục theo task này. Nếu muốn dị ứng có mã chuẩn thay vì otherNote thì phải duyệt thay đổi đầu vào riêng,không tự import.

Template Rx309/Drug85 và20 giá trị CBC từ Result595 đã được đọc và lưu bản sao literal loại dữ liệu người bệnh trong JSON report trước khi nguồn được đề xuất reset. Không phụ thuộc Rx309/Result595 còn tồn tại sau reset. Chỉ tái dùng nguyên giá trị có phê duyệt;đề nghị người dùng duyệt việc dùng mẫu cho cohort,không suy diễn thuốc/liều mới từ J06.9. Không tự diễn giải ảnh X-quang.

### 0.5. Lịch tuần và các mâu thuẫn cần duyệt

- Có9 **nhóm tuần**,nhưng schema WorkSchedule bắt buộc1 department_id.4 khoa3077/3078/503/502 cần **36 WorkSchedule**,mỗi khoa9 đợt,không overlap trong khoa. Nếu yêu cầu đúng9 dòng WorkSchedule toàn DB thì không thể đồng thời có lịch đủ4 khoa và2 head với schema hiện tại;chưa tự coi cách hiểu9 nhóm là đã được duyệt.
- Mô hình460 assignment:124 ONSITE room5038;124 LAB DEMO room5039;106 XN room949;106 CDHA room948. XN nghỉ thứ Ba,CDHA nghỉ thứ Tư;DEMO LAB2 người luân phiên. Cả ca sáng/chiều,cuối tuần vàtuần30/11–06/12 đều có;không overlap staff hoặc room. Head LAB quản lý đợt,không tự cấp LAB_STAFF để bắt head trực CLS.
- Mọi đợt LAB đều có queue/order của cohort,đã kiểm bằng graph;CTM/X-quang/DEMO_CLS phân bố mỗi loại ít nhất1/tuần trong9 tuần. Mỗi đợt khám có các Encounter;không tạo Appointment khám cho khoa LAB. Các assignment clinic cuối kỳ có capacity dự kiến24,phải duyệt vì chưa phải cấu hình đã chốt.
- Giá không phủ06/10–06/11,CTM/X-quang từ27/11,DEMO khám từ05/12;năm bác sĩ mới không có giá. Yêu cầu hiện tại giữ nguyên giá ⇒ không thể tạo lịch sử hợp lệ hai tháng bằng giá hiện có. Không lùi valid_from/chọn giá hôm nay/sửa snapshot để qua validation. Cần duyệt thêm khoảng giá mới với mức cụ thể hoặc thay phạm vi ngày;không thuộc thao tác được phép hiện tại.
- Membership/head term lịch sử tương tự chưa đủ;không tự đổi14 membership/6 headterm cũ. Cần chốt khoảng bổ sung/tái phân công đúng khoa với điều kiện không overlap và head author hợp lệ,không giả quyền publish.
- Nếu mỗi trong30 bệnh nhân phải có CLS **trong EMR đã hoàn tất**,và vẫn có2 lượt WAITING_CLS mới,thì cần ít nhất32 CLS. Giữ giới hạn30 chỉ định hiện tại ⇒28 người có CLS trong EMR completed,2 người có CLS ở lượt đang chờ (1 draft/1 published chưa review),chưa xuất CLS đó vào Patient EMR. Cần duyệt ngoại lệ này hoặc tăng giới hạn ≥32;không giả review/complete để đủ dữ liệu.

### 0.6. STT không tái sử dụng — chỉ đề xuất migration mới

V30 không có counter/sequence/STT ổn định theo ngày hoặc LAB room/day. **Không áp dụng migration**. Hợp đồng đề xuất:ngày STT là ngày khám từ WorkAssignment.work_date theo UTC+7,toàn cơ sở cho Encounter;LAB theo ngày tiếp nhận/phòng. UNIQUE(day,number),số đầu1,không đổi theo status,không dùng ROW_NUMBER hoặc reseed identity.

Yêu cầu “không tái sử dụng số đã cấp” làm đề xuất counter cùng transaction booking trong preflight không đủ:nếu booking rollback thì counter cũng rollback,cho phép tái dùng số. Phương án mới cần **reservation ledger ghi commit riêng** với PK/bộ khóa ngày và số,requestKey/requestHash UNIQUE,cấp dưới application lock hoặc UPDLOCK/HOLDLOCK. Booking sau đó gắn reservation id vào Encounter trong transaction riêng;thất bại thì reservation FAILED/VOID vẫn giữ số,không thu hồi,có thể có khoảng trống. Replay cùng request trả reservation/Encounter cũ,khác payload bị conflict;không chuyển reservation cũ cho người/Encounter khác. LAB tương tự khóa `(room,day)`;quay lại ngày mới có reservation mới,lịch sử cũ giữ nguyên. Cần migration mới sauV30 được duyệt,số version trống kiểm lại trước tạo vàtest hai connection thực;không đánh dấu concurrency PASS chỉ từ unittest.

### 0.7. Backup/rollback và điều kiện DEMO.REBUILD.03

Backup COPY_ONLY/CHECKSUM/VERIFYONLY ở mục2 là bằng chứng phiên REBUILD.01,chưa chạy backup/restore mới trong REBUILD.02. Trước thực thi phải đóng writer/webhook Test,kiểm hash/PK manifest còn khớp,tạo backup mới vàrestore rehearsal tới DB riêng được duyệt. Không gọi rollback của read transaction hoặc virtual transaction là đã thử khôi phục dữ liệu SQL. Reset thực transaction XACT_ABORT + giữ FK;rebuild API/historical nhiều transaction phải có checkpoint/idempotency;không transaction chung bao HTTP. Không overwrite main,không reset identity,không sửa bank evidence/AuditEvent.

**Chưa đủ điều kiện thực thi**:cần duyệt36 đợt/9 nhóm tuần,284 dòng reset và35 dòng bảo toàn,giá/membership/capacity,mẫu Rx cho cohort,ngoại lệ28/30 CLS trong EMR hoặc tăng số chỉ định,STT migration hoặc tách STT,adapter lịch sử Test. Cần hoàn thiện/kiểm writer và tính lại tổng SQL tạo sau các quyết định này;không thể báo manifest số tạo cuối cùng đầy đủ khi vẫn giữ giá bất biến và yêu cầu lịch sử trái nhau.

Đúng một nhiệm vụ tiếp theo: **DEMO.REBUILD.03 — thực thi reset và rebuild**, chỉ bắt đầu phần ghi sau khi các điều kiện trên được duyệt và đạt. Lý do:phạm vi reset đã bảo toàn chứng cứ,công cụ chỉ đọc/mô phỏng đã kiểm;không còn lý do xóa mù nhưng còn các gate thực thi chưa được phép tự vượt.

Prompt: “Thực hiện DEMO.REBUILD.03 theo mục0/JSON manifest của DEMO_DATABASE_REBUILD_PLAN.md:sau khi tôi chốt các blocker,hoàn thiện adapter Test/invariants và số tạo SQL cuối,dry-run lại,kiểm DB_NAME/Test hard guard,giữ chứng cứ P16/SePay/AuditEvent và toàn bộ dữ liệu nền đã chốt. Đóng writer Test,backup mới/restore rehearsal được duyệt,kiểm manifest hash rồi mới reset284 dòng/25 bảng và rebuild cohort theo kế hoạch được duyệt;không DB chính,không fake bank,không bypass validation/SQL sửa trạng thái cuối. Nếu hash thay đổi hoặc giá/membership/STT/ca còn thiếu thì dừng trước ghi. Credentials ngoài repo;test SQL rollback/concurrency và browser các Portal,lint/build/backend phù hợp,cập nhật PROGRESS,báo mã dữ liệu/PASS/FAIL/BLOCKED.” Chưa thực hiện nhiệm vụ này;dừng chờ người dùng duyệt.

## 1. Phạm vi và bằng chứng

Yêu cầu hiện tại chỉ cho phép khảo sát, backup và lập phương án. Phiên này không gọi API đăng nhập/ghi nghiệp vụ, không DELETE/INSERT/UPDATE dữ liệu ứng dụng, không chạy seeder, migration, reset identity hoặc khôi phục DB. Backup được thực hiện theo yêu cầu riêng; SQL Server ghi lịch sử backup vào msdb theo cơ chế chuẩn. Không kết nối DB chính. Các số liệu là snapshot tại 15:26–15:30 ngày 06/12/2026, Asia/Ho_Chi_Minh (cùng UTC+7 với Asia/Saigon của ứng dụng), cần kiểm lại trước thực thi.

- DB_NAME() xác nhận `SuncareClinicMigrationTest`, SQL Server Express.
- 64 bảng người dùng, 30 dòng Flyway; V30 thành công, checksum `-993207388`; V29 checksum `633538076`. Không sửa V1–V30 hoặc Flyway history.
- 128 FK / 129 cặp cột, gồm FK composite tự tham chiếu WorkAssignment. Không phát hiện bản ghi mồ côi theo kiểm tra FK; 5 Appointment đều có đúng một Encounter. Không có sequence hoặc trigger cấp STT.
- Chỉ dùng SELECT metadata/dữ liệu để khảo sát; không mở trang LAB vì GET queue/count hiện có tác dụng carryover ghi dữ liệu.
- Kiểm lại lúc15:36:06: số dòng cả64 bảng không đổi so với snapshot đầu;hash các bảng giữ nguyên khớp snapshot bảo vệ lúc kiểm FK. Evidence `backend/target/demo-rebuild-final-check.json`;đây là kiểm tại hai thời điểm,không cam kết writer khác không phát sinh sau khi kết thúc phiên.
- Evidence local ignored: `backend/target/demo-rebuild-{preflight,details,checks,backup}.json`; helper `demo_rebuild_*.py` trong cùng thư mục. Không chứa mật khẩu/token. Tài liệu này là kế hoạch được người dùng yêu cầu, không thay thế sổ tiến độ `PROGRESS.md`.

## 2. Backup và rollback

Backup Test đã chạy `COPY_ONLY, CHECKSUM`, không ghi đè file backup cũ:

```text
C:\Program Files\Microsoft SQL Server\MSSQL16.SQLEXPRESS\MSSQL\Backup\SuncareClinicMigrationTest_demo_preflight_20261206T082704Z.bak
```

- `RESTORE VERIFYONLY ... WITH CHECKSUM`: PASS.
- Header xác nhận DatabaseName=SuncareClinicMigrationTest, IsCopyOnly=true, HasBackupChecksums=true.
- BackupSize: 56.321.024 bytes; BackupSetGUID `BBB765FD-D283-46AE-83F3-A1F4F0E7A409`; FirstLSN `759000009554400001`, LastLSN `759000009556800001`.
- Bắt đầu/kết thúc theo header máy SQL: 06/12/2026 15:27:04. Tên file dùng UTC 08:27:04Z.
- Tài khoản OS hiện tại không được đọc trực tiếp thư mục backup SQL Server, nên chưa có SHA256 file từ OS. SQL Server đọc file và VERIFYONLY đã thành công. Không tự đổi ACL.
- **Chưa restore rehearsal**: restore tạo/ghi database, nằm ngoài preflight chỉ đọc. VERIFYONLY không thay thế rehearsal.

Phương án tương lai: trước reset, ngừng đúng các writer trỏ Test và webhook Test, chụp lại số liệu/hash, backup mới rồi restore rehearsal vào database riêng có tên được duyệt. Không overwrite DB chính hoặc DB khác. Reset thuần dữ liệu dùng transaction + XACT_ABORT, giữ FK bật, kiểm số dòng ảnh hưởng trước COMMIT; lỗi thì ROLLBACK. API rebuild nhiều transaction phải có run manifest/idempotency, không giả rollback bằng xóa ngẫu nhiên. Nếu rebuild cần quay về backup, phải đóng kết nối Test, xác nhận đúng đường dẫn/logical files và được duyệt restore Test; bảo toàn backup trước/sau cùng credentials ngoài repo. Không cam kết rollback toàn bộ bằng một transaction bao quanh HTTP.

## 3. Phạm vi đề xuất xóa — chưa thực thi

Đề xuất tối đa **319 dòng / 28 bảng nghiệp vụ** trong bảng kiểm kê bên dưới, gồm cả dữ liệu P16 và SePay được đánh dấu cần duyệt. Đây không phải danh sách được phép chạy ngay. Không có điều kiện kiểu `WHERE code LIKE 'DEMO%'` thay cho closure FK.

- Toàn bộ 20 WorkSchedule và 96 WorkAssignment: người dùng đã chủ động cho phép reset tất cả lịch Test, gồm cả tương lai sau 06/12. Các lịch 2516–2519 được xác minh thuộc Test và có trong 20 dòng; không còn bắt buộc giữ.
- Appointment IDs: 2211,2212,2820,2828,2829; Encounter IDs: 2193,2194,2779,2787,2788. Nếu xóa lịch phải xóa đồng bộ các con đã duyệt, không giữ Encounter mồ côi.
- ClinicalOrder IDs: 1977,1978,2343,2344,2345,2346. Invoice IDs: 2339,2737,2738,2746,2747. Payment IDs: 1295,1642,1650,1651.
- FileObject219 là ảnh CLS SQL, chỉ xóa cùng ResultAttachment/ResultVersion/Order/Encounter đã duyệt; không gọi xóa Cloudinary hoặc thay storage config. Không có FileObject avatar trong snapshot.
- Xóa 75 CommandReceipt gắn resource bị reset sau khi export manifest: giữ receipt cũ có thể replay tới ID đã xóa. Kiểm tra hiện tại không thấy receipt thiếu đích; xóa dựa trên resource_type + resource_id + danh sách đóng băng, không xóa receipt ngoài phạm vi nếu phát sinh mới.
- **Giữ nguyên toàn bộ 16.114 AuditEvent**, kể cả audit lịch sử các resource bị reset; lưu run manifest để phân biệt ID cũ và đợt rebuild. Audit không có FK tới từng resource đa hình, nên giữ không cản reset. Không dùng IDENTITY reseed hoặc tái dùng ID cũ vì sẽ làm audit trỏ nhầm.
- Giữ nguyên 3 Patient, 15 Account, 12 Staff và quyền/phân công tổ chức hiện hữu; không xóa tài khoản P16 chỉ vì tên có prefix test. Bổ sung cohort mới tách biệt nếu được duyệt. AuthToken giữ nguyên trong preflight; trước thực thi cần chính sách ngắt writer/session Test, không tự revoke bây giờ.
- Các bảng legacy BookingHold/OnlineSlot/SlotReservation/Refund/RefundRequest/VideoSession/VideoParticipation đều 0, giữ bảng/schema và không tạo dữ liệu mới. Có inbound FK từ các bảng này tới lịch/Encounter/tiền/file: reset phải kiểm lại đều 0 và dừng nếu phát sinh, không tự dọn nghiệp vụ ngoài scope.

### Bản ghi nguồn gốc cần chủ dự án xác nhận

1. Nhóm P16 `P16844B3D8FDFE9`: lịch3569/3570, Appointment2820, Encounter2779, CLS2343/2344, Invoice2737/2738, Patient4519/4520, Staff7123/7124 và các tài khoản `p16.*`. Prefix/shape khớp fixture trong `OnsiteAppointmentBookingIT`, nhưng không coi prefix là bằng chứng đủ để tự xóa. Đề xuất xóa phần vận hành trong319 dòng sau duyệt; giữ nhân sự/tài khoản/danh mục. Encounter2779 đã IN_PROGRESS trong khi lịch là07/12 (tương lai so với snapshot), không dùng làm mẫu hợp lệ cho rebuild.
2. SePay Payment1642/Request283/Event307 liên kết Invoice2737; Request284 thuộc Invoice2738 còn PENDING. PaymentEvent305,306,315 là VALID/REVIEW, không có payment_request_id. Cả4 payload có marker test, nhưng marker và DB Test không tự chứng minh mọi chứng cứ provider đều có thể bỏ. Cần duyệt rõ việc archive/reset cả4 event,2 request,1 payment SEPAY; nếu chưa duyệt thì không xóa chuỗi Invoice/Encounter/lịch cha tương ứng. Không tạo/fabricate event ngân hàng để thay thế.
3. `cls.dev.admin` Account1825/Staff951 là tài khoản nền, không phải cohort mới: giữ. Danh mục P16 (khoa4605/4606, chuyên khoa2959, phòng7229–7231, dịch vụ4169/4170, giá6703/6704 và giá CLS liên quan) giữ theo yêu cầu bảo toàn danh mục; không tự sửa hoặc làm sạch.
4. Audit và SystemSetting không được xóa theo suy đoán nguồn gốc. Mọi dòng phát sinh sau snapshot mà chưa có trong manifest phải làm reset dừng để kiểm lại, không tự mở rộng danh sách.

## 4. Nhân sự, tài khoản và dữ liệu nền

Hiện có 6 account mang role DOCTOR, 5 LAB_STAFF, 4 DEPARTMENT_HEAD, 2 CASHIER; một người có thể nhiều role. Các con số này bao gồm tài khoản fixture P16 và trưởng khoa LAB, không tương đương 6 bác sĩ khám đủ điều kiện.

| Tài khoản | Kiểm tra chỉ đọc | Khoảng hiện có / hạn chế |
|---|---|---|
| demo.doctor | Account8201/Staff4402 ACTIVE, DOCTOR+DEPARTMENT_HEAD, có bcrypt hash | Khoa3077, Specialty2033; phân khoa/nhiệm kỳ từ05/12, không phủ06/10–04/12; giá khám100000 từ05/12 |
| demo.labhead | Account8202/Staff4403 ACTIVE, DOCTOR+DEPARTMENT_HEAD, có bcrypt hash | Trưởng DEMO_LAB3078 từ05/12; không có LAB_STAFF, không tự xếp làm người thực hiện CLS |
| demo.lab | Account8203/Staff4404 ACTIVE, LAB_STAFF | Khoa3078 từ05/12, Room5039 chỉ hỗ trợ DEMO_CLS3048 |
| demo.cashier | Account8204/Staff4405 ACTIVE, CASHIER | Dùng lại; cần thêm1 cashier DEMO nếu không dùng P16 |
| demo.task01.xn.lab | Account11667/Staff7139 ACTIVE, LAB_STAFF | XN503 từ06/12; CTM544 tại949/950, có giá120000 từ27/11 |
| demo.task01.cdha.lab | Account11669/Staff7141 ACTIVE, LAB_STAFF | CDHA502 từ06/12; X-quang568 tại948, có giá150000 từ27/11 |
| demo.task01.xn.head / cdha.head | Hai trưởng khoa bổ sung đang ACTIVE | Giữ quyền/nhiệm kỳ; không tự thu hồi để giảm tổng trưởng khoa về2 |

Không gọi login để “kiểm tra password” vì login ghi last_login_at/token, trái preflight không ghi. PASS ở đây là cấu trúc account/role/link/hiệu lực hiện tại, **chưa phải đăng nhập nghiệm thu mới**. Không đọc/in password hoặc password_hash. Credentials đã có trong file local cũ cần được bàn giao sang vị trí ngoài repo ở bước được duyệt, không tạo/chuyển file credentials trong preflight.

Đề xuất cohort hoạt động: 36 bệnh nhân (dùng demo.patient +35 mới;2 Patient P16 giữ ngoài cohort, tổng38), 6 bác sĩ khám (demo.doctor +5 mới), 4 LAB (3 DEMO có sẵn +1 mới), 2 cashier (demo.cashier +1 mới), 2 trưởng khoa chính trên Portal (demo.doctor/demo.labhead). Hai trưởng XN/CDHA vẫn giữ nguyên ngoài con số “2 trưởng khoa chính”; nếu người dùng muốn chỉ đúng2 tài khoản head trong toàn DB thì mâu thuẫn yêu cầu giữ head cũ và cần quyết định riêng.

Tạo mới 42 Account =35 Patient +7 Staff, tương ứng42 AccountRole (35 PATIENT+5 DOCTOR+1 LAB_STAFF+1 CASHIER); không đổi catalog Role/Permission hoặc role của account cũ. Bác sĩ khám được tách khỏi3 trưởng khoa LAB có role DOCTOR nhưng chưa đủ điều kiện khám. Tổng role DOCTOR sau thêm5 là11 toàn DB, trong đó6 thuộc cohort khám. Không gọi đó là11 bác sĩ khám đã được phân lịch.

Credentials mới dự kiến `%LOCALAPPDATA%/SuncareClinicDemo/rebuild-<runId>/credentials.local.json` ngoài checkout và ngoài log. File giới hạn quyền user hiện tại, mật khẩu ngẫu nhiên, không ghi vào Markdown/git. Chưa tạo tài khoản hoặc file này.

### Điều kiện nền chưa đạt

- **Allergen=0**, PatientAllergy=0. Không thể gắn dị ứng “từ danh mục hiện có”. Giữ0 và đánh dấu chưa đáp ứng; cần người dùng cung cấp/duyệt bộ danh mục chuẩn ở task riêng, hoặc duyệt cohort khai báo không có dị ứng đã biết. Không tự thêm dị nguyên giả hoặc coi thiếu dữ liệu là không dị ứng.
- Giá dịch vụ **không phủ06/10–06/11**: giá sớm nhất toàn DB là07/11; giá CTM/X-quang từ27/11; giá khám demo.doctor từ05/12. Năm bác sĩ mới chưa có giá. Không được sửa valid_from/snapshot hoặc chọn giá hiện tại cho giao dịch quá khứ. Cần duyệt bổ sung các khoảng giá lịch sử còn thiếu với mức giá được chủ dự án chốt, giữ nguyên37 dòng cũ. Nếu “giữ giá” nghĩa không được thêm bất kỳ dòng giá nào, mục tiêu lịch sử hai tháng là BLOCKED.
- Membership/nhiệm kỳ head không phủ hai tháng. Cần duyệt thêm khoảng hiệu lực lịch sử không chồng các dòng hiện có cho nhân viên/cohort và head, không sửa ngày cũ để né validation. Trưởng khoa3078 không tự có quyền publish cho503/502; phải dùng head đúng khoa hoặc duyệt nhiệm kỳ hợp lệ, không giả actor.
- Room/Specialty: có6 khoa,2 chuyên khoa,10 phòng,2 ca,36 dịch vụ,38 RoomService,72 chỉ số,400 Drug,15845 DiagnosisConcept. Trong cohort khám chính chỉ Specialty2033/Room5038 có sẵn; có thể luân phiên6 bác sĩ trên phòng này, không cần tạo khoa/phòng. Giữ nguyên ca551 08–12 và590 14–18. CTM chọn949; X-quang chọn948; DEMO_LAB3078 dùng5039/DEMO_CLS, không gán CTM/X-quang cho5039 khi chưa có hỗ trợ.
- Mẫu đơn đã được duyệt ở TASK01: Prescription309, Drug85, dose1 viên, đường Uống(DEMO), tần suất2 lần/ngày(DEMO),3 ngày,6 viên. Chỉ đề xuất tái dùng **nguyên mẫu sau khi duyệt dùng cho rebuild**; không suy diễn thêm liều/chẩn đoán/thuốc từ tên bệnh. Lưu template đã chuẩn hóa ngoài dữ liệu sắp xóa trước reset; không phụ thuộc Rx309 sau xóa. Không đưa dữ liệu mô phỏng vào hướng dẫn điều trị thực tế.

## 5. Phân lịch theo tuần — mục tiêu có điều kiện

62 ngày06/10–06/12,9 khoảng do người dùng chỉ định:

| Tuần | Khoảng ngày2026 | Số ngày | Số đợt dự kiến | Phân công dự kiến |
|---|---|---:|---:|---:|
| 1 |06/10–11/10|6|4|48|
| 2 |12/10–18/10|7|4|56|
| 3 |19/10–25/10|7|4|56|
| 4 |26/10–01/11|7|4|56|
| 5 |02/11–08/11|7|4|56|
| 6 |09/11–15/11|7|4|56|
| 7 |16/11–22/11|7|4|56|
| 8 |23/11–29/11|7|4|56|
| 9 |30/11–06/12|7|4|56|
| Tổng | |62|36|496|

Mỗi tuần4 đợt riêng khoa3077 khám,3078 LAB DEMO,503 XN,502 CDHA; mỗi khoa1 đợt/tuần, không chồng đợt. Mỗi ngày2 ca/phòng:124 ONSITE tại5038;124 LAB tại5039;124 LAB XN949;124 LAB X-quang948.6 bác sĩ luân phiên ONSITE;4 LAB luân phiên nhưng mỗi ca chỉ3 vị trí, một người nghỉ. Không trùng staff, không trùng phòng theo yêu cầu riêng của bộ demo (dù nghiệp vụ chung hiện cho phép chung phòng). Giữ sức chứa patient riêng từng assignment, không tự lấy capacity thực tế chưa được chốt làm giá trị cứng.

Công bố toàn bộ36 đợt sau kiểm quyền, phân khoa/nhiệm kỳ, specialty, room-service, giá và xác nhận lịch quá khứ; giao dịch Appointment dùng lịch đã công bố đúng ngày. Tuần cuối có đợt do demo.doctor quản lý tại3077 và demo.labhead quản lý tại3078, đồng thời lịch staff XN/CDHA do head đúng khoa. “Có lịch cho trưởng khoa LAB” được hiểu có đợt quản lý và nhân viên trực thuộc, không tự cấp LAB_STAFF cho demo.labhead để thực hiện xét nghiệm. Nếu cần chính head đứng ca LAB, phải duyệt vai trò/điều kiện trước.

36 đợt đều có Appointment/Encounter liên kết: mỗi tuần có lượt ở khoa3077;3 khoa LAB có ClinicalOrder/queue/result gắn về Encounter đó, không tạo Appointment khám cho khoa LAB. 28 CLS phân bố CTM14/X-quang14, thêm vài trường hợp DEMO_CLS nếu được duyệt sẽ làm thay đổi số lượng chỉ số/file và cần cập nhật manifest; **mặc định bảng số lượng giữ28 CTM/X-quang**, nên lịch3078 phục vụ Portal/khả dụng nhưng chưa có CLS sử dụng. Nếu yêu cầu mọi đợt LAB cũng phải có hoạt động, cần phân bổ lại28 CLS cho cả3 khoa và chốt lại định lượng trước build. Không đánh dấu đáp ứng liên kết hoạt động tất cả36 đợt khi còn điểm này.

## 6. Định lượng bệnh án và dữ liệu mới

Booking API luôn tạo Appointment+Encounter nguyên tử, có unique Encounter.appointment_id; không giữ Appointment thiếu Encounter để ép số lượng. Chọn **60 Appointment +60 Encounter**, nằm trong cả hai khoảng60–100/40–60.36 bệnh nhân mỗi người ít nhất1 lần COMPLETED;24 lượt còn lại là tái khám của các bệnh nhân này.

| Trạng thái Encounter | Số lượng | Điều kiện demo |
|---|---:|---|
| COMPLETED |36|FINAL chính, hết phải thu, không đơn DRAFT,14 lượt có CLS đã review đúng phiên bản;36 đơn ISSUED|
| WAITING_CLS |8|8 invoice trả đủ;12 CLS:4 READY,4 ACCEPTED chưa start,2 IN_PROGRESS có draft,2 COMPLETED/PUBLISHED chưa review|
| IN_PROGRESS |8|6 lượt chưa thu phí khám;2 lượt có CLS PENDING_PAYMENT và invoice DRAFT;không tạo thanh toán đủ giả|
| PLANNED |8|BOOKED, chưa bắt đầu, chưa snapshot/đơn/kết quả|
| CANCELLED / NO_SHOW |0|Schema có enum nhưng không có endpoint onsite đang hỗ trợ trong controller hiện tại;không SQL gán trạng thái để đủ mẫu|

Các trạng thái mở đặt vào ngày demo thực thi, không rải WAITING_CLS/READY chưa bắt đầu đã quá hạn vào tháng10 để job tự hủy. Ngày06/12/2026 chỉ còn ca chiều tại lúc preflight; nếu hết ca trước khi được duyệt thì phải lập lại kế hoạch lượt đang chạy theo ngày/ca hợp lệ, không đổi giờ máy/giờ ca. Lịch sử còn lại dùng seeder riêng được duyệt.

### Số dòng tạo dự kiến ở các bảng nghiệp vụ

Các con số sau là **thiết kế có điều kiện**, chưa là đầu ra đã tạo; phải chốt fixture manifest chi tiết và dry-run trước khi gọi là số cuối cùng:

| Bảng | Tạo mới mục tiêu | Cách tính |
|---|---:|---|
| Patient |35|+1 demo.patient đang giữ =36 cohort;2 P16 ngoài cohort|
| Account |42|35 patient+7 staff|
| AccountRole |42|Mỗi account mới1 role;head cũ giữ nguyên|
| Staff |7|5 bác sĩ khám+1 LAB+1 cashier|
| StaffDepartment |chưa chốt|6 cho staff mới có ca+phần lịch sử thiếu của staff/head cũ;cashier không tự gán khoa|
| StaffSpecialty |5|Bác sĩ mới vào chuyên khoa có sẵn|
| DepartmentHeadAssignment |chưa chốt|Khoảng lịch sử cho các khoa được dùng;không sửa6 dòng cũ|
| ServicePrice |chưa chốt|Khoảng lịch sử còn thiếu và giá5 bác sĩ;chỉ bổ sung nếu được duyệt|
| WorkSchedule |36|4 khoa×9 tuần|
| WorkAssignment |496|4 vị trí×2 ca×62 ngày|
| Appointment |60|Tất cả có Encounter|
| Encounter |60|36/8/8/8 theo bảng trạng thái|
| PrevisitResponse |60|Triệu chứng mô phỏng tại booking|
| EncounterHistorySnapshot |52|60 trừ8 chưa start;resume không nhân đôi|
| PatientHistory |36|Một bản khai/tóm tắt lịch sử cho mỗi bệnh nhân cohort|
| PatientAllergy |0 — BLOCKED yêu cầu dị ứng|Allergen hiện rỗng;không tự tạo hoặc mặc định không dị ứng|
| VitalSign |52|Một lần ghi cho mỗi lượt đã start|
| Diagnosis |52|36 FINAL chính+16 PRELIMINARY ở lượt mở|
| EncounterSymptom |0|Không bắt buộc thêm liên kết triệu chứng;chief complaint/previsit vẫn có|
| ClinicalOrder |28|14 ở COMPLETED+12 ở WAITING_CLS+2 PENDING_PAYMENT|
| ClinicalQueueEntry |22|16 DONE+4 ACCEPTED+2 STARTED;4 READY và2 chưa thu không vào queue|
| ResultVersion |18|16 PUBLISHED+2 DRAFT;version1,không đính chính|
| ResultValue |180|9 bản CTM×20 chỉ số có sẵn;9 X-quang dùng mô tả/kết luận|
| ResultAttachment |9|Một ảnh thật cho mỗi bản X-quang,draft hoặc published|
| FileObject |9|SQL bytes;5 MiB/file,giữ cấu hình storage|
| ClinicalReview |14|Các kết quả thuộc14 lượt COMPLETED;2 published còn lại chờ review|
| Prescription |36|ISSUED,không đơn DRAFT trong36 lượt completed|
| PrescriptionItem |36|Một dòng mẫu đã được duyệt/đơn;không tự kê thêm|
| Invoice |52|50 ISSUED+2 DRAFT;8 PLANNED chưa lập invoice|
| InvoiceLine |80|52 phí khám+28 CLS,mỗi Encounter thu phí khám tối đa1 lần|
| Payment |44|CASH cho36 completed+8 waiting;không tạo giao dịch ngân hàng giả|
| PaymentAllocation |70|44 dòng phí khám+26 CLS đã trả;2 CLS chưa thu không được READY|
| PaymentRequest / PaymentEvent |0 / 0|Không mô phỏng giao dịch provider để tô dữ liệu;giữ cấu hình SePay/VietQR|
| AppointmentEvent |96 dự kiến|60 BOOKED+36 COMPLETED theo API hiện tại|
| EncounterEvent / ClinicalOrderEvent |chưa chốt|Sinh theo transition thực tế trong manifest,không chỉ INSERT trạng thái cuối|
| CommandReceipt / AuditEvent |chưa chốt|Theo các lệnh thực tế/đợt import có runId;không tự bịa số hoặc bỏ audit để khớp chỉ tiêu|
| AuthToken |không ấn định|Session ngắn hạn cho API provisioning;logout sau dùng,không seed token|
| Các bảng danh mục còn lại |0|Giữ nguyên;Allergen muốn bổ sung phải được duyệt riêng|

Do còn blocker về giá, dị ứng, lịch sử, STT và phân bố LAB, **chưa thể đưa ra số dòng tạo chính xác cho mọi bảng**. Những ô “chưa chốt” là đầu vào bắt buộc trước thực thi; không che bằng khoảng số ngẫu nhiên hoặc xem bảng mục tiêu là script sẵn sàng chạy.

## 7. STT Encounter và LAB

Hiện chỉ có Encounter.id/code, queue.id/checked_in_at; không có cột ngày/STT, counter table, sequence hoặc unique theo ngày. Mã ENC/CLS không phải STT bắt đầu1. ROW_NUMBER trên danh sách lọc thay đổi theo dữ liệu, không đáp ứng số ổn định.

Phương án đề xuất, **chưa triển khai và cần duyệt ngoại lệ thêm schema**:

- Giữ V1–V30; nếu cần schema mới thì kiểm số migration trống kế tiếp, dự kiến V31, không sửa V30.
- Encounter có `registration_date` theo UTC+7 và `daily_number`, unique(date,number); ngày/STT bất biến sau cấp. Counter có PK ngày; khóa `UPDLOCK,HOLDLOCK` hoặc application lock theo ngày trong cùng transaction booking, cấp số1..n rồi tạo Appointment+Encounter+receipt. Retry đã commit trả lại Encounter/STT cũ; rollback không để booking nửa chừng; unique SQL là hàng rào cuối cùng. Test hai connection cùng ngày và đổi ngày UTC+7.
- Cần chốt STT toàn phòng khám hay theo phòng/bác sĩ; mặc định đề xuất **toàn phòng khám/ngày**, phù hợp yêu cầu “mỗi Encounter STT theo ngày”. Không dùng identity toàn DB hoặc reset identity mỗi ngày.
- LAB nếu duyệt: lưu ngày/phòng/STT trên queue với counter PK(room_id,date), unique(room,date,number); định nghĩa quay lại cùng ngày giữ số hay tạo lượt mới cần chốt. Đề xuất queue mới ngày mới cấp số mới, replay cùng queue giữ số; không ghi lại số trên order cũ khi có queue history. Không dùng STT Encounter cho LAB.
- Yêu cầu “giữ schema” và “bổ sung STT nếu thiếu” hiện cần một quyết định rõ: cho phép migration mới, hoặc dời STT ra task riêng. Không tự thay bằng số hiển thị tạm rồi báo đã đáp ứng.

## 8. Tạo lịch sử và bảo vệ đường ghi production

`OnsiteAppointmentBookingService` chặn request.date < hôm nay; candidate/INSERT kiểm `ends_at > SYSUTCDATETIME()`. LAB kiểm đúng ca, staff, room, tiền, hạn và accepted trong ngày. API scheduling có thể công bố quá khứ nhưng không cho booking/LAB giả thời gian quá khứ. Không đổi clock hệ điều hành, SQL clock, job flag thành bypass hoặc thêm request timestamp cho API public.

Đề xuất seeder lịch sử **chưa viết/chưa chạy**:

1. Module/tool offline riêng ngoài runtime production, chỉ có thể kết nối tên Test chính xác và kiểm instance/local host + V30 checksum. Cấm nhận database tùy ý; không kích hoạt qua endpoint, bootstrap hoặc migration tự chạy. Cần opt-in thủ công, runId, manifest đã duyệt và hash của kế hoạch.
2. Tạo nhân sự/account/profile qua API hiện hữu khi được duyệt. Kịch bản quá khứ dùng thời điểm giả lập rõ trong manifest của seeder, không thay global clock; mỗi bước kiểm quyền/membership/head/giá/phòng/ca tại thời điểm kịch bản. Dùng lại transaction/calculation/invariant hiện có sau khi khảo sát khả năng tách clock; không chỉ UPDATE status hoặc insert graph cuối để né validation.
3. Chỉ transaction import Test mới được dùng adapter historical; kiểm đủ Created→Paid→Accept→Start→Draft→Confirm→Publish→Review→FINAL→Rx→Complete, thời gian đơn điệu và trong ca cho sự kiện có ca; importer audit ghi thời gian import thật và runId, phân biệt với mốc nghiệp vụ mô phỏng. Không ghi nhận chuyển khoản ngân hàng hoặc xác minh provider giả. Nếu không tái dùng được invariant mà không nới API, dừng để thiết kế lại trước ghi.
4. Mỗi scenario là đơn vị transaction nguyên tử có liên kết FK, snapshot chuẩn, snapshot giá tại thời điểm hiệu lực, BigDecimal và UTC. Ghi bytes ảnh và SHA trước confirm;không giữ transaction khi upload/network/print.
5. `COMPLETED`: FINAL, hết phải thu, kết quả current PUBLISHED đã review hoặc hủy hợp lệ, không prescription DRAFT. `WAITING_CLS`: tổng nợ Encounter=0 trong cohort này. READY kiểm từng dòng trả đủ;accept/start còn kiểm toàn Encounter,ca,room,version,hạn. Không tự đánh dấu trả đủ bằng aggregate invoice khi dòng CLS chưa đủ.
6. Đính chính, refund, online, NO_SHOW/CANCELLED không có API hợp lệ không thuộc rebuild mẫu. Historical mock chỉ là bộ DEMO được duyệt, không bằng chứng luồng API thực chạy trong quá khứ.

## 9. Đầu ra từng Portal và nghiệm thu

| Portal | Dữ liệu/luồng cần nhìn thấy | Bằng chứng cần có ở bước thực thi |
|---|---|---|
| Admin |Nhân viên,account,roles hiện có và bổ sung;danh mục nguyên trạng|Hash schema/catalog/role/price cũ trước-sau;provision đúng quyền|
| Department Head |9 đợt mỗi khoa,tuần cuối đầy đủ;head chính đúng khoa|Lịch publish thật;không overlap staff/phòng theo cohort;không giả quyền publish|
| Patient |36 tài khoản,có hồ sơ;24 lượt tái khám;chẩn đoán/CLS/đơn công bố|Mỗi người ít nhất1 EMR completed;không thấy draft hoặc hồ sơ người khác|
| Doctor |Danh sách theo ngày/STT,PLANNED/IN_PROGRESS/WAITING_CLS/COMPLETED|Đúng owner;reviewversion;resume giữ snapshot;in FINAL/Rx ISSUED|
| LAB |3 phòng theo service,READY/ACCEPTED/STARTED/DONE;ảnh/kết quả|Đủ tiền/ca/phòng;queue không trùng;SQL bytes/hash đúng;publish bất biến|
| Cashier |50 invoice issued,2 draft,44 receipt CASH,8 lượt chưa thanh toán|Tổng Payment=Allocation ở cohort;không phân bổ vượt dòng;không fake ngân hàng|

Kiểm backend/SQL invariants và browser các portal;lint/build nếu có thay đổi Web;backend test nếu có tool/service/migration mới. Hai connection thật cho STT/booking/accept/start nếu thay phần cạnh tranh. Không chạy các fixture IT tự seed/cleanup vào DB đang preflight. Phiên này chỉ kiểm SELECT/FK/metadata và backup VERIFYONLY, **không chạy lint/build/backend/browser** vì không đổi ứng dụng và không được ghi nghiệp vụ.

## 10. Đóng băng writer, idempotency và điều kiện dừng

- Snapshot phát hiện runtime nghe8080(PID28844),8087(PID13544),18081(PID9148),Web5189(PID13496). Chưa dừng process. Chưa khẳng định8080 trỏ DB nào vì không đọc/in toàn bộ command line có thể chứa secrets;bước thực thi phải xác minh datasource theo trạng thái an toàn trước ngừng.8087 là runtime SePay Test đã biết từ ledger,18081 là Test TASK01. Không dừng runtime chính hoặc process không thuộc scope.
- Trước backup cuối/reset phải đóng ingress webhook Test/tunnel và job Test, không sửa cấu hình persistent SePay/VietQR/storage;lưu trạng thái để bật lại. Không tắt production. API đọc LAB cũng có thể ghi carryover,dù job tắt;không cho UI/worker khác truy cập Test khi làm destructive transaction.
- Run manifest ngoài repo định danh tự nhiên `runId + patientKey + appointmentKey + orderKey + version`;mapping sang ID thật. API dùng Idempotency-Key cố định theo command/manifest. Seeder có bảng/receipt hoặc manifest kèm hash để phát hiện scenario đã commit;chạy lại không tạo trùng hoặc xóa lại dataset mới. Nếu schema giữ nguyên thì không tự tạo bảng tracking trong DB;thiết kế ledger/receipt phải được duyệt trước.
- Không reset identity;replay không trả ID đã bị xóa vì đã loại đúng CommandReceipt cũ của reset. Snapshot số dòng, PK/hash, FK graph và V30 phải khớp manifest;thay đổi mới làm dừng. Ghi manifest sự kiện xóa và giữ audit cũ,không tạo resource cùng ID lịch sử.
- Dừng nếu bất kỳ bảng legacy/provider event/receipt ngoài danh sách có thêm dữ liệu;không đủ quyền backup/restore;giá/nhân sự/phòng không đủ;counter/schema chưa được duyệt;ca hết hạn;hash dữ liệu cần giữ đổi;constraint có orphan/untrusted hoặc batch bị overlap.

## 11. Quyết định cần duyệt trước reset

1. Duyệt **319 dòng/28 bảng** theo snapshot, gồm P16 vận hành và chứng cứ SePay đã liệt kê;giữ AuditEvent,account/patient/staff/catalog và schema. Nếu chưa xác nhận nguồn provider thì reset toàn lịch vẫn BLOCKED,không tự xóa một nửa chuỗi phụ thuộc.
2. Duyệt60 Appointment/60 Encounter và cohort36 bệnh nhân;6 bác sĩ khám/4 LAB/2 cashier/2 head chính nhưng giữ toàn bộ head cũ. Duyệt giữ3 Patient cũ ngoài/phối hợp cohort như kế hoạch.
3. Chọn cách xử lý dị ứng rỗng;duyệt giá lịch sử/giá bác sĩ mới/capacity và membership/head term lịch sử. Không sửa37 giá/14 membership/6 head term cũ để làm dữ liệu hợp lệ giả.
4. Duyệt seeder lịch sử Test riêng và khả năng thêm migration STT mới (hoặc tách STT khỏi đợt rebuild);không thay schema/V30 trong preflight.
5. Chốt phân bổ28 CLS giữa CTM/X-quang/DEMO_CLS để mọi đợt LAB có hoạt động nếu bắt buộc;chốt tái dùng mẫu Rx309 và nội dung mô phỏng. Bảng định lượng phải cập nhật tương ứng trước ghi.
6. Duyệt restore rehearsal DB riêng và cửa sổ dừng writer Test;kiểm lại ngày/ca thực khi thực thi. Cho phép đăng nhập/provision chỉ bắt đầu sau duyệt,credentials ngoài repo.

**Chỉ đề xuất một nhiệm vụ tiếp theo:** DEMO.REBUILD.02 — chốt manifest/phụ thuộc và chuẩn bị công cụ reset–rebuild Test có dry-run. Lý do: reset trọn phụ thuộc và dữ liệu lịch sử hiện chưa đủ điều kiện để thực thi an toàn,phải khóa phạm vi trước khi viết công cụ destructive.

Prompt thực hiện sau duyệt: “Dựa trên DEMO_DATABASE_REBUILD_PLAN.md,hãy chốt các quyết định mục11 và lập manifest PK/số lượng/timeline cho reset319 dòng của Test và rebuild cohort60 lượt. Giữ mọi danh mục/account/head cũ,V1–V30 và audit;không xóa chứng cứ chưa xác nhận. Chuẩn bị công cụ chỉ Test và seeder lịch sử dùng invariant thật,phương án STT có đồng thời nếu đã duyệt,credentials ngoài repo,rollback/idempotency và dry-run không commit. Không nới API production,không giả giao dịch ngân hàng. Chưa chạy DELETE/INSERT/UPDATE reset/rebuild hoặc migration trên Test cho đến khi dry-run/manifest cuối được tôi duyệt;đối chiếu ngày/ca và backup trước mỗi giai đoạn. Báo PASS/FAIL/BLOCKED và cập nhật PROGRESS.”

## Phụ lục A — kiểm kê số dòng theo bảng

| Bảng dbo | Hiện có | Đề xuất xóa sau duyệt | Giữ dòng cũ |
|---|---:|---:|---:|
| Account | 15 | 0 | 15 |
| AccountRole | 22 | 0 | 22 |
| Allergen | 0 | 0 | 0 |
| Appointment | 5 | 5 | 0 |
| AppointmentEvent | 7 | 7 | 0 |
| AuditEvent | 16114 | 0 | 16114 |
| AuthToken | 158 | 0 | 158 |
| BookingHold | 0 | 0 | 0 |
| ClinicalOrder | 6 | 6 | 0 |
| ClinicalOrderEvent | 18 | 18 | 0 |
| ClinicalQueueEntry | 2 | 2 | 0 |
| ClinicalReview | 2 | 2 | 0 |
| CommandReceipt | 75 | 75 | 0 |
| Department | 6 | 0 | 6 |
| DepartmentHeadAssignment | 6 | 0 | 6 |
| DepartmentSpecialty | 2 | 0 | 2 |
| Diagnosis | 2 | 2 | 0 |
| DiagnosisConcept | 15845 | 0 | 15845 |
| Drug | 400 | 0 | 400 |
| Encounter | 5 | 5 | 0 |
| EncounterEvent | 14 | 14 | 0 |
| EncounterHistorySnapshot | 4 | 4 | 0 |
| EncounterSymptom | 0 | 0 | 0 |
| FileObject | 1 | 1 | 0 |
| flyway_schema_history | 30 | 0 | 30 |
| Invoice | 5 | 5 | 0 |
| InvoiceLine | 10 | 10 | 0 |
| OnlineSlot | 0 | 0 | 0 |
| Patient | 3 | 0 | 3 |
| PatientAllergy | 0 | 0 | 0 |
| PatientHistory | 0 | 0 | 0 |
| Payment | 4 | 4 | 0 |
| PaymentAllocation | 8 | 8 | 0 |
| PaymentEvent | 4 | 4 | 0 |
| PaymentRequest | 2 | 2 | 0 |
| Permission | 14 | 0 | 14 |
| Prescription | 1 | 1 | 0 |
| PrescriptionItem | 1 | 1 | 0 |
| PrevisitResponse | 3 | 3 | 0 |
| Refund | 0 | 0 | 0 |
| RefundRequest | 0 | 0 | 0 |
| ResultAttachment | 1 | 1 | 0 |
| ResultValue | 20 | 20 | 0 |
| ResultVersion | 2 | 2 | 0 |
| Role | 6 | 0 | 6 |
| RolePermission | 14 | 0 | 14 |
| Room | 10 | 0 | 10 |
| RoomService | 38 | 0 | 38 |
| Service | 36 | 0 | 36 |
| ServiceAnalyte | 72 | 0 | 72 |
| ServicePrice | 37 | 0 | 37 |
| ShiftDefinition | 2 | 0 | 2 |
| SlotReservation | 0 | 0 | 0 |
| Specialty | 2 | 0 | 2 |
| Staff | 12 | 0 | 12 |
| StaffDepartment | 14 | 0 | 14 |
| StaffSpecialty | 3 | 0 | 3 |
| Symptom | 250 | 0 | 250 |
| SystemSetting | 0 | 0 | 0 |
| VideoParticipation | 0 | 0 | 0 |
| VideoSession | 0 | 0 | 0 |
| VitalSign | 1 | 1 | 0 |
| WorkAssignment | 96 | 96 | 0 |
| WorkSchedule | 20 | 20 | 0 |

## Phụ lục B — thứ tự xóa theo FK thực tế

| Lớp | Bảng (xóa con trước cha) |
|---:|---|
| 1 | AppointmentEvent, ClinicalOrderEvent, ClinicalQueueEntry, ClinicalReview, CommandReceipt, Diagnosis, EncounterEvent, EncounterHistorySnapshot, EncounterSymptom, PaymentAllocation, PaymentEvent, PrescriptionItem, PrevisitResponse, ResultAttachment, ResultValue, VitalSign |
| 2 | InvoiceLine, Payment, Prescription, ResultVersion |
| 3 | ClinicalOrder, PaymentRequest |
| 4 | FileObject, Invoice |
| 5 | Encounter |
| 6 | Appointment |
| 7 | WorkAssignment |
| 8 | WorkSchedule |

Trong mỗi lớp xóa các con theo PK manifest đã duyệt;không dùng NOCHECK hoặc disable FK. Với WorkAssignment thay thế, xóa successor trước predecessor,không bỏ qua FK composite `(replaces_assignment_id,schedule_id)→(id,schedule_id)`. ResultVersion có replaces_version_id:xóa version successor trước predecessor sau các review/value/file refs. Hai bản hiện có version1,nhưng script phải kiểm lại trước chạy. `DELETE` cùng bảng/cùng statement đủ closure chỉ dùng khi đã chứng minh toàn tập PK được duyệt;không tự SET NULL để thoát FK.

## Phụ lục C — toàn bộ FK hiện tại

| FK | Bảng con.cột | Bảng cha.cột | ON DELETE |
|---|---|---|---|
| FK_Account_Patient | Account.patient_id | Patient.id | NO_ACTION |
| FK_Account_Staff | Account.staff_id | Staff.id | NO_ACTION |
| FK_AccountRole_Account | AccountRole.account_id | Account.id | NO_ACTION |
| FK_AccountRole_GrantedBy | AccountRole.granted_by | Account.id | NO_ACTION |
| FK_AccountRole_Role | AccountRole.role_id | Role.id | NO_ACTION |
| FK_Appointment_department_id | Appointment.department_id | Department.id | NO_ACTION |
| FK_Appointment_doctor_id | Appointment.doctor_id | Staff.id | NO_ACTION |
| FK_Appointment_hold_id | Appointment.hold_id | BookingHold.id | NO_ACTION |
| FK_Appointment_online_slot_id | Appointment.online_slot_id | OnlineSlot.id | NO_ACTION |
| FK_Appointment_onsite_assignment_id | Appointment.onsite_assignment_id | WorkAssignment.id | NO_ACTION |
| FK_Appointment_patient_id | Appointment.patient_id | Patient.id | NO_ACTION |
| FK_Appointment_price_id | Appointment.price_id | ServicePrice.id | NO_ACTION |
| FK_Appointment_specialty_id | Appointment.specialty_id | Specialty.id | NO_ACTION |
| FK_AppointmentEvent_actor_id | AppointmentEvent.actor_id | Account.id | NO_ACTION |
| FK_AppointmentEvent_appointment_id | AppointmentEvent.appointment_id | Appointment.id | NO_ACTION |
| FK_AuditEvent_actor_id | AuditEvent.actor_id | Account.id | NO_ACTION |
| FK_AuthToken_Account | AuthToken.account_id | Account.id | NO_ACTION |
| FK_BookingHold_patient_id | BookingHold.patient_id | Patient.id | NO_ACTION |
| FK_BookingHold_price_id | BookingHold.price_id | ServicePrice.id | NO_ACTION |
| FK_BookingHold_requested_doctor_id | BookingHold.requested_doctor_id | Staff.id | NO_ACTION |
| FK_BookingHold_slot_id | BookingHold.slot_id | OnlineSlot.id | NO_ACTION |
| FK_ClinicalOrder_encounter_id | ClinicalOrder.encounter_id | Encounter.id | NO_ACTION |
| FK_ClinicalOrder_ordered_by | ClinicalOrder.ordered_by | Account.id | NO_ACTION |
| FK_ClinicalOrder_performing_department_id | ClinicalOrder.performing_department_id | Department.id | NO_ACTION |
| FK_ClinicalOrder_requested_room_id | ClinicalOrder.requested_room_id | Room.id | NO_ACTION |
| FK_ClinicalOrder_service_id | ClinicalOrder.service_id | Service.id | NO_ACTION |
| FK_ClinicalOrderEvent_actor_id | ClinicalOrderEvent.actor_id | Account.id | NO_ACTION |
| FK_ClinicalOrderEvent_order_id | ClinicalOrderEvent.order_id | ClinicalOrder.id | NO_ACTION |
| FK_ClinicalQueueEntry_accepted_by | ClinicalQueueEntry.accepted_by | Staff.id | NO_ACTION |
| FK_ClinicalQueueEntry_checked_in_by | ClinicalQueueEntry.checked_in_by | Account.id | NO_ACTION |
| FK_ClinicalQueueEntry_order_id | ClinicalQueueEntry.order_id | ClinicalOrder.id | NO_ACTION |
| FK_ClinicalQueueEntry_room_id | ClinicalQueueEntry.room_id | Room.id | NO_ACTION |
| FK_ClinicalReview_encounter_id | ClinicalReview.encounter_id | Encounter.id | NO_ACTION |
| FK_ClinicalReview_result_version_id | ClinicalReview.result_version_id | ResultVersion.id | NO_ACTION |
| FK_ClinicalReview_reviewed_by | ClinicalReview.reviewed_by | Account.id | NO_ACTION |
| FK_CommandReceipt_account_id | CommandReceipt.account_id | Account.id | NO_ACTION |
| FK_DepartmentHead_AssignedBy | DepartmentHeadAssignment.assigned_by | Account.id | NO_ACTION |
| FK_DepartmentHead_Department | DepartmentHeadAssignment.department_id | Department.id | NO_ACTION |
| FK_DepartmentHead_Staff | DepartmentHeadAssignment.staff_id | Staff.id | NO_ACTION |
| FK_DepartmentSpecialty_Department | DepartmentSpecialty.department_id | Department.id | NO_ACTION |
| FK_DepartmentSpecialty_Specialty | DepartmentSpecialty.specialty_id | Specialty.id | NO_ACTION |
| FK_Diagnosis_concept | Diagnosis.diagnosis_concept_id | DiagnosisConcept.id | NO_ACTION |
| FK_Diagnosis_encounter_id | Diagnosis.encounter_id | Encounter.id | NO_ACTION |
| FK_Diagnosis_recorded_by | Diagnosis.recorded_by | Account.id | NO_ACTION |
| FK_Encounter_appointment_id | Encounter.appointment_id | Appointment.id | NO_ACTION |
| FK_EncounterEvent_actor_id | EncounterEvent.actor_id | Account.id | NO_ACTION |
| FK_EncounterEvent_encounter_id | EncounterEvent.encounter_id | Encounter.id | NO_ACTION |
| FK_EncounterHistorySnapshot_encounter_id | EncounterHistorySnapshot.encounter_id | Encounter.id | NO_ACTION |
| FK_EncounterHistorySnapshot_recorded_by | EncounterHistorySnapshot.recorded_by | Account.id | NO_ACTION |
| FK_EncounterSymptom_encounter | EncounterSymptom.encounter_id | Encounter.id | NO_ACTION |
| FK_EncounterSymptom_symptom | EncounterSymptom.symptom_id | Symptom.id | NO_ACTION |
| FK_FileObject_uploaded_by | FileObject.uploaded_by | Account.id | NO_ACTION |
| FK_Invoice_encounter_id | Invoice.encounter_id | Encounter.id | NO_ACTION |
| FK_Invoice_hold_id | Invoice.hold_id | BookingHold.id | NO_ACTION |
| FK_Invoice_issued_by | Invoice.issued_by | Account.id | NO_ACTION |
| FK_Invoice_patient_id | Invoice.patient_id | Patient.id | NO_ACTION |
| FK_InvoiceLine_cancelled_by | InvoiceLine.cancelled_by | Account.id | NO_ACTION |
| FK_InvoiceLine_invoice_id | InvoiceLine.invoice_id | Invoice.id | NO_ACTION |
| FK_InvoiceLine_order_id | InvoiceLine.order_id | ClinicalOrder.id | NO_ACTION |
| FK_InvoiceLine_price_id | InvoiceLine.price_id | ServicePrice.id | NO_ACTION |
| FK_InvoiceLine_service_id | InvoiceLine.service_id | Service.id | NO_ACTION |
| FK_OnlineSlot_assignment_id | OnlineSlot.assignment_id | WorkAssignment.id | NO_ACTION |
| FK_PatientAllergy_allergen | PatientAllergy.allergen_id | Allergen.id | NO_ACTION |
| FK_PatientAllergy_patient_id | PatientAllergy.patient_id | Patient.id | NO_ACTION |
| FK_PatientAllergy_recorded_by | PatientAllergy.recorded_by | Account.id | NO_ACTION |
| FK_PatientHistory_patient_id | PatientHistory.patient_id | Patient.id | NO_ACTION |
| FK_PatientHistory_recorded_by | PatientHistory.recorded_by | Account.id | NO_ACTION |
| FK_Payment_confirmed_by | Payment.confirmed_by | Account.id | NO_ACTION |
| FK_Payment_invoice_id | Payment.invoice_id | Invoice.id | NO_ACTION |
| FK_Payment_payment_request_id | Payment.payment_request_id | PaymentRequest.id | NO_ACTION |
| FK_PaymentAllocation_invoice_line_id | PaymentAllocation.invoice_line_id | InvoiceLine.id | NO_ACTION |
| FK_PaymentAllocation_payment_id | PaymentAllocation.payment_id | Payment.id | NO_ACTION |
| FK_PaymentEvent_payment_request_id | PaymentEvent.payment_request_id | PaymentRequest.id | NO_ACTION |
| FK_PaymentRequest_invoice_id | PaymentRequest.invoice_id | Invoice.id | NO_ACTION |
| FK_PaymentRequest_qr_file_id | PaymentRequest.qr_file_id | FileObject.id | NO_ACTION |
| FK_Prescription_encounter_id | Prescription.encounter_id | Encounter.id | NO_ACTION |
| FK_Prescription_prescribed_by | Prescription.prescribed_by | Account.id | NO_ACTION |
| FK_PrescriptionItem_drug_id | PrescriptionItem.drug_id | Drug.id | NO_ACTION |
| FK_PrescriptionItem_prescription_id | PrescriptionItem.prescription_id | Prescription.id | NO_ACTION |
| FK_PrevisitResponse_appointment_id | PrevisitResponse.appointment_id | Appointment.id | NO_ACTION |
| FK_PrevisitResponse_submitted_by | PrevisitResponse.submitted_by | Account.id | NO_ACTION |
| FK_Refund_evidence_file_id | Refund.evidence_file_id | FileObject.id | NO_ACTION |
| FK_Refund_processed_by | Refund.processed_by | Account.id | NO_ACTION |
| FK_Refund_request_id | Refund.request_id | RefundRequest.id | NO_ACTION |
| FK_RefundRequest_allocation_id | RefundRequest.allocation_id | PaymentAllocation.id | NO_ACTION |
| FK_RefundRequest_payment_id | RefundRequest.payment_id | Payment.id | NO_ACTION |
| FK_RefundRequest_requested_by | RefundRequest.requested_by | Account.id | NO_ACTION |
| FK_ResultAttachment_file_id | ResultAttachment.file_id | FileObject.id | NO_ACTION |
| FK_ResultAttachment_result_version_id | ResultAttachment.result_version_id | ResultVersion.id | NO_ACTION |
| FK_ResultValue_analyte_id | ResultValue.analyte_id | ServiceAnalyte.id | NO_ACTION |
| FK_ResultValue_result_version_id | ResultValue.result_version_id | ResultVersion.id | NO_ACTION |
| FK_ResultVersion_authored_by | ResultVersion.authored_by | Account.id | NO_ACTION |
| FK_ResultVersion_confirmed_by | ResultVersion.confirmed_by | Account.id | NO_ACTION |
| FK_ResultVersion_order_id | ResultVersion.order_id | ClinicalOrder.id | NO_ACTION |
| FK_ResultVersion_published_by | ResultVersion.published_by | Account.id | NO_ACTION |
| FK_ResultVersion_replaces_version_id | ResultVersion.replaces_version_id | ResultVersion.id | NO_ACTION |
| FK_RolePermission_Permission | RolePermission.permission_id | Permission.id | NO_ACTION |
| FK_RolePermission_Role | RolePermission.role_id | Role.id | NO_ACTION |
| FK_Room_Department | Room.department_id | Department.id | NO_ACTION |
| FK_RoomService_Room | RoomService.room_id | Room.id | NO_ACTION |
| FK_RoomService_Service | RoomService.service_id | Service.id | NO_ACTION |
| FK_Service_Specialty | Service.specialty_id | Specialty.id | NO_ACTION |
| FK_ServiceAnalyte_service_id | ServiceAnalyte.service_id | Service.id | NO_ACTION |
| FK_ServicePrice_CreatedBy | ServicePrice.created_by | Account.id | NO_ACTION |
| FK_ServicePrice_Doctor | ServicePrice.doctor_id | Staff.id | NO_ACTION |
| FK_ServicePrice_Service | ServicePrice.service_id | Service.id | NO_ACTION |
| FK_SlotReservation_hold_id | SlotReservation.hold_id | BookingHold.id | NO_ACTION |
| FK_SlotReservation_slot_id | SlotReservation.slot_id | OnlineSlot.id | NO_ACTION |
| FK_StaffDepartment_Department | StaffDepartment.department_id | Department.id | NO_ACTION |
| FK_StaffDepartment_Staff | StaffDepartment.staff_id | Staff.id | NO_ACTION |
| FK_StaffSpecialty_Specialty | StaffSpecialty.specialty_id | Specialty.id | NO_ACTION |
| FK_StaffSpecialty_Staff | StaffSpecialty.staff_id | Staff.id | NO_ACTION |
| FK_SystemSetting_changed_by | SystemSetting.changed_by | Account.id | NO_ACTION |
| FK_VideoParticipation_account_id | VideoParticipation.account_id | Account.id | NO_ACTION |
| FK_VideoParticipation_session_id | VideoParticipation.session_id | VideoSession.id | NO_ACTION |
| FK_VideoSession_encounter_id | VideoSession.encounter_id | Encounter.id | NO_ACTION |
| FK_VitalSign_encounter_id | VitalSign.encounter_id | Encounter.id | NO_ACTION |
| FK_VitalSign_recorded_by | VitalSign.recorded_by | Account.id | NO_ACTION |
| FK_WorkAssignment_cancelled_by | WorkAssignment.cancelled_by | Account.id | NO_ACTION |
| FK_WorkAssignment_replaces | WorkAssignment.replaces_assignment_id | WorkAssignment.id | NO_ACTION |
| FK_WorkAssignment_replaces | WorkAssignment.schedule_id | WorkAssignment.schedule_id | NO_ACTION |
| FK_WorkAssignment_Room | WorkAssignment.room_id | Room.id | NO_ACTION |
| FK_WorkAssignment_Schedule | WorkAssignment.schedule_id | WorkSchedule.id | NO_ACTION |
| FK_WorkAssignment_Shift | WorkAssignment.shift_id | ShiftDefinition.id | NO_ACTION |
| FK_WorkAssignment_Specialty | WorkAssignment.specialty_id | Specialty.id | NO_ACTION |
| FK_WorkAssignment_Staff | WorkAssignment.staff_id | Staff.id | NO_ACTION |
| FK_WorkSchedule_cancelled_by | WorkSchedule.cancelled_by | Account.id | NO_ACTION |
| FK_WorkSchedule_Department | WorkSchedule.department_id | Department.id | NO_ACTION |
| FK_WorkSchedule_PublishedBy | WorkSchedule.published_by | Account.id | NO_ACTION |
