package com.finwise.jobs;

import com.finwise.ai.ChatbotConfigService;
import com.finwise.common.Times;
import com.finwise.config.AppProperties;
import com.finwise.entity.BankConnection;
import com.finwise.entity.Debt;
import com.finwise.entity.DebtPayment;
import com.finwise.entity.RagCategory;
import com.finwise.entity.User;
import com.finwise.plaid.MockPlaidClient;
import com.finwise.plaid.PlaidClient;
import com.finwise.plaid.PlaidException;
import com.finwise.repo.BankConnectionRepo;
import com.finwise.repo.DebtPaymentRepo;
import com.finwise.repo.DebtRepo;
import com.finwise.repo.RagDocumentRepo;
import com.finwise.repo.UserRepo;
import com.finwise.service.AlertEngine;
import com.finwise.service.AlertSettingsService;
import com.finwise.service.AuthService;
import com.finwise.service.BankService;
import com.finwise.service.DebtService;
import com.finwise.service.FinanceHealthService;
import com.finwise.service.RagService;
import com.finwise.service.SyncService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Khởi tạo khi chạy: cấu hình chatbot phiên bản 1, tài khoản admin (nếu đặt ADMIN_PASSWORD) và — khi
 * {@code app.seed.demo=true} — người dùng mẫu "Nguyễn Minh Anh" khớp storyboard (3 ngân hàng giả lập, 3 khoản nợ,
 * ngân sách, cảnh báo) cùng kho tri thức RAG mẫu để FE và BE kiểm thử chung (BACKEND_MODULES_AND_APIS §8 "Dữ liệu mẫu").
 */
@Slf4j
@Component
public class StartupSeeder implements ApplicationRunner {

    public static final String DEMO_EMAIL = "minhanh@gmail.com";
    public static final String DEMO_PASSWORD = "Finwise@2026";

    private final AppProperties props;
    private final ChatbotConfigService chatbotConfig;
    private final UserRepo users;
    private final AuthService auth;
    private final BankService bank;
    private final BankConnectionRepo connections;
    private final SyncService sync;
    private final PlaidClient plaid;
    private final DebtService debts;
    private final DebtRepo debtRepo;
    private final DebtPaymentRepo payments;
    private final AlertSettingsService alertSettings;
    private final AlertEngine alerts;
    private final FinanceHealthService health;
    private final RagService rag;
    private final RagDocumentRepo documents;
    private final TransactionTemplate tx;
    private final Clock clock;

    public StartupSeeder(AppProperties props, ChatbotConfigService chatbotConfig, UserRepo users, AuthService auth, BankService bank,
                         BankConnectionRepo connections, SyncService sync, PlaidClient plaid, DebtService debts, DebtRepo debtRepo,
                         DebtPaymentRepo payments, AlertSettingsService alertSettings, AlertEngine alerts, FinanceHealthService health,
                         RagService rag, RagDocumentRepo documents, TransactionTemplate tx, Clock clock) {
        this.props = props;
        this.chatbotConfig = chatbotConfig;
        this.users = users;
        this.auth = auth;
        this.bank = bank;
        this.connections = connections;
        this.sync = sync;
        this.plaid = plaid;
        this.debts = debts;
        this.debtRepo = debtRepo;
        this.payments = payments;
        this.alertSettings = alertSettings;
        this.alerts = alerts;
        this.health = health;
        this.rag = rag;
        this.documents = documents;
        this.tx = tx;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        chatbotConfig.ensureInitial();
        String adminPassword = props.getAdmin().getPassword();
        String adminEmail = AuthService.normalizeEmail(props.getAdmin().getEmail());
        if (adminPassword != null && !adminPassword.isBlank() && users.findByEmail(adminEmail).isEmpty()) {
            auth.createUser("Quản trị viên", adminEmail, adminPassword, true, "admin");
            log.info("Đã tạo tài khoản admin {}", adminEmail);
        }
        if ((props.getSeed().isKnowledge() || props.getSeed().isDemo()) && documents.count() == 0) {
            try {
                seedKnowledge(users.findByEmail(adminEmail).map(User::getId).orElse(null));
            } catch (Exception e) {
                log.warn("Tạo kho tri thức mẫu thất bại: {}", e.getMessage(), e);
            }
        }
        if (props.getSeed().isDemo()) {
            try {
                if (users.findByEmail(DEMO_EMAIL).isEmpty()) {
                    seedDemoUser();
                }
            } catch (Exception e) {
                log.warn("Tạo dữ liệu mẫu thất bại: {}", e.getMessage(), e);
            }
        }
    }

