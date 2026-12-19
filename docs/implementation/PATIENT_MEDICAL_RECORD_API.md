# API hồ sơ bệnh án bệnh nhân

> Cập nhật2026-12-07: nội dung ảnh hỗ trợ Cloudinary authenticated cho ảnh mới và binary SQL cho ảnh cũ. Service kiểm quyền patient/owner/Encounter/ResultVersion công bố trước, controller tải nội dung qua ClinicalStoredImageReader sau khi transaction đã kết thúc. Giữ nguyên endpoint, MIME, Cache-Control no-store và phản hồi bytes; không trả URL Cloudinary/token cho bệnh nhân. Quyết định thay storage không mở quyền đọc DRAFT hoặc hồ sơ người khác.

## P41.patient.d — UC03 Web end-to-end, hợp đồng hiện hành 2026-12-06

- Giữ bốn endpoint GET bên dưới và quyền PATIENT/owner ở mỗi request. Danh sách bổ sung `search` (mặc định rỗng, tối đa100 ký tự) và `filter=ALL|WITH_CLS|WITHOUT_CLS|WITH_PRESCRIPTION`. Tìm chứa theo mã Encounter, tên bác sĩ/chuyên khoa/khoa trên toàn bộ dữ liệu đủ điều kiện trước phân trang; SQL tham số hóa và escape ký tự LIKE, không lọc riêng trang đang hiển thị. Filter không hợp lệ400 `INVALID_MEDICAL_RECORD_FILTER`.
- Summary giữ các trường cũ và thêm `visitedAt` (Encounter.started_at, fallback completed_at), `orderCount`, `prescriptionCount` (chỉ ISSUED). Không JOIN nhân bản count; pageSize10, sort completed_at DESC/id DESC giữ nguyên. Bộ lọc WITH_CLS gồm cả lịch sử chỉ định đã hủy, không suy diễn đã có kết quả.
- Detail dùng DTO riêng PatientMedicalRecordResponse để không đổi API lịch sử của bác sĩ; giữ encounter/clinical/snapshot/prescriptions/results và thêm `orders[]`: id/code/serviceName/resultType/status/orderedAt/publishedResultId (bản PUBLISHED mới nhất, nullable). Không indication/cancel_note/review/actor nội bộ. PrescriptionItem thêm doseUnit và dispensingUnit từ snapshot SQL; không dùng đơn vị danh mục hiện hành thay snapshot.
- UI React PatientMedicalRecords tích hợp các endpoint thật, danh sách/thẻ và5 tab theo HTML tham khảo; tìm/lọc/phân trang ở server, ảnh qua Bearer API → Blob URL tạm thời có revoke/abort khi rời. Có refresh, retry, trạng thái loading/empty/error, điều hướng bằng bàn phím và URL hash lưu mã lượt/tab/bộ lọc/trang để reload; không lưu dữ liệu bệnh án vào localStorage/sessionStorage/JSON tĩnh. SessionStorage token đăng nhập hiện hữu vẫn dùng như các portal khác.
- Không có luồng reopen Encounter COMPLETED trong Backend hiện tại. Lượt IN_PROGRESS/WAITING_CLS và Appointment lệch trạng thái vẫn bị ẩn, kể cả truy cập ID trực tiếp; không đưa lựa chọn “Chờ CLS” minh họa từ HTML thành quyền xem bệnh án chưa công bố. Một lượt không còn đủ điều kiện sẽ404 ở lần GET tiếp theo, không tự mở lại hoặc sửa trạng thái.
- Mọi mục bên dưới ghi “chưa UI” là mốc a–c trước d; ở lát d đã có UI danh sách/chi tiết/kết quả/ảnh/đơn. Nhãn bác sĩ/khoa/chuyên khoa/dịch vụ còn đọc danh mục như API trước đó, chưa thêm snapshot lịch sử hoặc migration. Không bổ sung in/xuất EMR, hóa đơn hoặc Android trong lát này.

## P41.patient.a — Danh sách lượt khám đã hoàn tất

