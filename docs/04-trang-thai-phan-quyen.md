# 04 — Trạng thái và phân quyền

## Ma trận chuyển trạng thái

Mọi chuyển trạng thái kiểm tra lại dưới khóa, có event/audit trong cùng transaction. Không cho client gửi status tùy ý bằng API cập nhật chung.

| Đối tượng | Từ → đến | Chủ thể và điều kiện |
|---|---|---|
| WorkSchedule | DRAFT → PUBLISHED | Trưởng khoa đúng phạm vi; không xung đột, staff/phòng/chuyên khoa hợp lệ. Đã có booking thì không sửa assignment ảnh hưởng booking. |
| BookingHold | ACTIVE → CONFIRMED | SYSTEM: MoMo được xác minh, đúng tiền/tiền tệ/merchant/request, now < expires_at và còn quyền chiếm slot. |
| BookingHold | ACTIVE → EXPIRED | SYSTEM khi now >= expires_at; trả slot, hủy dòng phí khám của hóa đơn giữ chỗ chưa sử dụng. |
| Appointment | BOOKED → CANCELLED | Patient sở hữu, ONLINE, now <= slot.start −24h, Encounter PLANNED; giải phóng slot, hủy Encounter, hủy dòng phí khám và yêu cầu hoàn. |
| Appointment | BOOKED → NO_SHOW | Bác sĩ phụ trách sau thời điểm hẹn/ca kết thúc và chưa bắt đầu; lý do bắt buộc; không tự hoàn tiền. |
| Appointment | BOOKED → COMPLETED | SYSTEM cùng transaction hoàn tất Encounter. Không có chuyển đổi slot/bác sĩ. |
| Encounter | PLANNED → IN_PROGRESS | Bác sĩ phụ trách xác minh có mặt; online phí khám đã trả; trực tiếp chưa cần trả phí. Chụp tiền sử/dị ứng. |
| Encounter | IN_PROGRESS → WAITING_CLS | Bác sĩ khi còn chỉ định chưa kết thúc; P26 cho phép hệ thống tự chuyển khi có CLS từ ngày trước đủ tiền/còn hạn/chưa bắt đầu (quyết định 2026-11-28), ghi event/audit SYSTEM. |
| Encounter | WAITING_CLS → IN_PROGRESS | Bác sĩ tiếp tục đánh giá khi có kết quả hoặc quyết định chuyên môn; lab không tự bắt đầu khám. |
| Encounter | IN_PROGRESS → COMPLETED | Có FINAL diagnosis, mọi order COMPLETED và current published version đã review hoặc CANCELLED; không còn khoản phải thu; không còn đơn DRAFT. Không bắt buộc đơn. |
| Encounter | PLANNED → CANCELLED/NO_SHOW | Theo transaction Appointment tương ứng; không cho bệnh nhân hủy Encounter đang khám. |
| ClinicalOrder | PENDING_PAYMENT → READY | SYSTEM khi phân bổ đủ nguyên giá và chưa hủy; ghi fully_paid_at, validity_days, expires_at đúng một lần. |
| ClinicalOrder | READY → QUEUED | Check-in nội bộ của lệnh Tiếp nhận: LAB_STAFF đúng phòng/ca xác nhận có mặt, đủ tiền và now < expires_at; nguyên tử với chuyển ACCEPTED. |
| ClinicalOrder | QUEUED → ACCEPTED | Cùng transaction Tiếp nhận, lưu queue ACCEPTED; Staff chưa có queue ACCEPTED/STARTED khác dưới khóa Staff. Không có action check-in riêng trên UI. |
| ClinicalOrder | ACCEPTED → IN_PROGRESS | Nhân viên đã nhận, kiểm tra lại còn hạn và tiền; queue ACCEPTED → STARTED; ghi started_at. |
| ClinicalOrder | QUEUED/ACCEPTED → READY | P26 tự đóng queue ngày trước DEFERRED khi chưa bắt đầu, đủ tiền/còn hạn; không đổi hạn, ghi event/audit SYSTEM. |
| ClinicalOrder | IN_PROGRESS → COMPLETED | Lab phát hành kết quả đầu tiên; queue STARTED → DONE. |
| ClinicalOrder | PENDING_PAYMENT/READY/QUEUED → CANCELLED | Bác sĩ hủy trước lab tiếp nhận, lý do bắt buộc; đóng queue, hủy dòng hóa đơn và hoàn nếu đã thu. |
| ClinicalOrder | READY/QUEUED/ACCEPTED → CANCELLED | SYSTEM hết hạn và started_at NULL; cancel_reason=EXPIRED, đóng queue EXPIRED, hủy dòng hóa đơn và yêu cầu hoàn. |
| ResultVersion | DRAFT → CONFIRMED → PUBLISHED | Lab có quyền và đang phụ trách; nội dung hợp lệ, ký actor/time. Không tự tạo order. |
| ResultVersion | Published cũ → thêm DRAFT mới | Lab tạo successor, lý do đính chính bắt buộc, version tăng; bản cũ bất biến. Chưa phát hành mới thì bản cũ vẫn hiện hành. |
| Prescription | DRAFT → ISSUED | Bác sĩ phụ trách; có ít nhất một thuốc, dose/frequency/route/duration/quantity hợp lệ. Sau phát hành bất biến. |
| Invoice | DRAFT → ISSUED | Bác sĩ phụ trách hoặc SYSTEM cho hold online; có line và tổng khớp, chốt snapshot. |
| Invoice | DRAFT → VOID | Người lập khi chưa phát hành. ISSUED không VOID; hủy từng InvoiceLine và giữ số tiền gốc, không giảm giá. |
| InvoiceLine | ACTIVE → CANCELLED | SYSTEM khi hold hết hạn/hủy online hợp lệ hoặc CLS bị hủy; bác sĩ trong transaction hủy CLS được phép. Ghi cancelled_at/by/reason và audit; không ACTIVE lại, không sửa amount, tạo yêu cầu hoàn nếu đã thu. |
| PaymentRequest | CREATED → PENDING → SUCCEEDED/FAILED/EXPIRED | SYSTEM xác minh kết quả; EXPIRED có thể được đối soát thành SUCCEEDED nếu thực thu muộn, nhưng không tự khôi phục booking. |
| RefundRequest | REQUESTED → PROCESSING → COMPLETED | CASHIER có REFUND_PROCESS ghi nhận hoàn CASH, không duyệt riêng (P30,2026-11-30). PROCESSING chưa phải đã chi; chỉ COMPLETED khi tổng Refund thực chi đạt số yêu cầu. Lỗi chi không tạo Refund giả; mỗi khoản chi có mã biên nhận ký nhận, audit và key. |

