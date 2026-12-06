# P14.a — Hợp đồng nghiệp vụ phân lịch nhân viên

> **Quyết định hiện hành 2026-12-05 — thay thế G1/G3 về giới hạn phòng:** Chủ dự án xác nhận CONSULTATION và LAB đều không giới hạn số nhân viên đồng thời; cho phép nhiều bác sĩ cùng phòng, cùng ca. Không yêu cầu cấu hình X, không kiểm đầy phòng hoặc giảm X khi phân lịch/công bố/điều chỉnh. Các mô tả X/CONSULTATION chỉ một bác sĩ bên dưới là chính sách cũ, không còn áp dụng. Vẫn chặn một nhân viên có phân công giao giờ; giữ quyền/nhiệm kỳ/phân khoa/chuyên khoa/phòng/ca/giá, G2, phụ thuộc, audit/version/idempotency và sức chứa bệnh nhân riêng theo từng assignment. Chung phòng không chia sẻ quyền bệnh án/CLS. Cột Room.max_concurrent_staff và CHECK V29 giữ nguyên như dữ liệu lịch sử, không dùng cho nghiệp vụ mới; API maxConcurrentStaff giữ tương thích nhưng không ghi cấu hình, phòng mới để NULL. Không sửa migration cũ hoặc tự thay dữ liệu phòng.


**P14.f/g, 2026-12-05 — DONE trên DB thử:** mở ADD/EDIT/REMOVE/BATCH trên PUBLISHED, bắt buộc lý do; giữ hợp đồng ADD/EDIT/REMOVE trả mảng ACTIVE, BATCH trả schedule/assignments/mapping, version qua ETag. EDIT tạo successor liên kết `replacesAssignmentId`, predecessor CANCELLED giữ nguyên dữ liệu; REMOVE không tạo successor. Không sửa khoa/khoảng đợt PUBLISHED, không chuyển bệnh nhân/queue. GET `/{id}/constraints` trả canEditPeriod/canEditAssignments/dependencies trong phạm vi trưởng khoa; chỉ mang tính hướng dẫn UI, mọi lệnh ghi kiểm lại dưới khóa. GET assignments hỗ trợ includeCancelled như trước. Nghiệm thu98/98 và giới hạn triển khai tại PROGRESS.

Booking và LAB accept/start/result/image writers dùng khóa transaction chung `suncare:work-schedule-mutation` trước khóa tài nguyên, giữ đến commit/rollback. Phương án tuần tự hóa ngắn phù hợp một cơ sở, đổi lấy thông lượng ghi thấp hơn; không giữ transaction qua mạng/upload. ONSITE chặn mọi Appointment FK, kể cả lịch sử; LAB chặn chứng cứ checked-in/accepted/started trong khoảng phân công, trách nhiệm queue đang hoạt động và dữ liệu không xác định được staff thì chặn bảo thủ. Không sửa/xóa chứng cứ để cho phép đổi lịch. Thời gian chỉ cảnh báo/xác nhận G2; kiểm lại giá, vai trò, phân khoa, phòng/ca, X và xung đột đối với phân công mới, không buộc sửa các dòng lịch sử không bị tác động.

Các ghi chú c.2/e dưới đây là mốc lịch sử trước khi mở f/g; kết quả nghiệm thu hiện hành theo PROGRESS.

**Hiện trạng P14.e, 2026-12-05:** workspace React/API thật đã triển khai và kiểm chứng theo PROGRESS: phòng mặc định/nhân viên chung dữ liệu, CRUD nháp/batch/công bố/G2/version/key, Room X và browser CONSULTATION/LAB. Điều chỉnh PUBLISHED chưa mở, thuộc gói f/g. Phân trang SQL dùng GET `/api/head/schedules?departmentId=&periodFrom=&periodTo=&status=&page=0&size=20` → items/totalElements/page/size, size1–50; GET không query giữ array tương thích, `/page` alias nhận from/to. Availability `/{id}/availability?from=&to=` trả khoảng bận ACTIVE của đợt hiện tại + PUBLISHED (tối đa62 ngày), che ID/phòng/đợt khoa khác; UI tính đỉnh hiển thị cho ô tuần từ các khoảng và X, backend vẫn kiểm sức chứa dưới khóa khi ghi. Preview POST `/{id}/validate` nhận If-Match, trả valid/version/warnings hoặc lỗi nghiệp vụ, không thay dữ liệu/receipt/audit/version. Preview hiện kiểm công bố tập phân công đang lưu, không giả lập batch chưa gửi. Các filter assignment/capabilities mở rộng và thông tin phụ thuộc cho điều chỉnh vẫn theo gói f/g; trạng thái bảng đích bên dưới phải đọc cùng ghi chú triển khai này.

