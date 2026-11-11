package com.finwise.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finwise.common.ApiException;
import com.finwise.common.Checks;
import com.finwise.common.ErrorCode;
import com.finwise.common.Lang;
import com.finwise.common.Money;
import com.finwise.common.RateLimiter;
import com.finwise.common.Times;
import com.finwise.entity.Account;
import com.finwise.entity.BankConnection;
import com.finwise.plaid.MockPlaidClient;
import com.finwise.plaid.PlaidClient;
import com.finwise.plaid.PlaidException;
import com.finwise.plaid.PlaidModels.Exchange;
import com.finwise.plaid.PlaidModels.Institution;
import com.finwise.plaid.PlaidModels.LinkToken;
import com.finwise.plaid.PlaidModels.PlaidAccount;
import com.finwise.plaid.TokenVault;
import com.finwise.repo.AccountRepo;
import com.finwise.repo.BankConnectionRepo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;

/** M2 — Liên kết ngân hàng (Plaid Link), kết nối, tài khoản, số dư, webhook, hủy liên kết. */
@Slf4j
@Service
public class BankService {

    private final BankConnectionRepo connections;
    private final AccountRepo accounts;
    private final PlaidClient plaid;
    private final TokenVault vault;
    private final SyncService sync;
    private final RateLimiter rateLimiter;
    private final AuditService audit;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;
    private final ExecutorService executor;
    private final Clock clock;

    public BankService(BankConnectionRepo connections, AccountRepo accounts, PlaidClient plaid, TokenVault vault, SyncService sync,
                       RateLimiter rateLimiter, AuditService audit, JdbcTemplate jdbc, TransactionTemplate tx, ObjectMapper mapper,
                       ExecutorService backgroundExecutor, Clock clock) {
        this.connections = connections;
        this.accounts = accounts;
        this.plaid = plaid;
        this.vault = vault;
        this.sync = sync;
        this.rateLimiter = rateLimiter;
        this.audit = audit;
        this.jdbc = jdbc;
        this.tx = tx;
        this.mapper = mapper;
        this.executor = backgroundExecutor;
        this.clock = clock;
    }

    private static <T> T call(java.util.function.Supplier<T> s) {
        try {
            return s.get();
        } catch (PlaidException e) {
            throw e.toApi();
        }
    }

    // ---------- BANK-01 ----------
    public Map<String, Object> linkToken(String userId) {
        LinkToken t = call(() -> plaid.createLinkToken(userId, null));
        return linkView(t);
    }

    private Map<String, Object> linkView(LinkToken t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("linkToken", t.linkToken());
        m.put("expiration", t.expiration());
        if (plaid.mock()) {
            m.put("mock", true);
        }
        return m;
    }

    // ---------- BANK-02 ----------
    public Map<String, Object> exchange(String userId, Map<String, Object> body) {
        return exchange(userId, body, true);
    }

