# 01 — Nghiệp vụ và nhật ký quyết định

> **Cập nhật UX quên mật khẩu2026-12-07:** Bấm Quên mật khẩu khi đã nhập tên đăng nhập sẽ gửi OTP tới email hồ sơ, không bắt nhập lại email. Nếu chưa có tên đăng nhập thì hỏi tên trước. Chỉ hiện tối đa4 ký tự đầu và domain (vd nguy***@gmail.com); không trả email đầy đủ. Nhập6 ô OTP và xác minh backend thành công mới mở form mật khẩu mới/xác nhận. OTP được đổi thành token đặt mật khẩu một lần, không chỉ ẩn form phía frontend; các quyền/TTL/rate và loại trừ SYSTEM_ADMIN giữ nguyên. Nội dung tên đăng nhập+email trong ghi chép ban đầu dưới đây được thay bởi luồng này.

> **Quên mật khẩu, quyết định2026-12-07:** Patient và Staff được tự khôi phục bằng tên đăng nhập và email hồ sơ; tài khoản có SYSTEM_ADMIN bị loại ở backend dù có thêm role khác. Không mở khóa Account LOCKED; tài khoản thiếu/mất email liên hệ hỗ trợ, không có API công khai thay email để bỏ qua xác minh. OTP một lần có hạn, giới hạn gửi/thử, không tiết lộ tài khoản tồn tại và không gửi mật khẩu mới qua email. Đổi hash/thu hồi mọi phiên/vô hiệu OTP/audit trong một transaction. Quy trình khôi phục SYSTEM_ADMIN riêng chưa nằm trong yêu cầu này.

> **Doctor Portal — thứ tự khám, quyết định 2026-12-06:** Không CLS: khám lâm sàng → chẩn đoán/điều trị → viện phí → kiểm tra hoàn tất. Có CLS: khám → chỉ định → phát hành hóa đơn và trả đủ mọi khoản phải thu của Encounter → WAITING_CLS → LAB → review đủ phiên bản PUBLISHED hiện hành → xác nhận tiếp tục khám (giữ snapshot) → FINAL/điều trị/đơn tùy chọn → hoàn tất. API tiếp nhận/start LAB, tiếp tục WAITING_CLS, ghi FINAL và tạo/lưu/phát hành đơn kiểm tra các điều kiện tương ứng; hủy đơn nháp vẫn giữ chức năng hiện có. Chỉ định CANCELLED hợp lệ không đòi kết quả. Sau khi trả đủ, viện phí chỉ còn truy cập để xem, không bắt buộc làm lại; không tự tạo hóa đơn/khoản thu/đơn khi điều hướng. Giữ kiểm tra hoàn tất, phiên bản/review/snapshot/idempotency; đơn thuốc và in đơn không bắt buộc. Quy tắc mới áp dụng request tiếp theo, không tự sửa lịch sử hoặc đổi Encounter cũ hàng loạt.

> **Quyết định đặt khám cùng ngày, 2026-12-06:** Bệnh nhân được đặt ca ONSITE hôm nay trước khi chính ca đó kết thúc, kể cả ca đã bắt đầu. Điều kiện thời gian: now UTC < WorkAssignment.ends_at; đúng thời điểm kết thúc trở đi không tìm/đặt được. Ca sáng hết giờ không được đặt dù ca chiều còn mở. Ngày quá khứ vẫn bị chặn; giữ lịch công bố/ACTIVE, quyền, chuyên khoa/phòng/giá/sức chứa/chống trùng. Backend lọc lúc tìm, chọn ứng viên và kiểm lại tại INSERT; replay booking đã commit giữ nguyên kết quả, không tạo booking mới sau hạn. Không đổi giờ ca hoặc dữ liệu lịch đã công bố.


