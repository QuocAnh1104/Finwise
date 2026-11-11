package com.finwise.common;

import org.springframework.http.HttpStatus;

/** Mã lỗi theo API_CONTRACT §3. Thông báo mặc định có hai ngôn ngữ (Accept-Language: vi | en). */
public enum ErrorCode {
    BAD_REQUEST(HttpStatus.BAD_REQUEST, "Yêu cầu không hợp lệ", "Invalid request"),
    TOKEN_INVALID(HttpStatus.BAD_REQUEST, "Liên kết hoặc mã đã hết hạn hoặc không hợp lệ", "Token is invalid, expired or already used"),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "Bạn cần đăng nhập", "Authentication required"),
    TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "Phiên đăng nhập đã hết hạn", "Access token expired"),
    TOKEN_REVOKED(HttpStatus.UNAUTHORIZED, "Phiên đăng nhập đã kết thúc, vui lòng đăng nhập lại", "Session revoked, please sign in again"),
    AUTH_INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Email hoặc mật khẩu không đúng", "Incorrect email or password"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "Bạn không có quyền thực hiện thao tác này", "You do not have permission"),
    EMAIL_NOT_VERIFIED(HttpStatus.FORBIDDEN, "Email chưa được xác thực. Hãy kiểm tra hộp thư của bạn", "Email address is not verified"),
    ACCOUNT_LOCKED(HttpStatus.FORBIDDEN, "Tài khoản đang bị khóa hoặc vô hiệu hóa", "Account is locked or disabled"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "Không tìm thấy dữ liệu", "Resource not found"),
    EMAIL_ALREADY_EXISTS(HttpStatus.CONFLICT, "Email đã được sử dụng", "Email already registered"),
    CONFLICT(HttpStatus.CONFLICT, "Xung đột trạng thái", "Conflict"),
    PLAID_ITEM_LOGIN_REQUIRED(HttpStatus.CONFLICT, "Ngân hàng yêu cầu đăng nhập lại. Hãy kết nối lại tài khoản", "Bank requires you to sign in again"),
    DOCUMENT_BUSY(HttpStatus.CONFLICT, "Tài liệu đang được xử lý", "Document is being processed"),
    PAYLOAD_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "Tệp tải lên quá lớn", "Uploaded file is too large"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Định dạng tệp không được hỗ trợ", "Unsupported file type"),
    VALIDATION_ERROR(HttpStatus.UNPROCESSABLE_ENTITY, "Dữ liệu chưa hợp lệ", "Validation failed"),
    MFA_CODE_INVALID(HttpStatus.UNPROCESSABLE_ENTITY, "Mã xác thực không đúng hoặc đã hết hạn", "Verification code is invalid or expired"),
    PAYMENT_EXCEEDS_BALANCE(HttpStatus.UNPROCESSABLE_ENTITY, "Số tiền thanh toán lớn hơn dư nợ", "Payment exceeds remaining balance"),
    INSUFFICIENT_DATA(HttpStatus.UNPROCESSABLE_ENTITY, "Chưa đủ dữ liệu để tính", "Not enough data"),
    SPEECH_NOT_RECOGNIZED(HttpStatus.UNPROCESSABLE_ENTITY, "Không nhận dạng được giọng nói, bạn hãy nhập bằng bàn phím", "Speech could not be recognized"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Bạn thao tác quá nhanh, vui lòng thử lại sau", "Too many requests"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Đã có lỗi xảy ra, vui lòng thử lại", "Unexpected error"),
    PLAID_UNAVAILABLE(HttpStatus.BAD_GATEWAY, "Ngân hàng hoặc Plaid đang không phản hồi, vui lòng thử lại", "Bank provider unavailable"),
    LLM_UNAVAILABLE(HttpStatus.BAD_GATEWAY, "Trợ lý đang bận, thử lại sau", "Assistant is unavailable, try again later");

    private final HttpStatus status;
    private final String vi;
    private final String en;

    ErrorCode(HttpStatus status, String vi, String en) {
        this.status = status;
        this.vi = vi;
        this.en = en;
    }

    public HttpStatus status() {
        return status;
    }

    public String message() {
        return "en".equals(Lang.current()) ? en : vi;
    }
}
