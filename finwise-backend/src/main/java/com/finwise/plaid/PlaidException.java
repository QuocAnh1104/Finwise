package com.finwise.plaid;

import com.finwise.common.ApiException;
import com.finwise.common.ErrorCode;

/** Lỗi từ Plaid / ngân hàng; {@link #toApi()} ánh xạ sang mã lỗi của API_CONTRACT. */
public class PlaidException extends RuntimeException {

    public static final String LOGIN_REQUIRED = "ITEM_LOGIN_REQUIRED";

    private final String plaidCode;

    public PlaidException(String plaidCode, String message) {
        super(message, null, false, false);
        this.plaidCode = plaidCode;
    }

    public String plaidCode() {
        return plaidCode;
    }

    public boolean loginRequired() {
        return LOGIN_REQUIRED.equals(plaidCode) || "PENDING_EXPIRATION".equals(plaidCode)
                || "ITEM_LOCKED".equals(plaidCode) || "USER_PERMISSION_REVOKED".equals(plaidCode);
    }

    public ApiException toApi() {
        return new ApiException(loginRequired() ? ErrorCode.PLAID_ITEM_LOGIN_REQUIRED : ErrorCode.PLAID_UNAVAILABLE);
    }
}
