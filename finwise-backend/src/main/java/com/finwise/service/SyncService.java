package com.finwise.service;

import com.finwise.common.Text;
import com.finwise.common.Times;
import com.finwise.entity.Account;
import com.finwise.entity.BankConnection;
import com.finwise.entity.Category;
import com.finwise.entity.SyncJob;
import com.finwise.entity.Txn;
import com.finwise.plaid.PlaidClient;
import com.finwise.plaid.PlaidException;
import com.finwise.plaid.PlaidModels.PlaidAccount;
import com.finwise.plaid.PlaidModels.PlaidRecurring;
import com.finwise.plaid.PlaidModels.PlaidTxn;
import com.finwise.plaid.PlaidModels.SyncPage;
import com.finwise.plaid.TokenVault;
import com.finwise.repo.AccountRepo;
import com.finwise.repo.BankConnectionRepo;
import com.finwise.repo.SyncJobRepo;
import com.finwise.repo.TxnRepo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * TransactionSyncService (M3) + BalanceService (M2): đồng bộ /transactions/sync theo cursor (added / modified / removed,
 * pending → posted), chuẩn hóa (đảo dấu, VND, merchant, danh mục), số dư, ảnh chụp số dư, giao dịch định kỳ.
 * Một kết nối chỉ có một lần đồng bộ chạy cùng lúc. Chạy lại nhiều lần cho cùng kết quả (idempotent).
 */
@Slf4j
@Service
public class SyncService {

    private final BankConnectionRepo connections;
    private final AccountRepo accounts;
    private final TxnRepo txns;
    private final SyncJobRepo jobs;
    private final PlaidClient plaid;
    private final TokenVault vault;
    private final CategoryService categories;
    private final RecurringService recurring;
    private final CurrencyConverter fx;
    private final NotificationService notifications;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final JdbcTemplate jdbc;
    private final ExecutorService executor;
    private final Clock clock;
    private final Map<String, Boolean> running = new ConcurrentHashMap<>();

    public SyncService(BankConnectionRepo connections, AccountRepo accounts, TxnRepo txns, SyncJobRepo jobs, PlaidClient plaid,
                       TokenVault vault, CategoryService categories, RecurringService recurring, CurrencyConverter fx,
                       NotificationService notifications, AuditService audit, ApplicationEventPublisher events,
                       TransactionTemplate tx, JdbcTemplate jdbc, ExecutorService backgroundExecutor, Clock clock) {
        this.connections = connections;
        this.accounts = accounts;
        this.txns = txns;
        this.jobs = jobs;
        this.plaid = plaid;
        this.vault = vault;
        this.categories = categories;
        this.recurring = recurring;
        this.fx = fx;
        this.notifications = notifications;
        this.audit = audit;
        this.events = events;
        this.tx = tx;
        this.jdbc = jdbc;
        this.executor = backgroundExecutor;
        this.clock = clock;
    }

    public String accessToken(BankConnection c) {
        return vault.decrypt(c.getAccessTokenEnc());
    }

    // ---------- TX-08 ----------

    /** Tạo (hoặc trả lại) job đồng bộ thủ công và chạy nền. */
    public SyncJob startJob(String userId, String connectionId) {
        synchronized (("sync-job:" + userId).intern()) {
            Optional<SyncJob> runningJob = jobs.findFirstByUserIdAndStatusOrderByStartedAtDesc(userId, "running")
                    .filter(j -> j.getStartedAt().isAfter(clock.instant().minus(Duration.ofMinutes(10))))
                    .filter(j -> connectionId == null || connectionId.equals(j.getConnectionId()) || j.getConnectionId() == null);
            if (runningJob.isPresent()) {
                return runningJob.get();
            }
            SyncJob job = new SyncJob();
            job.setUserId(userId);
            job.setConnectionId(connectionId);
            job.setStatus("running");
            job.setStartedAt(clock.instant());
            SyncJob saved = tx.execute(s -> jobs.save(job));
            executor.submit(() -> runJob(saved.getId(), userId, connectionId));
            return saved;
        }
    }

    private void runJob(String jobId, String userId, String connectionId) {
        String error = null;
        List<BankConnection> list = connectionId == null ? connections.connected(userId)
                : connections.findByIdAndUserId(connectionId, userId).map(List::of).orElse(List.of());
        for (BankConnection c : list) {
            try {
                syncConnection(c.getId(), false);
            } catch (Exception e) {
                error = e instanceof PlaidException p ? p.plaidCode() : e.getClass().getSimpleName();
            }
        }
        String err = error;
        tx.executeWithoutResult(s -> jobs.findById(jobId).ifPresent(j -> {
            j.setStatus(err == null ? "done" : "failed");
            j.setError(err);
            j.setFinishedAt(clock.instant());
        }));
    }