**Bổ sung triển khai P14.d, 2026-12-05:** Catalog writer ca, khoa/chuyên khoa/liên kết, phân khoa/nhiệm kỳ và dịch vụ/phòng phục vụ/giá lấy application lock transaction chung với publish trước khóa hàng. `PublishedScheduleCatalogGuard` đối chiếu vi phạm trước/sau tại cùng mốc UTC, chỉ xét ACTIVE/PUBLISHED chưa kết thúc (kể cả ca đang diễn ra). Vi phạm mới rollback cả danh mục/version/audit, trả `CATALOG_BREAKS_PUBLISHED_SCHEDULE` kèm IDs, khoảng giờ, nguyên nhân và cách khắc phục; không đưa bệnh án vào lỗi. Metadata, giá/dịch vụ thay thế còn đủ điều kiện và lịch đã kết thúc không bị chặn. Khuyết dữ liệu cũ không bị tự sửa hoặc dùng để che thêm một loại vi phạm mới. Room X/ngừng phòng tiếp tục dùng guard P14.c.2. Không chặn kết thúc nhiệm kỳ chỉ vì từng công bố lịch; không thay actor công bố cũ hoặc trì hoãn thu hồi quyền/khóa tài khoản. Kết quả SQL IT và giới hạn ghi tại PROGRESS.

**Hiện trạng P14.c.2, 2026-12-05:** Backend CRUD nháp/phân công, batch đổi chỗ nguyên tử, bỏ logic CANCELLED, cấu hình Room X và consumer vận hành lọc ACTIVE đã triển khai/kiểm trên DB thử V29. Chưa mở điều chỉnh PUBLISHED/replacement (P14.f). Bảng API ở mục6 là toàn bộ đích: phân trang/lọc server, availability và validate preview dành workspace chưa mở trong c.2, tiếp tục lát UI/read API tương ứng; GET danh sách hiện giữ array để không phá caller đọc cũ. Không coi cả P14 DONE.

Hợp đồng ghi đang chạy: Idempotency-Key bắt buộc trên lệnh lịch; If-Match là version đợt8 byte base64 trong dấu ngoặc kép (trừ tạo đợt). GET /{id} trả ETag/version; mọi mutation trả ETag version sau lệnh và Idempotency-Replayed. CREATE/UPDATE/CANCEL/PUBLISH trả đợt; ADD/EDIT/REMOVE giữ array phân công ACTIVE và version ở ETag; BATCH trả schedule/assignments/mapping clientRef→assignmentIds. PUT assignment nhận `{assignment: <payload một ô>, reason, confirmNonFuture}`. DELETE đợt dùng cancelReason query; DELETE assignment dùng reason query; G2 dùng confirmNonFuture theo mục5. GET assignments mặc định ACTIVE, includeCancelled=true trả thêm status/replacesAssignmentId/cancelReason. Options nhận periodStart/End và trả departmentPeriods UTC/X, hỗ trợ staff có phân khoa tương lai.

Room API cũ thêm maxConcurrentStaff; giữ rowversion của Room và transaction/audit cấu hình, không dùng ETag đợt thay version phòng. Phòng mới phải nhập X, phòng cũ chưa cấu hình được sửa metadata mà giữ NULL; không xóa X đã cấu hình. Giảm/cấu hình X kiểm đỉnh phần tương lai PUBLISHED (kể cả phần còn lại của ca đang diễn ra); ngừng phòng có ca công bố chưa kết thúc bị chặn. Chưa cập nhật Frontend gửi headers/X, chưa browser/UI acceptance. Lịch sử Appointment/EMR vẫn giữ JOIN assignment cũ, không áp bộ lọc ACTIVE vào hồ sơ lịch sử.

Ngày: 2026-12-05. P14.b: G1–G3 đã chốt theo quyết định mới của chủ dự án, thay các giới hạn thời gian của P14.a. Các mục bên dưới là thiết kế đích, không đồng nghĩa toàn bộ đã triển khai; hiện trạng c.1/c.2 và giới hạn được ghi ở đầu tài liệu. PROGRESS.md vẫn là sổ tiến độ duy nhất. Không có chế độ TEST riêng.

## 1. Quyết định và giới hạn