    /** @param startSync false = người gọi tự chạy đồng bộ (dữ liệu mẫu) */
    @SuppressWarnings("unchecked")
    public Map<String, Object> exchange(String userId, Map<String, Object> body, boolean startSync) {
        String publicToken = body.get("publicToken") == null ? null : body.get("publicToken").toString();
        Checks c = new Checks();
        c.required("publicToken", publicToken);
        c.throwIfAny();
        Map<String, Object> inst = body.get("institution") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        String institutionId = inst.get("id") == null ? null : inst.get("id").toString();
        String institutionName = inst.get("name") == null ? null : inst.get("name").toString();
        Set<String> selected = new HashSet<>();
        if (body.get("accounts") instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> a && a.get("id") != null) {
                    selected.add(a.get("id").toString());
                }
            }
        }
        Exchange ex = call(() -> plaid.exchangePublicToken(publicToken));
        if (institutionId == null) {
            institutionId = ex.institutionId();
        }
        String instId = institutionId;
        Institution institution = plaid.institution(institutionId, institutionName);
        List<PlaidAccount> plaidAccounts;
        try {
            plaidAccounts = plaid.accounts(ex.accessToken());
        } catch (PlaidException e) {
            safeRemove(ex.accessToken());
            throw e.toApi();
        }
        List<PlaidAccount> chosen = plaidAccounts.stream()
                .filter(a -> selected.isEmpty() || selected.contains(a.accountId()))
                .toList();
        // Không liên kết trùng: cùng ngân hàng + 4 số cuối đã có trong tài khoản đang kết nối
        for (Account existing : accounts.active(userId)) {
            for (PlaidAccount p : chosen) {
                if (existing.getInstitutionName().equalsIgnoreCase(institution.name()) && p.mask() != null
                        && p.mask().equals(existing.getMask())) {
                    safeRemove(ex.accessToken());
                    throw new ApiException(ErrorCode.CONFLICT, Lang.t("Tài khoản " + institution.name() + " ****" + p.mask() + " đã được liên kết",
                            "This account is already linked"));
                }
            }
        }
        Map<String, Object> result = tx.execute(s -> {
            Instant now = clock.instant();
            BankConnection conn = new BankConnection();
            conn.setUserId(userId);
            conn.setPlaidItemId(ex.itemId());
            conn.setAccessTokenEnc(vault.encrypt(ex.accessToken()));
            conn.setInstitutionId(instId);
            conn.setInstitutionName(institution.name());
            conn.setInstitutionLogoUrl(institution.logoUrl());
            conn.setStatus("healthy");
            conn.setSyncStatus("syncing");
            conn.setSyncPhase("accounts");
            conn.setSyncPercent(5);
            conn.setProducts("transactions,liabilities");
            conn.setInitialSyncDays(plaid.mock() ? MockPlaidClient.HISTORY_DAYS : 90);
            conn.setCreatedAt(now);
            connections.save(conn);
            List<Map<String, Object>> accountViews = new ArrayList<>();
            for (PlaidAccount p : chosen) {
                Account a = new Account();
                a.setUserId(userId);
                a.setConnectionId(conn.getId());
                a.setPlaidAccountId(p.accountId());
                a.setCreatedAt(now);
                a.setLastSyncedAt(now);
                sync.applyAccount(a, institution.name(), p);
                accounts.save(a);
                Map<String, Object> v = new LinkedHashMap<>();
                v.put("id", a.getId());
                v.put("connectionId", conn.getId());
                v.put("institutionName", a.getInstitutionName());
                v.put("mask", a.getMask());
                v.put("currentBalance", a.getCurrentBalance());
                v.put("syncStatus", "syncing");
                accountViews.add(v);
            }
            Map<String, Object> cv = new LinkedHashMap<>();
            cv.put("id", conn.getId());
            cv.put("institutionName", conn.getInstitutionName());
            cv.put("status", conn.getStatus());
            cv.put("syncStatus", "syncing");
            cv.put("lastSyncedAt", null);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("connection", cv);
            out.put("accounts", accountViews);
            return out;
        });
        String connectionId = ((Map<String, Object>) result.get("connection")).get("id").toString();
        audit.info(userId, "bank.connected", "Liên kết " + institution.name() + " (" + chosen.size() + " tài khoản)");
        if (startSync) {
            sync.startInitialSync(connectionId);
        }
        return result;
    }

    private void safeRemove(String accessToken) {
        try {
            plaid.removeItem(accessToken);
        } catch (PlaidException ignored) {
            // không chặn luồng chính
        }
    }

    // ---------- BANK-03 ----------
    public Map<String, Object> updateLinkToken(String userId, String connectionId) {
        BankConnection c = connections.findByIdAndUserId(connectionId, userId).filter(x -> !x.disconnected())
                .orElseThrow(ApiException::notFound);
        LinkToken t = call(() -> plaid.createLinkToken(userId, sync.accessToken(c)));
        return linkView(t);
    }

    // ---------- BANK-04 ----------
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listConnections(String userId) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (BankConnection c : connections.connected(userId)) {
            out.add(connectionView(c, false));
        }
        return out;
    }

    Map<String, Object> connectionView(BankConnection c, boolean detail) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId());
        m.put("institutionName", c.getInstitutionName());
        m.put("institutionLogoUrl", c.getInstitutionLogoUrl());
        m.put("status", c.getStatus());
        String syncStatus = c.getSyncStatus();
        if (detail && "synced".equals(syncStatus)) {
            syncStatus = "completed"; // BANK-05: FE poll đến khi "completed"
        }
        m.put("syncStatus", syncStatus);
        if (detail) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("phase", c.getSyncPhase() == null ? ("synced".equals(c.getSyncStatus()) ? "done" : null) : c.getSyncPhase());
            p.put("percent", c.getSyncPercent());
            m.put("syncProgress", p);
            m.put("initialSyncDays", c.getInitialSyncDays());
        }
        m.put("lastSyncedAt", c.getLastSyncedAt());
        m.put("accountIds", accounts.findByConnectionId(c.getId()).stream().map(Account::getId).toList());
        if (detail) {
            m.put("importedTransactions", c.getImportedTransactions());
            m.put("lastError", c.getLastError());
        }
        return m;
    }

    // ---------- BANK-05 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> getConnection(String userId, String connectionId) {
        return connectionView(connections.findByIdAndUserId(connectionId, userId).orElseThrow(ApiException::notFound), true);
    }

    // ---------- BANK-06 ----------
    public void disconnect(String userId, String connectionId) {
        BankConnection c = connections.findByIdAndUserId(connectionId, userId).orElseThrow(ApiException::notFound);
        if (c.disconnected()) {
            return;
        }
        if (c.getAccessTokenEnc() != null) {
            try {
                plaid.removeItem(sync.accessToken(c));
            } catch (Exception e) {
                // Lỗi Plaid khi hủy không chặn việc xóa token cục bộ (BACKEND_MODULES M2)
                log.warn("Plaid /item/remove lỗi cho kết nối {}: {}", connectionId, e.getMessage());
            }
        }
        tx.executeWithoutResult(s -> {
            BankConnection conn = connections.findById(connectionId).orElseThrow();
            conn.setAccessTokenEnc(null);
            conn.setStatus("disconnected");
            conn.setSyncStatus("synced");
            conn.setSyncCursor(null);
            conn.setDisconnectedAt(clock.instant());
            for (Account a : accounts.findByConnectionId(connectionId)) {
                a.setStatus("disconnected");
            }
        });
        audit.info(userId, "bank.disconnected", "Ngắt kết nối " + c.getInstitutionName());
    }

    /** Xóa tài khoản người dùng: gỡ mọi Item ở Plaid. */
    public void removeAllItems(String userId) {
        for (BankConnection c : connections.findByUserIdOrderByCreatedAt(userId)) {
            if (c.getAccessTokenEnc() != null) {
                try {
                    plaid.removeItem(sync.accessToken(c));
                } catch (Exception e) {
                    log.warn("Plaid /item/remove lỗi: {}", e.getMessage());
                }
            }
        }
    }

    // ---------- BANK-07 ----------
    public boolean webhook(String body, String verification) {
        if (!plaid.verifyWebhook(body, verification)) {
            return false;
        }
        executor.submit(() -> handleWebhook(body));
        return true;
    }

    void handleWebhook(String body) {
        try {
            JsonNode w = mapper.readTree(body);
            String type = w.path("webhook_type").asText();
            String code = w.path("webhook_code").asText();
            String itemId = w.path("item_id").asText();
            List<BankConnection> list = connections.findByPlaidItemId(itemId).stream().filter(c -> !c.disconnected()).toList();
            for (BankConnection c : list) {
                switch (type + "/" + code) {
                    case "TRANSACTIONS/SYNC_UPDATES_AVAILABLE", "TRANSACTIONS/DEFAULT_UPDATE", "TRANSACTIONS/INITIAL_UPDATE",
                         "TRANSACTIONS/HISTORICAL_UPDATE" -> {
                        try {
                            sync.syncConnection(c.getId(), false);
                        } catch (Exception e) {
                            log.debug("Webhook sync lỗi: {}", e.getMessage());
                        }
                    }
                    case "ITEM/ERROR" -> {
                        String err = w.path("error").path("error_code").asText("ITEM_ERROR");
                        sync.markError(c.getId(), new PlaidException(err, "Webhook ITEM/ERROR"));
                    }
                    case "ITEM/PENDING_EXPIRATION", "ITEM/PENDING_DISCONNECT" ->
                            sync.markError(c.getId(), new PlaidException("PENDING_EXPIRATION", "Sắp hết hạn"));
                    case "LIABILITIES/DEFAULT_UPDATE" -> liabilityHook.accept(c.getUserId());
                    default -> log.info("Webhook Plaid bỏ qua: {}/{}", type, code);
                }
            }
            audit.info(list.isEmpty() ? null : list.get(0).getUserId(), "bank.webhook", "Webhook Plaid " + type + "/" + code);
        } catch (Exception e) {
            log.warn("Không xử lý được webhook Plaid: {}", e.getMessage());
        }
    }

    /** Đặt bởi DebtService (tránh phụ thuộc vòng): đồng bộ liabilities khi Plaid báo LIABILITIES/DEFAULT_UPDATE. */
    private java.util.function.Consumer<String> liabilityHook = userId -> {
    };

    public void setLiabilityHook(java.util.function.Consumer<String> hook) {
        this.liabilityHook = hook;
    }

    // ---------- ACC-01 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> listAccounts(String userId, boolean includeDisconnected) {
        List<Account> list = (includeDisconnected ? accounts.findByUserIdOrderByCreatedAt(userId) : accounts.active(userId))
                .stream().filter(Account::spending).toList();
        Map<String, BankConnection> conns = new LinkedHashMap<>();
        connections.findByUserIdOrderByCreatedAt(userId).forEach(c -> conns.put(c.getId(), c));
        long total = totalBalance(list);
        List<Map<String, Object>> views = new ArrayList<>();
        for (Account a : list) {
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("id", a.getId());
            v.put("connectionId", a.getConnectionId());
            v.put("institutionName", a.getInstitutionName());
            v.put("institutionLogoUrl", conns.containsKey(a.getConnectionId()) ? conns.get(a.getConnectionId()).getInstitutionLogoUrl() : null);
            v.put("name", a.getName());
            v.put("mask", a.getMask());
            v.put("type", a.getType());
            v.put("subtype", a.getSubtype());
            v.put("currentBalance", a.getCurrentBalance());
            v.put("availableBalance", a.getAvailableBalance());
            v.put("creditLimit", a.getCreditLimit());
            v.put("currency", "VND");
            v.put("sharePercent", "depository".equals(a.getType()) && a.active() ? Money.pct(a.getCurrentBalance(), total) : 0.0);
            v.put("syncStatus", syncStatus(a, conns.get(a.getConnectionId())));
            v.put("lastSyncedAt", a.getLastSyncedAt());
            views.add(v);
        }
        List<Map<String, Object>> alerts = new ArrayList<>();
        for (BankConnection c : conns.values()) {
            if ("login_required".equals(c.getStatus())) {
                String mask = list.stream().filter(a -> a.getConnectionId().equals(c.getId())).map(Account::getMask).findFirst().orElse(null);
                alerts.add(Map.of("connectionId", c.getId(), "type", "login_required",
                        "message", c.getInstitutionName() + (mask == null ? "" : " ****" + mask) + " cần kết nối lại"));
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("accounts", views);
        out.put("totalBalance", total);
        out.put("currency", "VND");
        out.put("alerts", alerts);
        return out;
    }

    /** Tổng số dư = tổng tài khoản depository đang kết nối (dùng chung cho Màn 6, Màn 7 và chatbot). */
    public static long totalBalance(List<Account> list) {
        return list.stream().filter(a -> a.active() && "depository".equals(a.getType())).mapToLong(Account::getCurrentBalance).sum();
    }

    public long totalBalance(String userId) {
        return totalBalance(accounts.active(userId));
    }

    static String syncStatus(Account a, BankConnection c) {
        if (!a.active() || c == null) {
            return "disconnected";
        }
        if ("login_required".equals(c.getStatus())) {
            return "login_required";
        }
        if ("error".equals(c.getStatus())) {
            return "error";
        }
        return "syncing".equals(c.getSyncStatus()) ? "syncing" : "synced";
    }

    // ---------- ACC-02 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> accountDetail(String userId, String accountId) {
        Account a = accounts.findByIdAndUserId(accountId, userId).orElseThrow(ApiException::notFound);
        Map<String, BankConnection> conns = new LinkedHashMap<>();
        connections.findByUserIdOrderByCreatedAt(userId).forEach(c -> conns.put(c.getId(), c));
        Map<String, Object> acc = new LinkedHashMap<>();
        acc.put("id", a.getId());
        acc.put("connectionId", a.getConnectionId());
        acc.put("institutionName", a.getInstitutionName());
        acc.put("institutionLogoUrl", conns.containsKey(a.getConnectionId()) ? conns.get(a.getConnectionId()).getInstitutionLogoUrl() : null);
        acc.put("name", a.getName());
        acc.put("mask", a.getMask());
        acc.put("type", a.getType());
        acc.put("subtype", a.getSubtype());
        acc.put("currentBalance", a.getCurrentBalance());
        acc.put("availableBalance", a.getAvailableBalance());
        acc.put("creditLimit", a.getCreditLimit());
        acc.put("currency", "VND");
        acc.put("syncStatus", syncStatus(a, conns.get(a.getConnectionId())));
        acc.put("lastSyncedAt", a.getLastSyncedAt());
        List<Map<String, Object>> switchList = new ArrayList<>();
        for (Account o : accounts.active(userId).stream().filter(Account::spending).toList()) {
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("id", o.getId());
            v.put("institutionName", o.getInstitutionName());
            v.put("mask", o.getMask());
            v.put("currentBalance", o.getCurrentBalance());
            v.put("syncStatus", syncStatus(o, conns.get(o.getConnectionId())));
            v.put("selected", o.getId().equals(a.getId()));
            switchList.add(v);
        }
        return Map.of("account", acc, "switchList", switchList);
    }

    // ---------- ACC-03 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> balanceHistory(String userId, String accountId, String range) {
        Account a = accounts.findByIdAndUserId(accountId, userId).orElseThrow(ApiException::notFound);
        int days = switch (range == null ? "30d" : range) {
            case "7d" -> 7;
            case "30d" -> 30;
            case "90d" -> 90;
            default -> throw ApiException.field("range", "OUT_OF_RANGE", Lang.t("range phải là 7d, 30d hoặc 90d", "range must be 7d, 30d or 90d"));
        };
        List<Map<String, Object>> points = balancePoints(List.of(a.getId()), days, a.getCurrentBalance());
        long first = points.isEmpty() ? 0 : ((Number) points.get(0).get("balance")).longValue();
        long last = points.isEmpty() ? 0 : ((Number) points.get(points.size() - 1).get("balance")).longValue();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("range", days + "d");
        out.put("points", points);
        out.put("changeAmount", last - first);
        out.put("changePercent", first == 0 ? null : Money.changePct(last, first));
        return out;
    }

    /**
     * Chuỗi số dư theo ngày (tổng các tài khoản cho trước), đủ {@code days} điểm, thiếu ngày lấy giá trị gần nhất trước đó.
     */
    public List<Map<String, Object>> balancePoints(List<String> accountIds, int days, long currentTotal) {
        LocalDate today = Times.today(clock);
        LocalDate from = today.minusDays(days - 1L);
        List<Map<String, Object>> points = new ArrayList<>();
        if (accountIds.isEmpty()) {
            return points;
        }
        Map<String, TreeMap<LocalDate, Long>> perAccount = new LinkedHashMap<>();
        for (String id : accountIds) {
            TreeMap<LocalDate, Long> series = new TreeMap<>();
            jdbc.query("select snapshot_date, balance from balance_snapshots where account_id = ? and snapshot_date <= ? order by snapshot_date",
                    rs -> {
                        series.put(rs.getDate(1).toLocalDate(), rs.getLong(2));
                    }, id, today);
            perAccount.put(id, series);
        }
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            long sum = 0;
            boolean any = false;
            for (TreeMap<LocalDate, Long> series : perAccount.values()) {
                Map.Entry<LocalDate, Long> e = series.floorEntry(d);
                if (e == null) {
                    e = series.ceilingEntry(d);
                }
                if (e != null) {
                    sum += e.getValue();
                    any = true;
                }
            }
            if (d.equals(today)) {
                sum = currentTotal;
                any = true;
            }
            if (any) {
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("date", d.toString());
                p.put("balance", sum);
                points.add(p);
            }
        }
        return points;
    }

    // ---------- ACC-04 ----------
    public Map<String, Object> refreshAccount(String userId, String accountId) {
        Account a = accounts.findByIdAndUserId(accountId, userId).filter(Account::active).orElseThrow(ApiException::notFound);
        rateLimiter.check("acc-refresh:" + accountId, 6, Duration.ofHours(1));
        BankConnection c = connections.findById(a.getConnectionId()).orElseThrow(ApiException::notFound);
        try {
            sync.refreshBalances(c);
        } catch (PlaidException e) {
            throw e.toApi();
        }
        Map<String, Object> detail = accountDetail(userId, accountId);
        return Map.of("account", detail.get("account"), "refreshedAt", clock.instant());
    }

    // ---------- ACC-05 ----------
    public Map<String, Object> refreshAll(String userId) {
        List<Map<String, Object>> results = new ArrayList<>();
        for (BankConnection c : connections.connected(userId)) {
            List<Account> list = accounts.findByConnectionId(c.getId()).stream().filter(Account::active).toList();
            String error = null;
            try {
                sync.refreshBalances(c);
            } catch (PlaidException e) {
                error = e.loginRequired() ? "PLAID_ITEM_LOGIN_REQUIRED" : "PLAID_UNAVAILABLE";
            }
            for (Account a : list) {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("accountId", a.getId());
                r.put("ok", error == null);
                if (error != null) {
                    r.put("errorCode", error);
                }
                results.add(r);
            }
        }
        return Map.of("results", results, "refreshedAt", clock.instant());
    }

    /** Kết nối cần đăng nhập lại (USER-01 needsReconnect). */
    public List<Map<String, Object>> needsReconnect(String userId) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (BankConnection c : connections.connected(userId)) {
            if ("login_required".equals(c.getStatus())) {
                String mask = accounts.findByConnectionId(c.getId()).stream().map(Account::getMask).filter(x -> x != null).findFirst().orElse(null);
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("connectionId", c.getId());
                m.put("institutionName", c.getInstitutionName());
                m.put("mask", mask);
                out.add(m);
            }
        }
        return out;
    }

    public boolean hasConnection(String userId) {
        return !connections.connected(userId).isEmpty();
    }

    /** Chỉ dùng khi phát triển: giả lập ITEM_LOGIN_REQUIRED cho một kết nối (thử banner "Cần kết nối lại" và BANK-03). */
    public Map<String, Object> sandboxResetLogin(String userId, String connectionId) {
        ensureSandbox();
        BankConnection c = connections.findByIdAndUserId(connectionId, userId).filter(x -> !x.disconnected())
                .orElseThrow(ApiException::notFound);
        call(() -> {
            plaid.sandboxResetLogin(sync.accessToken(c));
            return null;
        });
        sync.markError(c.getId(), new PlaidException(PlaidException.LOGIN_REQUIRED, "Sandbox reset_login"));
        return getConnection(userId, connectionId);
    }

    private void ensureSandbox() {
        if (!plaid.mock() && !"sandbox".equalsIgnoreCase(plaid.mode())) {
            throw new ApiException(ErrorCode.FORBIDDEN, Lang.t("Chỉ dùng được ở môi trường sandbox", "Sandbox only"));
        }
    }

    // ---------- Chế độ phát triển ----------
    public Map<String, Object> sandboxPublicToken(String institutionId) {
        ensureSandbox();
        String token = call(() -> plaid.sandboxPublicToken(institutionId));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("publicToken", token);
        m.put("mode", plaid.mode());
        m.put("institutions", plaid.mock()
                ? MockPlaidClient.INSTITUTIONS.values().stream().map(i -> Map.of("id", i.id(), "name", i.name())).toList()
                : List.of(Map.of("id", "ins_109508", "name", "First Platypus Bank"),
                Map.of("id", "ins_109509", "name", "First Gingham Credit Union"),
                Map.of("id", "ins_109510", "name", "Tattersall Federal Credit Union"),
                Map.of("id", "ins_109511", "name", "Tartan Bank"),
                Map.of("id", "ins_109512", "name", "Houndstooth Bank")));
        return m;
    }
}
