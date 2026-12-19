# Suncare Clinic — Web

## Phạm vi đích R01

React JavaScript/Vite, Tailwind CSS v4 và Font Awesome. Website đặt lịch khám trực tiếp và phục vụ nhân viên theo quyền. Không khám online/slot/hold/video/LiveKit hoặc quản lý/thực hiện hoàn tiền. Giữ CASH và MoMo qua QR trên hóa đơn in phí khám trực tiếp/CLS, Cloudinary avatar, ảnh CLS SQL, đơn thuốc và hồ sơ bệnh án.

R06.a đã gỡ module/caller/menu Web đặt khám online, video, hoàn tiền và dependency LiveKit. Đặt trực tiếp không cần chọn phương thức; lịch bác sĩ, lịch khoa, phòng và giá gọi hợp đồng ONSITE/LAB hiện hành. Metadata hình thức trong hồ sơ khám lịch sử vẫn được giữ đúng dữ liệu cũ. Android, schema, cấu hình Backend và test lịch sử còn theo các bước riêng; không coi toàn repository đã sạch. Xem [nghiệp vụ](../docs/01-nghiep-vu.md), [tiến độ và kế hoạch R02–R08](../docs/implementation/PROGRESS.md), [schema](../docs/database/SCHEMA_PLAN.md). Audit SC01 là ảnh chụp phạm vi cũ, không ghi đè quyết định R01.

## Chạy tại frontend/

```powershell
npm ci
npm run dev
npm run lint
npm run build
```

Vite chạy cổng 5173, `/api` proxy backend cổng 8080. Backend Java 21 cần cấu hình local hợp lệ; secret chỉ env/file ignored, không ghi vào frontend. Không tự bật Flyway hoặc scheduler khi kiểm thử. R07.a.1 đã nâng DB thử lên V28, mở khóa cột QR V27; DB chính chưa được đồng bộ trong các lượt này. Kết quả R00/V25 là lịch sử, không phải hiện trạng DB thử.

R03.b: bác sĩ phụ trách hoặc thu ngân mở chi tiết hóa đơn đã phát hành, chọn “Chuẩn bị QR MoMo” rồi in. Bản in lấy lại số dư/QR từ API trước khi in, ghi rõ hạn; không có nút xác nhận demo hoặc redirect thanh toán trong luồng hóa đơn. Thu ngân dùng “Đối soát MoMo” để tải số dư thật; kết quả một request không được coi là cả hóa đơn đã trả đủ. Xem [hợp đồng API và giới hạn](../docs/implementation/BILLING_MOMO_API.md). Browser/API thử với provider spy không thay nghiệm thu MoMo Sandbox.

QR/redirect/ảnh chụp không xác nhận đã thu. Callback/đối soát backend phải xác minh và chống trùng. Dòng hóa đơn CLS đã trả bị hết hạn giữ nguyên, hiển thị CLS hết hạn/hủy theo quyết định F02. MoMo muộn được phân bổ khi invoice còn đủ điều kiện; phần thừa/không phân bổ giữ thực thu để đối soát và xử lý ngoài hệ thống theo docs01, không thêm module ngoại lệ; không dùng luồng hoàn tiền cũ làm phương án thay thế.