- DRAFT được thêm/sửa/bỏ đợt và phân công. “Xóa đợt” trên UI là bỏ nháp sang CANCELLED, không DELETE lịch sử. Phân công bị bỏ giữ bản ghi CANCELLED và audit; bản đã sử dụng không bị xóa/ghi đè.
- PUBLISHED được điều chỉnh phân công quá khứ/hiện tại/tương lai nếu chưa có bất kỳ dữ liệu nghiệp vụ phụ thuộc; mỗi thay đổi có lý do và audit trước/sau. Thời gian không tự khóa thao tác; ca đã bắt đầu/kết thúc phải cảnh báo và xác nhận. Không đưa PUBLISHED về DRAFT, không hủy cả đợt đã công bố.
- Không sửa khoa/khoảng đợt PUBLISHED. Điều chỉnh chỉ trong khoảng đợt đã được duyệt; ngoài khoảng phải tạo đợt mới. Không mở API chuyển bệnh nhân, đổi bác sĩ Encounter hoặc bàn giao queue CLS trong phạm vi này. “Quá khứ” không bỏ yêu cầu staff/role/danh mục hiện còn hợp lệ và phân khoa/nhiệm kỳ phủ ngày lịch; không tự hồi sinh tài khoản hoặc giá đã ngừng.
- Kết thúc là nhãn tính theo thời gian, không thêm trạng thái FINISHED/job. Nhãn đợt “đã kết thúc” khi thời gian VN đã qua period_end; giờ trực và nhãn từng phân công lấy starts_at/ends_at. Phân biệt “không còn ca sắp tới” với “đã hết đợt”. Không có command kết thúc sớm làm mất hiệu lực lịch đã dùng.
- Thứ Bảy/Chủ nhật đều hợp lệ. DRAFT CRUD và công bố được thực hiện cho ngày quá khứ/hiện tại/tương lai, kể cả ca đã bắt đầu hoặc kết thúc, có cảnh báo/xác nhận theo mục5. Ca bắt đầu/kết thúc cùng ngày, chỉ MORNING/AFTERNOON cấu hình. Quyền, nhiệm kỳ/phân khoa, ca/phòng, giá và xung đột vẫn bắt buộc; không lùi đồng hồ hoặc tự giả dữ liệu nghiệp vụ.
- Mỗi phòng có X nhân viên đồng thời, cấu hình riêng; không tự gán X phòng cũ. X không phải số bệnh nhân/phân công ONSITE và không phải số chỉ định một lab staff đang phụ trách.

## 2. X > 1: khả năng và điều kiện chốt

| Loại phòng | Căn cứ hiện tại | Ảnh hưởng và kết luận |
|---|---|---|
| LAB | WorkScheduleService bỏ độc quyền phòng LAB; LabWorkspaceRepository.onDuty kiểm theo staff/phòng/giờ; queue có accepted_by, một queue active/order | Có nền hỗ trợ nhiều người; thay “không giới hạn” bằng X. X không chia sẻ quyền thao tác chỉ định đã nhận, không giới hạn số order/người. Không tự bàn giao khi ca hết. Cần chủ dự án cung cấp X theo phòng trước kích hoạt kiểm mới. |
| CONSULTATION | BookingRepository.findAvailableCandidates khóa/chọn từng assignment, đếm Appointment theo onsite_assignment_id; EncounterRepository.lockAppointment lọc doctor_id | G1 đã chốt tối đa một bác sĩ đồng thời. Trường X của CONSULTATION chỉ nhận1 khi người có quyền chủ động cấu hình, không tự backfill phòng cũ. Không mở nhiều bác sĩ/phòng hoặc đổi quyền bệnh án. |

CONSULTATION X>1 không thuộc hợp đồng triển khai này; không thêm buồng/workstation/queue gọi khám hoặc chia sẻ quyền bệnh án. Giữ mỗi lượt một bác sĩ/một assignment và kiểm riêng tư hiện hành. LAB nhiều người vẫn chỉ được thao tác order theo accepted_by/quyền hiện hữu; X không chuyển quyền hoặc tự bàn giao công việc.

G3: cấu hình X qua quản lý phòng, không tự viết X=1 cho CONSULTATION hiện hữu hoặc đoán X cho LAB. Tăng X không tăng capacity bệnh nhân. Khi cấu hình lần đầu hoặc giảm X, kiểm các khoảng PUBLISHED ACTIVE còn phần thời gian trong tương lai (ends_at > now, gồm phần còn lại của ca đang diễn ra); chặn nếu đỉnh vượt X, nêu khoảng/phân công vướng. Không dùng lịch đã kết thúc để chặn giảm X, không tự hủy/sửa lịch cũ. Phòng chưa cấu hình giữ lịch công bố cũ, nhưng publish/điều chỉnh mới dùng phòng đó yêu cầu cấu hình X trước. Chỉ dữ liệu X từng phòng cần cung cấp lúc cấu hình; không còn gate quyết định nghiệp vụ.

## 3. Trạng thái, dữ liệu và lịch sử đích

| Đối tượng | Hợp đồng |
|---|---|
| WorkSchedule | DRAFT → PUBLISHED hoặc DRAFT → CANCELLED; CANCELLED bất biến, chỉ đọc. departmentId, periodStart/End, version; giữ publishedBy/At, thêm cancelledBy/At/Reason khi bỏ nháp. Không tái dùng ID. |
| WorkAssignment | ACTIVE/CANCELLED độc lập với status đợt; chỉ ACTIVE thuộc PUBLISHED cấp quyền trực/đặt khám/chiếm chỗ chính thức. DRAFT sửa cùng ID có audit; PUBLISHED thay đổi tạo bản mới, bản cũ CANCELLED, replacesAssignmentId liên kết một-một; bỏ phân công chỉ hủy bản cũ. |
| Room | maxConcurrentStaff: int dương, CONSULTATION chỉ1, không default tự đặt. NULL chuyển tiếp = chưa cấu hình, không vô hạn/0. Người quản lý có thể sửa tên/metadata phòng cũ mà chưa nhập X; tạo phòng mới yêu cầu X. Publish/điều chỉnh mới dùng phòng chưa cấu hình phải yêu cầu cấu hình trước; không tự tắt lịch PUBLISHED cũ. Cấu hình/giảm X chỉ kiểm đỉnh phần tương lai PUBLISHED theo G3. |
| Capacity và giờ | API giữ capacity hiện có cho bệnh nhân ONSITE; UI ghi “Số bệnh nhân/ca”. LAB capacity/specialty NULL. starts_at/ends_at UTC đã chốt là nguồn giờ hiển thị/kiểm trực; không lấy giờ ca hiện hành đè lịch sử. |
| Version và audit | Rowversion nhị phân/base64; tăng version đợt sau mọi mutation assignment. Audit append-only ghi actor/thời điểm/lý do/giá trị trước-sau, command ID và replacement ID; không dữ liệu bệnh án/secret. Metadata bổ sung phải được thiết kế trong migration tiến riêng. |

