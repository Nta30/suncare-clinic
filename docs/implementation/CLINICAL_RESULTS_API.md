# API kết quả CLS — P27, P28.a và ảnh P40.a

API dùng Bearer token hiện có. Các API `/api/lab` chỉ cho LAB_STAFF đang hoạt động, đúng `ClinicalQueueEntry.accepted_by` và `roomId`. Bác sĩ phụ trách Encounter không tự có quyền nhập kết quả Lab. Các API bác sĩ chỉ đọc PUBLISHED/review được mô tả riêng tại P28.a bên dưới. Chưa đăng nhập trả401, sai role trả403, ngoài phạm vi trả404.

## Endpoint

| Method | URL | Mục đích |
|---|---|---|
| GET | `/api/lab/orders/{orderId}/result-config?roomId={roomId}` | Loại kết quả và chỉ số đang hoạt động của đúng dịch vụ |
| GET | `/api/lab/orders/{orderId}/result?roomId={roomId}` | Phiên bản gần nhất, bao gồm DRAFT; chưa có trả `result: null` |
| PUT | `/api/lab/orders/{orderId}/result/draft` | Tạo hoặc cập nhật cùng ResultVersion DRAFT |

GET yêu cầu queue ACCEPTED/STARTED/DONE thuộc nhân viên, cho phép đọc công việc đã nhận ngoài ca như P25. PUT yêu cầu ca LAB đã công bố còn hiệu lực, phân khoa hợp lệ, phòng LAB hoạt động hỗ trợ dịch vụ; Order IN_PROGRESS, queue STARTED, Encounter IN_PROGRESS/WAITING_CLS. Phải có fully_paid_at và started_at<expires_at; đã START hợp lệ được lưu sau hạn. Không đổi Order/queue/Encounter/tiền/hạn.

## Cấu hình và đọc lại

Ví dụ dùng ID/phiên bản/dữ liệu giả. ID và rowversion thực phải lấy từ API.

```json
{
  "orderId": 101,
  "serviceId": 21,
  "resultType": "LAB",
  "orderVersion": "AAAAAAAAAAE=",
  "analytes": [
    {"id": 301, "code": "GLUCOSE", "name": "Glucose", "valueType": "NUMERIC", "unit": "mmol/L", "referenceText": null, "sortOrder": 1}
  ]
}
```

Chỉ ServiceAnalyte.is_active=1 được trả và được ghi. IMAGING trả `analytes: []`, dùng description/conclusion. Dịch vụ chưa có chỉ số hoạt động vẫn lưu được báo cáo văn bản nháp; không tự kích hoạt dòng chờ P27.b.

## Lưu nháp

Header bắt buộc `Idempotency-Key`,1–100 ký tự chữ/số/`_`/`-`. Mỗi thao tác lưu dùng key mới; retry dùng lại key và nguyên body. Cùng key khác body/người gọi trả409. Replay trả dữ liệu hiện hành của cùng ResultVersion, không tạo thêm audit/receipt.

```http
PUT /api/lab/orders/101/result/draft
Authorization: Bearer <accessToken>
Idempotency-Key: draft-101-001
Content-Type: application/json
```

```json
{
  "roomId": 9,
  "orderVersion": "AAAAAAAAAAE=",
  "version": null,
  "description": "Báo cáo nháp",
  "conclusion": null,
  "values": [{"analyteId": 301, "numericValue": 5.2, "textValue": null}]
}
```

Response200:

```json
{
  "orderId": 101,
  "serviceId": 21,
  "resultType": "LAB",
  "orderVersion": "AAAAAAAAAAE=",
  "result": {
    "id": 501,
    "versionNo": 1,
    "status": "DRAFT",
    "version": "AAAAAAAAAAI=",
    "description": "Báo cáo nháp",
    "conclusion": null,
    "authoredBy": 12,
    "createdAt": "2026-11-28T09:00:00.000Z",
    "updatedAt": "2026-11-28T09:00:00.000Z",
    "values": [{"id": 601, "lineNo": 1, "analyteId": 301, "code": "GLUCOSE", "analyteName": "Glucose", "numericValue": 5.2, "textValue": null, "unit": "mmol/L", "referenceText": null, "abnormalFlag": null, "sortOrder": 1}]
  }
}
```

Lần lưu tiếp gửi `version` mới nhất từ `result.version`, `orderVersion` hiện tại và key mới. Reload dùng GET result. Version thiếu/cũ trả409; version sai định dạng Base64 8 byte trả400. Giữ ResultVersion.id/versionNo1, rowversion thay đổi sau mỗi lưu thành công.

PUT thay toàn bộ nội dung nháp: gửi đầy đủ `values` muốn giữ; dòng bị bỏ sẽ bị xóa trong transaction. Dòng còn lại giữ ID và snapshot tên/đơn vị/tham chiếu/thứ tự từ lần thêm; dòng mới lấy cấu hình hiện tại. Description/conclusion bỏ trống hoặc chuỗi trắng được lưu NULL. Cho phép nháp từng phần, kể cả values rỗng; điều kiện đủ nội dung xác nhận/phát hành thuộc bước sau.

- NUMERIC dùng numericValue, tối đa12 chữ số phần nguyên và6 phần thập phân theo decimal(18,6), không tự làm tròn. TEXT dùng textValue không trắng, tối đa1000 ký tự. Đúng một giá trị phù hợp kiểu.
- TEXT ví dụ `{"analyteId":302,"numericValue":null,"textValue":"Âm tính"}`. Không tự giới hạn tập lựa chọn định tính chưa được duyệt.
- IMAGING gửi values rỗng, description là Mô tả, conclusion là Kết luận; mỗi trường tối đa20000 ký tự.
- Không nhận snapshot/cờ bất thường/actor/trạng thái/số phiên bản từ client. Không suy tham chiếu/cờ bất thường. NUMERIC có dấu `<`/`>` bị từ chối; cần quyết định chuyên môn trước khi hỗ trợ, không tự đổi kiểu hoặc làm mất dấu.

## Transaction và lỗi

Tái sử dụng khóa P25 Encounter→Staff→Order, kiểm ca/phòng dưới khóa, đọc cấu hình bằng HOLDLOCK. UPDATE header dùng rowversion và DRAFT; parent version bảo vệ cả thay đổi ResultValue. Header/values/audit/receipt cùng transaction. Khóa Order và unique index hiện có chống tạo hai nháp; không thêm schema.

