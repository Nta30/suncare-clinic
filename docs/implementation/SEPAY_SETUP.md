# Cấu hình VietQR + SePay

## File và cách nạp

- File riêng của máy: `D:/Nam_4/Project_1/suncare-clinic/.env` (Git ignore). Mẫu an toàn: `.env.example` tại root.
- `backend/src/main/resources/application.properties` import tường minh `../.env` và `./.env` theo định dạng Java properties. Chạy Spring Boot từ `backend/` sẽ đọc `.env` root; chạy từ root cũng đọc được. Không cần thư viện dotenv. Biến môi trường hệ điều hành được ưu tiên hơn file. Không đặt thông tin SePay trong `frontend/.env` hoặc biến `VITE_*`.
- Giữ nguyên cấu hình SQL Server hiện có; trước kiểm thử chọn profile/URL `SuncareClinicMigrationTest`, Flyway không tự bật bởi cấu hình SePay. Khởi động lại backend sau khi đổi `.env`.
- Mặc định `SEPAY_ENABLED=false`: backend vẫn khởi động, CASH và MoMo hiện hữu giữ nguyên. SePay thiếu cấu hình không sinh QR và webhook không ghi nhận tiền.

## Biến cần điền

| Biến | Giá trị / nơi lấy |
|---|---|
| `SEPAY_ENABLED` | Giữ `false` cho đến khi các giá trị dưới đã đủ, sau đó `true`. |
| `SEPAY_MODE` | `TEST` khi dùng DB Test và webhook sandbox; `LIVE` chỉ khi triển khai được duyệt trên `SuncareClinic`. |
| `SEPAY_BANK_CODE` | `MB`; tích hợp này chỉ hỗ trợ tài khoản MB theo yêu cầu. |
| `SEPAY_BANK_ACCOUNT_NUMBER` | TEST: số tài khoản MB đã tạo trong Test mode của SePay. LIVE: đúng số tài khoản MB cá nhân đã kết nối ở SePay, không dùng số thẻ. |
| `SEPAY_BANK_ACCOUNT_NAME` | Tên chủ tài khoản đối chiếu trong MB/SePay; nên dùng chữ hoa không dấu như thông tin ngân hàng. Đây là thông tin người nhận được in trên hóa đơn. |
| `SEPAY_WEBHOOK_SECRET` | Trong form tạo webhook → Bảo mật → HMAC-SHA256 → tạo/copy Secret Key (ít nhất32 ký tự). Điền trực tiếp vào `.env`; dùng secret riêng cho TEST và LIVE. Không gửi secret qua chat. |
| `SEPAY_PAYMENT_PREFIX` | Mặc định `SC`,2–8 chữ cái in hoa. Mã đầy đủ có tiền tố `SCT` ở TEST hoặc `SCL` ở LIVE và20 chữ số ngẫu nhiên. |

Không cần `SEPAY_API_KEY`: backend chỉ nhận webhook HMAC, không gọi API quản trị/tạo giao dịch của SePay. Không dùng API key của tài khoản thay webhook secret.

File là properties: `KEY=value`, không bọc dấu nháy. Không ghi đè các cấu hình cũ. Những giá trị tài khoản và secret đã được để trống.

## Cấu hình tại SePay