Đổi khoảng nháp chỉ khi vẫn chứa mọi assignment ACTIVE và trong nhiệm kỳ; đổi khoa chỉ khi chưa từng có phân công (kể cả bản đã bỏ), tránh sai nghĩa lịch sử. Khoảng đợt giao nhau không tự là lỗi: kiểm phân công, không cấm đợt chồng ngày. DRAFT trùng nội dung nhưng key khác là tạo mới có chủ đích; UI cảnh báo, không đặt unique khoa/khoảng ngày.

## 4. Phụ thuộc và quyền

- Mọi lệnh quản lý: account ACTIVE, Staff hoạt động, DOCTOR + DEPARTMENT_HEAD, permission SCHEDULE_PUBLISH_DEPARTMENT và nhiệm kỳ hiện tại đúng khoa, phủ trọn đợt. Admin quản trị danh mục/phân khoa nhưng không tự công bố. Xem lịch cá nhân không cấp quyền quản lý.
- Giữ yêu cầu nhiệm kỳ phủ trọn ngày đợt, không đổi thành phủ riêng ca; frontend phải tính biên giống backend, kể cả nhiệm kỳ kết thúc giữa ngày. Nhân viên được phân khoa phải phủ trọn ngày theo chính sách hiện có. Đây là quy tắc được giữ, không mở thêm quyết định nới theo giờ trong P14.a.
- Người kế nhiệm xem/quản lý trong khoa hiện đang phụ trách, giữ actor công bố cũ. Hết nhiệm kỳ không quản lý lịch sử khoa qua API trưởng khoa. CANCELLED chỉ đọc trong cùng scope. Sai scope không tiết lộ danh sách nhân viên/bệnh nhân khoa khác.
- ONSITE: bất kỳ Appointment tham chiếu assignment, kể cả lịch sử CANCELLED/COMPLETED/NO_SHOW, đều chặn điều chỉnh; Encounter/Invoice/Payment đi theo Appointment nên không có ngoại lệ “chưa trả tiền”. Không sửa FK/snapshot để né chặn.
- LAB: queue hiện chưa có assignment FK; không thể tuyên bố “không phụ thuộc” từ việc không thấy FK. Chặn nếu có queue lịch sử/current accepted_by/checked_in_by tương ứng staff (qua Account khi cần), cùng phòng, có thời điểm tiếp nhận/bắt đầu trong khoảng ca; chặn cả công việc active còn mang trách nhiệm của staff/phòng. Không tự quy queue theo ngày tạo Order. Nếu chứng cứ không đủ để xác định duy nhất ca thì trả phụ thuộc không xác định và chặn, không đoán; tiêu chí SQL phải kiểm bằng fixture riêng.
- Sửa/ngừng phòng, ca, phân khoa/chuyên khoa, RoomService hoặc kết thúc giá phải kiểm tác động. Thay đổi cấu hình làm lịch tương lai không còn dùng được bị chặn kèm danh sách cần điều chỉnh trước; khóa account/thu hồi quyền bảo mật vẫn có hiệu lực ngay, chỉ cảnh báo tác động và không tự chuyển bệnh nhân. Lịch sử đã phát hành không bị sửa.

## 5. Validation, xung đột và transaction