> **Quyết định hiện hành 2026-12-05 — thay thế G1/G3 về giới hạn phòng:** Chủ dự án xác nhận CONSULTATION và LAB đều không giới hạn số nhân viên đồng thời; cho phép nhiều bác sĩ cùng phòng, cùng ca. Không yêu cầu cấu hình X, không kiểm đầy phòng hoặc giảm X khi phân lịch/công bố/điều chỉnh. Các mô tả X/CONSULTATION chỉ một bác sĩ bên dưới là chính sách cũ, không còn áp dụng. Vẫn chặn một nhân viên có phân công giao giờ; giữ quyền/nhiệm kỳ/phân khoa/chuyên khoa/phòng/ca/giá, G2, phụ thuộc, audit/version/idempotency và sức chứa bệnh nhân riêng theo từng assignment. Chung phòng không chia sẻ quyền bệnh án/CLS. Cột Room.max_concurrent_staff và CHECK V29 giữ nguyên như dữ liệu lịch sử, không dùng cho nghiệp vụ mới; API maxConcurrentStaff giữ tương thích nhưng không ghi cấu hình, phòng mới để NULL. Không sửa migration cũ hoặc tự thay dữ liệu phòng.


## Phạm vi hiện hành — R01, 2026-12-04

- Quyết định 2026-12-05: ONSITE và LAB cả thứ Bảy/Chủ nhật. P14.b cho phép phân lịch quá khứ/hiện tại/tương lai, ca đã bắt đầu/kết thúc chỉ cảnh báo/xác nhận; vẫn kiểm lịch công bố, giá, ca/phòng, phân công/quyền/nhiệm kỳ, sức chứa và xung đột. Bệnh nhân không đặt quá khứ; LAB nhận/start trong ca thực tế, không dùng lịch tương lai/quá khứ để lách nghiệp vụ.

Một cơ sở ngoại trú chỉ khám trực tiếp, bệnh nhân vẫn đặt qua Web/Android. Giữ account/quyền, khoa/phòng, lịch ONSITE/LAB, khám/CLS/thuốc/EMR/báo cáo; CASH và MoMo **chỉ qua QR trên hóa đơn in** cho phí khám/CLS. Không nội trú/BHYT/kho/bán thuốc/kế toán/hóa đơn thuế.

OUT_OF_SCOPE: khám từ xa/slot/hold/video/LiveKit; toàn bộ quản lý/thực hiện hoàn tiền, kể cả request/duyệt/chi/xác nhận/bằng chứng/API/UI/job/permission/báo cáo. Không workflow thay thế. Bảo toàn chứng từ thực thu/chi hoàn cũ bằng kế hoạch lưu giữ có kiểm soát, không giữ màn vận hành hoàn.

Đây là đích, chưa phải code/schema đã dọn. R00 quan sát V25/63 bảng và source còn các module cũ. R01 chỉ tài liệu, không truy vấn/ghi DB mới. SC01/R00 là snapshot trước quyết định bỏ hoàn, không lấy chỉ dẫn giữ refund cũ làm yêu cầu đích.

## Quyết định đã chốt

**P14.a/b — hợp đồng phân lịch, 2026-12-05:** [STAFF_SCHEDULING_CONTRACT.md](implementation/STAFF_SCHEDULING_CONTRACT.md) chốt dữ liệu/trạng thái/API/validation/quyền/thông báo/nghiệm thu đích. G1: X riêng từng phòng, CONSULTATION chỉ1 bác sĩ đồng thời, LAB nhiều staff theo X. G2: DRAFT CRUD/công bố và điều chỉnh PUBLISHED không phụ thuộc được cho quá khứ/hiện tại/tương lai; cảnh báo/xác nhận thay chặn thời gian, lý do/audit và quyền/nhiệm kỳ/phân khoa/ràng buộc vẫn bắt buộc. G3: cấu hình X trong quản lý phòng, không tự điền/hủy lịch cũ; chặn giảm X gây xung đột phần tương lai đã công bố. Bỏ nháp → CANCELLED, kết thúc theo thời gian; không TEST mode. Thay các gate/giới hạn thời gian của P14.a và quy tắc PUBLISHED chỉ đọc cũ; chưa triển khai code/schema. CRUD nháp/phân công P1.