1. Đăng nhập [my.sepay.vn](https://my.sepay.vn). Bắt đầu ở **Test mode** → Tài khoản ngân hàng → tạo tài khoản MB thử. LIVE cần kết nối đúng tài khoản MB cá nhân và kiểm tra hình thức kết nối hỗ trợ nhận chuyển khoản trực tiếp theo tài khoản SePay của bạn; việc kết nối ngân hàng chưa được thực hiện trong task code.
2. Cấu hình mã thanh toán với tiền tố `SCT` (TEST) / `SCL` (LIVE),20 chữ số phía sau. Không đổi prefix hoặc thông tin người nhận khi còn bản in chưa thanh toán; backend giữ snapshot và sẽ ẩn QR nếu cấu hình lệch.
3. Tạo webhook nhận tiền vào của đúng tài khoản đã chọn, định dạng **JSON**. Chọn **HMAC-SHA256**, copy secret vào file root ở trên. Bật gửi lại khi server lỗi. Để nhận và lưu chứng cứ cả giao dịch sai nội dung, không bật bộ lọc chỉ gửi khi có mã thanh toán.
4. URL TEST: `https://<dia-chi-public-cua-backend>/api/payments/sepay/test/webhook`. URL LIVE: `https://<dia-chi-public-cua-backend>/api/payments/sepay/live/webhook`. Backend local mặc định8080, đường dẫn local TEST là `http://localhost:8080/api/payments/sepay/test/webhook`; SePay không gọi trực tiếp localhost, cần endpoint public/tunnel hoặc chức năng nhận qua SePay CLI theo hướng dẫn chính thức. Chưa tạo tunnel hoặc đăng ký webhook bên ngoài.
5. Dùng chức năng mô phỏng giao dịch trong SePay Test mode với đúng mã trên hóa đơn Test. Không quét/chuyển tiền thật vào QR ghi THỬ NGHIỆM. TEST và LIVE khác URL, prefix, secret và database; backend từ chối môi trường DB không khớp.

Tham khảo: [payload/ACK/chống trùng](https://developer.sepay.vn/vi/sepay-webhooks/tich-hop-webhook), [xác thực HMAC](https://developer.sepay.vn/vi/sepay-webhooks/xac-thuc), [webhook Test mode](https://developer.sepay.vn/vi/tien-ich-khac/test-mode/tao-webhook), [ảnh VietQR](https://developer.sepay.vn/vi/sepay-webhooks/tao-qr-va-form-thanh-toan).

## Hợp đồng vận hành

### Hostname Test cố định (P31.sepay.c)

Quick Tunnel `*.trycloudflare.com` đổi URL khi chạy lại. Hostname cố định cần tên miền do người dùng quản lý trên Cloudflare và cấp quyền tunnel bằng đăng nhập trực tiếp; không gửi token/cert.pem/credentials JSON qua chat. Chưa có tên miền và chứng chỉ Cloudflare tại thời điểm chuẩn bị, nên chưa tạo tunnel/DNS và chưa kiểm chứng restart/delivery của hostname cố định.

- Mẫu không chứa secret: `docs/implementation/sepay-test-tunnel.example.yml`. Agent sẽ tạo bản local có UUID/hostname thật ở `backend/target/sepay-local/named-tunnel.yml` (Git ignored). Chứng chỉ/credentials giữ tại `%USERPROFILE%/.cloudflared/` ngoài repository. Không dùng template placeholder để chạy tunnel thật.
- Luồng cố định: HTTPS `<hostname-Test>` → Cloudflare ingress khớp chính xác `^/api/payments/sepay/test/webhook$` → proxy loopback8787 → backend Test loopback8087. Quy tắc cuối `http_status:404` chặn Portal, API khác và LIVE. Proxy chỉ nhận POST JSON đúng đường dẫn, giới hạn64KiB và chuyển nguyên bytes/chữ ký HMAC; không log body hoặc secret. Không trỏ tunnel trực tiếp vào toàn bộ backend hoặc frontend.
- Sau khi người dùng cung cấp hostname và đăng nhập: agent thực hiện `cloudflared tunnel login`, tạo tunnel có tên `suncare-sepay-test`, tạo cấu hình local, kiểm ingress, rồi `cloudflared tunnel route dns <UUID> <hostname-Test>`. Không ghi đè bản ghi DNS có sẵn; nếu hostname đã dùng thì cần xác nhận hostname mới hoặc hướng xử lý cụ thể trước khi sửa.
- Chạy bằng `cloudflared tunnel --config <đường-dẫn-config-local> run <UUID>`. Không dùng `--url`/Quick Tunnel cho hostname cố định. Khi dừng/chạy lại cùng UUID và config, URL SePay giữ nguyên; backend/proxy/tunnel đều phải đang chạy để nhận webhook. Chưa cài Windows service tự khởi động và không tự thay DNS nameserver hay mua tên miền.
- Nghiệm thu sau khi kết nối: POST unsigned đúng endpoint401, LIVE/health/root404, webhook ký đúng từ SePay Test được ACK200 và có Event trên Test; dừng/chạy lại tunnel giữ nguyên hostname rồi phát lại để kiểm idempotency. Không bỏ HMAC để vượt trang đăng nhập Cloudflare Access; endpoint webhook không đặt màn hình đăng nhập tương tác phía trước. Giữ MODE=TEST, DB SuncareClinicMigrationTest, không bật LIVE/ghi DB chính.

Nguồn chính thức: [tạo locally managed tunnel](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/do-more-with-tunnels/local-management/create-local-tunnel/), [ingress và catch-all](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/do-more-with-tunnels/local-management/configuration-file/).

- Webhook kiểm chữ ký từ bytes gốc và timestamp trong±300 giây, đối chiếu tài khoản/bank/tiền vào, số tiền nguyên dương, ID SePay, mã ngân hàng, mã thanh toán và snapshot người nhận. Đồng hồ backend cần đúng giờ. Không gửi secret trong body hoặc URL.
- ACK thành công là HTTP200 `{"success":true}` sau khi transaction đã commit. Lỗi xác thực401; cấu hình thiếu/môi trường DB lệch503; mã giao dịch cũ có payload khác409. SePay có thể retry, vì vậy phải giữ nguyên ID/payload giao dịch khi replay. Lỗi tạm thời không trả thành công giả.
- Một mã tham chiếu ổn định cho mỗi hóa đơn/môi trường, tái sử dụng khi in lại. Không chứa tên bệnh nhân/chẩn đoán. Số tiền QR là công nợ mới nhất, không sửa snapshot dòng hóa đơn cũ. Ảnh lấy từ endpoint VietQR chính thức được SePay hướng dẫn; không cần API key, không gửi dữ liệu bệnh án. Nếu không tải được ảnh, dùng CASH/tải lại, không vẽ QR giả.
- Payment lưu toàn bộ thực thu đã xác minh, PaymentAllocation chỉ phân bổ tối đa công nợ hợp lệ từng dòng. Thiếu tiền giữ công nợ; thừa giữ phần chưa phân bổ để đối soát ngoài hệ thống. Giao dịch nhận đúng tài khoản nhưng không xác định được hóa đơn lưu PaymentEvent REVIEW, không gán bừa hóa đơn. Sai tài khoản/tiền ra không tạo Payment. Không tạo workflow hoàn tiền.
- Invoice vẫn là chứng từ ISSUED theo schema hiện tại; trạng thái thanh toán PENDING/PAID tính từ phân bổ, không thêm trạng thái chứng từ giả. QR ẩn khi đã trả đủ. Modal Doctor/Cashier polling5 giây khi còn QR khả dụng, dừng khi đóng/đã trả đủ; đọc lại ngay trước in. Bản giấy đã in không thể tự thay đổi, người dùng phải bỏ QR bản in cũ khi số dư đổi.
- V30 mở rộng provider/method và cho phép người check-in NULL cho queue do SYSTEM tạo; không sửa migration cũ. Chỉ migration DB Test đã được kiểm thử trong task này; chưa áp dụng DB chính. Cần triển khai schema trước khi bật SePay ở môi trường được duyệt.
- Quyết định chủ dự án: nhánh SePay tự chuyển READY → QUEUED/tạo queue WAITING sau khi phân bổ đủ và Encounter không còn khoản phải thu. Không tạo thông tin giả rằng bệnh nhân đã có mặt hoặc LAB đã tiếp nhận; checked_in_by NULL và audit SYSTEM, accepted_by NULL. Ưu tiên phòng bác sĩ chỉ định hợp lệ, sau đó chọn phòng LAB active đúng khoa hỗ trợ dịch vụ theo mã phòng/id; không có phòng thì giữ READY, hiển thị cảnh báo trong hóa đơn. LAB vẫn kiểm quyền, ca trực, phòng, số dư, hạn và rowversion khi tiếp nhận/bắt đầu. CASH/MoMo giữ luồng hiện hữu.

## Giới hạn kiểm chứng

Cập nhật nghiệm thu kết nối P31.sepay.b: đã nhận webhook do người dùng mô phỏng trên SePay MB Test; SQL Test ghi PaymentEvent VALID/REVIEW, recipientMatched=true, amount100000VND. Nội dung kiểm tra không có mã hóa đơn nên không có Payment/Allocation là đúng. Delivery/HMAC/người nhận đã có bằng chứng; phần giao dịch SePay gắn hóa đơn và tự queue vẫn cần nghiệm thu riêng. Không coi mô phỏng là chuyển khoản ngân hàng thật hoặc nghiệm thu LIVE.

Phiên P31.sepay.b ngày2026-12-06: đã chuẩn bị backend Test loopback8087, proxy chỉ webhook Test loopback8787 và Cloudflare Quick Tunnel tạm. Runtime/log nằm trong `backend/target/sepay-local` (ignored). Đã kiểm HTTPS public thông tuyến, chặn đường dẫn khác và LIVE;503 lúc chưa bật SePay là kết quả dự kiến. HMAC64 ký tự hex đã tạo cục bộ trong .env, không cần tạo/copy secret qua chat. Còn chờ tạo tài khoản MB mới trong Test mode và điền account number/name; chưa bật SEPAY_ENABLED. URL tunnel hiện tại ghi trong PROGRESS.md, có thể hết hiệu lực khi tiến trình dừng. Backend cần khởi động lại sau khi hoàn tất .env. Khi cấu hình HMAC ở SePay, dùng đúng secret đã có trong .env; agent có thể hỗ trợ copy sang clipboard cục bộ tại bước đó, không in ra chat/log.

Test cục bộ dùng tài khoản/secret giả, SQL Server Test và webhook ký HMAC đúng giao thức; không phải xác nhận SePay đã gửi webhook thật. Cần tài khoản SePay, tài khoản MB/sandbox, secret webhook và địa chỉ nhận webhook trước nghiệm thu tích hợp nhà cung cấp. Không đưa log raw payload, Authorization hoặc HMAC secret vào báo cáo.
