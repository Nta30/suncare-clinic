# 03 — Từ điển dữ liệu

> **Quyết định hiện hành 2026-12-05 — thay thế G1/G3 về giới hạn phòng:** Chủ dự án xác nhận CONSULTATION và LAB đều không giới hạn số nhân viên đồng thời; cho phép nhiều bác sĩ cùng phòng, cùng ca. Không yêu cầu cấu hình X, không kiểm đầy phòng hoặc giảm X khi phân lịch/công bố/điều chỉnh. Các mô tả X/CONSULTATION chỉ một bác sĩ bên dưới là chính sách cũ, không còn áp dụng. Vẫn chặn một nhân viên có phân công giao giờ; giữ quyền/nhiệm kỳ/phân khoa/chuyên khoa/phòng/ca/giá, G2, phụ thuộc, audit/version/idempotency và sức chứa bệnh nhân riêng theo từng assignment. Chung phòng không chia sẻ quyền bệnh án/CLS. Cột Room.max_concurrent_staff và CHECK V29 giữ nguyên như dữ liệu lịch sử, không dùng cho nghiệp vụ mới; API maxConcurrentStaff giữ tương thích nhưng không ghi cấu hình, phòng mới để NULL. Không sửa migration cũ hoặc tự thay dữ liệu phòng.


**Phạm vi đích R01 — 2026-12-04; chưa thay code/schema.** Chỉ khám trực tiếp (đặt qua Web/Android), CASH và MoMo qua QR trên hóa đơn in. Khám từ xa/slot/hold/video/LiveKit và toàn bộ quản lý/thực hiện hoàn tiền **OUT_OF_SCOPE**. Bảo toàn migration/chứng từ cũ; không workflow hoàn thay thế. Quyết định CLS, MoMo và Complete F01–F04 đã chốt xem [01-nghiep-vu.md](01-nghiep-vu.md). Snapshot R00/SC01 trước quyết định bỏ hoàn tiền là bằng chứng lịch sử, không phải đặc tả đích.

## Quy ước dùng chung

**Bổ sung đích P14.a/b, 2026-12-05 (chưa migration):** [hợp đồng phân lịch](implementation/STAFF_SCHEDULING_CONTRACT.md) mục3/6 quy định trường, version và API. G1–G3 đã chốt: CONSULTATION X chỉ1 khi chủ động cấu hình, LAB X nguyên dương; không tự điền phòng cũ. Thời gian không phải điều kiện cấm CRUD/công bố/điều chỉnh không phụ thuộc. Không coi các trường mới đã tồn tại ở V28.

Mỗi bảng có `id bigint IDENTITY PK` trừ bảng nối có khóa ghép được ghi rõ. Tất cả cột dưới đây **NOT NULL**, trừ hậu tố `?` là NULL. `→ Table` là FK tới `Table.id`; `UQ` là duy nhất; các cột không ghi type của FK dùng bigint. ID không thay đổi; `code` dùng varchar(40), mã nghiệp vụ UQ, không sửa và không tái sử dụng. Không sao chép mã định danh vào cột snapshot ở bảng liên quan, dùng FK để truy xuất. Giữ snapshot nội dung có thể thay đổi để bảo toàn chứng từ. Status dùng varchar(32), miền giá trị tại tài liệu 04, CHECK ở SQL Server; không dùng ordinal enum.

Mọi bảng có `created_at datetime2(3)` UTC mặc định lúc tạo. Bảng có dữ liệu được cập nhật có `updated_at datetime2(3)`, `version rowversion` để chống cập nhật mất dữ liệu. Bảng snapshot/giao dịch/event bất biến không cần updated_at/version; chốt phân loại khi tạo migration. Người tạo/sửa quan trọng được ghi bằng FK Account hoặc AuditEvent; thao tác SYSTEM có actor NULL và actor_type=SYSTEM. Không lưu mật khẩu, token hoặc chữ ký bí mật trong audit.

Tiền `decimal(19,0)` VND; số lượng `decimal(12,3)`; số đo `decimal(18,6)`; thời gian `datetime2(3)` UTC; ngày sinh/ngày làm việc `date`; chuỗi hiển thị Unicode `nvarchar`. Điện thoại/email không phải định danh bệnh nhân duy nhất. Không unique tên, ngày sinh hay số điện thoại. CCCD không bắt buộc.

## A. Tài khoản và tổ chức