| HTTP | Code thường gặp |
|---|---|
| 400 | VALIDATION_ERROR, INVALID_JSON, INVALID_IDEMPOTENCY_KEY, INVALID_RESULT_VERSION, DUPLICATE_ANALYTE, INVALID_SERVICE_ANALYTE, RESULT_VALUE_TYPE_MISMATCH, IMAGING_VALUES_NOT_ALLOWED |
| 401/403 | Chưa đăng nhập, thiếu/thu hồi LAB_STAFF, nhân viên không hoạt động |
| 404 | LAB_RESULT_NOT_FOUND |
| 409 | RESULT_NOT_ON_DUTY, RESULT_ORDER_NOT_STARTED, RESULT_VERSION_CONFLICT, RESULT_NOT_DRAFT, IDEMPOTENCY_CONFLICT, RESULT_TYPE_NOT_CONFIGURED |

CONFIRMED/PUBLISHED không sửa bằng API này, không tạo successor. Giữ ResultAttachment khi cập nhật nháp; result.id là khóa liên kết tệp. Phạm vi ban đầu P27.c chỉ có nháp; API ảnh P40.a và xác nhận/phát hành P27.e được mô tả bên dưới. Audit chỉ ghi actor/action/entity/time, không chứa nội dung kết quả.

## Kiểm thử

Chạy từ backend/, Java21 và PATH chứa JDBC native authentication DLL:

```powershell
.\mvnw.cmd '-Dtest=OnsiteAppointmentBookingIT#clinicalResult*+lab*+clsCashFullPaymentAllocatesBothLinesAndSetsDefaultDeadlineOnce+clinicalOrderCreatesAtomicDraftSnapshotsAndReplays' '-DargLine=-Xmx512m' '-Dspring.flyway.enabled=false' '-Dlogging.level.root=WARN' test -q
.\mvnw.cmd '-Dtest=ClinicalResultStartupSafetyIT' '-DargLine=-Xmx512m' test -q
.\mvnw.cmd '-Dsuncare.clinical.carryover-enabled=false' test -q
```

Fixture SQL/API chạy trên SuncareClinicMigrationTest, tự dọn dữ liệu giả. Race dùng hai SPID SQL độc lập; fault injection tại record kiểm rollback dữ liệu thật. StartupSafety dùng migrationmain nhưng ép cả hai URL vào DB thử, không override enabled: phải không có bean Flyway. Kết quả thực tế ghi tại PROGRESS.md.

## Giao diện P27.d

LabWorkspace tự mở bước2 sau START hoặc khi mở lại chỉ định IN_PROGRESS. LabResultForm tải cấu hình và bản nháp song song; dịch vụ/chỉ số do Order và API quyết định, không có nút chọn dịch vụ hoặc thêm chỉ số. Ô NUMERIC dùng bàn phím decimal và kiểm chuỗi thập phân để giữ chính xác decimal(18,6); gửi numericValue dạng chuỗi số hợp lệ để Jackson đọc BigDecimal. Khi nhận JSON, giữ nguyên chữ số numericValue bằng reviver như quy ước API tiền hiện có.

Nút Lưu nháp cho phép từng phần; Tiếp tục kiểm nội dung tối thiểu theo LAB/IMAGING, lưu nháp thật rồi mở bước3 xem lại chỉ đọc. Bước3 chưa xác nhận/phát hành. Không tạo API phát hành hoặc đóng Order/queue. Quay lại hàng chờ khi có thay đổi chưa lưu sẽ hỏi bỏ thay đổi; reload tab có beforeunload. Xung đột giữ nguyên input và khóa lưu cho tới khi tải lại có chủ đích. Bản nháp có chỉ số ngoài cấu hình hiện tại được hiển thị riêng và khóa lưu để tránh xóa mất dữ liệu.

Tên/đơn vị/tham chiếu của dòng đã lưu dùng snapshot. Tham chiếu NULL hiển thị Chưa cấu hình; cờ NULL hoặc giá trị đang sửa hiển thị Chưa đánh giá. Chỉ ánh xạ abnormalFlag từ API, không tự tính ngưỡng và không cho người dùng chọn cờ. Khu vực ảnh ban đầu P27.d chỉ là thông báo; đã được thay bằng component thật ở P40.a bên dưới.

Kiểm trình duyệt cần Node, Edge và Playwright được cài riêng trong backend/target/browser-check (không thêm dependency sản phẩm). Chạy Vite thử tại5178 với SUNCARE_API_TARGET=http://127.0.0.1:8081; sau đó từ backend/:

```powershell
.\mvnw.cmd '-Dtest=LabResultBrowserIT#browserLab+browserImaging' '-Dsuncare.browser=true' '-DargLine=-Xmx512m' '-Dlogging.level.root=WARN' test -q
```

Test mở server thử8081/profile migrationtest/Flyway tắt, dùng fixture P25/P27.c và cleanup theo tài khoản fixture; script frontend/tests/lab-results.cjs thực hiện luồng UI/API thật. Server thường8080 và DB chính không nhận dữ liệu giả. Log target/p27d-browser-LAB.log, target/p27d-browser-IMAGING.log và ảnh target/p27d-{LAB|IMAGING}-{320|375|768|1280}.png.

## P40.a — ảnh SQL Server (quyết định thay thế Cloudinary ngày2026-11-29)

V25 phải được áp dụng trước. Không cần credentials Cloudinary, không làm avatar. Ảnh tùy chọn, tối đa5 ảnh/ResultVersion,5 MiB/ảnh JPG/JPEG/PNG. Component ClinicalResultImages dùng chung LAB/IMAGING, chọn nhiều tệp, preview/phóng to bằng Blob URL trong bộ nhớ (thu hồi URL khi unmount), tải tuần tự với XMLHttpRequest progress và xử lý retry/lỗi. Nếu chưa có ResultVersion, thao tác Lưu nháp và tải ảnh sẽ lưu nháp thật trước để có ID. Ảnh chưa upload giữ trạng thái chưa lưu; Tiếp tục bị khóa tới khi tải xong hoặc bỏ lựa chọn.