ClinicalOrder hết hạn không có nghĩa kết quả bệnh lý hết giá trị; hạn ở đây chỉ là hạn thực hiện dịch vụ theo yêu cầu đồ án. Bản sửa kết quả không mở lại Order/Encounter đã hoàn tất. Tạo ClinicalReview mới để ghi bác sĩ đọc bản sửa.

P22.UI.validation: UI gọi DRAFT là “Chưa phát hành”, ISSUED là “Đã phát hành”. “Chưa lưu/Đã lưu/Có thay đổi chưa lưu” là trạng thái dữ liệu trên giao diện, không phải enum mới. Mở vùng soạn chưa tạo đơn trong CSDL; lần lưu đầu tạo đơn có thuốc nguyên tử. Hủy kê đơn chưa lưu chỉ bỏ nội dung local; đã lưu DRAFT thì DELETE có rowversion/idempotency. ISSUED không hủy/sửa.

## Quyền và phạm vi dữ liệu

Ký hiệu: “của mình” với bác sĩ là Appointment.doctor_id = staff của tài khoản; với bệnh nhân là patient_id. Trưởng khoa luôn có cả role `DOCTOR` và `DEPARTMENT_HEAD`. Hai role mở quyền hành động; `DepartmentHeadAssignment` còn hiệu lực giới hạn quyền theo khoa và nhiệm kỳ. Admin quản trị cấu hình không mặc nhiên được sửa hồ sơ y tế.