| Bảng | Cột nghiệp vụ và ràng buộc |
|---|---|
| Account | login_name nvarchar(100) UQ chuẩn hóa; password_hash varchar(255); account_type PATIENT/STAFF; patient_id? → Patient UQ filtered; staff_id? → Staff UQ filtered; status ACTIVE/LOCKED; last_login_at? datetime2(3). CHECK XOR phù hợp account_type. |
| Patient | code UQ; full_name nvarchar(150); avatar_url? nvarchar(2048); avatar_public_id? nvarchar(255); birth_date? date; sex varchar(16) UNKNOWN/MALE/FEMALE/OTHER; phone? varchar(20); email? nvarchar(254); address? nvarchar(500); identity_number? varchar(30); emergency_name? nvarchar(150); emergency_phone? varchar(20); is_active bit. Ảnh upload Cloudinary, DB lưu link và public_id để thay/xóa có kiểm soát. |
| Staff | code UQ; full_name nvarchar(150); avatar_url? nvarchar(2048); avatar_public_id? nvarchar(255); birth_date? date; sex varchar(16); phone? varchar(20); email? nvarchar(254); address? nvarchar(500); professional_license? nvarchar(100); qualification? nvarchar(150); is_active bit. Ảnh bác sĩ dùng các cột avatar; áp dụng chung cho staff. Vai trò đăng nhập không thay bằng qualification. |
| Role | code UQ: PATIENT, DOCTOR, LAB_STAFF, DEPARTMENT_HEAD, CASHIER, SYSTEM_ADMIN; name nvarchar(100); account_type PATIENT/STAFF. `DEPARTMENT_HEAD` là quyền bổ sung và chỉ cấp cùng `DOCTOR`; phân công trưởng khoa giữ khoa/phạm vi/thời hạn, không thay vai trò. Clinical Staff là khái niệm chung, không tự cấp quyền khám. |
| Permission | code UQ; description nvarchar(300). |
| AccountRole | account_id → Account; role_id → Role; PK(account_id,role_id); granted_by? → Account; granted_at datetime2(3). NULL khi bệnh nhân tự đăng ký hoặc bootstrap admin; admin gán role staff thì lưu ID admin. Role phải khớp account_type. V12 đổi cột thành nullable và giữ FK. |
| RolePermission | role_id → Role; permission_id → Permission; PK(role_id,permission_id). |
| Department | code UQ; name nvarchar(150); department_type CLINICAL/LAB; is_active bit. |
| Specialty | code UQ; name nvarchar(150); is_active bit. |
| DepartmentSpecialty | department_id → Department; specialty_id → Specialty; PK(department_id,specialty_id); is_active bit để ngừng liên kết mà không xóa lịch sử; updated_at, version (V14). |
| StaffDepartment | staff_id → Staff; department_id → Department; valid_from datetime2(3); valid_to? datetime2(3); is_primary bit mặc định 1. Không giao khoảng cho cùng staff. |
| StaffSpecialty | staff_id → Staff; specialty_id → Specialty; PK(staff_id,specialty_id); is_active bit. |
| DepartmentHeadAssignment | staff_id → Staff; department_id → Department; valid_from datetime2(3); valid_to? datetime2(3); assigned_by → Account. Chỉ gán Staff có role `DOCTOR` và `DEPARTMENT_HEAD`; khoa CLINICAL hoặc LAB theo quyết định 2026-11-28; nhiệm kỳ nằm trong phân khoa, xác định phạm vi quyền theo khoa/thời hạn, không suy từ Role đơn thuần. |
| Room | code UQ, department/name, room_type đích CONSULTATION/LAB; active/version. P14.b thêm max_concurrent_staff int>0, CONSULTATION chỉ1, LAB theo X; không default/backfill tự đặt. NULL chuyển tiếp = chưa cấu hình, không vô hạn. Cấu hình/giảm X kiểm phần tương lai đã công bố; không tự hủy lịch cũ. ONLINE schema V15 OUT_OF_SCOPE, không tự đổi thành phòng vật lý. |

Account tạo sau Patient/Staff trong cùng transaction, tránh FK vòng. Không lưu account_id ngược trong hai bảng hồ sơ. Hồ sơ có thể tồn tại chưa cấp tài khoản nhưng mọi Account phải có một hồ sơ. Với đăng ký bệnh nhân, tạo cả hai nguyên tử.

## B. Danh mục và lịch làm việc

| Bảng | Cột nghiệp vụ và ràng buộc |
|---|---|
| Service | code UQ; name nvarchar(200); service_type EXAMINATION/CLS; result_type? LAB/IMAGING; specialty_id? → Specialty; is_active bit. EXAMINATION không có result_type. |
| RoomService | room_id → Room; service_id → Service; PK(room_id,service_id); is_active bit. Chỉ dịch vụ CLS. |
| ServicePrice | service_id/doctor_id?/visit_mode?; đích EXAMINATION có doctor và ONSITE, CLS không doctor/mode; amount decimal(19,0)>0; hiệu lực/actor/version giữ; giá ONLINE gỡ sau kiểm FK. |
| ShiftDefinition | code UQ MORNING/AFTERNOON; name nvarchar(100); local_start time(0); local_end time(0); is_active bit. End > start, cùng ngày. |
| WorkSchedule | department_id → Department; period_start/end date; status đích DRAFT/PUBLISHED/CANCELLED; published_at?/by? giữ, cancelled_at?/by?/reason? bổ sung P14.a. Version đợt phải tăng khi assignment đổi; CANCELLED chỉ bỏ nháp, không DELETE. V28 hiện chỉ DRAFT/PUBLISHED; chưa migration. Kết thúc là nhãn thời gian. |
| WorkAssignment | schedule/staff/room/work_date/shift/starts_at/ends_at UTC; mode ONSITE/LAB. ONSITE specialty/capacity>0 (bệnh nhân), LAB không capacity/chuyên khoa. P14.a bổ sung status ACTIVE/CANCELLED, replaces_assignment_id? self FK UQ filtered cho replacement khi điều chỉnh PUBLISHED, audit trước/sau/lý do; chưa migration. Chỉ ACTIVE của PUBLISHED cấp quyền/chiếm chỗ. Batch nguyên tử; không slot, không đổi giờ lịch sử theo danh mục. |
| OnlineSlot — OUT_OF_SCOPE (schema/lịch sử cũ) | Không tạo/vận hành mới; giữ dữ liệu tới kế hoạch R07. Baseline: assignment_id → WorkAssignment; starts_at datetime2(3); ends_at datetime2(3); is_open bit; UQ(assignment_id,starts_at). Chính xác 20 phút, nằm trong assignment ONLINE. Không lưu cờ booked độc lập. |
| SlotReservation — OUT_OF_SCOPE (schema/lịch sử cũ) | Không tạo/vận hành mới; giữ dữ liệu tới kế hoạch R07. Baseline: slot_id → OnlineSlot; hold_id → BookingHold UQ; UQ(slot_id). Chỉ chứa quyền chiếm slot hiện hành của hold hoặc booking đã xác nhận. Hết hạn/hủy thì xóa row này trong transaction, giữ BookingHold để lưu lịch sử. |
| BookingHold — OUT_OF_SCOPE (schema/lịch sử cũ) | Không tạo/vận hành mới; giữ dữ liệu tới kế hoạch R07. Baseline: code UQ; patient_id → Patient; slot_id → OnlineSlot; requested_doctor_id? → Staff; price_id → ServicePrice; quoted_amount decimal(19,0); status ACTIVE/CONFIRMED/EXPIRED; expires_at datetime2(3); confirmed_at? datetime2(3); idempotency_key varchar(100) UQ. Hạn = created_at + 5 phút, không kéo dài bởi retry. |
| Appointment | patient/doctor/department/specialty/price FK, examination_amount snapshot; onsite_assignment_id bắt buộc đích, visit_mode ONSITE khi còn discriminator. hold_id/online_slot_id/XOR nguồn là schema cũ chờ gỡ. Không đổi/hủy trực tiếp; status lịch sử giữ tới preflight. |
| AppointmentEvent | appointment_id → Appointment; event_type BOOKED/CANCELLED/NO_SHOW/COMPLETED; actor_id? → Account; reason? nvarchar(500); occurred_at datetime2(3). Append-only, không event đổi lịch. |