    void seedKnowledge(String adminId) throws Exception {
        RagCategory knowledge = rag.ensureCategory("Kiến thức tài chính");
        RagCategory debt = rag.ensureCategory("Quản lý nợ");
        rag.ensureCategory("Luật thuế");
        Map<String, String[]> docs = new LinkedHashMap<>();
        docs.put("quy-tac-50-30-20.md", new String[]{"Quy tắc 50/30/20", knowledge.getId()});
        docs.put("quy-khan-cap.md", new String[]{"Quỹ khẩn cấp", knowledge.getId()});
        docs.put("lai-kep-va-tiet-kiem.md", new String[]{"Lãi kép và tiết kiệm dài hạn", knowledge.getId()});
        docs.put("the-tin-dung-va-chi-tieu.md", new String[]{"Sử dụng thẻ tín dụng và kiểm soát chi tiêu", knowledge.getId()});
        docs.put("chien-luoc-tra-no.md", new String[]{"Chiến lược trả nợ Avalanche và Snowball", debt.getId()});
        docs.put("ty-le-no-tren-thu-nhap.md", new String[]{"Tỷ lệ nợ trên thu nhập (DTI) và tài sản ròng", debt.getId()});
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        for (Map.Entry<String, String[]> e : docs.entrySet()) {
            Resource r = resolver.getResource("classpath:seed/knowledge/" + e.getKey());
            if (r.exists()) {
                try (var in = r.getInputStream()) {
                    rag.upload(adminId, in.readAllBytes(), e.getKey(), e.getValue()[1], e.getValue()[0]);
                }
            }
        }
        log.info("Đã nạp {} tài liệu mẫu vào kho tri thức (index chạy nền, cần VILAO_API_KEY)", docs.size());
    }

    void seedDemoUser() {
        boolean mockMode = plaid instanceof MockPlaidClient;
        if (!mockMode && !"sandbox".equalsIgnoreCase(plaid.mode())) {
            log.info("Bỏ qua người dùng mẫu: chỉ tạo khi PLAID_ENV=sandbox hoặc mock");
            return;
        }
        User u = auth.createUser("Nguyễn Minh Anh", DEMO_EMAIL, DEMO_PASSWORD, true, "user");
        tx.executeWithoutResult(s -> users.findById(u.getId()).ifPresent(x -> {
            x.setPhone("0901234567");
            x.setDateOfBirth(LocalDate.of(1999, 4, 12));
            x.setGender("female");
            x.setAddress("Quận 1, TP. Hồ Chí Minh");
            x.setCreatedAt(clock.instant().minusSeconds(100L * 86400));
        }));
        String userId = u.getId();
        // Ngân sách theo storyboard (Màn 20) trước khi đồng bộ để cảnh báo tính đúng
        Map<String, Object> settings = alertSettings.defaultsFor(userId);
        Map<String, Object> budget = new LinkedHashMap<>();
        budget.put("enabled", true);
        budget.put("thresholdPercent", 90);
        budget.put("categories", List.of(
                Map.of("categoryId", "cat_food", "monthlyLimit", 3_000_000L),
                Map.of("categoryId", "cat_move", "monthlyLimit", 1_500_000L),
                Map.of("categoryId", "cat_shop", "monthlyLimit", 1_600_000L),
                Map.of("categoryId", "cat_ent", "monthlyLimit", 1_000_000L)));
        settings.put("budget", budget);
        @SuppressWarnings("unchecked")
        Map<String, Object> low = (Map<String, Object>) settings.get("lowBalance");
        low.put("threshold", 1_000_000L);
        alertSettings.saveRaw(userId, settings);

        // Ngân hàng: Plaid Sandbox thật (First Platypus Bank, người dùng "user_transactions_dynamic"),
        // hoặc 3 ngân hàng Việt Nam giả lập khi PLAID_ENV=mock
        String[][] institutions = mockMode
                ? new String[][]{{"ins_vcb", "Vietcombank"}, {"ins_tcb", "Techcombank"}, {"ins_mb", "MB Bank"}}
                : new String[][]{{"ins_109508", "First Platypus Bank"}};
        List<String> connectionIds = new ArrayList<>();
        for (String[] inst : institutions) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("publicToken", plaid.sandboxPublicToken(inst[0]));
            body.put("institution", Map.of("id", inst[0], "name", inst[1]));
            @SuppressWarnings("unchecked")
            Map<String, Object> connection = (Map<String, Object>) bank.exchange(userId, body, false).get("connection");
            String id = connection.get("id").toString();
            sync.syncConnection(id, true);
            sync.resyncLater(id, 30_000);
            connectionIds.add(id);
        }
        if (mockMode) {
            // MB Bank: giả lập ngân hàng yêu cầu đăng nhập lại (banner "Cần kết nối lại")
            BankConnection mb = connections.findById(connectionIds.get(2)).orElseThrow();
            plaid.sandboxResetLogin(sync.accessToken(mb));
            sync.markError(mb.getId(), new PlaidException(PlaidException.LOGIN_REQUIRED, "Ngân hàng yêu cầu đăng nhập lại"));
        }