1. Khoa hoạt động đúng loại; staff/account/role hoạt động; phân khoa theo ngày; ONSITE chuyên khoa hoạt động, liên kết khoa và bác sĩ; LAB không nhận chuyên khoa/capacity.
2. Phòng hoạt động/cùng khoa/đúng loại; LAB có ít nhất một RoomService CLS hoạt động. Ca hoạt động, end > start, đúng giờ cấu hình; không client tự gửi giờ/status/actor.
3. workDate trong đợt; cho phép quá khứ/hiện tại/tương lai. Lấy đồng hồ SQL sau khóa để tạo warnings ASSIGNMENT_IN_PAST/ASSIGNMENT_IN_PROGRESS/ASSIGNMENT_ENDED, không dùng các mốc này làm lỗi cấm. Tạo/sửa/bỏ nháp có khoảng ngày quá khứ hoặc tác động ca starts_at<=now, publish ca đó và điều chỉnh PUBLISHED ca cũ/mới đã bắt đầu đều phải cảnh báo/xác nhận. Đúng starts_at là đang diễn ra; đúng ends_at là đã kết thúc. Nhãn “đã kết thúc” không biến đợt/assignment thành chỉ đọc. Vẫn kiểm lại phụ thuộc, quyền, hiệu lực khoa/nhiệm kỳ/phân khoa, giá, tài nguyên và xung đột tại thời điểm ghi.
4. Một staff không giao khoảng giữa mọi khoa/phòng/mode: a.start < b.end AND b.start < a.end. Tính sau khi bỏ bản cũ trong cùng transaction để không tự xung đột khi thay thế. DRAFT kiểm nội bộ + PUBLISHED; nháp khác chỉ cảnh báo, không giữ chỗ.
5. Phòng kiểm đỉnh số staff đồng thời trên toàn tập sau thay đổi bằng mốc bắt đầu/kết thúc; cùng mốc xử lý kết thúc trước bắt đầu. Không dùng tổng số assignment có giao với khoảng mới; không đếm CANCELLED. Staff trùng cùng thời điểm đã bị chặn riêng. Kiểm cả xung đột giữa các phần tử batch.
6. ONSITE capacity nguyên dương, giá EXAMINATION đúng bác sĩ/chuyên khoa/ONSITE phủ toàn ca. Không tăng capacity dựa X, không mặc định cộng giá các bác sĩ. Nhiều giá hợp lệ phải theo cơ chế chọn giá hiện hành, không chọn tùy tiện từ UI; kiểm hồi quy sự nhất quán search/booking/publish.
7. Batch tối đa124 ô/operations, ID/ô không trùng, không thao tác hai lần một assignment, cùng một đợt; sửa/bỏ/thay cùng transaction. Lỗi một phần tử hoặc audit/receipt lỗi rollback toàn bộ. Phiên bản và chứng cứ phụ thuộc được kiểm lại tại commit, không dựa preview.

Giữ application lock chung cho mutation lịch, rồi Schedule → tài nguyên Staff/Room theo ID tăng dần → Assignment theo thứ tự thống nhất. Trước triển khai phải đối chiếu thứ tự với booking (đang khóa Assignment rồi JOIN Schedule), LAB và cập nhật danh mục để tránh deadlock. Cùng hàng Schedule/tài nguyên phải được các writer liên quan khóa tương thích; application lock riêng phân lịch không tự bảo vệ booking/LAB/catalog. Publish kiểm lại mọi assignment; kiểm phụ thuộc và ghi thay thế không có khe hở cho booking chen vào. Không giữ transaction khi in/gọi provider hoặc chờ người dùng.

Idempotency-Key bắt buộc cho mọi mutation mới: create/add/update/remove/publish/cancel/change-batch. Receipt scope action + key + actor + resource + hash nội dung; cùng key/nội dung trả lại kết quả lệnh đã commit, khác nội dung409. Kiểm quyền hiện tại trước replay; replay hợp lệ trước kiểm version/trạng thái hiện tại, không ghi lại audit. Receipt/response chứa version sau lệnh, không giả đó là version mới nhất; UI tải lại khi cần. Không tạo receipt thành công cho transaction rollback. Thời hạn lưu receipt phải chốt với cơ chế CommandReceipt hiện hữu, không tự purge trong lát này.

Cảnh báo/xác nhận dùng đúng một cờ confirmNonFuture, không mode TEST/token xác nhận/bypass quyền. Preview trả warnings cùng các ô và mốc giờ liên quan; UI trình bày và cho xác nhận. Lệnh ghi nếu cần cảnh báo mà chưa xác nhận trả409 SCHEDULE_CONFIRMATION_REQUIRED kèm warnings, không ghi dữ liệu/audit thành công/receipt; gửi lại với confirmNonFuture=true và key cho payload mới. POST/PUT/batch dùng body; DELETE dùng query cùng reason. Audit ghi xác nhận và danh sách thời gian bị tác động. Nếu giờ vừa vượt starts_at giữa preview và commit thì server yêu cầu xác nhận lại bằng cùng cơ chế; xác nhận không bỏ qua validation khác. Replay lệnh đã commit không cần xác nhận mới vì thời gian trôi qua.

## 6. Hợp đồng API đích (hiện trạng triển khai ghi ở đầu tài liệu)

Giữ base /api/head/schedules. JSON camelCase, UTC ISO8601 Z, ngày YYYY-MM-DD, version base64 của rowversion8 byte. Lệnh trên đợt gửi If-Match chứa version đợt có quote và Idempotency-Key; tạo đợt không có If-Match. Body/headers và status này là hợp đồng mới cần nâng caller đồng bộ; không tuyên bố tương thích ghi với client cũ.

