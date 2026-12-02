package com.suncare.clinic.modules.media.service;

import com.suncare.clinic.common.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;

@Component
public class ClinicalImageValidator {
    private final ClinicalMediaPolicy policy;
    public ClinicalImageValidator(ClinicalMediaPolicy policy) { this.policy = policy; }

    public Image validate(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > policy.maxBytes) throw invalid("Ảnh phải có nội dung và không vượt quá 5 MiB.");
        String name = file.getOriginalFilename();
        if (name == null || name.length() > 255 || name.contains("/") || name.contains("\\") || name.chars().anyMatch(c -> c < 32)) throw invalid("Tên tệp không hợp lệ.");
        String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (!Set.of("jpg", "jpeg", "png").contains(extension)) throw invalid("Chỉ nhận ảnh JPG, JPEG hoặc PNG.");
        String format = extension.equals("png") ? "png" : "jpg";
        String mime = format.equals("png") ? "image/png" : "image/jpeg";
        if (!mime.equalsIgnoreCase(file.getContentType())) throw invalid("Định dạng tệp không khớp nội dung ảnh.");
        try (var stream = ImageIO.createImageInputStream(new ByteArrayInputStream(file.getBytes()))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw invalid("Tệp không phải ảnh hợp lệ.");
            var reader = readers.next();
            try {
                reader.setInput(stream);
                String decoded = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!(format.equals("jpg") ? decoded.equals("jpeg") || decoded.equals("jpg") : decoded.equals("png"))) throw invalid("Nội dung ảnh không khớp phần mở rộng.");
                // Bound decoded memory independently of compressed bytes (decompression bombs).
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 1 || height < 1 || (long) width * height > 25000000) throw invalid("Ảnh vượt giới hạn an toàn 25 triệu điểm ảnh.");
                var image = reader.read(0);
                var output = new ByteArrayOutputStream();
                if (image == null || !ImageIO.write(image, format, output)) throw invalid("Không giải mã được ảnh.");
                byte[] bytes = output.toByteArray(); // Re-encode to strip EXIF and non-image payloads.
                if (bytes.length > policy.maxBytes) throw invalid("Ảnh sau xử lý vượt quá 5 MiB.");
                return new Image(name, format, mime, bytes,
                        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
            } finally { reader.dispose(); }
        } catch (ApiException failure) { throw failure; }
        catch (Exception failure) { throw invalid("Không đọc được ảnh JPG/PNG hợp lệ."); }
    }

    private ApiException invalid(String message) { return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CLINICAL_IMAGE", message); }
    public record Image(String name, String format, String mime, byte[] bytes, String hash) { }
}
