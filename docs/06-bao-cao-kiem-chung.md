# 06 — Hóa đơn, CSV và kiểm chứng

> **Quyết định đặt khám cùng ngày, 2026-12-06:** Bệnh nhân được đặt ca ONSITE hôm nay trước khi chính ca đó kết thúc, kể cả ca đã bắt đầu. Điều kiện thời gian: now UTC < WorkAssignment.ends_at; đúng thời điểm kết thúc trở đi không tìm/đặt được. Ca sáng hết giờ không được đặt dù ca chiều còn mở. Ngày quá khứ vẫn bị chặn; giữ lịch công bố/ACTIVE, quyền, chuyên khoa/phòng/giá/sức chứa/chống trùng. Backend lọc lúc tìm, chọn ứng viên và kiểm lại tại INSERT; replay booking đã commit giữ nguyên kết quả, không tạo booking mới sau hạn. Không đổi giờ ca hoặc dữ liệu lịch đã công bố.


> **Quyết định hiện hành 2026-12-05 — thay thế G1/G3 về giới hạn phòng:** Chủ dự án xác nhận CONSULTATION và LAB đều không giới hạn số nhân viên đồng thời; cho phép nhiều bác sĩ cùng phòng, cùng ca. Không yêu cầu cấu hình X, không kiểm đầy phòng hoặc giảm X khi phân lịch/công bố/điều chỉnh. Các mô tả X/CONSULTATION chỉ một bác sĩ bên dưới là chính sách cũ, không còn áp dụng. Vẫn chặn một nhân viên có phân công giao giờ; giữ quyền/nhiệm kỳ/phân khoa/chuyên khoa/phòng/ca/giá, G2, phụ thuộc, audit/version/idempotency và sức chứa bệnh nhân riêng theo từng assignment. Chung phòng không chia sẻ quyền bệnh án/CLS. Cột Room.max_concurrent_staff và CHECK V29 giữ nguyên như dữ liệu lịch sử, không dùng cho nghiệp vụ mới; API maxConcurrentStaff giữ tương thích nhưng không ghi cấu hình, phòng mới để NULL. Không sửa migration cũ hoặc tự thay dữ liệu phòng.


## P14.a/b — Mở rộng AT08, 2026-12-05 (chưa kiểm thử)

Ma trận chi tiết tại [hợp đồng phân lịch](implementation/STAFF_SCHEDULING_CONTRACT.md) mục8. Bắt buộc kiểm CRUD nháp/bỏ đợt CANCELLED giữ lịch sử; version đợt tăng khi con đổi; batch rollback/audit/receipt; nhân viên giao giờ và đỉnh nhân viên/phòng X-1/X/X+1, lồng/giao một phần/chạm biên; DRAFT không giữ chỗ; CANCELLED không cấp quyền hoặc chiếm chỗ. Kiểm thao tác phân lịch quá khứ/hiện tại/tương lai với cảnh báo/xác nhận, thứ Bảy/Chủ nhật, UTC/VN, nhiệm kỳ giữa ngày/phân khoa tương lai, quyền kế nhiệm/thu hồi và thông báo không lộ khoa khác.

SQL Server thật/hai connection: publish–publish, phòng còn một chỗ, booking–replace, LAB accept–replace, hạ X–publish và catalog–publish; chỉ kết quả hợp lệ commit, không mất dữ liệu/nhân audit. Replay cùng key, khác body/actor/resource, mất mạng sau commit và version cũ đều có ca riêng. PUBLISHED có booking dù chưa thu hoặc queue/lịch sử CLS chặn điều chỉnh, thời gian tự nó không chặn. Kiểm CRUD/công bố/điều chỉnh không phụ thuộc quá khứ/đang diễn ra/đã kết thúc: thiếu xác nhận trả warnings/không ghi, đã xác nhận thành công khi mọi ràng buộc đạt; sai quyền/nhiệm kỳ/giá/xung đột vẫn từ chối. Kiểm đúng starts_at/ends_at, trôi giờ sau preview, audit xác nhận và retry. CONSULTATION X khác1 từ chối, LAB X>1 hợp lệ; không tự điền X/hủy lịch. Giảm X chặn khi vượt đỉnh phần tương lai công bố (gồm phần còn lại ca đang diễn ra); lịch đã kết thúc không tự cấm giảm X. Không TEST mode.