        // Khoản nợ nhập tay (Màn 15); nợ từ ngân hàng đã nhập qua /liabilities/get khi đồng bộ lần đầu
        Map<String, Object> laptop = new LinkedHashMap<>();
        laptop.put("name", "Vay mua laptop");
        laptop.put("type", "personal_loan");
        laptop.put("lender", "FE Credit");
        laptop.put("principal", 30_000_000L);
        laptop.put("paidAmount", 18_000_000L);
        laptop.put("interestRate", 12.0);
        laptop.put("startDate", YearMonth.now(clock.withZone(Times.VN)).minusMonths(9).atDay(15).toString());
        laptop.put("termMonths", 18);
        laptop.put("monthlyPayment", 1_500_000L);
        laptop.put("paymentDay", 15);
        @SuppressWarnings("unchecked")
        String laptopId = ((Map<String, Object>) debts.create(userId, laptop).get("debt")).get("id").toString();

        Map<String, Object> car = new LinkedHashMap<>();
        car.put("name", "Vay mua xe");
        car.put("type", "car_loan");
        car.put("lender", "VPBank");
        car.put("principal", 30_000_000L);
        car.put("paidAmount", 10_000_000L);
        car.put("interestRate", 7.8);
        car.put("startDate", YearMonth.now(clock.withZone(Times.VN)).minusMonths(10).atDay(20).toString());
        car.put("termMonths", 30);
        car.put("monthlyPayment", 1_000_000L);
        car.put("paymentDay", 20);
        debts.create(userId, car);

        // Lịch sử thanh toán 3 kỳ gần nhất của khoản laptop (dư nợ sau kỳ cuối = 12.000.000 đ)
        tx.executeWithoutResult(s -> {
            Debt d = debtRepo.findById(laptopId).orElseThrow();
            YearMonth now = YearMonth.now(clock.withZone(Times.VN));
            long balance = d.remaining();
            List<DebtPayment> list = new ArrayList<>();
            for (int i = 1; i <= 3; i++) {
                long before = balance;
                long interest = Math.round(before * d.getInterestRate() / 1200.0);
                DebtPayment p = new DebtPayment();
                p.setDebtId(d.getId());
                p.setUserId(userId);
                p.setDate(now.minusMonths(i).atDay(15));
                p.setAmount(1_500_000);
                p.setInterestPart(interest);
                p.setPrincipalPart(1_500_000 - interest);
                p.setBalanceAfter(before);
                p.setSource("manual");
                p.setCreatedAt(clock.instant());
                list.add(p);
                balance = before + (1_500_000 - interest);
            }
            payments.saveAll(list);
        });

        // Lịch sử Net Worth 31 ngày trước để FIN-01 có changeAmount
        FinanceHealthService.Snapshot nowSnap = health.compute(userId);
        health.snapshot(userId, Times.today(clock), nowSnap);
        health.snapshot(userId, Times.today(clock).minusDays(31),
                new FinanceHealthService.Snapshot(nowSnap.assets() - 2_400_000, nowSnap.liabilities(), nowSnap.monthlyDebtPayment(), nowSnap.monthlyIncome()));

        alerts.evaluate(userId, List.of(), false);
        alerts.reminders(userId);
        log.info("Đã tạo người dùng mẫu {} / {} (Plaid: {})", DEMO_EMAIL, DEMO_PASSWORD, plaid.mode());
    }
}