| ID | Quyết định |
|---|---|
| D01 | Patient và Staff riêng; không Person. Một Account chỉ thuộc một loại hồ sơ. |
| D02 | Chỉ bệnh nhân tự đăng ký. Admin cấp tài khoản nhân viên; nhiều vai trò nội bộ được phép. `DEPARTMENT_HEAD` là quyền bổ sung của `DOCTOR`, còn `DepartmentHeadAssignment` xác định khoa và nhiệm kỳ. |
| D03 | Cập nhật 2026-11-07: Trực tiếp chọn chuyên khoa, ngày, sáng/chiều; có thể chọn bác sĩ cụ thể. Nếu chọn, bác sĩ phải có lịch công bố đúng chuyên khoa/ngày/ca, còn sức chứa và giá khám hiệu lực. Nếu không chọn, áp dụng D04. Không đổi/hủy lịch trực tiếp. |
| D04 | Khi bệnh nhân không chọn bác sĩ, hệ thống phân trực tiếp theo tỷ lệ lượt đặt/sức chứa thấp nhất; hòa theo mã bác sĩ. |
| D05 | OUT_OF_SCOPE — slot/tự phân bác sĩ khám từ xa. |
| D06 | OUT_OF_SCOPE — hold5 phút/MoMo tạo booking; trực tiếp tạo Appointment+Encounter nguyên tử trước thu tiền. |
| D07 | OUT_OF_SCOPE — hủy online24h và hoàn phí. |
| D08 | Giá trực tiếp theo bác sĩ, chốt lúc đặt; CLS chốt giá hiệu lực lúc chỉ định. Không giá remote. |
| D09 | Trực tiếp khám ban đầu trước, bác sĩ lập hóa đơn phí khám và CLS; không CLS vẫn thu phí khám. |
| D10 | Bác sĩ lập/in hóa đơn có QR MoMo PaymentRequest; hệ thống tự xác minh callback/đối soát; CASHIER xác nhận CASH. Không xác nhận MoMo tay hoặc booking. |
| D11 | Một phí khám/Encounter trực tiếp, CLS sau invoice phát hành vào invoice bổ sung; nguồn hold OUT_OF_SCOPE. |
| D12 | Một ClinicalOrder tương ứng một dịch vụ, được phân bổ tiền riêng, vào hàng đợi phòng khi lab xác nhận có mặt. |
| D13 | Giữ10 ngày từ fully_paid_at (trả đủ) như nền hiện có; chốt validity_days/expires_at trên Order, hoãn không gia hạn. Chưa thu đủ chưa khởi tạo hạn10 ngày; không tự đổi hạn lịch sử. |
| D14 | Quyết định R01: hệ thống tự hủy CLS hết10 ngày từ trả đủ mà chưa bắt đầu; không phát sinh hoàn. Đã bắt đầu trong hạn được tiếp tục. Hủy Order khác hủy dòng tài chính; InvoiceLine đã trả giữ nguyên theo F02 đã chốt; hiển thị CLS hết hạn/hủy. |
| D15 | Hoãn CLS giữ cùng Order và Encounter; Encounter chờ CLS. Quay lại không đặt khám mới, không thu lại. |
| D16 | Complete cần FINAL, current result review hoặc Order hủy hợp lệ, hết khoản phải thu/không đơn DRAFT; đơn không bắt buộc. Không có chờ hoàn; CLS đã trả hết hạn giữ dòng tiền; MoMo thừa chưa phân bổ không chặn Complete khi đủ các điều kiện trên. |
| D17 | Kết quả có chỉ số/báo cáo/tệp; bản phát hành không ghi đè, đính chính bằng phiên bản mới. |
| D18 | OUT_OF_SCOPE — quản lý/thực hiện hoàn tiền; không request/duyệt/chi/xác nhận/báo cáo hoặc workflow thay thế; bảo toàn lịch sử. |
| D19 | Một khoa chính/nhân viên tại một thời điểm; bác sĩ nhiều chuyên khoa; CONSULTATION tối đa1 bác sĩ đồng thời, LAB nhiều staff trong X cấu hình riêng theo P14.b; khác capacity bệnh nhân, không tự gán X phòng cũ. Chưa migration. |
| D20 | Giữ EMR tổng hợp/CSV theo quyền; video/bảng hỏi riêng online OUT_OF_SCOPE. PrevisitResponse giữ triệu chứng đặt trực tiếp. |
| D21 | Quyết định cập nhật 2026-12-07 thay SQL-only 2026-11-29: ảnh CLS mới lưu Cloudinary authenticated, FileObject chỉ lưu metadata/public_id/url và gắn đúng ResultVersion qua ResultAttachment. Đọc ảnh qua API backend có kiểm quyền, không trả link provider hoặc Base64. Ảnh SQL cũ vẫn được đọc, không tự di chuyển/xóa. Tối đa5 ảnh/kết quả,5 MiB/ảnh, JPG/JPEG/PNG, không bắt buộc. Upload/xóa chỉ khi DRAFT, CONFIRMED/PUBLISHED chỉ đọc theo quyền. Avatar Patient/Staff vẫn dùng Cloudinary riêng theo P39. |
| D22 | ID và code nghiệp vụ không thay đổi/không tái sử dụng; dùng FK để truy mã, không lưu bản sao mã định danh trên chứng từ. Nội dung dễ thay đổi như tên, địa chỉ, giá và liều dùng vẫn chốt theo thời điểm phát hành. |
| D23 | Không giảm giá/CreditNote. Hủy dòng chưa thu giữ amount gốc/metadata; InvoiceLine đã trả khi Order tự hết hạn giữ nguyên; hiển thị CLS hết hạn/hủy (F02 đã chốt). RefundRequest/Refund chỉ là schema/lịch sử cũ. |
| D24 | OUT_OF_SCOPE phòng ONLINE; giữ quản lý CONSULTATION/LAB, khoa/phòng và chống giao lịch. |
| D25 | OUT_OF_SCOPE ca ONLINE/sinh slot; giữ ca sáng/chiều cấu hình và batch phân công trực tiếp/LAB nguyên tử. |
| D26 | Chọn/kéo đúng vùng ngày/ca cùng loại ONSITE hoặc LAB; bác sĩ/phòng/chuyên khoa/capacity trực tiếp; lưu batch nguyên tử. |
| D27 | Giữ click/Ctrl/⌘/drag/chọn qua tuần, API đúng cặp ngày/ca; một lần lưu cùng loại ONSITE hoặc LAB, không ONLINE. |