OnlineSlot/BookingHold/SlotReservation và FK/unique nguồn cũ chỉ là baseline, không hợp đồng đích. R07 gỡ sau caller và lưu giữ; không sửa V5.

## C. Khám và hồ sơ

| Bảng | Cột nghiệp vụ và ràng buộc |
|---|---|
| Encounter | code UQ; appointment_id → Appointment UQ; status PLANNED/IN_PROGRESS/WAITING_CLS/COMPLETED/CANCELLED/NO_SHOW; started_at? datetime2(3); completed_at? datetime2(3); chief_complaint? nvarchar(2000); history_of_present_illness? nvarchar(max) (V19, bệnh sử); examination_note? nvarchar(max); treatment_plan? nvarchar(max); followup_note? nvarchar(2000). Patient/doctor/department lấy từ Appointment bất biến. |
| PatientHistory | patient_id → Patient; history_type PERSONAL/FAMILY/SURGERY; description nvarchar(2000); recorded_by → Account; recorded_at datetime2(3); is_active bit. |
| Allergen | V17: danh mục chất gây dị ứng, code varchar(40) UQ giữ cố định; name nvarchar(200) UQ không phân biệt hoa thường/dấu; is_active bit; version rowversion. Quyền CATALOG_MANAGE tạo/sửa/ngừng áp dụng, không xóa hồ sơ đang tham chiếu. Không mặc định coi mã nội bộ là mã thuật ngữ quốc tế. |
| PatientAllergy | patient_id → Patient; allergen_id? → Allergen; substance nvarchar(200) giữ tên lúc ghi nhận; other_note? nvarchar(1000) bắt buộc khi không có allergen_id và phải trống khi đã chọn danh mục; reaction? nvarchar(1000); severity UNKNOWN/MILD/MODERATE/SEVERE; recorded_by → Account; is_active bit; version rowversion. Một bệnh nhân có nhiều dòng ứng với nhiều chất, mỗi dòng có phản ứng/mức độ riêng. UQ filtered (patient_id,allergen_id) khi active và allergen_id khác NULL. V17 giữ các tên cũ trong other_note để bác sĩ đối chiếu, không tự gộp/đoán chất. |
| EncounterHistorySnapshot | encounter_id → Encounter; history_text nvarchar(max); allergy_text nvarchar(max); recorded_by → Account; recorded_at datetime2(3). UQ(encounter_id), chốt khi bắt đầu khám để sửa tiền sử sau không đổi hồ sơ cũ. |
| VitalSign | encounter_id → Encounter; measured_at datetime2(3); temperature_c? decimal(5,2); pulse_bpm? smallint; systolic_mmhg? smallint; diastolic_mmhg? smallint; respiratory_rate? smallint; spo2_percent? decimal(5,2); weight_kg? decimal(7,2); height_cm? decimal(6,2); recorded_by → Account. Ít nhất một số đo, CHECK dương và SpO2 ≤100. |
| PrevisitResponse | appointment_id UQ, symptoms? nvarchar(2000) cho đặt trực tiếp; submitted_at/by, version giữ. API bảng hỏi online OUT_OF_SCOPE; symptom_progression source ở V28, không V25; cột khai riêng gỡ sau kiểm dữ liệu, không mất symptoms ONSITE. |
| Diagnosis | encounter_id → Encounter; code_system? varchar(30); diagnosis_code? varchar(30); description nvarchar(1000); diagnosis_type PRELIMINARY/FINAL; is_primary bit; recorded_by → Account. Filtered UQ primary FINAL/encounter; không yêu cầu mã ICD nếu không có bộ danh mục. |
| ClinicalReview | encounter_id → Encounter; result_version_id → ResultVersion; reviewed_by → Account; reviewed_at datetime2(3); assessment nvarchar(2000); UQ(encounter_id,result_version_id). Order của result phải cùng Encounter. Review bản cũ không thay review bản đính chính. |
| EncounterEvent | encounter_id → Encounter; from_status? varchar(32); to_status varchar(32); actor_id? → Account; reason? nvarchar(1000); occurred_at datetime2(3). Append-only. |

Không tạo bảng EMR sao chép. Patient → Appointment → Encounter là đường truy vấn hồ sơ. Chốt quyền xem theo tài liệu 04; tiền sử chỉ sửa bởi bác sĩ trong v1, bệnh nhân tự khai trong PrevisitResponse.

## D. Chỉ định và kết quả CLS