| Method | Endpoint | Nội dung |
|---|---|---|
| GET | /api/lab/media-policy | maxBytes=5242880, maxImages=5, available=true |
| GET | /api/lab/orders/{orderId}/results/{resultId}/attachments?roomId | Chỉ metadata, không binary/Base64/URL ảnh |
| POST | /api/lab/orders/{orderId}/results/{resultId}/attachments | MultipartFile file + roomId + version, header Idempotency-Key |
| GET | /api/lab/orders/{orderId}/results/{resultId}/attachments/{fileId}/content?roomId | Bytes image/png hoặc image/jpeg, Bearer token bắt buộc, Cache-Control:no-store, nosniff |
| DELETE | /api/lab/orders/{orderId}/results/{resultId}/attachments/{fileId} | JSON {roomId,version}, chỉ DRAFT |

Response danh sách/upload/delete ví dụ rút gọn: `{"resultId":501,"version":"AAAAAAAAAAI=","available":true,"maxBytes":5242880,"maxImages":5,"pendingCount":0,"files":[{"id":701,"name":"demo.png","mediaType":"image/png","byteSize":1024}]}`. pendingCount luôn0 vì dữ liệu ảnh SQL được commit nguyên tử, không có bước cloud. Version là rowversion của ResultVersion; upload/delete cũng đổi version để chống ghi đè chéo với phần kết quả. Form đồng bộ version sau thao tác ảnh, giữ input chưa lưu; nếu nội dung server đã đổi từ phiên khác thì chặn lưu và yêu cầu tải lại.

Quyền theo cùng Order/ResultVersion và accepted_by/phòng như P27.c. Upload/delete kiểm lại role hoạt động, phân khoa/ca/phòng, Order IN_PROGRESS/queue STARTED và DRAFT dưới khóa. Đã START hợp lệ được tiếp tục sau hạn. CONFIRMED/PUBLISHED chỉ đọc trong phạm vi; chưa mở đọc ảnh cho doctor/patient/admin hoặc đính chính. FileId ở Order/ResultVersion khác trả404, role sai403, chưa đăng nhập401.

Backend xác thực đuôi/MIME/chữ ký thực tế bằng decoder; kiểm bytes trước và sau chuẩn hóa, giới hạn an toàn25 triệu pixel; re-encode bỏ EXIF/payload ngoài ảnh. Không dùng nội dung Base64. Giải mã ngoài transaction; ghi binary_data/FileObject/ResultAttachment/audit/receipt trong một transaction. Lỗi DB rollback cả bytes và liên kết, không có asset mồ côi. Xóa giữ receipt để retry upload cũ không tái tạo ảnh đã xóa. Không sửa ảnh đã phát hành, không có endpoint ghi đè bytes.

Lỗi:400 INVALID_CLINICAL_IMAGE/INVALID_RESULT_VERSION/INVALID_IDEMPOTENCY_KEY;413 IMAGE_TOO_LARGE;409 RESULT_NOT_DRAFT/RESULT_NOT_ON_DUTY/RESULT_ORDER_NOT_STARTED/RESULT_VERSION_CONFLICT/RESULT_IMAGE_LIMIT/IDEMPOTENCY_CONFLICT/IMAGE_ALREADY_REMOVED. Multipart HTTP chặn file>5 MiB trước xử lý nghiệp vụ. Không đặt tên ảnh, bytes hoặc URL trong audit.

Kiểm thử: SqlClinicalImageMigrationIT (DB thử trước main); ClinicalImageValidatorTests; ClinicalAttachmentIT (chọn từng method, không chạy tất cả test kế thừa); ClinicalImageBrowserIT#browserLabImages+browserImagingImages với suncare.browser=true/Vite5178→8081/Playwright riêng như P27.d. Kết quả thực chạy và lệnh đầy đủ ở PROGRESS.md. P39 avatar vẫn TODO; P41 sẽ dùng endpoint riêng theo chủ sở hữu/bác sĩ và chỉ bản PUBLISHED, không truyền binary vào JSON danh sách hồ sơ.

## P27.e — xác nhận và phát hành lần đầu

Hai API có Bearer token LAB_STAFF và header `Idempotency-Key` riêng cho từng thao tác:

| Method | Endpoint | Chuyển trạng thái |
|---|---|---|
| POST | /api/lab/orders/{orderId}/results/{resultId}/confirm | DRAFT → CONFIRMED, ký confirmed_by/at, khóa nội dung/ảnh |
| POST | /api/lab/orders/{orderId}/results/{resultId}/publish | CONFIRMED → PUBLISHED, ký published_by/at, Order COMPLETED + queue DONE |

Request cho cả2 API (ID/version minh họa, lấy giá trị thật từ GET result):

```json
{"roomId":12,"orderVersion":"AAAAAAAAAAE=","version":"AAAAAAAAAAI="}
```

Chỉ nhận ID phòng và hai rowversion, không nhận nội dung/chữ ký/trạng thái/actor từ client. Sau confirm phải dùng version mới trong response để publish. Cùng command key phải retry đúng body cũ; khác key với phiên bản cũ trả409. Retry thành công trả trạng thái mới nhất của cùng ResultVersion, không ký hoặc đóng queue lần2; quyền chủ sở hữu và role hiện hành luôn kiểm lại. Ghi mới kiểm ca/phân khoa/phòng hỗ trợ, đúng người accepted_by, Order IN_PROGRESS/queue STARTED/Encounter IN_PROGRESS hoặc WAITING_CLS/đã đủ tiền và START trong hạn; không kiểm now<expires_at với chỉ định đã START hợp lệ.

LAB cần ít nhất1 chỉ số hợp lệ hoặc description có nội dung; không bắt buộc tất cả chỉ số. Chỉ số phải thuộc dịch vụ, active/đúng NUMERIC-TEXT lúc xác nhận. IMAGING cần conclusion có nội dung, không nhận ResultValue; description không bị bắt buộc thêm ngoài TX10. Ảnh không bắt buộc và không thay thế nội dung kết quả. Xác nhận/phát hành không sửa dòng giá trị/snapshot/ảnh, không tự tính cờ/ngưỡng. Đổi catalog sau xác nhận không viết lại snapshot hoặc kiểu giá trị đã ký.

Response200 dùng ClinicalResultResponse như GET result, thêm4 trường metadata nullable trong result. Ví dụ rút gọn sau publish:

```json
{"orderId":101,"orderVersion":"AAAAAAAAAAM=","result":{"id":501,"status":"PUBLISHED","version":"AAAAAAAAAAQ=","confirmedBy":21,"confirmedAt":"2026-11-29T01:30:00.000Z","publishedBy":21,"publishedAt":"2026-11-29T01:31:00.000Z"}}
```

