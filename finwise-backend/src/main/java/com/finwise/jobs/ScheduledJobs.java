package com.finwise.jobs;

import com.finwise.common.Times;
import com.finwise.entity.BankConnection;
import com.finwise.entity.User;
import com.finwise.entity.UserPreference;
import com.finwise.repo.BankConnectionRepo;
import com.finwise.repo.EmailTokenRepo;
import com.finwise.repo.MfaChallengeRepo;
import com.finwise.repo.SessionRepo;
import com.finwise.repo.UserPreferenceRepo;
import com.finwise.repo.UserRepo;
import com.finwise.service.AlertEngine;
import com.finwise.service.FinanceHealthService;
import com.finwise.service.IdempotencyService;
import com.finwise.service.InsightService;
import com.finwise.service.ReportService;
import com.finwise.service.SyncService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Công việc nền theo lịch (BACKEND_MODULES_AND_APIS §6), giờ Việt Nam. */
@Slf4j
@Component
public class ScheduledJobs {

    private static final String VN = "Asia/Ho_Chi_Minh";

    private final BankConnectionRepo connections;
    private final UserRepo users;
    private final UserPreferenceRepo preferences;
    private final SessionRepo sessions;
    private final EmailTokenRepo emailTokens;
    private final MfaChallengeRepo challenges;
    private final SyncService sync;
    private final AlertEngine alerts;
    private final InsightService insights;
    private final FinanceHealthService health;
    private final ReportService reports;
    private final IdempotencyService idempotency;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ScheduledJobs(BankConnectionRepo connections, UserRepo users, UserPreferenceRepo preferences, SessionRepo sessions,
                         EmailTokenRepo emailTokens, MfaChallengeRepo challenges, SyncService sync, AlertEngine alerts,
                         InsightService insights, FinanceHealthService health, ReportService reports, IdempotencyService idempotency,
                         TransactionTemplate tx, Clock clock) {
        this.connections = connections;
        this.users = users;
        this.preferences = preferences;
        this.sessions = sessions;
        this.emailTokens = emailTokens;
        this.challenges = challenges;
        this.sync = sync;
        this.alerts = alerts;
        this.insights = insights;
        this.health = health;
        this.reports = reports;
        this.idempotency = idempotency;
        this.tx = tx;
        this.clock = clock;
    }

    private static Duration frequency(String f) {
        return switch (f == null ? "6h" : f) {
            case "1h" -> Duration.ofHours(1);
            case "12h" -> Duration.ofHours(12);
            case "24h" -> Duration.ofHours(24);
            default -> Duration.ofHours(6);
        };
    }

    /** JOB-01 / JOB-03: đồng bộ giao dịch + số dư theo tần suất người dùng chọn. */
    @Scheduled(fixedDelay = 15 * 60_000, initialDelay = 5 * 60_000)
    public void autoSync() {
        Map<String, UserPreference> prefs = preferences.findAll().stream()
                .collect(Collectors.toMap(UserPreference::getUserId, Function.identity()));
        Instant now = clock.instant();
        for (BankConnection c : connections.allConnected()) {
            if ("login_required".equals(c.getStatus()) || sync.isRunning(c.getId())) {
                continue;
            }
            Duration every = frequency(prefs.containsKey(c.getUserId()) ? prefs.get(c.getUserId()).getSyncFrequency() : "6h");
            if (c.getLastSyncedAt() == null || c.getLastSyncedAt().plus(every).isBefore(now)) {
                try {
                    sync.syncConnection(c.getId(), false);
                } catch (Exception e) {
                    log.debug("Tự động đồng bộ {} lỗi: {}", c.getId(), e.getMessage());
                }
            }
        }
    }

    /** JOB-02: ảnh chụp số dư hằng ngày lúc 00:05. */
    @Scheduled(cron = "0 5 0 * * *", zone = VN)
    public void balanceSnapshots() {
        for (BankConnection c : connections.allConnected()) {
            tx.executeWithoutResult(s -> sync.snapshotBalances(c.getId()));
        }
    }

    /** JOB-04 (quét định kỳ): ngân sách và số dư thấp có hiệu lực tối đa 15 phút sau khi đổi cài đặt. */
    @Scheduled(fixedDelay = 15 * 60_000, initialDelay = 2 * 60_000)
    public void alertScan() {
        for (String userId : connections.allConnected().stream().map(BankConnection::getUserId).distinct().toList()) {
            try {
                alerts.evaluate(userId, List.of(), false);
            } catch (Exception e) {
                log.debug("Quét cảnh báo lỗi: {}", e.getMessage());
            }
        }
    }

    /** JOB-05: nhắc thanh toán nợ 08:00. */
    @Scheduled(cron = "0 0 8 * * *", zone = VN)
    public void debtReminders() {
        for (User u : users.findAll()) {
            if ("user".equals(u.getRole()) && "active".equals(u.getStatus())) {
                try {
                    alerts.reminders(u.getId());
                } catch (Exception e) {
                    log.debug("Nhắc nợ lỗi: {}", e.getMessage());
                }
            }
        }
    }

    /** JOB-07: nhận định AI cho Tổng quan lúc 06:00. */
    @Scheduled(cron = "0 0 6 * * *", zone = VN)
    public void dailyInsights() {
        for (String userId : connections.allConnected().stream().map(BankConnection::getUserId).distinct().toList()) {
            try {
                insights.generateDaily(userId);
            } catch (Exception e) {
                log.debug("Tạo nhận định lỗi: {}", e.getMessage());
            }
        }
    }

    /** JOB-08: chụp Net Worth lúc 00:15. */
    @Scheduled(cron = "0 15 0 * * *", zone = VN)
    public void netWorth() {
        health.snapshotAll();
    }

    /** JOB-11: dọn báo cáo hết hạn mỗi giờ. */
    @Scheduled(cron = "0 0 * * * *", zone = VN)
    public void cleanupReports() {
        reports.cleanupExpired();
        idempotency.cleanup();
    }

    /** JOB-12: dọn token và phiên hết hạn lúc 03:00. */
    @Scheduled(cron = "0 0 3 * * *", zone = VN)
    public void cleanupTokens() {
        Instant now = clock.instant();
        tx.executeWithoutResult(s -> {
            emailTokens.deleteExpired(now);
            challenges.deleteExpired(now);
            sessions.deleteStale(now.minus(Duration.ofDays(1)));
        });
        log.info("Đã dọn token / phiên hết hạn ({})", Times.today(clock));
    }
}