| Bảng | Cột nghiệp vụ và ràng buộc |
|---|---|
| ClinicalOrder | code UQ; encounter_id → Encounter; service_id → Service; performing_department_id → Department; requested_room_id? → Room; ordered_by → Account; indication nvarchar(2000); status PENDING_PAYMENT/READY/QUEUED/ACCEPTED/IN_PROGRESS/COMPLETED/CANCELLED; fully_paid_at? datetime2(3); validity_days? int; expires_at? datetime2(3); started_at? datetime2(3); completed_at? datetime2(3); cancelled_at? datetime2(3); cancel_reason? PATIENT_REQUEST/EXPIRED/CLINICAL_DECISION; cancel_note? nvarchar(1000). Mốc hạn chỉ ghi lần đầu trả đủ, không sửa. |
| ClinicalQueueEntry | order_id → ClinicalOrder; room_id → Room; checked_in_by → Account; checked_in_at datetime2(3); status WAITING/ACCEPTED/STARTED/DEFERRED/EXPIRED/CANCELLED/DONE; accepted_by? → Staff; accepted_at? datetime2(3); closed_at? datetime2(3). Filtered UQ(order_id) với WAITING/ACCEPTED/STARTED. Mỗi lần quay lại là row mới. |
| ClinicalOrderEvent | order_id → ClinicalOrder; from_status? varchar(32); to_status varchar(32); actor_id? → Account; reason? nvarchar(1000); occurred_at datetime2(3). |
| ResultVersion | order_id → ClinicalOrder; version_no int; replaces_version_id? → ResultVersion UQ filtered; status DRAFT/CONFIRMED/PUBLISHED; description? nvarchar(max); conclusion? nvarchar(max); correction_reason? nvarchar(1000); authored_by → Account; confirmed_by? → Account; confirmed_at? datetime2(3); published_by? → Account; published_at? datetime2(3); UQ(order_id,version_no). Bản mới phải cùng Order; một bản nháp hiện hành/order. |
| ServiceAnalyte | service_id → Service; code varchar(40); name nvarchar(150); default_unit? nvarchar(50); value_type varchar(16) NOT NULL NUMERIC/TEXT, không default (V24); reference_text? nvarchar(500); sort_order int; is_active bit; UQ(service_id,code). Danh mục mẫu chỉ số, không tự suy diễn ngưỡng theo tuổi/giới. P27.b seed dòng chưa chốt không hoạt động và reference_text NULL; xem docs/database/SERVICE_ANALYTES.md. |
| ResultValue | result_version_id → ResultVersion; line_no int; analyte_id? → ServiceAnalyte; analyte_name nvarchar(150); numeric_value? decimal(18,6); text_value? nvarchar(1000); unit? nvarchar(50); reference_text? nvarchar(500); abnormal_flag? NORMAL/LOW/HIGH/CRITICAL; sort_order int; UQ(result_version_id,line_no). Một trong numeric/text, lưu tên/đơn vị/ngưỡng snapshot; mã chỉ số lấy qua analyte_id nếu thuộc danh mục. |
| ResultAttachment | result_version_id → ResultVersion; file_id → FileObject; PK(result_version_id,file_id). |

ClinicalOrder.indication không bắt buộc nhập. API chuẩn hóa giá trị thiếu, NULL hoặc chỉ có khoảng trắng thành chuỗi rỗng trước khi ghi; cột SQL vẫn NOT NULL. Không tự điền lý do giả.

ClinicalOrder.status là trạng thái vận hành, không thay trạng thái thanh toán/hoàn. READY có thể chưa đến hoặc đã hoãn, phân biệt bằng lịch sử queue. EXPIRED thể hiện bằng CANCELLED + cancel_reason=EXPIRED. Order COMPLETED nghĩa là đã phát hành kết quả, không đồng nghĩa bác sĩ đã đánh giá. Bản kết quả hiện hành là phiên bản PUBLISHED có version_no lớn nhất; bản nháp đính chính không che bản đã phát hành.

## E. Đơn thuốc

| Bảng | Cột nghiệp vụ và ràng buộc |
|---|---|
| Drug | code UQ; name nvarchar(200); ingredient? nvarchar(300); strength? nvarchar(100); dosage_form? nvarchar(100); unit nvarchar(50); is_active bit. Không tồn kho, không giá bán. |
| Prescription | code UQ; encounter_id → Encounter; status DRAFT/ISSUED; prescribed_by → Account; issued_at? datetime2(3); instruction? nvarchar(2000). Một đơn phát hành/Encounter trong v1; không quy trình đổi đơn sau phát hành. |
| PrescriptionItem | prescription_id → Prescription; line_no int; drug_id → Drug; drug_name nvarchar(200); ingredient? nvarchar(300); strength? nvarchar(100); dosage_form? nvarchar(100); unit nvarchar(50); dose nvarchar(200); route nvarchar(100); frequency nvarchar(200); duration_days int; quantity decimal(12,3); instruction? nvarchar(1000); UQ(prescription_id,line_no). Snapshot đầy đủ, duration/quantity >0. |

P22.a: quản trị danh mục qua GET/POST `/api/admin/drugs`, PUT `/api/admin/drugs/{id}`, cần `CATALOG_MANAGE`. Mã gồm 1–40 chữ ASCII/số/`_`/`-`, chuẩn hóa chữ hoa và giữ cố định sau tạo. Tên/đơn vị bắt buộc; các thông tin tùy chọn để trống lưu NULL. PUT gửi rowversion Base64 8 byte; xung đột trả 409, không ghi đè. Ngừng sử dụng bằng isActive=false, không DELETE, không cập nhật PrescriptionItem snapshot. Lưu Drug và audit DRUG_CREATED/DRUG_UPDATED cùng transaction. Danh sách quản trị trả cả thuốc đang dùng và đã ngừng; tìm kiếm/lọc/phân trang phía UI cho danh mục tối thiểu này.