Response thật vẫn có serviceId/resultType/versionNo/description/conclusion/values và metadata nháp cũ. Order/queue được đóng cùng transaction, Encounter/Appointment và tiền/hạn giữ nguyên; bác sĩ review/hoàn tất ở P28. Chỉ phát hành version1, không successor/đính chính hoặc sửa bản đã ký. Nội dung/ảnh CONFIRMED và PUBLISHED đều bất biến qua các API hiện có.

Lỗi400: validation/INVALID_RESULT_VERSION/INVALID_IDEMPOTENCY_KEY/RESULT_CONTENT_REQUIRED/INVALID_RESULT_VALUES/INVALID_SERVICE_ANALYTE. Lỗi401 chưa đăng nhập,403 sai/thu hồi quyền,404 sai người/phòng/order-result,409 RESULT_NOT_ON_DUTY/RESULT_ORDER_NOT_STARTED/RESULT_VERSION_CONFLICT/RESULT_INVALID_TRANSITION/RESULT_ORDER_CONFLICT/IDEMPOTENCY_CONFLICT. Kiểm thử SQL Server thật ở ClinicalResultLifecycleIT, chạy đích danh các method (class kế thừa fixture); kết quả/lệnh ở PROGRESS.md. UI gọi2 API ở P27.f.

## P27.f — kiểm tra kết quả và lịch sử thực hiện

LabResultReview chỉ hiển thị nội dung đã lưu/snapshot ở bước3; không dùng các ô nhập hoặc tự tính cờ bất thường. DRAFT quay lại bước2 được, CONFIRMED khóa nội dung/ảnh và chỉ cho phát hành qua dialog, PUBLISHED chỉ xem. Mở lại kết quả đã ký tự chuyển bước3. Số NUMERIC được giữ dưới dạng chuỗi khi parse JSON để không mất phần decimal(18,6).

Mỗi command giữ key/body cho retry, khóa thao tác trùng trong request. Sau lỗi/mất phản hồi, UI giữ màn hình và yêu cầu GET result để xác định trạng thái thực; không tự coi timeout là phát hành thất bại hoặc thành công. Khi GET chứng minh PUBLISHED sau một lần publish mất phản hồi, mới thông báo thành công/về danh sách. Nếu chưa phát hành thì có thể thử lại với đúng key/body khi phiên bản không đổi. Sau thành công làm mới queue/counts/history; không hoàn tất Encounter.

Chỉ bổ sung API đọc để xem lại kết quả đã phát hành, không sửa API ghi/nghiệp vụ P27.e:

| Method | Endpoint | Response / quyền |
|---|---|---|
| GET | /api/lab/history?page=0 | `{orders:[LabOrderResponse],total,page,size:20}`, trang0-based, completed_at/id giảm dần |
| GET | /api/lab/history/{orderId}?roomId=12 | LabOrderResponse có thông tin bệnh nhân/dịch vụ/START/phòng/người thực hiện |

Chỉ LAB_STAFF hiện hành đọc các Order COMPLETED có queue DONE do chính staff tiếp nhận và ResultVersion PUBLISHED; Staff còn active. Danh sách lịch sử thuộc nhân viên trên các phòng đã phụ trách, không cần ca hiện tại cho thao tác đọc; chi tiết kiểm thêm roomId. Kết quả/ảnh vẫn qua GET result và API ảnh có phân quyền P27.c/P40.a. Không đưa bản CONFIRMED/DRAFT vào lịch sử, không cấp quyền bác sĩ/bệnh nhân/admin, không đổi queue active hoặc mở lại Order. page âm/quá100000 trả400 INVALID_PAGE; sai phạm vi404, sai role403, chưa đăng nhập401. Không có migration.

## P28.a — Bác sĩ đọc kết quả PUBLISHED và ghi review

Các ID và nội dung bên dưới là ví dụ giả; lấy rowversion thật từ GET. Cần Bearer token DOCTOR, Account/Staff còn hoạt động, Appointment.doctor_id đúng Staff của tài khoản. Admin không tự có quyền đọc bệnh án/review. API này không cấp quyền nhập/ký/phát hành kết quả Lab.

| Method | Endpoint sau `/api/doctor/encounters/{encounterId}` | Nội dung |
|---|---|---|
| GET | `/clinical-results` | Danh sách mọi bản PUBLISHED của từng Order trong Encounter, mới trước trong cùng Order; gồm cờ current và review đúng version |
| GET | `/clinical-results/{resultId}` | Nội dung LAB/IMAGING đã lưu, snapshot ResultValue, metadata ảnh và review; không có blob/URL ảnh trong JSON |
| GET | `/clinical-results/{resultId}/attachments/{fileId}/content` | Bytes ảnh SQL đã gắn đúng version; kiểm lại bác sĩ/Encounter/PUBLISHED, no-store, nosniff |
| POST | `/clinical-results/{resultId}/review` | Ghi ClinicalReview, audit và receipt nguyên tử; Idempotency-Key bắt buộc |

Không trả DRAFT/CONFIRMED qua danh sách, chi tiết hoặc ảnh. Sai bác sĩ hoặc result không thuộc Encounter đều404; chưa đăng nhập401; sai role/admin không có DOCTOR/Staff ngừng hoạt động403. Bác sĩ phụ trách đọc được ngoài ca Lab và sau khi Encounter đã hoàn tất, không cần phòng/ca Lab trong request. Chưa mở quyền đọc qua Encounter của người khác, EMR bệnh nhân hoặc sửa/xóa kết quả/ảnh/review.

Ví dụ dòng GET danh sách khi chưa review:

```json
{
  "orderId": 101,
  "orderCode": "CLS-DEMO-101",
  "serviceName": "Dịch vụ xét nghiệm demo",
  "resultType": "LAB",
  "resultId": 501,
  "versionNo": 1,
  "version": "AAAAAAAAAAE=",
  "publishedAt": "2026-11-29T04:00:00.000Z",
  "current": true,
  "review": null
}
```

GET chi tiết trả `{encounterId,orderId,orderCode,serviceName,resultType,current,result,review,attachments}`. `result` dùng cấu trúc Result của P27 với chỉ số/đơn vị/tham chiếu/cờ đã lưu và thời điểm ký; `attachments` chỉ có `{id,name,mediaType,byteSize}`. `serviceName` ưu tiên snapshot InvoiceLine, không lấy tên mới thay nội dung kết quả. Khoảng tham chiếu/cờ NULL giữ nguyên, không suy diễn bất thường. Ảnh không bắt buộc; không có ảnh trả mảng rỗng.

