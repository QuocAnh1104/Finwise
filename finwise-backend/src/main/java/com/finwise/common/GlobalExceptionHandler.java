package com.finwise.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finwise.service.AuditService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Mọi lỗi trả về {@code {"error": {code, message, details?, requestId}}} (API_CONTRACT §1). */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    private final AuditService audit;

    public GlobalExceptionHandler(AuditService audit) {
        this.audit = audit;
    }

    public static Map<String, Object> body(ErrorCode code, String message, List<Map<String, Object>> details) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code.name());
        error.put("message", message == null ? code.message() : message);
        if (details != null && !details.isEmpty()) {
            error.put("details", details);
        }
        error.put("requestId", RequestIdFilter.current());
        return Map.of("error", error);
    }

    /** Ghi lỗi trực tiếp ra response (dùng trong filter bảo mật). */
    public static void write(HttpServletResponse response, ObjectMapper mapper, ErrorCode code, String message) throws IOException {
        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        mapper.writeValue(response.getOutputStream(), body(code, message, null));
    }

    private static ResponseEntity<Object> respond(ErrorCode code, String message, List<Map<String, Object>> details) {
        return ResponseEntity.status(code.status()).contentType(MediaType.APPLICATION_JSON).body(body(code, message, details));
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Object> api(ApiException e) {
        ResponseEntity.BodyBuilder b = ResponseEntity.status(e.code().status()).contentType(MediaType.APPLICATION_JSON);
        e.headers().forEach(b::header);
        return b.body(body(e.code(), e.getMessage(), e.details()));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class, MissingRequestHeaderException.class,
            MissingServletRequestPartException.class})
    public ResponseEntity<Object> badRequest(Exception e) {
        String msg = e instanceof MissingServletRequestParameterException m
                ? Lang.t("Thiếu tham số " + m.getParameterName(), "Missing parameter " + m.getParameterName())
                : e instanceof MissingServletRequestPartException p
                ? Lang.t("Thiếu trường " + p.getRequestPartName(), "Missing part " + p.getRequestPartName())
                : e instanceof MethodArgumentTypeMismatchException t
                ? Lang.t("Tham số " + t.getName() + " không hợp lệ", "Invalid parameter " + t.getName())
                : null;
        return respond(ErrorCode.BAD_REQUEST, msg, null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Object> invalid(MethodArgumentNotValidException e) {
        List<Map<String, Object>> details = e.getBindingResult().getFieldErrors().stream()
                .map(f -> Checks.detail(f.getField(), "INVALID_FORMAT", f.getDefaultMessage()))
                .toList();
        return respond(ErrorCode.VALIDATION_ERROR, null, details);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Object> tooLarge(MaxUploadSizeExceededException e) {
        return respond(ErrorCode.PAYLOAD_TOO_LARGE, null, null);
    }

    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<Object> multipart(MultipartException e) {
        return respond(ErrorCode.BAD_REQUEST, Lang.t("Yêu cầu phải là multipart/form-data", "Expected multipart/form-data"), null);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Object> mediaType(HttpMediaTypeNotSupportedException e) {
        return respond(ErrorCode.UNSUPPORTED_MEDIA_TYPE, null, null);
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<Object> notAcceptable(HttpMediaTypeNotAcceptableException e) {
        return respond(ErrorCode.BAD_REQUEST, Lang.t("Định dạng Accept không được hỗ trợ", "Unsupported Accept header"), null);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Object> method(HttpRequestMethodNotSupportedException e) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).contentType(MediaType.APPLICATION_JSON)
                .body(body(ErrorCode.BAD_REQUEST, Lang.t("Phương thức không được hỗ trợ", "Method not allowed"), null));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Object> noResource(NoResourceFoundException e) {
        return respond(ErrorCode.NOT_FOUND, null, null);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Object> denied(AccessDeniedException e) {
        return respond(ErrorCode.FORBIDDEN, null, null);
    }

    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void clientGone(AsyncRequestNotUsableException e) {
        // client đã đóng kết nối (SSE) — không cần trả gì
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> unexpected(Exception e, HttpServletRequest request) {
        log.error("Lỗi không mong đợi tại {} {}", request.getMethod(), request.getRequestURI(), e);
        audit.systemError(request, e);
        return respond(ErrorCode.INTERNAL_ERROR, null, null);
    }
}