P22.catalog.seed (V21): danh mục400 công thức generic có nguồn FDA NDC/openFDA, giữ nguyên schema Drug. Cả GET quản trị và GET /api/doctor/drugs nhận search tùy chọn (mã/tên/hoạt chất, tối đa100 ký tự, wildcard literal); không truyền giữ trả mảng như trước. Bác sĩ chỉ thấy active, admin thấy cả inactive. Nguồn, chuẩn hóa, giới hạn, bảo toàn dữ liệu và hướng dẫn migrationmain tại [DRUG_CATALOG.md](database/DRUG_CATALOG.md).

### API đơn thuốc P22.b.1

P22.units (V22): Drug tách dose_unit (đơn vị liều dùng) và dispensing_unit (đơn vị cấp phát), API là doseUnit/dispensingUnit; quản trị danh mục nhập đủ hai giá trị, tối đa50 ký tự. unit cũ giữ cho dữ liệu legacy/tương thích; ghi danh mục mới dùng dispensingUnit cho alias unit. Thuốc active chưa đủ đơn vị bị chặn kê. PrescriptionItem chốt riêng hai snapshot mới, không sửa dòng lịch sử trong migration; bản cũ không suy đơn vị từ Drug hiện hành. Liều số theo doseUnit, quantity theo dispensingUnit. Gợi ý số lượng chỉ khi hai đơn vị trùng nhau; không quy đổi mL/chai, g/tuýp hay liều xịt/bình. Cập nhật này thay cách dùng chung unit mô tả ở P22.UI.dose trước đó.

- GET `/api/doctor/drugs` trả thuốc đang sử dụng cho DOCTOR; không mở quyền sửa danh mục. GET `/api/doctor/encounters/{encounterId}/prescriptions` trả đơn của lượt khám thuộc bác sĩ đang gọi.
- POST cùng đường dẫn nhận body bắt buộc `instruction?` và `items` (1–100 dòng, cùng kiểu Item với PUT), tạo đơn DRAFT cùng dòng thuốc/snapshot/lời dặn/audit/receipt trong một transaction. Theo yêu cầu P22.UI.validation ngày2026-11-27, POST không body hoặc items rỗng trả400; client cũ gọi POST rỗng phải cập nhật. Nút Tạo đơn thuốc chỉ mở vùng soạn local, lần Lưu đơn thuốc đầu mới POST. Một bản làm việc/Encounter; sửa đơn chưa phát hành hiện có hoặc hủy rồi tạo lại. Unique index V8 bảo vệ một ISSUED/Encounter; đơn thuốc vẫn không bắt buộc.
- PUT `.../prescriptions/{id}` nhận `version`, `instruction?`, `items` (1–100 dòng). Mỗi dòng gồm `drugId, dose, route, frequency, durationDays, quantity, instruction?`. Liều/đường dùng/tần suất bắt buộc. Theo yêu cầu P22.UI.dose ngày2026-11-27, dose chỉ nhận số thập phân dương (1, 0.5 hoặc 0,5), không kèm đơn vị; không nhận0/âm/chữ/phân số/ký pháp khoa học. Đơn vị của liều lấy từ Drug.unit, bản đã lưu dùng snapshot PrescriptionItem.unit. Đây là kiểm định dạng, không kiểm chỉ định điều trị. Giữ schema dose dạng chuỗi tối đa200 ký tự, route100/frequency200/instruction dòng1000/lời dặn2000; số ngày nguyên dương trong Integer, quantity dương vừa decimal(12,3). Server không tự tính liều hoặc số lượng. UI chỉ gợi ý phép nhân từ liều số bác sĩ đã nhập theo đơn vị danh mục tương thích, tần suất rõ dạng N lần/ngày và số ngày; bác sĩ chủ động áp dụng/điều chỉnh. Không suy diễn lịch tùy chỉnh, quy đổi mg sang viên hoặc ml sang chai; không đề xuất liều điều trị. Server lấy snapshot tên/hoạt chất/hàm lượng/dạng/đơn vị từ Drug; client không gửi snapshot thay thế. Đơn phát hành cũ có dose kèm đơn vị vẫn hiển thị nguyên văn, không sửa dữ liệu; đơn chưa phát hành theo định dạng cũ cần bác sĩ chỉnh liều số trước khi lưu/phát hành.
- POST `.../{id}/issue` nhận `version`; cần ít nhất một dòng hợp lệ và mọi thuốc còn sử dụng. Giữ snapshot đã lưu để thông tin phát hành đúng nội dung bác sĩ đã xem, không tự cập nhật theo danh mục mới khi phát hành. Đổi danh mục sau đó không thay PrescriptionItem.
- DELETE `.../{id}` nhận `version` để bỏ riêng DRAFT và dòng nháp; giữ audit/receipt. Không xóa ISSUED. Mọi lệnh ghi cần header `Idempotency-Key`. Bỏ nháp trả `id, discarded, replayed`; lệnh khác trả PrescriptionResponse với version Base64/replayed. Retry cùng key/payload không ghi lần hai; cùng key khác payload/tài khoản trả409. Retry tạo/lưu cũ sau khi nháp bị bỏ trả404, không tự tạo lại nháp.
- Chỉ ghi khi Appointment BOOKED, Encounter IN_PROGRESS và Appointment.doctor_id đúng staff của DOCTOR. GET của lượt thuộc mình còn dùng được khi chỉ đọc. Kê đơn không đổi trạng thái Appointment/Encounter, không tạo hóa đơn/thu tiền; UI thuộc P22.b.2.