## Luồng chuẩn

Yêu cầu bổ sung ngày 2026-11-25 về dị ứng: một bệnh nhân có thể có nhiều chất gây dị ứng. Dùng danh mục Allergen có mã/tên thống nhất do người có quyền CATALOG_MANAGE quản lý; bác sĩ chọn chất thay vì nhập lại tên tùy ý. Mỗi chất có phản ứng/mức độ riêng, không ghi trùng cùng chất đang áp dụng cho một bệnh nhân. Nếu chưa có chất trong danh mục, bắt buộc ghi chú rõ chất nghi gây dị ứng; không tự thêm vào danh mục chung. Tên tự do cũ giữ nguyên và chờ bác sĩ đối chiếu, không tự gộp. Snapshot khi bắt đầu khám là bất biến, kể cả khi tên danh mục thay đổi.


**Trực tiếp:** lịch công bố → chọn chuyên khoa/ngày/ca, tùy chọn chọn bác sĩ → nếu đã chọn thì xác nhận bác sĩ còn lịch phù hợp; nếu bỏ qua thì hệ thống tự phân theo D04 → giữ giá và tạo Appointment + Encounter nguyên tử → bác sĩ bắt đầu → chẩn đoán/chỉ định → bác sĩ lập hóa đơn → in hóa đơn QR MoMo hoặc thu CASH → lab xác nhận có mặt → xếp hàng → thực hiện → phát hành → bác sĩ đánh giá → kê đơn nếu cần → hoàn tất.

**Khám từ xa:** OUT_OF_SCOPE, không luồng slot/hold/video ở đích.

**Tiếp nhận CLS (P25):** chỉ định đủ tiền/còn hạn xuất hiện tại phòng hỗ trợ dịch vụ thuộc khoa thực hiện, theo phân công LAB đã công bố và còn giờ trực. Nhân viên xác nhận đúng bệnh nhân có mặt rồi tiếp nhận; check-in nội bộ và tiếp nhận cùng giao dịch, không có nút check-in riêng. Quyết định 2026-11-28: mỗi nhân viên có thể phụ trách nhiều chỉ định ACCEPTED/IN_PROGRESS đồng thời; mỗi chỉ định vẫn chỉ có một queue active và một người tiếp nhận. Quay lại/reload/đăng nhập lại không giải phóng trách nhiệm. Chỉ nhân viên đã nhận mới được bắt đầu; kiểm lại tiền/hạn/phòng/ca. Đã bắt đầu trong hạn được tiếp tục sau hạn. P25 chỉ đến bắt đầu; nhập/phát hành kết quả thuộc P27.

