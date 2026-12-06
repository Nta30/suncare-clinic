# 02 — ERD và quan hệ

> **Quyết định hiện hành 2026-12-05 — thay thế G1/G3 về giới hạn phòng:** Chủ dự án xác nhận CONSULTATION và LAB đều không giới hạn số nhân viên đồng thời; cho phép nhiều bác sĩ cùng phòng, cùng ca. Không yêu cầu cấu hình X, không kiểm đầy phòng hoặc giảm X khi phân lịch/công bố/điều chỉnh. Các mô tả X/CONSULTATION chỉ một bác sĩ bên dưới là chính sách cũ, không còn áp dụng. Vẫn chặn một nhân viên có phân công giao giờ; giữ quyền/nhiệm kỳ/phân khoa/chuyên khoa/phòng/ca/giá, G2, phụ thuộc, audit/version/idempotency và sức chứa bệnh nhân riêng theo từng assignment. Chung phòng không chia sẻ quyền bệnh án/CLS. Cột Room.max_concurrent_staff và CHECK V29 giữ nguyên như dữ liệu lịch sử, không dùng cho nghiệp vụ mới; API maxConcurrentStaff giữ tương thích nhưng không ghi cấu hình, phòng mới để NULL. Không sửa migration cũ hoặc tự thay dữ liệu phòng.


**Phạm vi đích R01 — 2026-12-04; chưa thay code/schema.** Chỉ khám trực tiếp (đặt qua Web/Android), CASH và MoMo qua QR trên hóa đơn in. Khám từ xa/slot/hold/video/LiveKit và toàn bộ quản lý/thực hiện hoàn tiền **OUT_OF_SCOPE**. Bảo toàn migration/chứng từ cũ; không workflow hoàn thay thế. Quyết định CLS, MoMo và Complete F01–F04 đã chốt xem [01-nghiep-vu.md](01-nghiep-vu.md). Snapshot R00/SC01 trước quyết định bỏ hoàn tiền là bằng chứng lịch sử, không phải đặc tả đích.

Sơ đồ logic dùng Mermaid. Các bảng nối và quan hệ chỉ xuất hiện ở sơ đồ module để sơ đồ tổng thể đọc được. Danh sách cột đầy đủ ở tài liệu 03.

## Tổng thể

```mermaid
erDiagram
    Patient ||--o| Account : patient_login
    Staff ||--o| Account : staff_login
    Patient ||--o{ Appointment : books
    Staff ||--o{ WorkAssignment : works
    Appointment ||--|| Encounter : creates_atomically
    Encounter ||--o{ ClinicalOrder : orders
    ClinicalOrder ||--o{ ClinicalQueueEntry : visits
    ClinicalOrder ||--o{ ResultVersion : results
    Encounter ||--o{ Diagnosis : diagnoses
    Encounter ||--o{ Prescription : prescribes
    Patient ||--o{ Invoice : billed
    Invoice ||--|{ InvoiceLine : contains
    ClinicalOrder o|--o| InvoiceLine : charged_once
    Invoice ||--o{ PaymentRequest : requests
    Invoice ||--o{ Payment : collects
    Payment ||--o{ PaymentAllocation : allocates
    InvoiceLine ||--o{ PaymentAllocation : receives

```

Account–Patient và Account–Staff là **XOR**, không phải Account được liên kết đồng thời cả hai. Invoice DRAFT có thể chưa có line; khi ISSUED phải có ít nhất một line. ClinicalOrder có đúng một InvoiceLine khi hóa đơn được phát hành; trước đó có thể chưa có.

## Tổ chức và phân quyền

```mermaid
erDiagram
    Account ||--o{ AccountRole : has
    Role ||--o{ AccountRole : assigned
    Role ||--o{ RolePermission : grants
    Permission ||--o{ RolePermission : contains
    Staff ||--o{ StaffDepartment : membership
    Department ||--o{ StaffDepartment : employs
    Staff ||--o{ DepartmentHeadAssignment : leads
    Department ||--o{ DepartmentHeadAssignment : managed
    Staff ||--o{ StaffSpecialty : qualifies
    Specialty ||--o{ StaffSpecialty : field
    Department ||--o{ DepartmentSpecialty : supports
    Specialty ||--o{ DepartmentSpecialty : belongs
    Department ||--o{ Room : owns
    Room ||--o{ RoomService : supports
    Service ||--o{ RoomService : available
    Service ||--o{ ServicePrice : priced
    Staff o|--o{ ServicePrice : examination_price
```

## Phân lịch và đặt khám

```mermaid
erDiagram
    Department ||--o{ WorkSchedule : publishes
    WorkSchedule ||--o{ WorkAssignment : contains
    Staff ||--o{ WorkAssignment : assigned
    Room o|--o{ WorkAssignment : placed
    ShiftDefinition o|--o{ WorkAssignment : onsite_shift
    Specialty o|--o{ WorkAssignment : consultation_field
    WorkAssignment ||--o{ Appointment : onsite_capacity
    Staff ||--o{ Appointment : assigned_doctor
    Appointment ||--o{ AppointmentEvent : history
    Appointment ||--|| Encounter : visit
```