## F. Hóa đơn, giao dịch và hoàn tiền

| Bảng | Cột nghiệp vụ và ràng buộc |
|---|---|
| Invoice | patient_id/encounter_id bắt buộc đích; DRAFT/ISSUED/VOID; bác sĩ phụ trách phát hành, snapshot tên/địa chỉ/cơ sở, total_amount decimal(19,0), VND/version. hold_id/XOR/UQ hold legacy chờ bảo toàn. ISSUED không đồng nghĩa đã thu. |
| InvoiceLine | invoice/line_no UQ; order_id? UQ filtered, EXAMINATION không Order/CLS có Order; service/price FK; snapshot amount/unit_price/quantity. ACTIVE/CANCELLED/metadata giữ; hủy chủ động chưa thu theo TX09. Dòng đã trả khi SYSTEM hết hạn giữ nguyên và hiển thị CLS hết hạn/hủy (F02 đã chốt); không sửa amount để che tiền thừa. |
| PaymentRequest | invoice trực tiếp/CLS, MOMO, merchant_request_key UQ, amount cố định, status CREATED/PENDING/SUCCEEDED/FAILED/EXPIRED, expires_at/provider_order_ref, qr_file_id?/checkout_reference; qr_code_data? nvarchar(4000) V27 để in QR. Không hold/bệnh án/secret. Hạn QR khác hạn CLS. |
| PaymentEvent | provider MOMO; provider_event_key varchar(200) UQ; payment_request_id? → PaymentRequest; received_at datetime2(3); provider_transaction_ref? varchar(150); verification_status VALID/INVALID/UNKNOWN; processing_status RECEIVED/APPLIED/REJECTED/REVIEW; result_code? varchar(50); payload_hash char(64); redacted_payload? nvarchar(max); processed_at? datetime2(3). Chỉ callback đã kiểm tra mới làm phát sinh tiền. |
| Payment | code UQ; invoice_id → Invoice; payment_request_id? → PaymentRequest; method MOMO/CASH; amount decimal(19,0); currency char(3) VND; status CONFIRMED; paid_at datetime2(3); confirmed_by? → Account; provider_transaction_ref? varchar(150); idempotency_key varchar(100) UQ. Filtered UQ(method,provider_transaction_ref). Chỉ ghi tiền thực thu; thất bại nằm tại request/event. |
| PaymentAllocation | payment_id/invoice_line_id/amount>0, UQ nguồn; bất biến/cùng invoice; tổng không vượt thực thu hoặc charge hợp lệ. Tiền MoMo thừa/muộn F03 đã chốt; không tự refund/doanh thu/nợ. |
| RefundRequest — OUT_OF_SCOPE (schema/lịch sử cũ) | Không tạo/vận hành mới; giữ dữ liệu tới kế hoạch R07. Baseline: code UQ; payment_id → Payment; allocation_id? → PaymentAllocation; reason LINE_CANCELLED/OVERPAYMENT/LATE_PAYMENT; amount decimal(19,0)>0; status REQUESTED/PROCESSING/COMPLETED; requested_at datetime2(3); requested_by? → Account; idempotency_key varchar(100) UQ. LINE_CANCELLED cần allocation thuộc dòng CANCELLED; thu muộn/thừa dùng payment không cần allocation. Không có bảng giảm giá hay chứng từ đảo khoản thu riêng. |
| Refund — OUT_OF_SCOPE (schema/lịch sử cũ) | Không tạo/vận hành mới; giữ dữ liệu tới kế hoạch R07. Baseline: code UQ; request_id → RefundRequest; amount decimal(19,0)>0; refunded_at datetime2(3); processed_by → Account; method CASH/MANUAL_TRANSFER; external_reference? nvarchar(150); evidence_file_id? → FileObject; idempotency_key varchar(100) UQ. Bất biến, nhiều lần chi một request được nhưng không vượt tổng yêu cầu. |

Tính tiền đích: charge/snapshot gốc bất biến; thực thu từ Payment, phân bổ PaymentAllocation theo từng dòng; outstanding không âm, không coi phần thừa là doanh thu dịch vụ. Invoice theo Encounter, một phí khám. Hủy chủ động chưa thu giữ metadata/amount; Order tự hết hạn không đổi charge hoặc trạng thái tài chính dòng đã trả theo F02 đã chốt.

Chi hoàn đã xảy ra vẫn phải được tính đúng khi đối chiếu dữ liệu lịch sử; không xóa JOIN Refund làm số dư/thuần cũ sai. R07 chốt lưu giữ chỉ đọc trước gỡ bảng runtime, không refund_status/request/chi hoặc workflow thay thế ở đích.

## G. Vận hành