```http
POST /api/doctor/encounters/201/clinical-results/501/review
Authorization: Bearer <token>
Idempotency-Key: review-demo-501-command-1
Content-Type: application/json

{"version":"AAAAAAAAAAE=","assessment":"Đã đối chiếu kết quả với tình trạng bệnh nhân demo."}
```

Response200 lần đầu và retry:

```json
{
  "id": 701,
  "encounterId": 201,
  "resultVersionId": 501,
  "reviewedBy": 8,
  "reviewedAt": "2026-11-29T04:05:00.000Z",
  "assessment": "Đã đối chiếu kết quả với tình trạng bệnh nhân demo."
}
```

`reviewedBy` là Account ID lấy từ phiên đăng nhập; thời điểm do SQL Server ghi UTC. Nhận xét bắt buộc1–2000 ký tự sau strip, không tự tạo nhận xét chuyên môn. `version` là Base64 chuẩn của rowversion8byte; không phải ngày giờ hoặc versionNo. Request không nhận encounter/order/actor/time/role do client tự gán ngoài hai trường nêu trên.

Review mới yêu cầu Encounter IN_PROGRESS/WAITING_CLS, Appointment BOOKED, Order COMPLETED, ResultVersion PUBLISHED hiện hành và đúng rowversion. Khóa Appointment→Encounter→Order→ResultVersion→command; UNIQUE(encounter_id,result_version_id) giữ một review/version. INSERT cũng kiểm lại liên kết Order/Encounter. Không sửa ResultVersion/ResultValue/ảnh, Order/queue, tiền/hạn hoặc Encounter/Appointment.

Retry cùng key/actor/body chuẩn hóa trả cùng review, không thêm audit/receipt; vẫn kiểm quyền/phụ trách/liên kết trước receipt. Key khác cùng version/actor/assessment trong lượt đang diễn ra trả cùng review và chỉ thêm receipt; assessment khác409, không sửa review cũ. Review+audit+receipt rollback cùng nhau khi có lỗi. Hai request đua cùng version không tạo hai review.

DRAFT/CONFIRMED successor không thay current published. Sau khi có version mới PUBLISHED, review bản cũ vẫn còn nhưng không đánh dấu bản mới đã review; review mới nhắm bản cũ bị409 RESULT_NOT_CURRENT. Retry command đã thành công cho bản cũ vẫn trả review cũ, kể cả sau hoàn tất. Bản mới trong lượt đang diễn ra cần command review riêng. P28.a chưa triển khai tạo đính chính hoặc review bổ sung sau hoàn tất.

| Lỗi | HTTP | Ý nghĩa |
|---|---|---|
| CLINICAL_RESULT_NOT_FOUND | 404 | Ngoài phạm vi/khác Encounter/chưa PUBLISHED/ảnh không thuộc version |
| INVALID_IDEMPOTENCY_KEY / INVALID_RESULT_VERSION / INVALID_REVIEW_ASSESSMENT | 400 | Header, rowversion hoặc nhận xét không hợp lệ |
| RESULT_VERSION_CONFLICT | 409 | Rowversion không khớp hoặc nguồn thay đổi |
| RESULT_NOT_CURRENT | 409 | Đã có bản PUBLISHED mới hơn |
| REVIEW_NOT_ALLOWED | 409 | Trạng thái lượt khám/chỉ định không cho review mới |
| REVIEW_ALREADY_RECORDED | 409 | Không cho sửa đè assessment đã ghi |
| IDEMPOTENCY_CONFLICT | 409 | Key đã dùng cho actor/body/tài nguyên khác |

Chưa có UI review ở P28.a. API hoàn tất P23 vẫn chặn Encounter có CLS; điều kiện hoàn tất có CLS sẽ làm riêng sau UI review, không coi AT34 toàn bộ hoặc P28 đã DONE.

## P28.b — UI review trong màn khám bác sĩ

Trong tab Cận lâm sàng của DoctorEncounters, phần Kết quả và review CLS dùng các API P28.a ở trên. Danh sách chỉ có PUBLISHED, hiển thị current/version/review; bản cũ và review đã lưu chỉ đọc. Chi tiết LAB giữ nguyên chuỗi số decimal từ nguồn JSON, đơn vị/tham chiếu/cờ snapshot; IMAGING hiển thị mô tả/kết luận. Ảnh tùy chọn được fetch có Bearer thành Blob URL, có preview/zoom/retry và thu hồi URL khi rời component. UI bác sĩ không gọi API ảnh Lab, upload hoặc xóa ảnh.

Nhận xét bắt buộc, tối đa2000 ký tự. Click trùng bị khóa đồng bộ. Sau lỗi POST, UI giữ nhận xét và dùng GET detail kiểm tra trạng thái thật; nếu chưa có review thì retry command chưa rõ kết quả dùng nguyên key/body, nếu đã có thì hiển thị review trả về. Không tự gán thành công từ timeout. Quyền/trạng thái thay đổi khiến UI khóa ghi; nhận xét chưa gửi vẫn được hiển thị riêng để người dùng đọc hoặc bỏ, không chuyển sang phiên bản khác. Có cảnh báo trước reload và chặn đổi kết quả/tab nội bộ/quay danh sách/điều hướng footer khi còn nhận xét hoặc đang xử lý.

Bộ đếm Có kết quả tính một Order có current PUBLISHED một lần, không đếm số version; cột đánh giá đọc review của đúng current version. Sau tải/review, danh sách chỉ định được làm mới để đồng bộ trạng thái thực hiện. Không còn nhãn kết quả/đánh giá chưa khả dụng. Đây là đọc/review, không thay thế xác nhận/phát hành Lab và không hoàn tất/mở lại Encounter. P28.c sẽ xử lý Backend hoàn tất có CLS ở bước riêng.

## P28.c — Tiếp tục và hoàn tất lượt khám có CLS

