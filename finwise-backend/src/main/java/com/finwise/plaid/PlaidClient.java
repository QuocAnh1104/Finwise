package com.finwise.plaid;

import com.finwise.plaid.PlaidModels.Exchange;
import com.finwise.plaid.PlaidModels.Institution;
import com.finwise.plaid.PlaidModels.LinkToken;
import com.finwise.plaid.PlaidModels.PlaidAccount;
import com.finwise.plaid.PlaidModels.PlaidLiability;
import com.finwise.plaid.PlaidModels.PlaidRecurring;
import com.finwise.plaid.PlaidModels.SyncPage;

import java.util.List;

/**
 * Bọc các API Plaid dùng trong hệ thống (BACKEND_MODULES_AND_APIS §5). Hai cài đặt:
 * {@link RealPlaidClient} (sandbox / production) và {@link MockPlaidClient} (dữ liệu giả lập VND).
 * Mọi lỗi được ném dưới dạng {@link PlaidException}.
 */
public interface PlaidClient {

    /** /link/token/create; {@code accessToken} khác null = chế độ update (kết nối lại). */
    LinkToken createLinkToken(String userId, String accessToken);

    /** /item/public_token/exchange */
    Exchange exchangePublicToken(String publicToken);

    Institution institution(String institutionId, String fallbackName);

    /** /accounts/get (số dư lưu cache của Plaid) */
    List<PlaidAccount> accounts(String accessToken);

    /** /accounts/balance/get (số dư thời gian thực) */
    List<PlaidAccount> balances(String accessToken);

    /** /transactions/sync theo cursor */
    SyncPage transactionsSync(String accessToken, String cursor);

    /** /transactions/recurring/get — null nếu nhà cung cấp không hỗ trợ (bản giả lập tự phát hiện). */
    List<PlaidRecurring> recurring(String accessToken);

    /** /liabilities/get — danh sách rỗng nếu Item không có sản phẩm liabilities. */
    List<PlaidLiability> liabilities(String accessToken);

    /** /item/remove */
    void removeItem(String accessToken);

    /** Kiểm tra header Plaid-Verification của webhook. */
    boolean verifyWebhook(String body, String verificationHeader);

    /**
     * /sandbox/public_token/create — chỉ dùng khi phát triển (bỏ qua giao diện Plaid Link).
     * Plaid thật dùng người dùng sandbox "user_transactions_dynamic" (≈ 90 ngày giao dịch, có giao dịch mới mỗi ngày).
     */
    String sandboxPublicToken(String institutionId);

    /** /sandbox/item/reset_login — giả lập ngân hàng yêu cầu đăng nhập lại (ITEM_LOGIN_REQUIRED). */
    void sandboxResetLogin(String accessToken);

    boolean mock();

    String mode();
}