WorkAssignment → Appointment trực tiếp theo sức chứa; LAB là phân công thực hiện CLS. Không slot/hold/reservation. PrevisitResponse giữ triệu chứng tự khai đặt trực tiếp, khác ghi chú bác sĩ.

**Bổ sung đích P14.a, 2026-12-05 (chưa DDL):** Room có max_concurrent_staff riêng, không đổi FK Appointment–WorkAssignment hoặc capacity bệnh nhân. WorkSchedule thêm CANCELLED cho bỏ nháp; WorkAssignment thêm ACTIVE/CANCELLED và self FK replaces_assignment_id (UQ filtered) để giữ bản cũ khi điều chỉnh PUBLISHED không phụ thuộc ở mọi thời điểm, cảnh báo/xác nhận theo P14.b. Chỉ ACTIVE thuộc PUBLISHED được dùng đặt khám/cấp quyền trực. ERD vật lý V28 chưa có các trường/quan hệ này; xem [hợp đồng phân lịch](implementation/STAFF_SCHEDULING_CONTRACT.md) mục2–4 về CONSULTATION tối đa1 bác sĩ đồng thời, LAB theo X, phụ thuộc LAB không có assignment FK và bảo toàn lịch sử. Không tự thêm FK queue→assignment trước thiết kế/migration riêng.

## Khám, CLS và kê đơn

```mermaid
erDiagram
    Patient ||--o{ PatientHistory : history
    Patient ||--o{ PatientAllergy : allergies
    Allergen o|--o{ PatientAllergy : controlled_substance
    Appointment ||--o| PrevisitResponse : onsite_symptoms
    Encounter ||--o| EncounterHistorySnapshot : captures
    Encounter ||--o{ VitalSign : measurements
    Encounter ||--o{ Diagnosis : diagnoses
    Encounter ||--o{ EncounterEvent : history
    Encounter ||--o{ ClinicalOrder : requests
    Service ||--o{ ClinicalOrder : selected
    Department ||--o{ ClinicalOrder : performs
    Room o|--o{ ClinicalOrder : preferred_room
    ClinicalOrder ||--o{ ClinicalOrderEvent : history
    ClinicalOrder ||--o{ ClinicalQueueEntry : returns
    Room ||--o{ ClinicalQueueEntry : queue
    Staff o|--o{ ClinicalQueueEntry : accepts
    ClinicalOrder ||--o{ ResultVersion : versions
    ResultVersion o|--o| ResultVersion : corrects
    Service ||--o{ ServiceAnalyte : template
    ServiceAnalyte o|--o{ ResultValue : source
    ResultVersion ||--o{ ResultValue : measures
    ResultVersion ||--o{ ResultAttachment : attaches
    FileObject ||--o{ ResultAttachment : file
    ResultVersion ||--o{ ClinicalReview : reviewed
    Encounter ||--o{ ClinicalReview : assessment
    Encounter ||--o{ Prescription : prescription
    Prescription ||--|{ PrescriptionItem : drugs
    Drug ||--o{ PrescriptionItem : catalog
```

Draft Prescription có thể rỗng, ISSUED phải có line. Chuỗi đính chính tuyến tính: một published version có tối đa một successor; successor nháp không thay current published version. Snapshot ghi nhận tiền sử, thuốc, chỉ số và giá để không phụ thuộc danh mục tương lai.

## Thanh toán và vận hành

```mermaid
erDiagram
    Encounter ||--o{ Invoice : encounter_invoice
    Invoice ||--o{ InvoiceLine : lines
    Service ||--o{ InvoiceLine : charged_service
    ServicePrice ||--o{ InvoiceLine : price_source
    Invoice ||--o{ PaymentRequest : qr_attempts
    PaymentRequest o|--o{ PaymentEvent : callbacks
    PaymentRequest o|--o{ Payment : actual_receipts
    Payment ||--o{ PaymentAllocation : applied
    InvoiceLine ||--o{ PaymentAllocation : paid


    Account o|--o{ CommandReceipt : idempotent_commands
    FileObject o|--o{ PaymentRequest : qr_image
```

Invoice đích thuộc một Encounter. Không chuyển FK chứng từ đã phát hành để gỡ hold; lịch sử cần kế hoạch F05 trước bỏ bảng/FK cũ. Refund/remote không còn trong ERD đích nhưng vẫn ở DB baseline R00.

Các FK actor tới Account và bảng SystemSetting/AuditEvent không vẽ hết để tránh che luồng nghiệp vụ. Chúng được định nghĩa ở tài liệu 03.

Bổ sung V18: `DiagnosisConcept ||--o{ Diagnosis` qua `Diagnosis.diagnosis_concept_id` nullable; UNIQUE (code_system, code_version, code). Diagnosis giữ code_system, diagnosis_code, code_version, diagnosis_name_snapshot để đọc đúng bản chốt. Lịch sử khám tổng hợp từ các bảng hiện có, không thêm bảng EMR.