**Phân lịch LAB (quyết định 2026-11-28):** trưởng khoa LAB có DOCTOR + DEPARTMENT_HEAD và nhiệm kỳ đúng khoa được tạo/công bố lịch cho nhân viên LAB_STAFF thuộc khoa. Admin gán phân khoa và nhiệm kỳ, không tự có quyền công bố. Dùng ca sáng/chiều đã cấu hình và calendar thứ Hai–thứ Bảy hiện có; LAB không nhận chuyên khoa, sức chứa hoặc giá khám, không sinh OnlineSlot. Phòng LAB đang hoạt động phải có ít nhất một dịch vụ CLS đang được hỗ trợ. Nhiều nhân viên được cùng phòng/cùng ca; một nhân viên không giao ca giữa LAB/ONSITE. Lịch DRAFT được thêm/bỏ phân công; PUBLISHED chỉ đọc, không đổi công việc đang có chỉ định.

**Cập nhật phân lịch LAB ngày 2026-11-29:** chủ dự án xác nhận Lab làm việc cả Chủ nhật. Calendar LAB hiển thị thứ Hai–Chủ nhật và API cho phép tạo/công bố ca LAB Chủ nhật, vẫn kiểm phân khoa, vai trò, phòng, ca và trùng giờ. Quyết định này thay phần giới hạn ngày của phân lịch LAB ngày 2026-11-28 ở trên; chưa mở rộng chính sách đặt khám ONSITE Chủ nhật. Theo yêu cầu phân công từ 29/11 đến hết 06/12/2026, bổ sung kỳ phân khoa nối tiếp cho nhân viên Lab Demo đến hết ngày 06/12, giữ phân công PUBLISHED đã có và chỉ thêm ca thiếu theo giờ ca hiện hành.

**Hoãn CLS:** chỉ định đã đủ tiền nhưng chưa bắt đầu → không vào hàng đợi, hoặc đóng lượt xếp hàng hiện tại → Encounter WAITING_CLS → quay lại trong hạn → lab xác nhận có mặt, mở lượt hàng đợi mới → tiếp tục. Hết10 ngày sau trả đủ mà chưa bắt đầu: SYSTEM hủy Order, không hoàn; dòng đã trả giữ nguyên và hiển thị CLS hết hạn/hủy theo F02; Complete theo F04 đã chốt, không tự sửa tiền.

**P26 — quyết định 2026-11-28:** không cần thao tác hoãn thủ công. Màn Lab giữ quy trình P25 và chia Hàng chờ hôm nay / Chưa thực hiện. Chỉ định được tạo trước ngày hiện tại (Asia/Saigon), đã đủ tiền, chưa bắt đầu và còn hạn xuất hiện ở Chưa thực hiện. Queue WAITING/ACCEPTED từ ngày trước được tự đóng DEFERRED, Order trở lại READY; chưa từng check-in thì không tạo queue giả. Hệ thống chuyển Encounter IN_PROGRESS sang WAITING_CLS có event/audit khi còn CLS như trên. Tiếp nhận lại xác nhận có mặt, đúng quyền/phòng/ca/tiền/hạn rồi mở queue mới bằng P25; Lab không tự đưa Encounter về IN_PROGRESS. Queue đã tiếp nhận lại hôm nay nằm ở Hàng chờ hôm nay. Không chuyển Order đã có started_at, không mở lại DONE, không thu lại/gia hạn/tạo lượt khám.

## Mặc định kỹ thuật của bản thiết kế