Hồi quy AT04–06/08/17/24/27 và các ca liên quan booking/khám/CLS/quyền hồ sơ/hóa đơn/thu/complete; số tiền và snapshot không đổi do phân lịch. Web API thật đủ tải/rỗng/lỗi/thành công, keyboard và320/375/768/1280, lint/build. Checklist này không thay kết quả AT cũ hoặc tự đánh toàn P14/P45/P46 DONE.

## R01 — phạm vi kiểm chứng mới

AT01–AT49 là đặc tả, không phải kết quả PASS. Các mã không gắn ADJUSTED/OUT_OF_SCOPE giữ yêu cầu nhưng vẫn cần regression theo R08; kết quả lịch sử nằm trong PROGRESS.md. Loại toàn bộ báo cáo vận hành hoàn tiền và remote/video. Bản in hóa đơn có QR MoMo, không chứa bệnh án hoặc secret. Request hết hạn/đã thu không trình bày như QR còn thanh toán được; bản in cũ không thể thu hồi nên phải kiểm đối soát giao dịch muộn theo F03. Quyền chuẩn bị QR khi in cần kiểm backend theo người sở hữu nghiệp vụ hóa đơn, không tự cấp quyền thu tiền cho bác sĩ.

Các AT28–31/34/49 phải nghiệm thu lại theo chính sách hủy CLS mới. F02 đã chốt giữ dòng đã trả; F03 đã chốt không được dùng kỳ vọng cũ có hoàn tiền để triển khai. Báo cáo thu vẫn phân biệt charge, thực thu, phân bổ và dữ liệu thực chi lịch sử, không tự coi tiền thừa là doanh thu.

## Hóa đơn và QR

Bản in/PDF/HTML nội bộ lấy từ nội dung hóa đơn đã chốt, không lấy tên/giá hiện tại của danh mục. Thể hiện: cơ sở, mã hóa đơn, ngày phát hành theo giờ Việt Nam, mã/tên bệnh nhân, bác sĩ/người lập (hoặc SYSTEM), mã lần khám, từng dịch vụ/số lượng/đơn giá/thành tiền, tổng gốc, giá trị dịch vụ đã hủy, đã thu, đã hoàn, số dư cần trả, trạng thái và QR còn hiệu lực.

- Bác sĩ lập/in hóa đơn của Encounter mình phụ trách; bệnh nhân xem bản của mình, thu ngân in để thu tiền mặt.
- Chỉ hóa đơn phí khám trực tiếp/CLS theo Encounter; không hóa đơn BookingHold. QR MoMo nằm trên bản in, không còn luồng checkout đặt khám online.
- QR gắn PaymentRequest cụ thể, amount cố định. Hết hạn hoặc số dư thay đổi thì hiển thị trạng thái và yêu cầu tạo QR mới, không sửa nội dung request cũ.
- Không đưa bệnh án/chẩn đoán vào QR. Không xem ảnh chụp giao dịch hoặc redirect trình duyệt là xác nhận đã thu.
- Hóa đơn bổ sung chỉ có dịch vụ mới; các bản in ghi tham chiếu Encounter chung. Hóa đơn có dòng đã hủy vẫn xem được và có dấu trạng thái, không biến mất.
- Không gọi chứng từ này là hóa đơn thuế/hóa đơn điện tử hợp pháp.

## Định nghĩa CSV