Giữ API `POST /api/doctor/encounters/{encounterId}/start` với body `{"presenceConfirmed":true}`. Ngoài bắt đầu PLANNED, bác sĩ phụ trách có thể chủ động tiếp tục WAITING_CLS → IN_PROGRESS. Giữ nguyên started_at và EncounterHistorySnapshot; thêm event/audit ENCOUNTER_RESUMED trong transaction. Gọi lại khi IN_PROGRESS trả replay, không thêm snapshot/event. Không tự tiếp tục khi Lab phát hành hoặc bác sĩ review.

API `POST /api/doctor/encounters/{encounterId}/complete`, body `{"completionConfirmed":true}`, vẫn giới hạn ONSITE và bác sĩ phụ trách đang hoạt động. Encounter phải IN_PROGRESS, Appointment BOOKED. Khóa Appointment → Encounter → các Order/result/review → chẩn đoán/đơn/hóa đơn/phân bổ; mọi điều kiện kiểm lại trong transaction:

- Mỗi Order CANCELLED hoặc COMPLETED và bản PUBLISHED có version_no lớn nhất đã có ClinicalReview đúng Encounter/result. Bản DRAFT successor không thay kết quả hiện hành. Chưa đủ trả409 CLINICAL_RESULTS_NOT_REVIEWED.
- FINAL diagnosis, không Prescription DRAFT; có phí khám ISSUED và từng InvoiceLine ACTIVE đã phân bổ đủ. Đọc hóa đơn Encounter và hold liên kết Appointment. Không cộng RefundRequest vào nợ; dòng CANCELLED không chặn.
- Chuyển Encounter/Appointment COMPLETED cùng event/audit nguyên tử. Lỗi rollback toàn bộ. Replay sau thành công giữ completedAt, không thêm event/audit; vẫn kiểm quyền/chủ sở hữu. WAITING_CLS trả409 ENCOUNTER_NOT_IN_PROGRESS cho đến khi bác sĩ tiếp tục qua start.

Response giữ P23: `{"encounterId":123,"status":"COMPLETED","completedAt":"2026-11-29T10:00:00.000Z","replayed":false}` (ID/thời điểm minh họa). Không thay ResultVersion/ResultValue/ảnh/review hoặc tự tạo phiên bản đính chính. UI tiếp tục/hoàn tất có CLS ở P28.d bên dưới.

## P28.d — UI bác sĩ tiếp tục và hoàn tất có CLS

Trong màn khám hiện có, Encounter WAITING_CLS có phần **Tiếp tục khám**, yêu cầu bác sĩ xác nhận có mặt rồi gọi start P28.c. Không tự tiếp tục khi nhận kết quả/review. Chặn thao tác khi còn nội dung đang soạn; khi chưa xác minh phản hồi thì khóa các phần sửa và điều hướng, cho thử lại cùng Encounter/body. Thành công giữ bản chốt đầu lượt và chuyển focus tới thông báo, không tạo Appointment hoặc snapshot mới.

Hộp **Hoàn tất lượt khám** đọc song song clinical, billing-summary, prescriptions, clinical-orders, clinical-results và trạng thái Encounter. Checklist yêu cầu FINAL, viện phí đã thu đủ, không đơn DRAFT/nháp đang soạn và mọi Order đã hủy hoặc COMPLETED với review đúng Encounter/current PUBLISHED/resultVersionId. Không suy ra không có Order từ các dòng hóa đơn, không dùng review của bản cũ. Không bắt buộc đơn hoặc ảnh; chờ hoàn tiền không chặn.

**Kiểm tra lại điều kiện** lấy dữ liệu mới và cho xử lý tiếp sau409; lỗi tải không được tô xanh/cho gửi. Backend vẫn kiểm điều kiện cuối. Lỗi mạng/5xx/mất phản hồi sau commit giữ modal và khóa hồ sơ, retry complete cùng Encounter/body để nhận kết quả thực tế/replay. Chỉ response COMPLETED hợp lệ mới thông báo thành công, quay lại danh sách và làm mới worklist. Reload bản COMPLETED chỉ đọc, không cho tiếp tục/hoàn tất lại từ UI. Các request đọc checklist và start/complete giới hạn chờ20 giây.

Không thêm API, thay hợp đồng Backend, schema, nghiệp vụ Lab hoặc quy trình đính chính. Kiểm thử browser qua preview dist thật/API8081 trên SuncareClinicMigrationTest; bằng chứng và giới hạn ghi tại PROGRESS.md.

## P29.a — Bác sĩ hủy CLS trước Lab tiếp nhận

- `GET /api/doctor/encounters/{encounterId}/clinical-orders/{orderId}/cancellation`: đọc trạng thái, rowversion Base64 và yêu cầu hoàn hiện có. Chỉ bác sĩ đang hoạt động phụ trách Encounter; sai liên kết/quyền sở hữu trả404.
- `POST /api/doctor/encounters/{encounterId}/clinical-orders/{orderId}/cancel`: cùng quyền, bắt buộc `Idempotency-Key` (1–100 ký tự chữ/số/gạch dưới/gạch ngang). Body ví dụ, thay `version` bằng giá trị GET thực tế:

```json
{"version":"AAAAAAAAAAA=","reason":"CLINICAL_DECISION","note":"Không còn cần thực hiện xét nghiệm theo đánh giá chuyên môn."}
```

`reason` chỉ nhận CLINICAL_DECISION hoặc PATIENT_REQUEST; note bắt buộc, tối đa1000 ký tự. EXPIRED dành cho hệ thống ở bước sau. Encounter phải IN_PROGRESS/WAITING_CLS, Order phải PENDING_PAYMENT/READY/QUEUED, chưa started_at, chưa có ResultVersion hoặc queue đã ACCEPTED/STARTED/DONE. Không tự thay hạn hoặc hoàn tất Encounter.

Response200 có dạng:

```json
{"orderId":123,"status":"CANCELLED","version":"AAAAAAAAAAE=","reason":"CLINICAL_DECISION","note":"Không còn cần thực hiện xét nghiệm theo đánh giá chuyên môn.","refundRequests":[{"id":45,"allocationId":67,"amount":150000,"status":"REQUESTED"}],"replayed":false}
```

Số ID/version/số tiền trong ví dụ chỉ minh họa. Chưa thu tiền trả refundRequests rỗng. Retry cùng key/body/actor trả replayed=true, không thêm event/request. Key khác nội dung trả409 IDEMPOTENCY_CONFLICT; bản cũ trả409 CLINICAL_ORDER_VERSION_CONFLICT; đã tiếp nhận/bắt đầu trả409 CLINICAL_ORDER_NOT_CANCELLABLE. Input sai400, sai role403/chưa đăng nhập401 theo lớp bảo mật.