| ID | Mặc định và lý do |
|---|---|
| T01 | UTC datetime2(3), Asia/Saigon;10 ngày=240 giờ, biên start hợp lệ now<expires_at; SYSTEM hủy chưa bắt đầu khi now>=expires_at, không hoàn. Hủy online OUT_OF_SCOPE. |
| T02 | Ca sáng/chiều cấu hình, không tự gán giờ thật; chống chồng staff/phòng ONSITE/LAB, không slot. |
| T03 | P14.b: nhân viên nghỉ/chuyển khoa không sửa lịch sử Encounter/Order. PUBLISHED chỉ điều chỉnh khi không có dữ liệu nghiệp vụ phụ thuộc, bất kể quá khứ/hiện tại/tương lai; thời gian chỉ cảnh báo/xác nhận. Booking dù chưa thu và queue/lịch sử CLS đều phải kiểm. Không tự chuyển người phụ trách; điều phối phần có phụ thuộc còn ngoài phạm vi này. |
| T04 | Mỗi Account có đúng một Patient hoặc Staff. Hai hồ sơ có thể chứa thông tin cá nhân trùng nhưng không tự đồng bộ/gộp danh tính. |
| T05 | Chỉ định một lần, không quản lý mẫu, làm lại hoặc nhiều đợt cho cùng Order. Bản sửa kết quả là phiên bản, không phải lần thực hiện mới. |
| T06 | Invoice một Patient/một Encounter/VND; không hold/giảm giá/thuế; decimal(19,0), không float. |
| T07 | CASH phải thu đủ khoản hợp lệ còn lại, không thu mới một phần; giữ replay/lịch sử thu một phần. QR cố định theo request/số dư lúc phát hành. Chống thu trùng; MoMo thừa/muộn/sau CASH theo F03 đã chốt, không refund. |
| T08 | Invoice trực tiếp/bổ sung do bác sĩ phụ trách phát hành, in QR sau tạo request hợp lệ; không invoice SYSTEM cho hold. |
| T09 | Appointment COMPLETED cùng transaction Encounter; no-show online OUT_OF_SCOPE, vắng trực tiếp chưa chốt. |
| T10 | ISSUED không sửa tiền/nội dung; bác sĩ phụ trách chỉ hủy CLS chưa thu/chưa bắt đầu và trước tiếp nhận. Sau có thu không tài khoản nào chủ động hủy; SYSTEM hết hạn theo D14. Không xóa Payment/Allocation. |

## Điểm mở cần xác nhận trước khi triển khai phần phụ thuộc

Không chặn thiết kế quan hệ; chưa tự đưa các chính sách này vào sản phẩm:

- Thời gian ca sáng/chiều, sức chứa và giá thực tế: dữ liệu cấu hình cần chủ dự án cung cấp.
- Cách xử lý bệnh nhân vắng mặt trực tiếp, bác sĩ nghỉ đột xuất, thay bác sĩ cho Encounter chờ lâu: không cho hệ thống tự hủy hoặc đổi lịch thay bệnh nhân.
- Merchant MoMo, thời hạn/khả năng trả tiền của QR hóa đơn in, lưu trữ tệp và thời gian lưu dữ liệu: cấu hình khi triển khai. Không suy đoán giao thức/field chính thức của MoMo trong bản thiết kế.
- Kết quả đính chính sau khi Encounter đã hoàn tất: giữ Encounter đã hoàn tất, tạo review mới cho bác sĩ; cần xác nhận kênh thông báo và xử lý lâm sàng trước bật quy trình đính chính.

### Quyết định CLS bổ sung của chủ dự án trong R01

- Chỉ bác sĩ phụ trách được chủ động hủy chỉ định CLS **chưa thu tiền và chưa bắt đầu**, giữ điều kiện trước tiếp nhận hiện hành. Có bất kỳ khoản thu/phân bổ nguồn (kể cả một phần lịch sử) thì không tài khoản nào được chủ động hủy. Không chỉ ẩn nút: backend kiểm dưới khóa cùng thu tiền/START.
- SYSTEM tự hủy khi hết10 ngày từ lúc trả đủ mà chưa bắt đầu; không tạo yêu cầu hoặc giao dịch hoàn. Đã START hợp lệ thì tiếp tục sau hạn. Không giữ khả năng user giả actor SYSTEM để hủy.
- Không suy rằng hủy Order tự cho phép đổi/hủy dòng invoice đã thanh toán. F02 đã chốt giữ nguyên dòng đã thanh toán/charge, hiển thị CLS hết hạn/hủy; không sửa chứng từ hoặc tiền lịch sử.

