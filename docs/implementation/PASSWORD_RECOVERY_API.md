# Khôi phục mật khẩu — P04.reset.b

Quyết định2026-12-07: mọi Patient/Staff active trừ tài khoản có SYSTEM_ADMIN. Code/compile đã xong; DDL V31 đã apply riêng trên SuncareClinic và cấu hình Gmail mới đã điền/bật sau đó cùng ngày, chưa gửi email hoặc reset thật. Không có API public khôi phục SYSTEM_ADMIN, mở khóa tài khoản hay sửa email để bỏ qua OTP. Xem PROGRESS.md/P04.reset.c về deployment trực tiếp và history Flyway rỗng; không tự bật Flyway.

## Luồng và endpoint

Cập nhật tiếp theo2026-12-07 thay input/flow hai endpoint cũ bên dưới:

- Bấm Quên mật khẩu khi có tên đăng nhập sẽ gửi một request từ click handler, không từ effect có thể chạy lại trong StrictMode. Chưa có tên thì nhập tên; không còn ô nhập email. POST forgot-password nhận `{loginName}`, gửi tới email hồ sơ do server tra; trả202/no-store `{challengeId,expiresIn,maskedEmail,message}`. Mask tối đa4 ký tự đầu + *** + domain; tài khoản không đủ điều kiện dùng mask giả ổn định và thông báo chung. Đây là gợi ý một phần email được người dùng yêu cầu, không phải cam kết giấu toàn bộ thông tin nhận dạng.
- UI6 ô OTP, tự chuyển focus, paste/autofill6 số, Backspace/ArrowLeft/Right; nút Xác nhận mã OTP gọi POST `/api/auth/verify-reset-otp` với `{challengeId,otp}`. Sai mã vẫn ở bước OTP và ghi attempts, không hiển thị form mật khẩu. Đúng mã kiểm lại scope/email/version rồi đổi proof OTP thành hash token đặt mật khẩu ngẫu nhiên256bit; trả `{resetToken,passwordMinimum}` no-store. Không gia hạn expires_at hoặc đổi Account ở bước này.
- POST reset-password hiện nhận `{challengeId,resetToken,newPassword,confirmPassword}`. Token base64url43 ký tự chỉ trong memory của form, không query string/storage/log. Server chỉ chấp nhận HMAC có prefix reset-token sau khi verify OTP; không thể bỏ qua bước xác minh bằng cách gửi OTP trực tiếp. Token hết hạn theo challenge gốc và chỉ dùng một lần khi commit password/revoke/audit.
- Tái dùng cột `otp_hash` CHAR64 hiện hữu: trước verify lưu HMAC otp:<id>:<otp>; sau verify lưu HMAC reset-token:<id>:<token>. Prefix tách biệt, không lưu OTP hoặc token thô; không sửa V31 đã apply hoặc tạo migration/ghi DB trong lượt UX này. Resend vô hiệu cả proof/grant cũ như trước. Nếu verify đã commit nhưng response bị mất, OTP không dùng lại; xin mã mới sau hạn mức, không tự đoán reset thành công.
- Email hiển thị là email hiện được lưu trong Patient/Staff (khởi tạo lúc đăng ký/tạo tài khoản). Không có lịch sử riêng để truy lại email đăng ký gốc sau khi hồ sơ đã đổi; không tự di chuyển hoặc tạo dữ liệu email lịch sử.

Các đoạn sau mô tả phiên bản ban đầu; input `{loginName,email}` và reset trực tiếp bằng OTP không còn là hợp đồng hiện hành.

- Trang đăng nhập → Quên mật khẩu → tên đăng nhập + email hồ sơ → OTP6 số + mật khẩu mới/xác nhận → trở về đăng nhập. Form hộp thoại có hiệu ứng chung, lỗi/toast, resend đợi60 giây; không lưu OTP/mật khẩu vào browser storage.
- POST `/api/auth/forgot-password`: `{loginName,email}`. Response202/no-store `{challengeId,expiresIn:600,message}` với cùng cấu trúc/thông báo cho tài khoản tồn tại, không tồn tại, sai email, admin hoặc bị khóa. Chỉ gửi tới email hồ sơ đã khớp, không gửi trực tiếp tới địa chỉ client tùy ý. SMTP chạy bất đồng bộ ngoài transaction, queue2 workers/32 tasks, trả kết quả không phụ thuộc thời gian SMTP. Đây không phải bằng chứng mail đã được giao.
- POST `/api/auth/reset-password`: `{challengeId,otp,newPassword,confirmPassword}`. Thành công204/no-store, không tự đăng nhập. OTP sai/hết hạn/đã dùng hoặc chủ thể không còn đủ điều kiện trả400 chung; không trả loại tài khoản qua lỗi OTP. Chính sách mật khẩu giữ Patient8/Staff12, tối đa72 ký tự và72 byte UTF-8, không giống mật khẩu hiện tại.