| Hành động | Patient | Doctor | Lab | Head | Cashier | Admin |
|---|---|---|---|---|---|---|
| Tự đăng ký/đổi thông tin cá nhân | Bản thân | Thông tin cho phép | Thông tin cho phép | Thông tin cho phép | Thông tin cho phép | Cấp/khóa tài khoản staff |
| Đặt/hủy online hợp lệ | Của mình | — | — | — | — | Không thay bệnh nhân |
| Đặt trực tiếp | Của mình | — | — | — | — | — |
| Xem hồ sơ y tế | Của mình, đã công bố | Lịch sử Patient có Encounter mình phụ trách | Tối thiểu cần cho order thuộc khoa/phòng trực | Tổng hợp khoa và Encounter mình phụ trách; không mặc nhiên toàn bệnh án | Chỉ định danh và khoản thu | Không mặc nhiên nội dung bệnh án |
| Khám/chẩn đoán/kê đơn/review | — | Của mình | — | Encounter mình phụ trách theo role DOCTOR | — | — |
| Tạo/hủy CLS chuyên môn | — | Của mình, trước tiếp nhận | — | Encounter mình phụ trách, trước khi lab tiếp nhận | — | — |
| Check-in/hoãn/tiếp nhận/kết quả | — | Xem tiến độ | Đúng khoa, phòng, lịch trực | — | — | — |
| Lập/in hóa đơn | Xem/in của mình | Lượt khám mình phụ trách | — | Lượt khám mình phụ trách theo role DOCTOR | Xem/in phục vụ thu | Xem phục vụ thống kê |
| Xác nhận tiền mặt | — | — | — | — | Có | — |
| Xác nhận MoMo | Không ai thao tác thủ công; chỉ hệ thống xác minh callback/đối soát | — | — | — | — | — |
| Xử lý hoàn tiền | Xem tiến độ của mình | — | — | — | CASHIER + REFUND_PROCESS; chỉ CASH, mã biên nhận bắt buộc, không duyệt riêng | Chỉ audit, không tự có quyền chi |
| Phân lịch/công bố | — | Xem của mình | Xem của mình | Trong khoa CLINICAL hoặc LAB được giao, nhiệm kỳ phải phủ đợt lịch; LAB phân cho LAB_STAFF | — | Gán phân khoa/nhiệm kỳ và quản trị danh mục, không tự có quyền công bố |
| Giá/danh mục/role | — | — | — | — | — | Có |
| Danh mục thuốc (P22.a) | — | — | — | — | — | CATALOG_MANAGE xem/tạo/sửa/ngừng sử dụng; không sửa snapshot đơn thuốc |
| API đơn thuốc (P22.b.1) | — | Đọc danh mục active; xem đơn của mình; tạo/lưu/phát hành/bỏ DRAFT khi Encounter IN_PROGRESS | — | Theo role DOCTOR và bác sĩ phụ trách | — | Không mặc nhiên có quyền kê đơn |
| Danh mục chất gây dị ứng | — | Chọn chất có sẵn hoặc ghi chú chất khác trong lượt khám phụ trách | — | Theo quyền DOCTOR của lượt khám phụ trách | — | CATALOG_MANAGE tạo/sửa/ngừng áp dụng mã và tên; không tự có quyền sửa dị ứng bệnh nhân |
| CSV | — | Lượt khám mình | — | Lịch/lượt khám/CLS/workload khoa | Hóa đơn/thu/hoàn | Thống kê toàn cơ sở |

Permission gợi ý: `APPOINTMENT_CREATE_SELF`, `APPOINTMENT_CANCEL_SELF`, `ENCOUNTER_WRITE_ASSIGNED`, `RESULT_WRITE_ASSIGNED`, `INVOICE_ISSUE_ASSIGNED`, `CASH_RECEIVE`, `REFUND_PROCESS`, `SCHEDULE_PUBLISH_DEPARTMENT`, `REPORT_EXPORT_SELF`, `REPORT_EXPORT_DEPARTMENT`, `REPORT_EXPORT_BILLING`, `REPORT_EXPORT_ALL`, `ACCOUNT_MANAGE`, `CATALOG_MANAGE`.

Backend luôn ghép quyền hành động với điều kiện row-level, không chỉ ẩn nút UI. Không cấp `DEPARTMENT_HEAD` nếu thiếu `DOCTOR`; không thu hồi `DOCTOR` trước khi thu hồi `DEPARTMENT_HEAD`. Khóa tài khoản hoặc thu hồi role có hiệu lực ở request tiếp theo. Tài khoản đa role dùng hợp quyền hành động nhưng không mở rộng vượt phạm vi dữ liệu của từng hành động. File và link video cũng kiểm tra chủ sở hữu/phân công; không suy quyền từ biết ID.

### Ảnh CLS — P40.a, quyết định 2026-11-29

Ảnh SQL thuộc ResultVersion qua ResultAttachment. Chỉ LAB_STAFF đang hoạt động và đúng accepted_by/phòng được đọc qua /api/lab; không suy quyền từ biết fileId. Upload/xóa yêu cầu DRAFT, ca/phân khoa/phòng hỗ trợ và Order IN_PROGRESS/queue STARTED; kiểm rowversion và quyền Backend. CONFIRMED/PUBLISHED khóa mọi thay đổi ảnh. Đọc ngoài ca của người đang phụ trách theo P27.c, phản hồi bytes có Cache-Control:no-store và nosniff. Không mở quyền ảnh cho PATIENT/DOCTOR/admin ở P40.a; P41 sẽ kiểm chủ sở hữu/bác sĩ đúng phạm vi và chỉ công bố bản PUBLISHED. Không đính chính trong bước này.