Transaction khóa Appointment→Encounter→Order→command→Invoice, dùng chung khóa Encounter với Lab và thu tiền. Hủy Order/queue WAITING/InvoiceLine, tạo RefundRequest theo từng allocation, event/audit/receipt cùng commit. Số tiền tạo mới = allocation.amount trừ tổng số tiền đã được yêu cầu hoàn cho allocation đó, kể cả các request đang chờ; không trừ Refund thực chi lần nữa. Idempotency key request hoàn ổn định theo Order+allocation và unique DB bảo vệ retry. Không ghi Refund thực chi.

Giữ nguyên amount/snapshot trên cả dòng DRAFT và ISSUED, tổng gốc Invoice; chỉ net charge của dòng CANCELLED bằng0. Hóa đơn nháp vẫn phát hành được các dòng còn lại với kiểm tra liên kết Order đã hủy. Cập nhật rowversion Invoice khi hủy để request phát hành dùng bản cũ phải tải lại. Không migration, job hết hạn, UI hủy hoặc chi hoàn trong P29.a.

## P29.b — Job hết hạn CLS

Không thêm endpoint công khai hoặc cho phép bác sĩ gửi EXPIRED. `ClinicalOrderExpiryService.refresh()` lấy tối đa100 Order theo expires_at/id, xử lý từng transaction riêng bằng `expireOne(orderId)`. Kết quả batch gồm candidates/expired/skipped/failed; lỗi từng Order chỉ ghi ID và loại lỗi, không ghi nội dung y khoa. Nếu dữ liệu tài chính không có dòng CLS ACTIVE trên Invoice ISSUED đúng Encounter, transaction thất bại để vận hành kiểm tra, không tự sửa dữ liệu bất nhất.

Điều kiện trước/sau khóa: fully_paid_at có, started_at NULL, expires_at<=giờ UTC SQL Server, trạng thái READY/QUEUED/ACCEPTED, không ResultVersion/queue STARTED hoặc DONE. Khóa Encounter→Order→Invoice đồng bộ với START/thu tiền. Đã bắt đầu trong hạn thì job bỏ qua, tiếp tục nhập kết quả sau hạn. Candidate đã thay đổi được kiểm lại và bỏ qua; hai worker không tạo hai lần hủy/hoàn.

Hủy tự động ghi Order CANCELLED + cancel_reason EXPIRED, queue WAITING/ACCEPTED→EXPIRED, InvoiceLine CANCELLED + ORDER_EXPIRED, actor NULL/SYSTEM cho event/audit và RefundRequest.requested_by NULL. Tái sử dụng refund theo allocation của P29.a, cùng khóa và unique key Order+allocation. Không ghi Refund thực chi, không đổi số tiền gốc/paid/deadline, không tự hoàn tất Encounter hoặc Appointment.

Cấu hình chạy tự động:

```properties
suncare.clinical.expiry-enabled=${SUNCARE_CLS_EXPIRY_ENABLED:false}
# Tùy chọn, mặc định đều 60000 ms:
suncare.clinical.expiry-initial-delay-ms=60000
suncare.clinical.expiry-delay-ms=60000
```

Mặc định tắt để source reload không tự chạy trên main. Khi vận hành chủ động bật biến môi trường `SUNCARE_CLS_EXPIRY_ENABLED=true` cho tiến trình API đúng database rồi khởi động lại; Flyway vẫn phải false. Không cần profile migrationmain. Mỗi lượt tối đa100 và chạy lại sau60 giây; các dòng lỗi còn nguyên để kiểm tra và retry, không xóa lịch sử hoặc tạo trạng thái mới. Chưa bật job trên database chính trong phiên triển khai; kiểm thử SQL thật và giới hạn ghi ở PROGRESS.md.

## P29.c — Giao diện bác sĩ hủy CLS

Danh sách CLS trong màn khám hiện có hiển thị **Hủy chỉ định** khi Encounter cho phép ghi và Order PENDING_PAYMENT/READY/QUEUED; Order CANCELLED có **Thông tin hủy** chỉ đọc. Không mở hủy cho ACCEPTED/IN_PROGRESS/COMPLETED. Không thay đổi API hoặc quyền Backend.

Dialog lấy GET cancellation trước khi cho xác nhận, dùng đúng rowversion mới. Bác sĩ chọn PATIENT_REQUEST/CLINICAL_DECISION, ghi note bắt buộc/max1000 và xác nhận đúng chỉ định. Không có lựa chọn EXPIRED thủ công. Khi đang soạn chỉ định mới hoặc review, cần xử lý nội dung đang soạn trước khi hủy. Dialog native theo motion/reduced-motion hiện có, giữ focus/keyboard và khóa khung khám/tab/footer/quay lại trong lúc đang kiểm tra/xử lý.

POST thành công chỉ báo đã hủy khi đọc được đúng Order CANCELLED. Mọi lỗi ghi đều thử đọc lại dữ liệu;409 làm mới phiên bản/trạng thái và bỏ tick xác nhận,403/404 hoặc Encounter không còn cho phép ghi thì chặn ghi mới. Nếu mất phản hồi/5xx chưa xác minh, giữ nguyên key/body/note/lý do, khóa ô nhập/đóng/Escape và cho kiểm tra trạng thái hoặc retry nguyên yêu cầu. Quyền thay đổi ở lần retry không tự xóa command còn chưa rõ kết quả. GET thấy CANCELLED thì hiển thị lý do/note/request thực tế trên máy chủ, kể cả hủy bởi nguồn khác; không khẳng định đó là thành công của nội dung cũ.

Sau xác minh làm mới danh sách/tổng CLS và viện phí; checklist hoàn tất đọc lại khi mở. Khi mở lại hoặc reload, thông tin hủy đọc từ API, không lưu dữ liệu y khoa hoặc command vào localStorage. Hiển thị số tiền/trạng thái từng RefundRequest; REQUESTED là yêu cầu hoàn, không phải đã chi tiền. Không có nút chi hoàn hoặc sửa chỉ định đã hủy. Bằng chứng browser, ảnh và giới hạn được ghi trong PROGRESS.md.

## P30.b — API thu ngân ghi nhận hoàn CASH