## Transaction và bảo vệ

- Issue: khóa hạn mức theo HMAC IP rồi HMAC login → khóa Account/role/profile → kiểm email và không SYSTEM_ADMIN → vô hiệu challenge cũ khi đủ điều kiện → insert challenge. Rate cho cả yêu cầu giả: mỗi login60 giây/lần,5 lần/giờ; IP30 lần/giờ. Không tin X-Forwarded-For do client tự gửi; dùng remoteAddr. Khi chạy qua Vite/reverse proxy, nhiều người có thể chung IP hạn mức; cần cấu hình trusted proxy có chủ đích khi triển khai.
- OTP do SecureRandom, DB chỉ HMAC-SHA256 có secret tối thiểu32 byte, TTL10 phút theo SQL UTC, tối đa5 lần sai/challenge. UUID chỉ định challenge, không thay OTP. DTO toString redacted; không log/email password hoặc OTP ngoài chính thư OTP; mail failure chỉ log challenge ID/category chung. SMTP timeout/queue đầy không mở rộng quyền hoặc giả báo reset thành công.
- Redeem: đọc account_id từ challenge → khóa Account trước AuthToken theo luồng login/change hiện có → khóa challenge → kiểm OTP/TTL/attempts/consumed → kiểm lại Account ACTIVE/profile active/role không SYSTEM_ADMIN/email HMAC/Account.version snapshot. Chỉ sau đó validate policy/reuse và BCrypt. Update hash + revoke mọi AuthToken + consume mọi challenge cùng account + audit SYSTEM ACCOUNT_PASSWORD_RESET trong một transaction. Trả lỗi OTP sau transaction để counter nhập sai được commit; DB lỗi rollback toàn bộ. Đăng nhập hoặc thay đổi Account sau issue làm snapshot hết hiệu lực.
- SMTP ngoài transaction; gửi lỗi/không xác minh được thì vô hiệu challenge. Crash sau commit issue/trước gửi hoặc restart khi thư còn trong queue có thể làm OTP không tới; người dùng yêu cầu mã mới sau hạn mức. Không có job tự gửi lại hoặc lưu OTP thô để phục hồi queue. Challenge đã dùng/hết hạn có thể được dọn theo chính sách vận hành sau này; chưa bật job dọn trên main.

## Cấu hình cần điền

Sau khi V31 được kiểm chứng và áp dụng có chủ đích, điền vào `.env`:

```dotenv
SUNCARE_PASSWORD_RESET_ENABLED=true
SUNCARE_PASSWORD_RESET_SECRET=CHUOI_NGAU_NHIEN_RIENG_TOI_THIEU_32_KY_TU_ASCII
SMTP_HOST=smtp.gmail.com
SMTP_PORT=587
SMTP_USERNAME=EMAIL_GUI_CUA_BAN
SMTP_PASSWORD=APP_PASSWORD_CUA_EMAIL_GUI
SMTP_FROM=EMAIL_GUI_CUA_BAN
```

Ví dụ Gmail dùng App Password, không dùng mật khẩu đăng nhập thông thường. Secret OTP độc lập JWT/SePay/Cloudinary; không gửi secret qua chat/commit. Giữ STARTTLS bắt buộc và kiểm hostname chứng chỉ. Nhà cung cấp dùng cổng465/implicit TLS cần cấu hình mail tương ứng, không tự tắt kiểm TLS. Mặc định reset disabled; thiếu SMTP/secret hoặc bảng V31 thì trả503 an toàn. Khởi động lại backend sau khi đổi cấu hình.

Không cần URL webhook, ngrok hoặc public reset link vì nhập OTP ngay trong ứng dụng. Cần cho phép backend kết nối SMTP Internet. Chưa tự điền secret hay bật chức năng trên DB chính trong task code này.

## Gate còn lại

Chưa chạy kiểm thử theo yêu cầu hiện hành: migrate/replay/rollback trên DB thử, sai quyền/owner/admin/locked, OTP hết hạn/sai5 lần/replay, đổi role/email/version, giới hạn gửi và SMTP lỗi, concurrency với login/reset/change, UI mobile và mail thật. Compile hoặc rà cú pháp không thay các gate này. Luồng SYSTEM_ADMIN hỗ trợ riêng chưa được thiết kế/triển khai.

Tham khảo: [OWASP Forgot Password](https://cheatsheetseries.owasp.org/cheatsheets/Forgot_Password_Cheat_Sheet.html), [Spring Boot Sending Email](https://docs.spring.io/spring-boot/reference/io/email.html).
