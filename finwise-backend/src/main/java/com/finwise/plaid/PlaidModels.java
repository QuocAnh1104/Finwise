package com.finwise.plaid;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Dữ liệu Plaid đã đọc ra (giữ quy ước của Plaid: amount dương = tiền ra). */
public final class PlaidModels {

    private PlaidModels() {
    }

    public record LinkToken(String linkToken, Instant expiration) {
    }

    public record Exchange(String accessToken, String itemId, String institutionId) {
    }

    public record Institution(String id, String name, String logoUrl) {
    }

    public record PlaidAccount(String accountId, String name, String mask, String type, String subtype,
                               Double current, Double available, Double limit, String currency) {
    }

    public record PlaidTxn(String transactionId, String accountId, double amount, String currency, LocalDate date,
                           Instant datetime, String name, String merchantName, boolean pending,
                           String pendingTransactionId, String pfcPrimary, String pfcDetailed) {
    }

    /** @param updateStatus transactions_update_status của Plaid: NOT_READY | INITIAL_UPDATE_COMPLETE | HISTORICAL_UPDATE_COMPLETE */
    public record SyncPage(List<PlaidTxn> added, List<PlaidTxn> modified, List<String> removed,
                           String nextCursor, boolean hasMore, String updateStatus) {
        public boolean notReady() {
            // Plaid trả next_cursor rỗng khi Item mới chưa lấy xong giao dịch
            return "NOT_READY".equals(updateStatus) || (added.isEmpty() && (nextCursor == null || nextCursor.isBlank()));
        }
    }

    /** Luồng chi định kỳ từ /transactions/recurring/get (outflow_streams). */
    public record PlaidRecurring(String streamId, String accountId, String merchantName, String frequency,
                                 double averageAmount, String currency, LocalDate lastDate, LocalDate predictedNextDate,
                                 boolean active, String pfcPrimary, List<String> transactionIds) {
    }

    /** Khoản nợ từ /liabilities/get: kind = credit | student | mortgage. */
    public record PlaidLiability(String accountId, String kind, String name, String lender, double balance,
                                 Double originalPrincipal, Double creditLimit, double interestRate,
                                 Double minimumPayment, LocalDate nextDueDate, LocalDate originationDate,
                                 Integer termMonths, String currency) {
    }
}