### P30/TX11 — OUT_OF_SCOPE từ R01

Quyết định chi hoàn CASH/reference ngày2026-11-30 là lịch sử, được thay thế bởi quyết định bỏ hoàn ngày2026-12-04. Không REFUND_PROCESS/màn/API/job/request/chi/bằng chứng/báo cáo ở đích. Không xóa giao dịch thực đã xảy ra; R07 chốt lưu giữ trước contract migration.

### Quyết định R01.policy — chốt 2026-12-04

| Mã | Nội dung | Quyết định hiện hành / điều kiện kỹ thuật |
|---|---|---|
| F01 | Hủy chủ động CLS | **ĐÃ CHỐT:** chỉ bác sĩ phụ trách, chưa thu/chưa bắt đầu, trước tiếp nhận; sau thu không user nào được chủ động hủy |
| F02 | Dòng hóa đơn của CLS đã trả bị SYSTEM hủy do hết hạn | **CHOSEN — chủ dự án chốt 2026-12-04:** giữ nguyên dòng đã thanh toán, snapshot, charge và thực thu/phân bổ; hiển thị CLS hết hạn/hủy. Không chuyển InvoiceLine sang CANCELLED vì Order hết hạn, không thu lại, không hoàn tiền |
| F03 | MoMo thừa/muộn/QR quét lại/sau CASH | **CHOSEN:** callback trùng không ghi Payment/Allocation lần hai; giao dịch thực đã xác minh phải lưu đầy đủ. Tiền muộn phân bổ khi invoice vẫn đủ điều kiện, không vượt phải thu. Phần thừa/không thể phân bổ giữ chứng cứ thực thu để đối soát và xử lý ngoài hệ thống; không hoàn tiền hoặc module ngoại lệ |
| F04 | Hoàn tất lượt khám | **CHOSEN:** có FINAL; không còn khoản phải thu; mọi CLS COMPLETED có review bản PUBLISHED hiện hành hoặc hủy hợp lệ (kể cả tự hết hạn); không đơn DRAFT. MoMo thừa chưa phân bổ không chặn khi các điều kiện trên đạt. F02 giữ nguyên |
| F05 | Lưu giữ lịch sử/khả năng có request hoàn chưa giải quyết ở môi trường khác | R07 preflight đúng DB; không tự đánh COMPLETED/chi tiền/xóa nghĩa vụ. Đề xuất lưu giữ chỉ đọc có kiểm soát trước gỡ runtime, không UI/queue nghiệp vụ hoàn thay thế |

R01.policy đã chốt F01–F04; không còn gate quyết định cho các chính sách này. F05 là preflight/retention kỹ thuật R07, không cho phép xóa lịch sử. Không xây ví/tín dụng/chứng từ đảo, workflow hoàn hoặc module quản lý ngoại lệ; xử lý ngoài hệ thống không được tự ghi là Refund đã thực hiện trong hệ thống.

## Bổ sung ngày 2026-11-25 — tiền sử, lịch sử khám và mã chẩn đoán