- `GET /api/patient/medical-records?page=1`, Bearer token có role PATIENT hiện hành và patientId liên kết. Owner luôn lấy từ phiên; không có tham số chọn patientId/context bác sĩ.
- Chỉ trả lượt ONSITE của chính bệnh nhân, Encounter và Appointment cùng COMPLETED, completed_at có giá trị. Lượt chưa hoàn tất hoặc lệch trạng thái không được công bố qua danh sách này. Không sửa dữ liệu lịch sử để đưa vào danh sách.
- Response200: `items`, `totalElements`, `page`, `pageSize=10`, `totalPages`. Mỗi item gồm `encounterId`, `encounterCode`, `completedAt` UTC, `visitMode`, `doctorName`, `specialtyName`, `departmentName`, `primaryDiagnosis` (mô tả FINAL chính, có thể null). Không trả ghi chú, sinh hiệu, đơn, kết quả, ảnh hoặc dữ liệu tài khoản trong lát này.
- Sắp xếp completed_at giảm dần rồi encounterId giảm dần. Trang bắt đầu1, tối đa100000; sai định dạng/ngoài khoảng400. Trang vượt tổng trả items rỗng và giữ số trang yêu cầu; không có dữ liệu: totalElements0/totalPages0. Count và danh sách là hai SELECT đọc, không cam kết snapshot cố định nếu đồng thời có lượt mới hoàn tất.
- Chưa đăng nhập/token hết hiệu lực401; sai role/không có patientId403. Khóa tài khoản/thu hồi quyền dùng cơ chế xác minh phiên hiện hành ở request tiếp theo. Tham số patientId không thuộc hợp đồng, không ảnh hưởng owner.
- Nhãn bác sĩ/chuyên khoa/khoa hiện đọc danh mục liên quan, chưa phải snapshot tên lịch sử. Không tạo bảng EMR sao chép, migration, hoặc mở quyền API lịch sử dành cho bác sĩ.
- P41.patient.a chỉ bao gồm danh sách; chi tiết ở mục P41.patient.b bên dưới. Metadata/bytes ảnh và UI chưa triển khai; AT37/AT48 và toàn P41 chưa hoàn thành từ danh sách này.

## P41.patient.b — Chi tiết hồ sơ đã hoàn tất

- `GET /api/patient/medical-records/{encounterId}` dùng cùng role/owner và điều kiện công bố của danh sách. Không tồn tại, thuộc bệnh nhân khác, không ONSITE, chưa hoàn tất hoặc lệch trạng thái đều404 `MEDICAL_RECORD_NOT_FOUND`; chưa đăng nhập401, sai role403.
- Response200: `encounter` (Summary), `clinical` (ghi chú/sinh hiệu và chỉ chẩn đoán FINAL, editable=false/replayed=false), `snapshot` tiền sử/dị ứng đầu lượt nullable, `prescriptions` chỉ ISSUED với snapshot dòng thuốc, `results` chỉ bản PUBLISHED mới nhất theo versionNo của mỗi chỉ định cùng các giá trị snapshot. DRAFT/CONFIRMED không thay thế bản PUBLISHED cũ; không trả review nội bộ, metadata/bytes ảnh hay URL tệp.
- Tái sử dụng truy vấn lịch sử đã có sau khi kiểm scope riêng cho bệnh nhân. Nhãn bác sĩ/khoa/chuyên khoa/tên dịch vụ còn đọc danh mục hiện tại. Đây là API đọc, không cho sửa bệnh án hoặc mở quyền API bác sĩ; chưa có UI/ảnh bệnh nhân. AT37/48 và P41 tổng thể vẫn chưa nghiệm thu đầy đủ.

## P41.patient.c — Ảnh CLS đã công bố

- `GET /api/patient/medical-records/{encounterId}/results/{resultId}/attachments`: danh sách metadata `id`, `name`, `mediaType`, `byteSize` theo DTO Attachment hiện có; không URL hoặc bytes.
- `GET /api/patient/medical-records/{encounterId}/results/{resultId}/attachments/{fileId}/content`: bytes theo MIME đã lưu, `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`, `Content-Disposition: inline`. Metadata cũng no-store.
- Cả hai kiểm lại principal PATIENT/owner và điều kiện hoàn tất như chi tiết; result phải thuộc Order của đúng Encounter và PUBLISHED. Cho đọc cả phiên bản đã công bố trước đó khi biết ID, không chỉ bản hiện hành; không cho đọc DRAFT/CONFIRMED. File phải gắn bằng ResultAttachment đúng resultId, ACTIVE/MEDICAL/database; metadata không có ảnh trả mảng rỗng, file thiếu/sai liên kết hoặc nội dung null trả404.
- Chưa đăng nhập401/sai role403; ngoài scope/ẩn/chưa công bố/sai ID404. Không mở upload/delete cho bệnh nhân hoặc API LAB/bác sĩ. Chưa có UI ảnh bệnh nhân; không coi toàn AT37/48/P41 đã hoàn thành.