Định dạng UTF-8 BOM để đọc tiếng Việt bằng Excel, dấu phẩy, quote theo CSV chuẩn, ngày ISO 8601 có offset +07:00, số tiền nguyên đồng không dấu phân cách nghìn. Ô văn bản bắt đầu bằng `=`, `+`, `-`, `@` hoặc ký tự điều khiển được escape an toàn khi xuất để tránh công thức bảng tính; dữ liệu nguồn không bị thay đổi. Không xuất password, token, raw callback, liên kết video hoặc nội dung bệnh án vào CSV thống kê mặc định.

Khoảng lọc ngày là [00:00 ngày bắt đầu, 00:00 ngày sau ngày kết thúc) Asia/Saigon chuyển sang UTC. Bộ lọc được kiểm tra quyền phía server; không tin department_id client. Phân trang theo khóa ổn định; export dài dùng snapshot đọc nhất quán, ghi metadata thời điểm chốt và người xuất trong audit. Không dùng NOLOCK cho số liệu tài chính.

| Báo cáo / grain | Cột tối thiểu | Ngày lọc / quyền |
|---|---|---|
| Lượt khám / 1 Appointment | appointment_code, encounter_code, patient_code, doctor_code, department_code, specialty_code, mode, service_date, shift, appointment_status, encounter_status, started_at, completed_at | Ngày lịch khám; Doctor của mình, Head trong khoa, Admin toàn cơ sở |
| Lịch / 1 WorkAssignment | staff_code, department_code, room_code, work_date, mode, shift, starts_at, ends_at, capacity, booked_count | work_date; Head/Admin |
| CLS / 1 ClinicalOrder | order_code, encounter_code, department_thực_hiện, service_code, room, status, ordered_at, fully_paid_at, expires_at, started_at, completed_at, cancel_reason | Chọn rõ ngày chỉ định/trả đủ/thực hiện; Head/Admin |
| CLS hoãn, sắp hết hạn / 1 Order | order_code, patient_code, expires_at, remaining_hours, last_checkin_at, last_queue_status, allocated_amount | As-of time; chỉ started_at NULL, còn hiệu lực; sắp hết hạn ≤24h là mặc định báo cáo; Head/Admin |
| Hóa đơn / 1 Invoice | invoice_code, patient_code, encounter_code nếu có, issued_at, issuer, gross_amount, cancelled_amount, net_charge, allocated_amount, refunded_amount, outstanding | issued_at; Cashier/Admin |
| Thu tiền / 1 Payment | payment_code, invoice_code, method, paid_at, amount, provider_transaction_ref, cashier_code nếu CASH | paid_at; Cashier/Admin |
| Hoàn tiền / 1 Refund — OUT_OF_SCOPE | Không xuất báo cáo vận hành hoàn tiền | Bảo toàn chứng từ thực chi lịch sử để đối chiếu trước migration |
| Chờ hoàn / 1 RefundRequest — OUT_OF_SCOPE | Không xuất báo cáo vận hành hoàn tiền | Bảo toàn chứng từ thực chi lịch sử để đối chiếu trước migration |
| Workload / 1 staff + ngày + mode | staff_code, department_code, work_date, assignment_count, assigned_minutes, appointment_count, completed_encounter_count, performed_order_count | Ngày lịch/ngày hoàn thành đúng cột; Head/Admin |

Khoa trong báo cáo lượt khám là Appointment.department_id; khoa CLS là ClinicalOrder.performing_department_id. Không dùng khoa hiện tại của Staff để phân loại dữ liệu quá khứ. Báo cáo bệnh nhân thống kê đếm DISTINCT patient_id trong phạm vi, không xuất thông tin liên hệ mặc định.

## Đối soát và tránh cộng trùng