| Bảng | Cột nghiệp vụ và ràng buộc |
|---|---|
| VideoSession — OUT_OF_SCOPE (schema/lịch sử cũ) | Không tạo/vận hành mới; giữ dữ liệu tới kế hoạch R07. Baseline: encounter_id → Encounter; provider varchar(50); external_session_ref nvarchar(200); status CREATED/OPEN/CLOSED/FAILED; opened_at? datetime2(3); closed_at? datetime2(3). Chỉ Encounter online; không lưu recording hoặc credential trong URL công khai. |
| VideoParticipation — OUT_OF_SCOPE (schema/lịch sử cũ) | Không tạo/vận hành mới; giữ dữ liệu tới kế hoạch R07. Baseline: session_id → VideoSession; account_id → Account; joined_at datetime2(3); left_at? datetime2(3). Mỗi lần kết nối lại là row mới. |
| FileObject | V25 giữ binary_data? varbinary(max); cloudinary_public_id? nvarchar(255) unique khi khác NULL; url? nvarchar(2048). resource_type IMAGE/VIDEO/RAW; delivery_type nvarchar(30); original_name nvarchar(255); media_type varchar(100); byte_size bigint; sha256? char(64); uploaded_by? → Account; access_class MEDICAL/PAYMENT; status ACTIVE/QUARANTINED; rowversion. Quyết định2026-12-07: ảnh CLS mới dùng IMAGE/authenticated/MEDICAL, Cloudinary public_id/url khác NULL, binary_data NULL; MIME JPEG/PNG, bytes trong(0,5242880], sha256 của ảnh đã chuẩn hóa. Ảnh database cũ vẫn đọc bằng binary_data; không tự chuyển. Xóa liên kết remote giữ FileObject QUARANTINED cho đến khi xác nhận destroy. Danh sách chỉ metadata, không bytes/link provider; nội dung qua endpoint bytes kiểm quyền. Không Base64; không sửa V25. |
| PasswordResetChallenge | DDL V31 đã apply riêng vào SuncareClinic ngày2026-12-07, chưa kiểm chứng Flyway/luồng reset: UUID PK; account_id nullable FK Account (NULL cho yêu cầu không đủ điều kiện); login_hash/ip_hash/email_hash/otp_hash CHAR(64) HMAC-SHA256; account_version BINARY(8) snapshot nullable; attempts0–5; created_at/expires_at/consumed_at UTC. Không lưu OTP/email/login/IP thô hoặc mật khẩu mới. Chỉ issue cho account/profile active, không SYSTEM_ADMIN; reset kiểm lại email/version/quyền và dùng một lần. Các index login/ip + created_at phục vụ hạn mức, account_id/consumed_at phục vụ vô hiệu các challenge cũ. |
| SystemSetting | setting_key UQ/value/changed_by, không secret. ONLINE_HOLD_SECONDS OUT_OF_SCOPE; CLS_VALIDITY_DAYS mặc định10, snapshot fully_paid_at/validity_days/expires_at giữ, không tự đổi hạn cũ. |
| CommandReceipt | account_id? → Account; command_type varchar(60); idempotency_key varchar(100); request_hash char(64); resource_type varchar(60); resource_id bigint; UQ(command_type,idempotency_key). Bất biến, cùng transaction nghiệp vụ; key được scope theo identity server. Generic resource_id không là FK. |
| AuditEvent | actor_id? → Account; actor_type USER/SYSTEM; action varchar(100); entity_type varchar(60); entity_id bigint; occurred_at datetime2(3); correlation_id varchar(100); reason? nvarchar(1000); redacted_change? nvarchar(max). Append-only, generic entity_id không là FK thay thế quan hệ nghiệp vụ. |

Các cột tổng hợp amount/status phải được cập nhật trong cùng transaction và có truy vấn đối soát. Rowversion là số phiên bản nhị phân SQL Server, không phải timestamp thời gian. Cấu hình hiệu lực được chốt trên nghiệp vụ nên sửa setting không đổi dữ liệu cũ.

## Bổ sung V18 — danh mục chẩn đoán

| Bảng/cột | Ý nghĩa |
|---|---|
| DiagnosisConcept | id bigint identity PK; code_system/code_version/code varchar(30), UNIQUE cả ba; name/english_name nvarchar(1000); is_active/is_selectable/primary_allowed bit; source_page int nullable; created_at UTC. |
| Diagnosis.diagnosis_concept_id | FK nullable đến DiagnosisConcept; NULL với bản ghi cũ hoặc sơ bộ chưa mã hóa. |
| Diagnosis.code_version | Phiên bản bộ mã được chốt, nullable với legacy. |
| Diagnosis.diagnosis_name_snapshot | Tên chính thức được chốt khi chọn mã; description tiếp tục là mô tả lâm sàng bác sĩ ghi. |

Không điền ngược phiên bản/ID cho mã cũ. Import danh mục là thao tác master data có transaction và audit SYSTEM kèm nguồn/hash, không sửa lịch sử Diagnosis. Không tạo bảng EMR sao chép.
### Bổ sung Hỏi bệnh V19 (2026-11-26)

| Bảng | Dữ liệu và ràng buộc |
|---|---|
| Symptom | id bigint PK; name nvarchar(200); normalized_name tính toán, unique, collation CI_AI, đổi đ thành d (V20 giới hạn NVARCHAR(200)/400byte); is_active bit; created_at UTC. Danh mục rỗng khi migrate, không tự đưa triệu chứng tự nhập vào đây. |
| EncounterSymptom | id bigint PK; encounter_id FK Encounter; symptom_id nullable FK Symptom; name_snapshot nvarchar(200); normalized_name nvarchar(200) BIN2; display_order int dương. UQ(encounter_id,normalized_name) và UQ(encounter_id,display_order). API tối đa 50 mục, chống trùng tên không dấu/hoa thường/khoảng trắng. |

Bệnh sử và triệu chứng do bác sĩ ghi nhận thuộc Encounter, độc lập với khám thực thể và khai báo PrevisitResponse. Tên danh mục lấy từ server và chốt snapshot; tên tự nhập chỉ lưu trong EncounterSymptom. Toàn bộ được ghi cùng transaction/rowversion/audit ghi chú khám hiện có; không thay đổi enum hoặc điều kiện kết thúc lượt khám. Chi tiết hợp đồng và kiểm chứng V19 xem SCHEMA_PLAN.md và implementation/PROGRESS.md.
Bổ sung V20 (2026-11-26): seed250 triệu chứng cơ năng ngoại trú theo12nhóm; nhóm chỉ là comment trong migration, không thêm bảng. INSERT bỏ qua normalized_name đã có, không đổi ID/tên/trạng thái hay snapshot; không tự kích hoạt mục inactive. Danh mục tự biên soạn phục vụ chọn triệu chứng, không phải danh mục chẩn đoán chính thức. Chi tiết và hướng dẫn migrationmain tại database/SCHEMA_PLAN.md.