Phạm vi: nguồn hóa đơn trực tiếp ONSITE hiện có ở P21/P29. Chưa mở ghi nhận nguồn HOLD/ONLINE của P31–P35, chuyển khoản, upload hoặc tự hoàn MoMo. Các endpoint yêu cầu tài khoản/Staff hoạt động, role CASHIER và quyền REFUND_PROCESS hiện hành; SYSTEM_ADMIN có permission này nhưng không có CASHIER vẫn bị403 tại service. Kiểm lại trước replay, không chỉ ẩn nút UI.

| Method | URL / body | Kết quả |
|---|---|---|
| GET | `/api/cashier/refund-requests?search=&status=ALL&page=1&pageSize=10` | items summary, page/pageSize/totalElements/totalPages. Status ALL/REQUESTED/PROCESSING/COMPLETED, search tối đa100, page>=1, pageSize1–50. Tìm mã yêu cầu/hóa đơn/bệnh nhân hoặc tên. |
| GET | `/api/cashier/refund-requests/{id}` | `{request,refunds,replayed:false}`; thông tin định danh tài chính và lịch sử chi, không nội dung bệnh án. |
| POST | `/api/cashier/refund-requests/{id}/start`, `{version}` | REQUESTED→PROCESSING, không chi/duyệt. Trả detail và version mới; retry đúng key trả replayed=true. PROCESSING hiện có không tạo thêm audit bắt đầu. |
| POST | `/api/cashier/refund-requests/{id}/refunds` | Ghi khoản CASH đã giao thực tế, trả `{refund,detail,replayed}`. Bắt buộc PROCESSING, version và Idempotency-Key. |

Hai POST bắt buộc `Idempotency-Key`1–100 ký tự chữ/số/gạch ngang/gạch dưới, dùng key mới cho mỗi khoản chi mới và giữ nguyên key/body khi retry. Version Base64 của rowversion8 bytes lấy từ GET/start hoặc response ghi trước. Body ghi ví dụ, các ID/version/mã/số tiền chỉ minh họa:

```json
{
  "version": "AAAAAAAAAAA=",
  "amount": 50000,
  "method": "CASH",
  "externalReference": "PHIEU-HOAN-001-DA-KY-NHAN",
  "paidConfirmed": true
}
```

amount là số nguyên VND dương decimal(19,0), không dùng double; externalReference là mã biên nhận có ký nhận, trim1–150 ký tự; paidConfirmed phải true. Không gửi evidenceFileId hoặc field ngoài DTO, kể cả null. Backend từ chối MANUAL_TRANSFER/thiếu xác nhận/reference, không tạo Refund khi validation thất bại. API là ghi nhận thủ công theo xác nhận thu ngân, không tự kiểm chứng giao tiền vật lý.

Các trường chính của response ghi200 (trích, request thực tế còn có mã nguồn/định danh tài chính, history trong detail):

```json
{
  "refund": {
    "id": 123,
    "code": "RF...",
    "requestId": 45,
    "amount": 50000,
    "method": "CASH",
    "externalReference": "PHIEU-HOAN-001-DA-KY-NHAN",
    "refundedAt": "2026-11-30T05:00:00.000Z",
    "processedBy": 67,
    "processedByName": "Thu ngân demo"
  },
  "detail": {
    "request": {"id":45,"status":"PROCESSING","version":"AAAAAAAAAAE=","amount":150000,"refundedAmount":50000,"remainingAmount":100000},
    "replayed": false
  },
  "replayed": false
}
```

Summary đầy đủ gồm id/code/status/version/reason/amount/refundedAmount/remainingAmount, paymentId/paymentCode/paymentAmount, invoiceId/invoiceCode, patientCode/patientName, allocationId. Refund history chỉ đọc gồm id/code/requestId/amount/method/externalReference/refundedAt/processedBy/processedByName. Tiền serialized từ BigDecimal; frontend P30.c phải giữ số nguyên nguồn JSON thành chuỗi/BigInt, không làm tròn qua Number cho decimal19.

Ghi từng phần giữ PROCESSING, đủ request.amount mới COMPLETED; không sửa Refund cũ. Khóa Appointment→Encounter→Orders→Invoice→Payment→allocations→requests/refunds nguồn để tương thích thu/hủy. Kiểm tổng request reservation/Refund theo Payment và allocation, dòng LINE_CANCELLED phải đúng nguồn và đã CANCELLED; yêu cầu không allocation chỉ dùng phần Payment chưa phân bổ. Dữ liệu bất nhất dừng409 để đối soát, không tự sửa amount/trạng thái nguồn. Không đổi InvoiceLine/snapshot/Order/Encounter/Appointment, kể cả Encounter đã COMPLETED.

Lỗi400: input/JSON/key/version sai, kênh/file chưa mở.401: chưa đăng nhập/khóa tài khoản.403 REFUND_ACCESS_DENIED: không đủ CASHIER + quyền hoặc Staff inactive (filter có thể trả ACCESS_DENIED trước service).404 REFUND_REQUEST_NOT_FOUND. Các409: REFUND_VERSION_CONFLICT, REFUND_NOT_PROCESSING, REFUND_REQUEST_COMPLETED, REFUND_EXCEEDS_REMAINING, REFUND_EXCEEDS_PAYMENT, REFUND_SOURCE_INVALID/UNSUPPORTED, IDEMPOTENCY_CONFLICT. Mã biên nhận đã dùng trong cùng request trả REFUND_REFERENCE_USED, yêu cầu kiểm tra khoản đã ghi; không áp unique mã toàn cơ sở/Payment. Command lock bận có thể503 INVOICE_BUSY.

Refund + request status/version + audit + CommandReceipt cùng transaction; lỗi rollback toàn bộ. Cùng key/actor/body trả đúng Refund đã ghi, dù request về sau đã chi thêm/COMPLETED; detail kèm trạng thái hiện tại. Khác actor/body409. Khi mất phản hồi, GET lịch sử để đối chiếu hoặc retry nguyên key/body; không giao tiền lần nữa. UI P30.c ở menu Hoàn tiền cho CASHIER + REFUND_PROCESS, lưu command đang cần xác minh trong sessionStorage theo tài khoản và khôi phục sau reload. Form chỉ CASH, số tiền từng phần, mã biên nhận và xác nhận đã chi; COMPLETED chỉ xem lịch sử. Kết quả kiểm SQL Server/rollback/cạnh tranh/browser và giới hạn ghi tại PROGRESS.md.