- Tổng hợp từng bảng con về grain cha **trước khi JOIN**. Một Encounter có 3 Orders và 2 Invoices vẫn là một lượt khám, không 6.
- Tách tổng gốc hóa đơn, dòng hủy, allocations, payment và refund thành các tập tổng hợp riêng. Thu thực tế tính từ Payment; không dùng Invoice.total_amount làm tiền đã thu.
- Phạm vi đích hóa đơn gắn Encounter; dữ liệu hold cũ phải đối chiếu riêng trong kế hoạch lưu giữ, không cộng hai lần.
- Workload ca là số assignment/giờ phân công; workload khám là số Encounter hoàn tất; workload lab là Order hoàn tất theo staff đã STARTED, không đếm số result versions.
- Không có báo cáo/luồng hoàn tiền mới; nếu có thực chi Refund lịch sử, tổng tài chính không được sai do bỏ nguồn này.
- Báo cáo sắp hết hạn không gồm Order đã IN_PROGRESS; cảnh báo không làm thay đổi hạn hay trạng thái.

## Bộ tình huống kiểm chứng

Đây là đặc tả kiểm thử để thực hiện ở giai đoạn migration/backend; **chưa phải kết quả chạy thử SQL Server**.

| ID | Chuẩn bị / thao tác | Kết quả và bất biến cần kiểm tra |
|---|---|---|
| AT01 | Đăng ký gửi role DOCTOR hoặc staff_id | Server từ chối/không nhận field, chỉ tạo Patient + PATIENT role. |
| AT02 | Gán cả patient_id và staff_id vào Account | CHECK chặn; tài khoản không có hồ sơ cũng bị chặn. |
| AT03 | Staff có role `DOCTOR` và `DEPARTMENT_HEAD`, được phân công trưởng khoa ở một khoa | Dùng được nhóm hành động bác sĩ và trưởng khoa trong đúng phạm vi; không xem khoa khác. |
| AT04 | Hai request giành chỗ cuối ca trực tiếp | Một thành công, một báo hết chỗ; đúng một Appointment+Encounter mới. |
| AT05 | Hai bác sĩ có tỷ lệ 1/2 và 2/4 | Hòa tỷ lệ, chọn mã nhỏ hơn; nhiều request đồng thời không phá capacity. |
| AT06 | Trực tiếp gửi doctor_id hợp lệ, doctor_id sai chuyên khoa/ngày/ca/hết sức chứa, hoặc bỏ doctor_id | Bác sĩ hợp lệ được giữ nếu còn capacity; dữ liệu không khớp bị từ chối; khi bỏ doctor_id server tự phân theo tỷ lệ lượt đặt/sức chứa và hòa theo mã. |
| AT07 | OUT_OF_SCOPE — kịch bản online/hoàn tiền lịch sử | Giữ mã truy vết, không chạy để công bố DONE/PASS trong phạm vi đích; kiểm không còn API/UI/dependency tương ứng khi R08. |
| AT08 | ADJUSTED P14.b — Staff giao giờ; phòng X; CRUD/version/retry/cảnh báo thời gian và điều chỉnh PUBLISHED không phụ thuộc | Theo ma trận P14.a/b ở đầu tài liệu; SQL Server thật/hai connection cho race, liền kề hợp lệ, CONSULTATION tối đa1/LAB theo X. Thời gian chỉ cảnh báo/xác nhận, vẫn kiểm quyền/phụ thuộc/ràng buộc. Tiêu chí mới, chưa PASS. |
| AT09 | OUT_OF_SCOPE — kịch bản online/hoàn tiền lịch sử | Giữ mã truy vết, không chạy để công bố DONE/PASS trong phạm vi đích; kiểm không còn API/UI/dependency tương ứng khi R08. |
| AT10 | OUT_OF_SCOPE — kịch bản online/hoàn tiền lịch sử | Giữ mã truy vết, không chạy để công bố DONE/PASS trong phạm vi đích; kiểm không còn API/UI/dependency tương ứng khi R08. |
| AT11 | OUT_OF_SCOPE — kịch bản online/hoàn tiền lịch sử | Giữ mã truy vết, không chạy để công bố DONE/PASS trong phạm vi đích; kiểm không còn API/UI/dependency tương ứng khi R08. |
| AT12 | ADJUSTED — lặp IPN/query cùng provider transaction, kể cả event key khác và retry sau rollback | Đúng một Payment và phân bổ; receipt/retry an toàn. Giao dịch thực khác phải lưu riêng, không dùng invoice/request để loại nhầm thực thu. |
| AT13 | ADJUSTED — callback giả/sai merchant/request/amount/không khớp nguồn | Không giả xác nhận/Allocation; dấu vết an toàn, xác minh/query đúng nguồn trước Payment. Không lộ secret; không tuyên bố giao dịch đã lưu đầy đủ khi chỉ giữ hash. |
| AT14 | OUT_OF_SCOPE — kịch bản online/hoàn tiền lịch sử | Giữ mã truy vết, không chạy để công bố DONE/PASS trong phạm vi đích; kiểm không còn API/UI/dependency tương ứng khi R08. |
| AT15 | OUT_OF_SCOPE — kịch bản online/hoàn tiền lịch sử | Giữ mã truy vết, không chạy để công bố DONE/PASS trong phạm vi đích; kiểm không còn API/UI/dependency tương ứng khi R08. |
| AT16 | OUT_OF_SCOPE — kịch bản online/hoàn tiền lịch sử | Giữ mã truy vết, không chạy để công bố DONE/PASS trong phạm vi đích; kiểm không còn API/UI/dependency tương ứng khi R08. |
| AT17 | ADJUSTED — Bệnh nhân hủy hoặc đổi lịch trực tiếp | Bị từ chối, không đổi assignment. |
| AT18 | Trực tiếp khám không CLS | Bác sĩ lập invoice phí khám; thu đủ rồi được hoàn tất, không cần đơn thuốc. |
| AT19 | OUT_OF_SCOPE — kịch bản online/hoàn tiền lịch sử | Giữ mã truy vết, không chạy để công bố DONE/PASS trong phạm vi đích; kiểm không còn API/UI/dependency tương ứng khi R08. |
| AT20 | Invoice đã trả, thêm CLS | Tạo invoice bổ sung và QR riêng; invoice cũ bất biến. |
| AT21 | Quyết định Cashier2026-11-26: hóa đơn A=150.000, B=300.000; tiền mặt thu đủ450.000 theo line_no A rồi B, thử thu300.000 bị chặn | Từ chối khoản thiếu trước ghi Payment; thu đủ phân bổ A150.000/B300.000. Kiểm chứng READY thuộcP24, không suy từ UI Cashier hoặc hóa đơn ISSUED. Kịch bản tiền mặt một phần trước đây đã được thay bằng quyết định này; vẫn kiểm tra từng allocation để bảo toàn tiền và trạng thái CLS. |
| AT22 | ADJUSTED — MoMo/CASH đồng thời; tiền muộn lúc invoice còn phải thu, đã đủ tiền, DRAFT/VOID hoặc CLS hủy/hết hạn | Khóa chung, không allocate vượt Payment/phải thu; muộn hợp lệ vẫn phân bổ, muộn không đủ điều kiện giữ toàn bộ Payment và phần dư không Allocation. Không hồi sinh Order/booking, không hoàn hoặc module ngoại lệ; query đúng request cũ dù đã có request mới. |
| AT23 | Order vừa trả đủ nhưng chưa đến lab | READY, có hạn 10 ngày, chưa có queue. |
| AT24 | Lab xác nhận có mặt trong hạn | Lệnh Tiếp nhận tạo active queue ACCEPTED và Order ACCEPTED nguyên tử, đúng phòng/ca; không tạo lịch khám mới. Hai nhân viên nhận cùng một chỉ định: chỉ một thành công. Một nhân viên nhận hai chỉ định khác nhau đồng thời: cả hai thành công nếu từng chỉ định đủ điều kiện. Reload giữ người phụ trách. |
| AT25 | P26 tự chuyển ngày trước bắt đầu; chưa check-in hoặc đã xếp hàng/tiếp nhận; quay lại nhiều lần | Tab Chưa thực hiện chỉ gồm Order ngày trước đủ tiền/còn hạn/started_at NULL. Queue cũ DEFERRED, row mới khi tiếp nhận lại; chưa check-in không sinh queue giả. Cùng Order/Encounter/tiền/hạn, Encounter WAITING_CLS có event/audit; Lab không tự tiếp tục khám. Kiểm ngày Việt Nam, không chuyển STARTED, rollback và đua với START/tiếp nhận trùng. |
| AT26 | ADJUSTED — CLS mới trả đủ và CLS lịch sử có hạn đã lưu | Mới chốt 10 ngày từ fully_paid_at; không sửa hạn lịch sử. Không tự thêm chính sách thay đổi thời hạn. |
| AT27 | Bắt đầu ở expires_at−1ms, kết quả sau hạn | Cho bắt đầu, job không hủy; phát hành bình thường. |
| AT28 | ADJUSTED — START tại hoặc sau expires_at | Chặn START; SYSTEM hủy Order chưa bắt đầu, không tạo RefundRequest/Refund; giữ dòng đã thu, hiển thị CLS hết hạn/hủy (F02 đã chốt). |
| AT29 | ADJUSTED — Job expire và START đồng thời | Chỉ một hướng thắng khóa; không vừa IN_PROGRESS vừa CANCELLED; không phát sinh hoàn. |
| AT30 | ADJUSTED — một trong ba CLS đã trả hết hạn chưa START | Chỉ SYSTEM hủy Order/queue hết hạn; InvoiceLine ACTIVE đã trả, amount/Allocation giữ nguyên, hiển thị CLS hết hạn/hủy. Không hoàn/thu lại hoặc ảnh hưởng dòng khác. |
| AT31 | ADJUSTED — Job expire chạy lại ba lần | Chỉ một lần chuyển trạng thái/event theo lệnh; không tạo hoàn, không mất thực thu. |
| AT32 | OUT_OF_SCOPE — kịch bản online/hoàn tiền lịch sử | Giữ mã truy vết, không chạy để công bố DONE/PASS trong phạm vi đích; kiểm không còn API/UI/dependency tương ứng khi R08. |
| AT33 | OUT_OF_SCOPE — kịch bản online/hoàn tiền lịch sử | Giữ mã truy vết, không chạy để công bố DONE/PASS trong phạm vi đích; kiểm không còn API/UI/dependency tương ứng khi R08. |
| AT34 | ADJUSTED — Complete với Order tự hết hạn hợp lệ và MoMo dư chưa phân bổ; đối chứng thiếu FINAL/review, còn nợ, đơn DRAFT | Cho Complete nếu FINAL, hết phải thu, mọi CLS review hiện hành hoặc hủy hợp lệ, không đơn DRAFT; tiền dư không chặn. Đối chứng phải bị chặn; Encounter/Appointment/event rollback nguyên tử, không thay chứng từ tiền dư. |
| AT35 | Phát hành result rồi sửa trực tiếp | Chặn; đính chính tạo version mới, giữ cũ; review gắn đúng version. |
| AT36 | Result của Order A gắn review Encounter B | Bị chặn transaction; không lộ kết quả qua sửa ID. |
| AT37 | Patient đọc draft result/đơn hoặc chẩn đoán chưa Complete | Không trả dữ liệu chưa công bố; không xem file người khác. |
| AT38 | Sửa giá/tên thuốc/chuyển khoa sau khám | Hóa đơn, đơn, khoa lịch sử không đổi. |
| AT39 | 1 Encounter, 3 Orders, 2 Invoices | Report lượt khám=1, tổng tiền bằng dữ liệu nguồn; không nhân 3×2. |
| AT40 | Giao dịch UTC sát 17:00 (00:00 Việt Nam) | Vào đúng ngày địa phương, khoảng ngày không trùng/thiếu. |
| AT41 | Export Head gửi ID khoa khác, Doctor gửi ID bác sĩ khác | Bị từ chối hoặc lọc theo quyền server; audit ai xuất. |
| AT42 | CSV có tên tiếng Việt, dấu phẩy, xuống dòng, =formula | Đọc đúng UTF-8/quoting; công thức không chạy. |
| AT43 | In hóa đơn sau sửa danh mục hoặc hết hạn QR | Nội dung snapshot giữ nguyên, QR cũ không được trình bày như còn hiệu lực. |
| AT44 | OUT_OF_SCOPE — kịch bản online/hoàn tiền lịch sử | Giữ mã truy vết, không chạy để công bố DONE/PASS trong phạm vi đích; kiểm không còn API/UI/dependency tương ứng khi R08. |
| AT45 | Retry cùng command key nhưng payload khác | Trả xung đột, không ghi bản thứ hai hoặc lộ kết quả của tài khoản khác. |
| AT46 | Upload/thay avatar Patient và Doctor | DB chỉ lưu URL/public_id; ảnh thuộc đúng tài khoản, DB lỗi không làm mất ảnh cũ. |
| AT47 | Lab đính kèm nhiều ảnh Cloudinary authenticated, giữ đọc SQL cũ, phát hành rồi đính chính | Theo quyết định2026-12-07: JPG/JPEG/PNG,5 MiB/ảnh,5 ảnh/kết quả; đúng ResultVersion, chỉ upload/xóa DRAFT, CONFIRMED/PUBLISHED bất biến. LAB/bác sĩ/patient đọc bytes qua API đúng quyền, không URL công khai; provider ngoài transaction, retry/race/rollback/destroy lỗi giữ dấu vết. Bằng chứng SQL cũ không thay nghiệm thu Cloudinary; chưa kiểm thật theo yêu cầu không chạy test. Phát hành/đính chính vẫn có gate riêng. |
| AT48 | Truy mã Patient/Service từ invoice sau cập nhật thông tin | Mã lấy qua FK, không cột mã snapshot; tên/giá tại thời điểm phát hành vẫn giữ nguyên. |
| AT49 | ADJUSTED — Bác sĩ phụ trách hủy CLS chưa thu/chưa bắt đầu; thử đã thu, sai bác sĩ và đua thu tiền | Chỉ trường hợp chưa thu, trước tiếp nhận được hủy nguyên tử cùng dòng chưa thu; mọi tài khoản bị chặn chủ động hủy sau khi thu. SYSTEM expiry kiểm riêng AT28–31; không hoàn. |