- Tiền sử bệnh là thông tin nền: bệnh bản thân, gia đình, phẫu thuật; độc lập với danh sách những lần khám trước. Không tự biến mọi chẩn đoán cũ thành bệnh nền hiện tại.
- Bác sĩ có Encounter phụ trách được đọc các Encounter COMPLETED khác của cùng Patient, kể cả do bác sĩ khác khám. Chỉ đọc ghi chú, sinh hiệu, chẩn đoán, snapshot tại lần khám, đơn ISSUED và phiên bản kết quả PUBLISHED mới nhất của từng chỉ định; không trả draft hay tệp qua API này. Không mở quyền sửa lượt khám của bác sĩ khác. Danh sách phân trang 10 dòng, hoàn tất mới nhất trước. Đây là P41 một phần, chưa phải EMR bệnh nhân đầy đủ.
- P41.patient.a: bệnh nhân được xem danh sách lượt ONSITE của chính mình khi cả Encounter và Appointment đã COMPLETED và có thời điểm hoàn tất. Owner lấy từ phiên đăng nhập; danh sách10 dòng/trang, mới nhất trước, chỉ gồm thông tin tóm tắt và mô tả FINAL chính nếu có. API danh sách không công bố chi tiết bệnh án/đơn/kết quả/ảnh; các phần này và UI thuộc lát tiếp theo, không coi EMR bệnh nhân đã hoàn thành. Hợp đồng tại `implementation/PATIENT_MEDICAL_RECORD_API.md`.
- Chẩn đoán mới chọn DiagnosisConcept trong danh mục ICD-10 Việt Nam theo phụ lục Thông tư 06/2026/TT-BYT, phiên bản có hiệu lực 2026-07-01. FINAL bắt buộc mã hợp lệ; PRELIMINARY được ghi nhận mô tả chưa có mã. Không cho tự nhập code/system/version. Server chốt mã, hệ mã, phiên bản và tên chính thức cùng mô tả lâm sàng riêng.
- Chặn mã ngừng dùng, mã có mã cụ thể hơn hoặc chỉ dùng nguyên nhân tử vong; mã cấm làm bệnh chính không được đánh dấu chính. Danh mục không thay bác sĩ lựa chọn chẩn đoán hay kiểm tra toàn bộ quy tắc chuyên môn. Mã cũ chưa rõ phiên bản giữ nguyên, không tự ánh xạ.
- Nguồn: [Cổng thông tin Chính phủ — Thông tư 06/2026/TT-BYT](https://chinhphu.vn/?classid=1&docid=217536&pageid=27160&typegroupid=6), phụ lục chính thức. Bộ dữ liệu lưu URL, SHA-256 và trang nguồn; không thu thập hàng loạt API trang tra cứu.

### Diễn giải triển khai tối thiểu F03–F04

- Hết hạn PaymentRequest không đồng nghĩa hóa đơn mất quyền nhận tiền: dưới khóa kiểm Invoice ISSUED, thuộc Encounter trực tiếp, dòng ACTIVE còn phải thu và Order liên quan còn được thanh toán. Không mở lại Order hết hạn/hủy, không phục hồi booking hoặc sửa request cũ.
- Với giao dịch thành công đã xác minh và gắn được invoice/request: Payment.amount bằng toàn bộ thực thu, dù Allocation bằng 0 hoặc ít hơn Payment.amount. `unallocated = Payment.amount - SUM(Allocation.amount)` cho dữ liệu mới; không coi số này là khoản bệnh nhân còn nợ hoặc doanh thu dịch vụ đã phân bổ. Không tạo trạng thái/bảng/queue xử lý mới.
- PaymentRequest SUCCEEDED phản ánh nhà cung cấp đã thu, không khẳng định invoice đã trả đủ hoặc mọi tiền đã phân bổ. PaymentEvent APPLIED có thể hoàn tất ghi nhận với phần chưa phân bổ; REVIEW dành cho trường hợp chưa xác minh/khớp nguồn, không dùng làm workflow quản lý tiền thừa.
- Callback chưa khớp request/amount không được tự coi là thực thu đã xác minh. Giữ dấu vết an toàn trên PaymentEvent sẵn có khi đủ dữ liệu, query/xác minh nguồn trước ghi Payment; không bịa invoice, giao dịch hoặc allocation. Không lưu secret/raw payload nhạy cảm để đáp ứng chữ “đầy đủ”.
- Không tự phân bổ phần thừa sang invoice khác hoặc các dịch vụ phát sinh sau; không auto ghi xử lý ngoài hệ thống đã hoàn thành. Chỉ dùng truy vấn đối soát hiện có/đọc dữ liệu Payment–Allocation, không thêm module ngoại lệ.
- Completion xét khoản phải thu theo dòng, không so tổng Payment với tổng hóa đơn và không đòi Payment phải phân bổ hết. Order hết hạn CANCELLED hợp lệ không cần kết quả/review; dòng đã trả giữ nguyên theo F02. DRAFT invoice/phí khám chưa phát hành vẫn theo guard chứng từ hiện có, không lách bằng tiền dư.
