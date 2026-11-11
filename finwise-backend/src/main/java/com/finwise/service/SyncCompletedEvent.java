package com.finwise.service;

import java.time.Instant;
import java.util.List;

/**
 * Phát ra sau mỗi lần đồng bộ giao dịch / số dư thành công: M6 đánh giá cảnh báo (JOB-04), M4 xóa cache Tổng quan,
 * M5 đồng bộ liabilities khi là lần đầu.
 *
 * @param newTransactionIds giao dịch mới được thêm trong lần đồng bộ này (để phát hiện bất thường)
 */
public record SyncCompletedEvent(String userId, String connectionId, Instant startedAt, List<String> newTransactionIds,
                                 boolean initial) {
}