## Điều kiện bàn giao sang SQL

Chốt các điểm mở tại tài liệu 01, đặc biệt giờ ca, quyền chi hoàn và xử lý nghỉ đột xuất. Sau đó tạo migration theo phụ thuộc FK: danh mục/hồ sơ → account/RBAC → giá/lịch → booking/khám → CLS → invoice/payment/refund → result/prescription/video/audit. Với FK actor, tạo sau Account và seed tài khoản admin qua bước bootstrap có kiểm soát.

Tạo dữ liệu giả gồm ít nhất 2 khoa khám, 1 khoa CLS, 3 bác sĩ, 2 lab staff, 1 cashier, các ca/slot, dịch vụ xét nghiệm và hình ảnh. Thực hiện AT01–AT49 trên SQL Server thật và kiểm thử cạnh tranh bằng hai kết nối độc lập; không thay bằng kiểm thử in-memory. Đối chiếu số dư và lịch sử trước/sau rollback. Chưa tuyên bố bộ CSDL đã vận hành được khi mới có tài liệu.

## R01.policy — mức bằng chứng

AT12/13/22/28–31/34/49 và TX05/09/10 trên đây là yêu cầu nghiệm thu sau sửa, chưa phải PASS. Đối soát phân biệt Payment thực thu, Allocation trả dịch vụ và phần chưa phân bổ; không dùng tổng Payment làm doanh thu dịch vụ hoặc điều kiện hết nợ. Không thêm báo cáo/queue quản lý ngoại lệ; dữ liệu Payment–Event–Request hiện có phải truy được cho đối soát ngoài hệ thống. AT online/refund OUT_OF_SCOPE giữ mã, không tái sử dụng AT14/15/32/33 cho chức năng mới.