| Method/path | Đầu vào và đầu ra |
|---|---|
| GET / | departmentId, periodFrom/To, status, page≥0, size1..50; items/totalElements/page/size. Không tải tất cả để phân trang client. |
| GET /{id} | Đợt, version, trạng thái/nhãn thời gian, capabilities theo quyền/thời gian/phụ thuộc. |
| GET /options | departmentId + periodStart/End; nhân viên theo hiệu lực khoảng chọn (kèm các ngày không đủ), phòng/X, ca/chuyên khoa; không chỉ lọc phân khoa hiện tại. |
| GET /{id}/assignments | Lọc thời gian/staff/room, trả ACTIVE; includeCancelled cho lịch sử theo quyền. Không trả bệnh án. |
| GET /{id}/availability | Khoảng ngày/ca/phòng/staff; trả peak/X, khoảng bận và nháp xung đột được phép xem; preview không giữ chỗ. |
| POST / | departmentId, periodStart/End →201 đợt DRAFT/version. |
| PUT /{id} | periodStart/End, departmentId theo điều kiện nháp →200/version. |
| DELETE /{id} | Chỉ DRAFT, lý do bắt buộc qua cancelReason query (không bệnh án) →200 CANCELLED/version; không hard delete. |
| POST /{id}/assignments | Giữ payload workSlots/staff/room/specialty/capacity/mode; chỉ DRAFT →201 kết quả batch + version. |
| PUT /{id}/assignments/{assignmentId} | Bản thay đầy đủ một ô và reason; DRAFT sửa, PUBLISHED tạo replacement có điều kiện →200/version và mapping ID cũ/mới. |
| DELETE /{id}/assignments/{assignmentId} | reason query; hủy logic theo điều kiện →200/version. |
| POST /{id}/assignment-changes | operations ADD/UPDATE/REMOVE, clientRef, assignmentId khi có, assignment mới, reason; batch nháp hoặc điều chỉnh PUBLISHED nguyên tử, mapping và version. |
| POST /{id}/validate | Preview lỗi/cảnh báo theo assignment/clientRef; không thay dữ liệu/không receipt; publish vẫn kiểm lại. |
| POST /{id}/publish | Kiểm đúng version/tập đang xem →200 PUBLISHED/version, replay không thêm audit. |

Quản lý phòng dùng API admin hiện hành: request/response thêm maxConcurrentStaff; backend CATALOG_MANAGE kiểm type/giá trị/version, transaction khóa Room tương thích publish, trả ROOM_CAPACITY_CONFLICT với khoảng/phân công tương lai vướng. Tạo phòng bắt buộc X; sửa phòng cũ chưa cấu hình cho giữ NULL khi chỉ đổi metadata, không cho xóa X đã có về NULL. CONSULTATION nhập khác1 bị INVALID_ROOM_STAFF_CAPACITY; LAB nhận số nguyên dương. UI hiển thị “Chưa cấu hình”, không tự chọn số mặc định thay người dùng.

Capabilities là hướng dẫn UI, không thay validation server; không trả canEdit=false chỉ vì ngày/ca đã qua. Missing If-Match428, version không khớp409 SCHEDULE_CHANGED theo quy ước lỗi hiện hành; thiếu/sai key400, scope/role403 (chi tiết có thể404 để không lộ tài nguyên), validation400, xung đột/phụ thuộc409. Header parsing/chuẩn response phải được ghi rõ trong test API trước mở endpoint. API create/update/delete/publish/batch nhận confirmNonFuture như mục5; validate trả warnings, không biến cảnh báo thành lỗi cấm.

## 7. Thông báo và workspace

ApiError giữ code/message/fieldErrors, bổ sung details với operationIndex/clientRef, assignmentId, workDate, interval, resourceCode, conflicts[], suggestedActions[] theo quyền. Không trả SQL/stack trace/token/thông tin bệnh nhân; xung đột khoa khác chỉ “bận ở khoa khác” + giờ được phép xem. Mọi lỗi nghiệp vụ phải có nguyên nhân, giá trị gây lỗi và cách sửa; không chỉ INVALID_ASSIGNMENT/INVALID_ROOM chung chung.