### Read model viện phí bác sĩ (2026-11-26, không đổi schema)

EncounterBillingSummaryResponse đọc examinationAmount từ Appointment.examination_amount; invoicedAmount cộng total_amount của hóa đơn khôngVOID (gồmDRAFT); unbilledAmount bằng phí khám nếu chưa có dòngEXAMINATION thuộc hóa đơn khôngVOID, ngược lại0; receivedAmount là tổng Payment CONFIRMED trừ Refund thực chi, tổng hợp riêng để không nhân tiền. Không có field số dư trong DTO này. Tiền tổng quan truyền chuỗi số nguyên VND để giữ chính xác19chữ số.

costs hiển thị dịch vụ/đơn vị/SL/đơn giá/thành tiền/trạng thái dòng: trước hóa đơn, đơn giá lấy phí chốt trên Appointment, tên dịch vụ theo Service được tham chiếu bởi price_id; sau lập/phát hành dùng InvoiceLine.service_name/unit_price/amount đã lưu, không lấy giá hiện hành thay snapshot. Không có chỉnh sửa giá từ UI.

invoices chứa InvoiceResponse hiện có cùng receivedAmount và paymentStatus trình bày: NOT_DUE cho nháp, NOT_APPLICABLE choVOID hoặc không có dòng thu ACTIVE, UNPAID khi chưa thu, PARTIAL khi đã thu nhưng chưa đủ, PAID khi dữ liệu thu thực có tiền và các dòng hợp lệ đã đủ theo cách tính P21. Đối soát nội bộ tái sử dụng CashPaymentRepository.balances, không trả số dư qua API bác sĩ. Không thay enum persisted, API ghi hóa đơn/thu tiền, hoặc luồng Encounter.

### Cashier Workspace và chính sách thu toàn bộ (2026-11-26)

GET /api/cashier/invoices/search?search=&status=PENDING|PAID|ALL&page=1&pageSize=10 trả CashierWorkspaceResponse: statistics (pending, paid, receivedToday dạng chuỗi VND, date Việt Nam), items, page/pageSize/totalElements/totalPages. pageSize chỉ10/20/50, từ khóa tối đa100, trang từ1; thứ tự issued_at DESC,id DESC ổn định. Chỉ liệt kê Invoice ISSUED có Encounter trực tiếp (không BookingHold), kể cả tabTất cả; không đưa DRAFT/VOID vào luồng thu. PENDING là còn khoản thu hợp lệ; PAID là có dòng ACTIVE và từng dòng đã đủ theo phân bổ ròng. Hóa đơn hủy hết dòng chỉ xem ởTất cả, không tính đã thanh toán.

Tìm theo mã hóa đơn/mãPatient/tên snapshot hoặc tên hiện tại/số điện thoại; tên dùng collation CI_AI, bỏ dấu/đ/hoa thường. CCCD so khớp đầy đủ để tra cứu, không trả identity_number trong DTO danh sách hoặc chi tiết mới; không sinh bản lưu CCCD khác. Escape ký tự LIKE để %, _, [ không thành wildcard ngoài ý muốn.

Thống kê chờ/đã thanh toán là toàn bộ hóa đơn ISSUED trực tiếp, độc lập search/tab/page. receivedToday = Payment CONFIRMED/CASH của lượt trực tiếp có paid_at trong ngày Asia/Saigon trừ Refund thực chi hôm đó của các Payment CASH này; không trừ RefundRequest chưa chi, không nhân tổng qua JOIN dòng. Ngày Việt Nam chuyển thành hai mốc UTC nửa mở; JDBC truyền LocalDateTime UTC cho datetime2, không dùng múi giờ mặc định JVM. issuedAt cũng đọc UTC tường minh rồi frontend hiển thị Asia/Saigon.

GET /api/cashier/invoices/{id}/detail trả invoice snapshot, patientCode, phone, paymentAmount (chuỗi tổng khoản thanh toán hợp lệ), paymentStatus, canCollect. Không trả cột số dư/phân bổ ở read model mới; backend vẫn dùng P21 balances/PaymentAllocation để tính đúng từng dòng. GET chính xác theo code và GET balance cũ giữ tương thích, chỉCASHIER. API thu tiền nhận amount nhưng chỉ chấp nhận bằng toàn bộ khoản hợp lệ sau khóa; không thêm bảng/đổi schema. Dữ liệu thu một phần cũ được đọc nguyên trạng và thanh toán nốt toàn bộ phần còn hợp lệ, không xóa hoặc viết lại lịch sử.

## R01.policy — phân biệt thực thu và phân bổ

Payment.amount là toàn bộ giao dịch đã xác minh; Payment không Allocation hoặc phân bổ nhỏ hơn thực thu là biểu diễn hợp lệ sẵn có. Phần chưa phân bổ của dữ liệu mới tính bằng Payment.amount trừ tổng Allocation, không là khoản phải thu mới hoặc doanh thu dịch vụ đã phân bổ. Không thêm enum/trạng thái/bảng ngoại lệ; không RefundRequest/Refund mới. PaymentRequest SUCCEEDED xác nhận thực thu nhà cung cấp, không khẳng định hóa đơn đã phân bổ đủ. Tiền muộn vẫn phân bổ nếu Invoice ISSUED/dòng/Order còn đủ điều kiện dưới khóa; không phân bổ vượt hoặc sang invoice khác. Lịch sử Refund thực chi giữ phép đối soát riêng trước R07, không áp dụng công thức giản lược để che lịch sử.
