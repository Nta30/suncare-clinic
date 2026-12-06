package com.suncare.clinic.common.exception;

import com.suncare.clinic.common.response.ApiError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(org.springframework.dao.TransientDataAccessException.class)
    public ResponseEntity<ApiError> handleConcurrentDataAccess(org.springframework.dao.TransientDataAccessException exception) {
        LOG.warn("Concurrent database operation could not complete", exception);
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ApiError("RETRYABLE_CONFLICT",
                "Dữ liệu đang được thao tác đồng thời; giao dịch chưa hoàn tất. Tải lại trạng thái hoặc thử lại cùng khóa yêu cầu (Idempotency-Key)."));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ApiError> handleDataAccess(DataAccessException exception) {
        LOG.error("Database operation failed", exception);
        return ResponseEntity.internalServerError()
                .body(new ApiError("DATABASE_ERROR", "Không thể xử lý yêu cầu do lỗi dữ liệu. Vui lòng liên hệ quản trị viên."));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiError> handleUploadLimit(jakarta.servlet.http.HttpServletRequest request) {
        if (request.getRequestURI().startsWith(request.getContextPath() + "/api/lab/")) {
            return handleClinicalUploadLimit();
        }
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(new ApiError("UPLOAD_TOO_LARGE", "Tệp tải lên vượt giới hạn dung lượng."));
    }

    private ResponseEntity<ApiError> handleClinicalUploadLimit() {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(new ApiError("IMAGE_TOO_LARGE", "Mỗi ảnh không được vượt quá 5 MiB."));
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiError> handleApiException(ApiException exception) {
        return ResponseEntity.status(exception.getStatus())
                .body(new ApiError(exception.getCode(), exception.getMessage(), java.util.Map.of(), exception.getDetails()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException exception) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors().forEach(error ->
                fieldErrors.putIfAbsent(error.getField(),
                        error.getDefaultMessage() == null ? "Không hợp lệ." : error.getDefaultMessage()));

        return ResponseEntity.badRequest()
                .body(new ApiError("VALIDATION_ERROR", "Dữ liệu gửi lên không hợp lệ.", fieldErrors));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleInvalidJson() {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiError("INVALID_JSON", "Dữ liệu JSON không hợp lệ."));
    }

    @ExceptionHandler(org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleInvalidParameter(org.springframework.web.method.annotation.MethodArgumentTypeMismatchException exception) {
        return ResponseEntity.badRequest().body(new ApiError("INVALID_PARAMETER",
                "Tham số " + exception.getName() + " sai định dạng. Kiểm tra mã số, ngày YYYY-MM-DD hoặc giá trị true/false.",
                Map.of(exception.getName(),"Sai định dạng; nhập lại giá trị hợp lệ.")));
    }
}