### Bác sĩ đọc/review kết quả CLS — P28.a (2026-11-29)

Các API `/api/doctor/encounters/{id}/clinical-results` chỉ cho DOCTOR có Account/Staff đang hoạt động và đúng Appointment.doctor_id. List/detail/ảnh chỉ trả ResultVersion PUBLISHED thuộc ClinicalOrder của đúng Encounter; không dựa vào biết resultId/fileId, không lộ DRAFT/CONFIRMED. Ảnh SQL dùng cùng FileObject/ResultAttachment P40.a, chỉ đọc bytes có no-store/nosniff; không có URL công khai, không cấp quyền sửa ảnh hoặc kết quả. Đây là quyền đọc phục vụ review trong Encounter phụ trách, chưa mở EMR cho bệnh nhân hoặc bác sĩ khác ở P41.

POST review yêu cầu nhận xét, rowversion kết quả đã đọc và Idempotency-Key. Review mới chỉ khi Encounter IN_PROGRESS/WAITING_CLS, Appointment BOOKED, Order COMPLETED và result là bản PUBLISHED hiện hành. Bản PUBLISHED cũ vẫn đọc được cùng review cũ, nhưng không nhận review mới khi đã có bản phát hành mới hơn. Review đã ghi bất biến; retry đúng nội dung trả cùng review, không ghi đè bằng key mới. Không phụ thuộc ca Lab/phòng thực hiện để bác sĩ đọc kết quả. Không tự chuyển WAITING_CLS, hoàn tất hoặc mở lại Encounter/Appointment. Sau hoàn tất chỉ cho đọc và replay command review đã thành công; review bổ sung cho đính chính sau hoàn tất thuộc bước riêng khi chốt quy trình.

### Phạm vi lịch sử khám (2026-11-25)

GET `/api/doctor/encounters/{contextId}/history` và `/{previousId}` yêu cầu DOCTOR. Context phải thuộc Appointment.doctor_id của Staff đang đăng nhập; target phải cùng Patient, khác context và COMPLETED. Không đạt trả 404; role sai trả 403. Đọc chéo bác sĩ qua context này không mở quyền GET/PUT clinical trực tiếp của lượt khám khác. Chỉ trả ISSUED/PUBLISHED, không draft/tệp. API tra cứu `/api/doctor/diagnosis-concepts` chỉ cho DOCTOR; danh mục không trao quyền ghi Encounter. FINAL bắt buộc concept hợp lệ; phân quyền/rowversion/idempotency hiện hành tiếp tục áp dụng.
### Bổ sung truy vấn viện phí bác sĩ theo Encounter (2026-11-26)

`GET /api/doctor/encounters/{id}/billing-summary` yêu cầu DOCTOR và Appointment.doctor_id đúng Staff của tài khoản; khóa nguồn Appointment → Encounter như đọc hóa đơn P20, không mở phạm vi bác sĩ khác/thu ngân/admin. Chỉ trả tổng quan phí và hóa đơn/thanh toán; không trả chỉ số số dư, không ghi dữ liệu hoặc cập nhật vòng đời.

POST lập/phát hành hóa đơn hiện có giữ nguyên kiểm tra trạng thái, idempotency và rowversion. Bác sĩ không được gọi POST thu tiền; API /api/cashier/invoices và cash-payments vẫn chỉ CASHIER. PAID/PARTIAL/UNPAID/NOT_DUE/NOT_APPLICABLE trong DTO mới là trạng thái trình bày tính từ dữ liệu, không phải enum mới trên Invoice hoặc Payment. ISSUED không tự xác nhận đã thu.

Lượt GET bác sĩ không hiển thị số dư. Quyết định Cashier tiếp theo ngày2026-11-26 đã chốt bỏ thu mới một phần: CASHIER chỉ xác nhận toàn bộ khoản cần thanh toán hợp lệ của hóa đơn, dưới khóa và kiểm tra idempotency; xem TX05. Bác sĩ vẫn không được thu tiền. Payment/Allocation lịch sử không sửa; replay vẫn trả khoản cũ.

GET Cashier /invoices/search và /invoices/{id}/detail chỉ CASHIER, DOCTOR/PATIENT bị403. Tra cứu CCCD không mở thêm quyền đọc số định danh; danh sách/chi tiết mới không trả CCCD. Thu toàn bộ vẫn khóa nguồn Appointment→Encounter→Invoice→command, kiểm tra idempotency trước khi xét chính sách số tiền mới. Không cấp quyền thu tiền cho bác sĩ hoặc admin.