| Mã | Thông tin/hướng xử lý bắt buộc |
|---|---|
| INVALID_PERIOD / DATE_OUTSIDE_SCHEDULE | Khoảng đợt và ngày lỗi; sửa thứ tự ngày hoặc phạm vi nháp. Ngày quá khứ tự nó không là lỗi. |
| SCHEDULE_CONFIRMATION_REQUIRED (warnings ASSIGNMENT_IN_PAST/IN_PROGRESS/ENDED) | Nêu ca/ngày/giờ, trạng thái thời gian, tác động và “Xác nhận vẫn thực hiện”; có thể tiếp tục khi xác nhận và tất cả ràng buộc khác đạt. |
| HEAD_TERM_OUTSIDE_PERIOD / DEPARTMENT_SCOPE | Nhiệm kỳ, biên ngày hợp lệ hoặc khoa không được quản lý; chọn khoa/khoảng khác, liên hệ admin. |
| STAFF_OUTSIDE_DEPARTMENT / INVALID_STAFF_ROLE | Staff, ngày thiếu phân khoa, role thiếu/khóa; chọn người khác hoặc sửa phân quyền/phân khoa đúng quy trình. |
| INVALID_SPECIALTY / INVALID_ROOM / INVALID_SHIFT | Phân loại chính xác sai khoa/loại/ngừng/thiếu RoomService hoặc ca lệch giờ; nêu mã tài nguyên và hành động tương ứng. |
| STAFF_TIME_CONFLICT | NV023 bận ngày/giờ, đợt/phòng được phép xem; chọn ca/người khác. |
| ROOM_STAFF_CAPACITY_EXCEEDED / ROOM_CAPACITY_UNCONFIGURED | Phòng LAB02 đạt3/3, thêm thành4/3 trong khoảng cụ thể, hoặc chưa cấu hình; chọn phòng/ca hoặc nhờ admin cấu hình. Số chỉ là ví dụ thông báo, không dữ liệu cấu hình. |
| EXAMINATION_PRICE_UNAVAILABLE | Bác sĩ/chuyên khoa/ca thiếu giá phủ ca; cấu hình giá hoặc chọn ca khác. |
| ASSIGNMENT_HAS_DEPENDENCIES / ASSIGNMENT_DEPENDENCIES_UNCERTAIN | Loại/số phụ thuộc và thời gian, không tên bệnh nhân; giữ lịch hoặc xử lý theo quyết định điều phối riêng, không chuyển tự động. |
| SCHEDULE_CHANGED / IDEMPOTENCY_CONFLICT / SCHEDULE_BUSY | Bản đã xem khác bản hiện tại, key đã dùng cho nội dung khác, hoặc khóa bận; tải lại đối chiếu/kiểm trạng thái lệnh/thử lại an toàn. |
| SCHEDULE_CANCELLED | Đợt nháp đã bỏ chỉ đọc; tạo đợt khác. Không dùng ASSIGNMENT_ALREADY_STARTED để cấm điều chỉnh phân lịch. |
| SCHEDULE_EMPTY / SCHEDULE_LOCKED / SCHEDULE_NOT_FOUND / ASSIGNMENT_NOT_FOUND | Đợt rỗng, trạng thái không nhận thao tác hoặc tài nguyên không tồn tại/trong scope; thêm phân công, chuyển sang thao tác được phép hoặc tải lại, không tiết lộ tài nguyên khoa khác. |
| INVALID_ASSIGNMENT_MODE / INVALID_LAB_ASSIGNMENT / INVALID_CAPACITY / INVALID_WORK_SLOTS | Mode/khoa không khớp, LAB nhận trường không cho phép, capacity không nguyên dương, ô trùng/vượt124; nêu field/operationIndex/giá trị và giới hạn cần sửa. |
| INVALID_VERSION / IDEMPOTENCY_KEY_REQUIRED / CHANGE_REASON_REQUIRED | Header/version8 byte hoặc key thiếu/sai, lý do trống; giữ form, tải version hợp lệ hoặc bổ sung key/lý do trước gửi lại. Lỗi parse không được biến thành500. |

Workspace lấy phòng × ngày/ca làm trung tâm; lọc khoa/đợt/tuần/staff. Ô hiện số staff/X và từng bác sĩ với số bệnh nhân/capacity riêng; không công khai danh sách bệnh nhân cho người chỉ quản lý lịch. Panel thêm/sửa batch, giữ dữ liệu sau lỗi, cho xem người/phòng bận kèm lý do thay vì ẩn. Publish preview gắn lỗi về đúng ô; bỏ đợt/điều chỉnh công bố có xác nhận số lượng/tác động và lý do. Thành công có số bản ghi/đợt/version; mất mạng sau commit cho tra lại/retry cùng key. Mobile có list ngày/checkbox, keyboard thao tác được, drag/Ctrl không bắt buộc.

## 8. Nghiệm thu và roadmap

Đây là tiêu chí, chưa có ca nào được ghi PASS trong P14.a.