    /** Đồng bộ lại sau {@code delayMs} (Plaid thật trả lịch sử theo 2 đợt). */
    public void resyncLater(String connectionId, long delayMs) {
        if (plaid.mock()) {
            return;
        }
        executor.submit(() -> {
            sleep(delayMs);
            try {
                syncConnection(connectionId, false);
            } catch (Exception e) {
                log.debug("Đồng bộ lại thất bại: {}", e.getMessage());
            }
        });
    }

    /** Đồng bộ lần đầu sau BANK-02 (chạy nền, FE xem tiến độ bằng BANK-05). */
    public void startInitialSync(String connectionId) {
        executor.submit(() -> {
            try {
                syncConnection(connectionId, true);
                if (!plaid.mock()) {
                    // Plaid lấy lịch sử theo 2 đợt (INITIAL → HISTORICAL); đồng bộ lại sau 30 giây để lấy phần còn lại
                    // và giao dịch định kỳ (/transactions/recurring/get cần đủ lịch sử)
                    sleep(30_000);
                    syncConnection(connectionId, false);
                }
            } catch (Exception e) {
                log.warn("Đồng bộ lần đầu thất bại cho kết nối {}: {}", connectionId, e.getMessage());
            }
        });
    }

    /**
     * Đồng bộ đầy đủ một kết nối: tài khoản + số dư → giao dịch → định kỳ. Ném PlaidException nếu ngân hàng lỗi
     * (đã cập nhật trạng thái kết nối).
     */
    public void syncConnection(String connectionId, boolean initial) {
        if (running.putIfAbsent(connectionId, Boolean.TRUE) != null) {
            return; // đang chạy: không chạy trùng
        }
        Instant started = clock.instant();
        BankConnection c0 = connections.findById(connectionId).orElse(null);
        if (c0 == null || c0.disconnected()) {
            running.remove(connectionId);
            return;
        }
        String userId = c0.getUserId();
        try {
            progress(connectionId, "syncing", "accounts", 10);
            String token = accessToken(c0);
            List<PlaidAccount> plaidAccounts = plaid.accounts(token);
            tx.executeWithoutResult(s -> upsertAccounts(connectionId, plaidAccounts));
            progress(connectionId, "syncing", "transactions", 30);

            List<String> newIds = new ArrayList<>();
            int imported = 0;
            String cursor = c0.getSyncCursor() == null || c0.getSyncCursor().isBlank() ? null : c0.getSyncCursor();
            boolean more = true;
            int pages = 0;
            int waits = 0;
            while (more && pages++ < 50) {
                SyncPage page = plaid.transactionsSync(token, cursor);
                // Item mới: Plaid cần vài giây để lấy giao dịch từ ngân hàng (transactions_update_status = NOT_READY)
                if (page.notReady() && waits++ < 20) {
                    log.debug("Plaid chưa sẵn sàng giao dịch cho kết nối {} ({}), chờ 3 giây", connectionId, page.updateStatus());
                    pages--;
                    sleep(3000);
                    continue;
                }
                String nextCursor = page.nextCursor();
                List<String> added = tx.execute(s -> applyPage(connectionId, page, nextCursor));
                newIds.addAll(added);
                imported += added.size();
                cursor = nextCursor;
                more = page.hasMore();
                progress(connectionId, "syncing", "transactions", Math.min(70, 30 + pages * 10));
            }
            progress(connectionId, "syncing", "recurring", 80);
            List<PlaidRecurring> streams = null;
            try {
                streams = plaid.recurring(token);
            } catch (PlaidException e) {
                log.debug("Không lấy được recurring từ Plaid ({}), tự phát hiện", e.plaidCode());
            }
            List<PlaidRecurring> s0 = streams;
            if (s0 != null && !s0.isEmpty()) {
                Map<String, Account> byPlaid = accounts.findByConnectionId(connectionId).stream()
                        .collect(Collectors.toMap(Account::getPlaidAccountId, Function.identity(), (a, b) -> a));
                recurring.applyPlaid(userId, s0, byPlaid);
            } else {
                recurring.detect(userId);
            }
            int importedTotal = imported;
            tx.executeWithoutResult(s -> {
                BankConnection c = connections.findById(connectionId).orElseThrow();
                c.setStatus("healthy");
                c.setSyncStatus("synced");
                c.setSyncPhase("done");
                c.setSyncPercent(100);
                c.setLastError(null);
                c.setLastSyncedAt(clock.instant());
                c.setImportedTransactions(c.getImportedTransactions() + importedTotal);
                snapshotBalances(connectionId);
            });
            if (initial) {
                backfillSnapshots(connectionId);
            }
            audit.info(userId, "bank.sync", "Đồng bộ " + c0.getInstitutionName() + ": " + importedTotal + " giao dịch mới");
            events.publishEvent(new SyncCompletedEvent(userId, connectionId, started, newIds, initial));
        } catch (PlaidException e) {
            markError(connectionId, e);
            audit.error(userId, "bank.sync", "Đồng bộ giao dịch thất bại",
                    Map.of("request", Map.of("method", "POST", "path", "/api/v1/sync", "body", Map.of("connectionId", connectionId)),
                            "response", Map.of("status", e.loginRequired() ? 409 : 502,
                                    "error", Map.of("code", e.loginRequired() ? "PLAID_ITEM_LOGIN_REQUIRED" : "PLAID_UNAVAILABLE"))));
            throw e;
        } catch (RuntimeException e) {
            log.error("Lỗi đồng bộ kết nối {}", connectionId, e);
            markError(connectionId, new PlaidException("SYNC_FAILED", e.getMessage()));
            throw e;
        } finally {
            running.remove(connectionId);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public boolean isRunning(String connectionId) {
        return running.containsKey(connectionId);
    }

    private void progress(String connectionId, String status, String phase, int percent) {
        tx.executeWithoutResult(s -> connections.findById(connectionId).ifPresent(c -> {
            if (!"login_required".equals(c.getSyncStatus()) || "syncing".equals(status)) {
                c.setSyncStatus(status);
            }
            c.setSyncPhase(phase);
            c.setSyncPercent(percent);
        }));
    }

    /** Lỗi từ ngân hàng: ITEM_LOGIN_REQUIRED → "Cần kết nối lại" + thông báo cho người dùng. */
    public void markError(String connectionId, PlaidException e) {
        tx.executeWithoutResult(s -> connections.findById(connectionId).ifPresent(c -> {
            if (e.loginRequired()) {
                boolean changed = !"login_required".equals(c.getStatus());
                c.setStatus("login_required");
                c.setSyncStatus("login_required");
                c.setLastError(e.plaidCode());
                if (changed) {
                    String mask = accounts.findByConnectionId(c.getId()).stream().map(Account::getMask).filter(m -> m != null).findFirst().orElse("");
                    notifications.publish(c.getUserId(), "reconnect:" + c.getId() + ":" + Times.today(clock), "reminder", "warning",
                            "Cần kết nối lại " + c.getInstitutionName(),
                            c.getInstitutionName() + (mask.isEmpty() ? "" : " ****" + mask) + " yêu cầu đăng nhập lại để tiếp tục đồng bộ",
                            new NotificationService.Target("account", c.getId(), "/accounts"));
                }
            } else {
                c.setStatus("error");
                c.setSyncStatus("error");
                c.setLastError(e.plaidCode());
            }
            c.setSyncPhase(null);
        }));
    }

    /** Cập nhật hoặc tạo tài khoản từ dữ liệu Plaid (chỉ các tài khoản đã thuộc kết nối hoặc mới). */
    void upsertAccounts(String connectionId, List<PlaidAccount> list) {
        BankConnection c = connections.findById(connectionId).orElseThrow();
        Instant now = clock.instant();
        Map<String, Account> existing = accounts.findByConnectionId(connectionId).stream()
                .collect(Collectors.toMap(Account::getPlaidAccountId, Function.identity(), (a, b) -> a));
        boolean restrict = !existing.isEmpty();
        for (PlaidAccount p : list) {
            Account a = existing.get(p.accountId());
            if (a == null) {
                if (restrict) {
                    continue; // người dùng không chọn tài khoản này khi liên kết
                }
                a = new Account();
                a.setUserId(c.getUserId());
                a.setConnectionId(connectionId);
                a.setPlaidAccountId(p.accountId());
                a.setCreatedAt(now);
            }
            applyAccount(a, c.getInstitutionName(), p);
            a.setLastSyncedAt(now);
            accounts.save(a);
        }
    }

    public void applyAccount(Account a, String institutionName, PlaidAccount p) {
        a.setInstitutionName(institutionName);
        a.setName(p.name());
        a.setMask(p.mask());
        a.setType(mapType(p.type()));
        a.setSubtype(mapSubtype(p.subtype()));
        a.setCurrentBalance(p.current() == null ? 0 : fx.toVnd(p.current(), p.currency()));
        a.setAvailableBalance(fx.toVndOrNull(p.available(), p.currency()));
        a.setCreditLimit(fx.toVndOrNull(p.limit(), p.currency()));
        a.setCurrency("VND");
    }

    static String mapType(String plaidType) {
        return switch (plaidType == null ? "" : plaidType) {
            case "depository", "credit", "loan", "investment" -> plaidType;
            default -> "other";
        };
    }

    static String mapSubtype(String s) {
        return switch (s == null ? "" : s) {
            case "checking", "savings", "student", "mortgage" -> s;
            case "credit card", "credit_card" -> "credit_card";
            default -> "other";
        };
    }

    /** Áp một trang /transactions/sync; trả id các giao dịch mới thêm. */
    List<String> applyPage(String connectionId, SyncPage page, String nextCursor) {
        BankConnection c = connections.findById(connectionId).orElseThrow();
        String userId = c.getUserId();
        Map<String, Account> byPlaid = accounts.findByConnectionId(connectionId).stream()
                .collect(Collectors.toMap(Account::getPlaidAccountId, Function.identity(), (a, b) -> a));
        List<String> added = new ArrayList<>();
        Map<String, Txn> carried = new HashMap<>();
        List<PlaidTxn> all = new ArrayList<>(page.added());
        all.addAll(page.modified());
        // pending → posted: bỏ bản pending, giữ lại danh mục / ghi chú người dùng đã sửa
        List<String> pendingIds = all.stream().map(PlaidTxn::pendingTransactionId).filter(id -> id != null).toList();
        if (!pendingIds.isEmpty()) {
            for (Txn old : txns.findByUserIdAndExternalIdIn(userId, pendingIds)) {
                carried.put(old.getExternalId(), old);
            }
            txns.deleteByExternalIds(userId, pendingIds);
            txns.flush();
        }
        Instant now = clock.instant();
        for (PlaidTxn p : all) {
            Account account = byPlaid.get(p.accountId());
            if (account == null) {
                continue;
            }
            Txn t = txns.findByUserIdAndExternalId(userId, p.transactionId()).orElse(null);
            boolean isNew = t == null;
            if (isNew) {
                t = new Txn();
                t.setUserId(userId);
                t.setExternalId(p.transactionId());
                t.setCreatedAt(now);
            }
            Txn previous = p.pendingTransactionId() == null ? null : carried.get(p.pendingTransactionId());
            normalize(t, account, p, previous);
            t.setUpdatedAt(now);
            txns.save(t);
            if (isNew && previous == null) {
                added.add(t.getId());
            }
        }
        if (!page.removed().isEmpty()) {
            txns.deleteByExternalIds(userId, page.removed());
        }
        c.setSyncCursor(nextCursor);
        return added;
    }

    /** TransactionNormalizer: đảo dấu Plaid, quy đổi VND, chuẩn hóa merchant, gán danh mục. */
    void normalize(Txn t, Account account, PlaidTxn p, Txn previous) {
        String userId = account.getUserId();
        long amount = -fx.toVnd(p.amount(), p.currency());
        String merchant = p.merchantName() != null && !p.merchantName().isBlank() ? p.merchantName().trim() : cleanName(p.name());
        String key = Text.merchantKey(merchant);
        t.setAccountId(account.getId());
        t.setMerchantName(merchant);
        t.setMerchantKey(key);
        t.setDescription(p.name());
        t.setAmount(amount);
        t.setCurrency("VND");
        t.setDate(p.date());
        t.setDatetime(p.datetime() != null ? p.datetime() : p.date().atTime(12, 0).atZone(Times.VN).toInstant());
        t.setStatus(p.pending() ? "pending" : "posted");
        t.setPlaidCategory(p.pfcPrimary());
        String source = previous != null ? previous.getCategorySource() : t.getCategorySource();
        if (previous != null && previous.getNote() != null && t.getNote() == null) {
            t.setNote(previous.getNote());
        }
        if ("user".equals(source)) {
            t.setCategoryId(previous != null ? previous.getCategoryId() : t.getCategoryId());
            t.setCategorySource("user");
        } else {
            Optional<String> rule = categories.merchantRule(userId, key);
            if (rule.isPresent()) {
                t.setCategoryId(rule.get());
                t.setCategorySource("user");
            } else {
                t.setCategoryId(categories.map(p.pfcPrimary(), p.pfcDetailed(), amount, merchant + " " + p.name()));
                t.setCategorySource("plaid");
            }
        }
        t.setTransfer(Category.TRANSFER.equals(t.getCategoryId()));
        t.setSearchText(searchText(t));
    }

    public static String searchText(Txn t) {
        return Text.truncate(Text.fold(t.getMerchantName() + " " + (t.getDescription() == null ? "" : t.getDescription())
                + " " + (t.getNote() == null ? "" : t.getNote())), 1000);
    }

    static String cleanName(String name) {
        if (name == null || name.isBlank()) {
            return "Không rõ";
        }
        String s = name.replace('*', ' ').replaceAll("\\s+", " ").trim();
        return s.length() > 200 ? s.substring(0, 200) : s;
    }

    // ---------- Số dư ----------

    /** Ảnh chụp số dư hôm nay cho mọi tài khoản của kết nối (JOB-02 và sau mỗi lần đồng bộ). */
    public void snapshotBalances(String connectionId) {
        LocalDate today = Times.today(clock);
        for (Account a : accounts.findByConnectionId(connectionId)) {
            if (a.active()) {
                upsertSnapshot(a, today, a.getCurrentBalance());
            }
        }
    }

    public void upsertSnapshot(Account a, LocalDate date, long balance) {
        int n = jdbc.update("update balance_snapshots set balance = ? where account_id = ? and snapshot_date = ?", balance, a.getId(), date);
        if (n == 0) {
            jdbc.update("insert into balance_snapshots (account_id, snapshot_date, user_id, balance) values (?, ?, ?, ?)",
                    a.getId(), date, a.getUserId(), balance);
        }
    }

    /** Dựng lại lịch sử số dư 90 ngày từ giao dịch (lần kết nối đầu): số dư hôm trước = hôm nay − giao dịch hôm nay. */
    void backfillSnapshots(String connectionId) {
        LocalDate today = Times.today(clock);
        for (Account a : accounts.findByConnectionId(connectionId)) {
            if (!"depository".equals(a.getType())) {
                continue;
            }
            Integer count = jdbc.queryForObject("select count(*) from balance_snapshots where account_id = ?", Integer.class, a.getId());
            if (count != null && count > 1) {
                continue;
            }
            Map<LocalDate, Long> byDay = new HashMap<>();
            jdbc.query("select txn_date, sum(amount) from transactions where account_id = ? and status = 'posted' and txn_date > ? group by txn_date",
                    rs -> {
                        byDay.put(rs.getDate(1).toLocalDate(), rs.getLong(2));
                    }, a.getId(), today.minusDays(91));
            long balance = a.getCurrentBalance();
            for (int i = 0; i <= 90; i++) {
                LocalDate d = today.minusDays(i);
                upsertSnapshot(a, d, balance);
                balance -= byDay.getOrDefault(d, 0L);
            }
        }
    }

    /** Làm mới số dư thời gian thực (/accounts/balance/get) cho một kết nối. */
    public void refreshBalances(BankConnection c) {
        try {
            List<PlaidAccount> list = plaid.balances(accessToken(c));
            tx.executeWithoutResult(s -> {
                Instant now = clock.instant();
                for (PlaidAccount p : list) {
                    accounts.findByConnectionIdAndPlaidAccountId(c.getId(), p.accountId()).ifPresent(a -> {
                        applyAccount(a, c.getInstitutionName(), p);
                        a.setLastSyncedAt(now);
                    });
                }
                connections.findById(c.getId()).ifPresent(conn -> {
                    if (!"healthy".equals(conn.getStatus())) {
                        conn.setStatus("healthy");
                        conn.setSyncStatus("synced");
                        conn.setLastError(null);
                    }
                    conn.setLastSyncedAt(now);
                });
                snapshotBalances(c.getId());
            });
            events.publishEvent(new SyncCompletedEvent(c.getUserId(), c.getId(), clock.instant(), List.of(), false));
        } catch (PlaidException e) {
            markError(c.getId(), e);
            throw e;
        }
    }
}