- AT08 mở rộng: nhân viên giao giờ, phòng X-1/X/X+1, nhiều khoảng giao một phần/lồng/chạm biên, nhiều khoa/đợt/mode, cùng batch, nháp khác và CANCELLED; không đếm số khoảng giao đơn thuần.
- CRUD: nháp thêm/sửa/bỏ/thay batch, bỏ đợt giữ lịch sử, cho cả quá khứ/hiện tại/tương lai; đổi khoa/khoảng hợp lệ; nháp rỗng không publish; PUBLISHED không về nháp; version tăng khi con đổi. Publish và điều chỉnh PUBLISHED không phụ thuộc đạt sau cảnh báo/xác nhận cho ca đã bắt đầu/kết thúc. Chưa xác nhận không ghi; xác nhận vẫn bị chặn khi sai quyền/nhiệm kỳ/giá/trùng lịch/có phụ thuộc. Kiểm đúng starts_at/ends_at, trôi thời gian giữa preview–commit và replay sau commit.
- Quyền: role/permission/khoa/nhiệm kỳ/phân khoa đúng ngày; giữa ngày, UTC/VN, thứ Bảy/Chủ nhật; trưởng khoa kế nhiệm/hết nhiệm kỳ; admin không tự công bố; lỗi không lộ khoa khác.
- SQL Server thật, hai connection: tranh chỗ cuối phòng, hai publish, publish–catalog, booking–replace, LAB accept–replace và hạ X–publish. Chỉ kết quả hợp lệ commit; audit/receipt lỗi rollback, không deadlock chưa xử lý hoặc mất dữ liệu.
- Idempotency: cùng key cùng nội dung, khác nội dung/actor/resource, mất mạng sau commit, stale version, replay sau đổi status/nhiệm kỳ/thu hồi quyền; không nhân bản audit/assignment.
- Hồi quy AT04–06/08/17/24/27 và các ca phù hợp: booking tự phân/chọn bác sĩ/capacity/giá, bắt đầu đúng bác sĩ, quyền ảnh/EMR, nhận/start/tiếp tục CLS, invoice/CASH/QR/complete không đổi tiền hay snapshot. CONSULTATION cấu hình X khác1 bị từ chối; LAB X>1 được hỗ trợ. Tạo lịch quá khứ không cho bệnh nhân đặt quá khứ hoặc LAB accept/start ngoài giờ trực thực tế; đây là thay đổi phân lịch, không bỏ guard nghiệp vụ sử dụng lịch.
- Web: API thật,320/375/768/1280px, keyboard/mobile, lỗi theo ô, tải/rỗng/lỗi/thành công, giữ input/retry; lint/build; kiểm đồng bộ caller Android nếu hợp đồng dùng chung bị đổi.

| Lát | Ưu tiên | Đầu ra / gate |
|---|---|---|
| P14.a | DONE tài liệu | Hợp đồng ban đầu, giới hạn thời gian/gate được P14.b thay thế. |
| P14.b | DONE tài liệu | G1–G3 đã chốt, cảnh báo/xác nhận theo G2; X thực tế nhập khi quản lý phòng, không chặn chuẩn bị code. |
| P14.c | P1 | DB thử/migration tiến + Backend CRUD nháp/phân công, CANCELLED, audit/version/idempotency và lỗi chi tiết; không triển khai toàn module một lượt, chia c.1 DB/c.2 API khi bắt đầu. |
| P14.c.1 | P1, DONE | Schema V29 đã kiểm trên DB thử theo PROGRESS; không backfill X/đổi lịch sử, không ghi DB chính. |
| P14.c.2 | P1, DONE | Backend CRUD nháp/phân công và Room X, version/idempotency/audit/G2, consumer ACTIVE; bằng chứng tại PROGRESS. UI còn P14.e. |
| P14.d | P1 | Bảo vệ danh mục và race publish–catalog; trạng thái kiểm chứng tại PROGRESS. |
| P14.e | P1, DONE | Workspace/read API/CRUD nháp/batch/công bố/X/version/key/G2/browser theo ghi chú hiện trạng và bằng chứng89/89 tại PROGRESS. |
| P14.f/g | P2, DONE | Điều chỉnh PUBLISHED + UI + race booking/LAB + hồi quy98/98 trên DB thử theo PROGRESS; đối chiếu Android caller không đổi API đặt trực tiếp. Chưa demo thiết bị/triển khai DB chính; không thay toàn P45/P46. |

## 9. G1–G3 đã chốt tại P14.b

- G1: X cấu hình riêng; CONSULTATION chỉ1 bác sĩ đồng thời, LAB nhiều staff theo X. Không tự điền phòng cũ.
- G2: DRAFT CRUD/công bố và điều chỉnh PUBLISHED không phụ thuộc không bị cấm vì quá khứ/đang diễn ra/đã kết thúc; cảnh báo/xác nhận theo mục5, không TEST mode. Nhiệm kỳ/phân khoa theo ngày và quyền hiện tại vẫn bắt buộc; tạo lịch trước nhiệm kỳ hiện tại vẫn có thể bị từ chối vì thiếu phạm vi, không phải vì ngày quá khứ.
- G3: cấu hình X trong quản lý phòng; không tự hủy lịch cũ, không dùng lịch đã kết thúc để chặn giảm X; chặn xung đột phần tương lai đã công bố. X từng phòng là dữ liệu cần nhập trước publish/điều chỉnh sử dụng phòng chưa cấu hình, không phải quyết định còn mở trước viết code.

Nguồn hiện trạng: WorkScheduleService/Repository/Controller; ShiftDefinitionService/Repository; RoomService; StaffAssignmentService; OnsiteAppointmentBookingRepository; EncounterRepository; LabWorkspaceRepository; DepartmentScheduleManagement.jsx; V2/V3/V5/V11/V15/V16. Tài liệu01/03/04/05/06 là nơi tham chiếu hợp đồng đích; code/schema cũ chưa có CANCELLED/X/replacement/API mới, không được suy đã triển khai từ bản này.
