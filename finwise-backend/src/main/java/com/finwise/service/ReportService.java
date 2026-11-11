package com.finwise.service;

import com.finwise.common.ApiException;
import com.finwise.common.Body;
import com.finwise.common.Checks;
import com.finwise.common.Csv;
import com.finwise.common.ErrorCode;
import com.finwise.common.Lang;
import com.finwise.common.Money;
import com.finwise.common.RateLimiter;
import com.finwise.common.Times;
import com.finwise.entity.Report;
import com.finwise.repo.AccountRepo;
import com.finwise.repo.ReportRepo;
import com.finwise.repo.UserRepo;
import com.finwise.service.report.PdfReportWriter;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/**
 * ReportService (M9, F08): báo cáo PDF / Excel tạo bất đồng bộ từ CÙNG lớp truy vấn với AN-01, DEBT-01, FIN-01
 * (không tự tính lại số liệu). Tệp hết hạn sau 24 giờ; chỉ chủ sở hữu tải được.
 */
@Slf4j
@Service
public class ReportService {

    private static final Set<String> SECTIONS = Set.of("spending", "budget", "debt", "net_worth");
    public static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ReportRepo reports;
    private final AccountRepo accounts;
    private final UserRepo users;
    private final AnalyticsService analytics;
    private final AlertSettingsService alertSettings;
    private final DebtService debts;
    private final FinanceHealthService health;
    private final StorageService storage;
    private final RateLimiter rateLimiter;
    private final TransactionTemplate tx;
    private final ExecutorService executor;
    private final Clock clock;

    public ReportService(ReportRepo reports, AccountRepo accounts, UserRepo users, AnalyticsService analytics,
                         AlertSettingsService alertSettings, DebtService debts, FinanceHealthService health, StorageService storage,
                         RateLimiter rateLimiter, TransactionTemplate tx, ExecutorService backgroundExecutor, Clock clock) {
        this.reports = reports;
        this.accounts = accounts;
        this.users = users;
        this.analytics = analytics;
        this.alertSettings = alertSettings;
        this.debts = debts;
        this.health = health;
        this.storage = storage;
        this.rateLimiter = rateLimiter;
        this.tx = tx;
        this.executor = backgroundExecutor;
        this.clock = clock;
    }

    // ---------- REP-01 ----------
    public Map<String, Object> create(String userId, Map<String, Object> raw) {
        Checks c = new Checks();
        Body b = new Body(raw, c);
        String format = b.str("format");
        LocalDate from = b.date("from");
        LocalDate to = b.date("to");
        List<Object> sections = b.list("sections");
        List<Object> accountIds = b.list("accountIds");
        if (c.required("format", format) && !List.of("pdf", "xlsx").contains(format)) {
            c.outOfRange("format", "format phải là pdf hoặc xlsx", "format must be pdf or xlsx");
        }
        c.required("from", from);
        c.required("to", to);
        if (from != null && to != null) {
            if (from.isAfter(to)) {
                c.outOfRange("from", "Ngày bắt đầu phải trước ngày kết thúc", "from must be before to");
            } else if (ChronoUnit.MONTHS.between(YearMonth.from(from), YearMonth.from(to)) >= 12) {
                c.outOfRange("to", "Khoảng thời gian tối đa 12 tháng", "Range must be at most 12 months");
            }
        }
        List<String> secs = new ArrayList<>();
        if (sections == null || sections.isEmpty()) {
            secs.addAll(List.of("spending", "budget", "debt"));
        } else {
            for (Object o : sections) {
                if (!SECTIONS.contains(String.valueOf(o))) {
                    c.outOfRange("sections", "sections chỉ gồm spending, budget, debt, net_worth", "invalid section");
                } else if (!secs.contains(String.valueOf(o))) {
                    secs.add(String.valueOf(o));
                }
            }
        }
        List<String> accs = new ArrayList<>();
        if (accountIds != null) {
            for (Object o : accountIds) {
                if (accounts.findByIdAndUserId(String.valueOf(o), userId).isEmpty()) {
                    c.invalid("accountIds", "Tài khoản không thuộc người dùng", "Unknown account");
                } else {
                    accs.add(String.valueOf(o));
                }
            }
        }
        c.throwIfAny();
        rateLimiter.check("reports:" + userId, 10, Duration.ofHours(1));
        Instant now = clock.instant();
        Report r = tx.execute(s -> {
            Report rep = new Report();
            rep.setUserId(userId);
            rep.setFormat(format);
            rep.setStatus("processing");
            rep.setFromDate(from);
            rep.setToDate(to);
            rep.setSections(String.join(",", secs));
            rep.setAccountIds(accs.isEmpty() ? null : String.join(",", accs));
            rep.setCreatedAt(now);
            rep.setExpiresAt(now.plus(Duration.ofHours(24)));
            return reports.save(rep);
        });
        executor.submit(() -> generate(r.getId()));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", r.getId());
        out.put("status", r.getStatus());
        out.put("format", r.getFormat());
        out.put("createdAt", r.getCreatedAt());
        return out;
    }

    // ---------- REP-02 ----------
    public Map<String, Object> get(String userId, String id) {
        Report r = reports.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getId());
        m.put("status", expired(r) ? "expired" : r.getStatus());
        m.put("format", r.getFormat());
        m.put("from", r.getFromDate().toString());
        m.put("to", r.getToDate().toString());
        m.put("fileName", r.getFileName());
        m.put("sizeBytes", r.getSizeBytes());
        m.put("createdAt", r.getCreatedAt());
        m.put("expiresAt", r.getExpiresAt());
        m.put("errorMessage", r.getErrorMessage());
        return m;
    }

    private boolean expired(Report r) {
        return r.getExpiresAt().isBefore(clock.instant());
    }

    // ---------- REP-03 ----------
    public ResponseEntity<byte[]> download(String userId, String id) {
        Report r = reports.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
        if (expired(r) || ("ready".equals(r.getStatus()) && !storage.exists(r.getStoragePath()))) {
            throw new ApiException(ErrorCode.NOT_FOUND, Lang.t("Báo cáo đã hết hạn, hãy tạo lại", "Report expired"));
        }
        if (!"ready".equals(r.getStatus())) {
            throw new ApiException(ErrorCode.CONFLICT, Lang.t("Báo cáo chưa sẵn sàng", "Report is not ready"));
        }
        return Csv.file(storage.read(r.getStoragePath()), r.getFileName(), "pdf".equals(r.getFormat()) ? MediaType.APPLICATION_PDF : XLSX);
    }

    /** JOB-11: tạo tệp báo cáo. */
    @SuppressWarnings("unchecked")
    void generate(String reportId) {
        Report r = reports.findById(reportId).orElse(null);
        if (r == null) {
            return;
        }
        try {
            String userId = r.getUserId();
            List<String> accs = r.getAccountIds() == null ? List.of() : Arrays.asList(r.getAccountIds().split(","));
            List<String> secs = Arrays.asList(r.getSections().split(","));
            Period period = Period.resolve("custom", null, r.getFromDate(), r.getToDate(), Times.today(clock));
            Map<String, Object> spending = analytics.spending(userId, period, accs);
            Map<String, Object> income = analytics.income(userId, period, accs);
            Data data = new Data(users.findById(userId).map(u -> u.getFullName()).orElse(""), period, spending, income,
                    secs.contains("budget") ? budgetRows(userId, r, (List<Map<String, Object>>) spending.get("byCategory")) : null,
                    secs.contains("debt") ? debts.overview(userId) : null,
                    secs.contains("net_worth") ? health.health(userId) : null, secs);
            byte[] bytes = "pdf".equals(r.getFormat()) ? pdf(data) : xlsx(data);
            String name = "finwise-bao-cao-" + (YearMonth.from(r.getFromDate()).equals(YearMonth.from(r.getToDate()))
                    ? YearMonth.from(r.getFromDate()).toString() : r.getFromDate() + "_" + r.getToDate()) + "." + r.getFormat();
            String path = storage.save("reports", r.getId() + "." + r.getFormat(), bytes);
            tx.executeWithoutResult(s -> reports.findById(reportId).ifPresent(rep -> {
                rep.setStatus("ready");
                rep.setFileName(name);
                rep.setStoragePath(path);
                rep.setSizeBytes((long) bytes.length);
            }));
        } catch (Exception e) {
            log.warn("Tạo báo cáo {} thất bại", reportId, e);
            tx.executeWithoutResult(s -> reports.findById(reportId).ifPresent(rep -> {
                rep.setStatus("failed");
                rep.setErrorMessage("Không tạo được báo cáo: " + e.getClass().getSimpleName());
            }));
        }
    }

    record Data(String userName, Period period, Map<String, Object> spending, Map<String, Object> income,
                List<List<Object>> budget, Map<String, Object> debts, Map<String, Object> health, List<String> sections) {
    }

    /** Ngân sách so với thực tế: hạn mức tháng × số tháng trong kỳ. */
    private List<List<Object>> budgetRows(String userId, Report r, List<Map<String, Object>> byCat) {
        long months = ChronoUnit.MONTHS.between(YearMonth.from(r.getFromDate()), YearMonth.from(r.getToDate())) + 1;
        Map<String, Long> budgets = alertSettings.settings(userId).budgets();
        Map<String, Long> actual = new LinkedHashMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        for (Map<String, Object> row : byCat) {
            Map<String, Object> cat = (Map<String, Object>) row.get("category");
            actual.put((String) cat.get("id"), ((Number) row.get("amount")).longValue());
            names.put((String) cat.get("id"), (String) cat.get("name"));
        }
        List<List<Object>> rows = new ArrayList<>();
        for (var e : budgets.entrySet()) {
            long limit = e.getValue() * months;
            long spent = actual.getOrDefault(e.getKey(), 0L);
            rows.add(List.of(names.getOrDefault(e.getKey(), e.getKey()), limit, spent, limit == 0 ? 0.0 : Money.pct(spent, limit)));
        }
        return rows;
    }

    @SuppressWarnings("unchecked")
    byte[] pdf(Data d) throws Exception {
        try (PdfReportWriter w = new PdfReportWriter()) {
            w.title("Báo cáo tài chính Finwise", d.userName() + " · Kỳ " + Times.vnDate(d.period().from()) + " – " + Times.vnDate(d.period().to())
                    + " · Tạo lúc " + Times.vn(clock.instant()).toLocalDateTime().withNano(0).toString().replace('T', ' '));
            if (d.sections().contains("spending")) {
                w.heading("1. Chi tiêu theo danh mục");
                w.paragraph("Tổng chi: " + Money.vnd(((Number) d.spending().get("total")).longValue())
                        + " · Tổng thu: " + Money.vnd(((Number) d.income().get("total")).longValue())
                        + " · Chênh lệch: " + Money.vnd(((Number) d.income().get("total")).longValue() - ((Number) d.spending().get("total")).longValue())
                        + " · Kỳ trước: " + Money.vnd(((Number) d.spending().get("previousTotal")).longValue()));
                List<List<String>> rows = new ArrayList<>();
                rows.add(List.of("Danh mục", "Số tiền", "Tỷ lệ", "Số giao dịch", "Kỳ trước"));
                for (Map<String, Object> r : (List<Map<String, Object>>) d.spending().get("byCategory")) {
                    rows.add(List.of(String.valueOf(((Map<String, Object>) r.get("category")).get("name")),
                            Money.vnd(((Number) r.get("amount")).longValue()), r.get("percent") + "%",
                            String.valueOf(r.get("transactionCount")), Money.vnd(((Number) r.get("previousAmount")).longValue())));
                }
                w.table(rows, new float[]{3, 2, 1.2f, 1.3f, 2}, true);
            }
            if (d.budget() != null) {
                w.heading("2. Ngân sách so với thực tế");
                if (d.budget().isEmpty()) {
                    w.paragraph("Chưa đặt ngân sách cho danh mục nào (Cài đặt cảnh báo).");
                } else {
                    List<List<String>> rows = new ArrayList<>();
                    rows.add(List.of("Danh mục", "Ngân sách", "Thực tế", "Đã dùng"));
                    for (List<Object> r : d.budget()) {
                        rows.add(List.of(String.valueOf(r.get(0)), Money.vnd((Long) r.get(1)), Money.vnd((Long) r.get(2)), r.get(3) + "%"));
                    }
                    w.table(rows, new float[]{3, 2, 2, 1.3f}, true);
                }
            }
            if (d.debts() != null) {
                Map<String, Object> s = (Map<String, Object>) d.debts().get("summary");
                w.heading("3. Tình hình nợ");
                w.paragraph("Còn phải trả: " + Money.vnd(((Number) s.get("remaining")).longValue()) + " · Đã trả: "
                        + s.get("paidPercent") + "% · Lãi bình quân: " + s.get("averageInterestRate") + "%/năm · Trả tối thiểu hằng tháng: "
                        + Money.vnd(((Number) s.get("monthlyMinimum")).longValue()));
                List<List<String>> rows = new ArrayList<>();
                rows.add(List.of("Khoản nợ", "Còn lại", "Lãi suất", "Trả hằng tháng", "Hạn kế tiếp"));
                for (Map<String, Object> r : (List<Map<String, Object>>) d.debts().get("debts")) {
                    rows.add(List.of(String.valueOf(r.get("name")), Money.vnd(((Number) r.get("remaining")).longValue()), r.get("interestRate") + "%",
                            r.get("monthlyPayment") == null ? "—" : Money.vnd(((Number) r.get("monthlyPayment")).longValue()),
                            r.get("nextDueDate") == null ? "—" : Times.vnDate(LocalDate.parse(r.get("nextDueDate").toString()))));
                }
                w.table(rows, new float[]{3, 2, 1.2f, 2, 1.6f}, true);
            }
            if (d.health() != null) {
                Map<String, Object> nw = (Map<String, Object>) d.health().get("netWorth");
                Map<String, Object> dti = (Map<String, Object>) d.health().get("dti");
                w.heading("4. Tài sản ròng và tỷ lệ nợ / thu nhập");
                w.paragraph("Tài sản: " + Money.vnd(((Number) nw.get("assets")).longValue()) + " · Nợ: " + Money.vnd(((Number) nw.get("liabilities")).longValue())
                        + " · Tài sản ròng: " + Money.vnd(((Number) nw.get("value")).longValue()));
                w.paragraph(dti == null ? "DTI: chưa đủ dữ liệu thu nhập." : "DTI: " + dti.get("ratio") + "% — " + dti.get("message"));
            }
            w.paragraph("Số liệu tính trên giao dịch đã ghi sổ, không gồm chuyển khoản giữa các tài khoản của bạn. Báo cáo chỉ mang tính tham khảo.");
            return w.finish();
        }
    }

    @SuppressWarnings("unchecked")
    byte[] xlsx(Data d) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle header = wb.createCellStyle();
            Font bold = wb.createFont();
            bold.setBold(true);
            header.setFont(bold);
            CellStyle money = wb.createCellStyle();
            money.setDataFormat(wb.createDataFormat().getFormat("#,##0 \"đ\""));

            Sheet summary = wb.createSheet("Tổng quan");
            int r = 0;
            row(summary, r++, header, "Báo cáo tài chính Finwise");
            row(summary, r++, null, "Người dùng", d.userName());
            row(summary, r++, null, "Kỳ", Times.vnDate(d.period().from()) + " – " + Times.vnDate(d.period().to()));
            moneyRow(summary, r++, money, "Tổng chi", ((Number) d.spending().get("total")).longValue());
            moneyRow(summary, r++, money, "Tổng thu", ((Number) d.income().get("total")).longValue());
            moneyRow(summary, r++, money, "Chi kỳ trước", ((Number) d.spending().get("previousTotal")).longValue());
            if (d.health() != null) {
                Map<String, Object> nw = (Map<String, Object>) d.health().get("netWorth");
                moneyRow(summary, r++, money, "Tài sản", ((Number) nw.get("assets")).longValue());
                moneyRow(summary, r++, money, "Nợ", ((Number) nw.get("liabilities")).longValue());
                moneyRow(summary, r++, money, "Tài sản ròng", ((Number) nw.get("value")).longValue());
                Map<String, Object> dti = (Map<String, Object>) d.health().get("dti");
                row(summary, r++, null, "DTI (%)", dti == null ? "—" : String.valueOf(dti.get("ratio")));
            }
            summary.setColumnWidth(0, 22 * 256);
            summary.setColumnWidth(1, 30 * 256);

            if (d.sections().contains("spending")) {
                Sheet s = wb.createSheet("Chi tiêu");
                row(s, 0, header, "Danh mục", "Số tiền", "Tỷ lệ (%)", "Số giao dịch", "Kỳ trước");
                int i = 1;
                for (Map<String, Object> row : (List<Map<String, Object>>) d.spending().get("byCategory")) {
                    Row x = s.createRow(i++);
                    x.createCell(0).setCellValue(String.valueOf(((Map<String, Object>) row.get("category")).get("name")));
                    cell(x, 1, money, ((Number) row.get("amount")).longValue());
                    x.createCell(2).setCellValue(((Number) row.get("percent")).doubleValue());
                    x.createCell(3).setCellValue(((Number) row.get("transactionCount")).doubleValue());
                    cell(x, 4, money, ((Number) row.get("previousAmount")).longValue());
                }
                widths(s, 5);
            }
            if (d.budget() != null) {
                Sheet s = wb.createSheet("Ngân sách");
                row(s, 0, header, "Danh mục", "Ngân sách", "Thực tế", "Đã dùng (%)");
                int i = 1;
                for (List<Object> b : d.budget()) {
                    Row x = s.createRow(i++);
                    x.createCell(0).setCellValue(String.valueOf(b.get(0)));
                    cell(x, 1, money, (Long) b.get(1));
                    cell(x, 2, money, (Long) b.get(2));
                    x.createCell(3).setCellValue(((Number) b.get(3)).doubleValue());
                }
                widths(s, 4);
            }
            if (d.debts() != null) {
                Sheet s = wb.createSheet("Nợ");
                row(s, 0, header, "Khoản nợ", "Bên cho vay", "Còn lại", "Đã trả (%)", "Lãi suất (%/năm)", "Trả hằng tháng", "Hạn kế tiếp");
                int i = 1;
                for (Map<String, Object> row : (List<Map<String, Object>>) d.debts().get("debts")) {
                    Row x = s.createRow(i++);
                    x.createCell(0).setCellValue(String.valueOf(row.get("name")));
                    x.createCell(1).setCellValue(String.valueOf(row.get("lender")));
                    cell(x, 2, money, ((Number) row.get("remaining")).longValue());
                    x.createCell(3).setCellValue(((Number) row.get("paidPercent")).doubleValue());
                    x.createCell(4).setCellValue(((Number) row.get("interestRate")).doubleValue());
                    if (row.get("monthlyPayment") != null) {
                        cell(x, 5, money, ((Number) row.get("monthlyPayment")).longValue());
                    }
                    x.createCell(6).setCellValue(row.get("nextDueDate") == null ? "" : String.valueOf(row.get("nextDueDate")));
                }
                widths(s, 7);
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    private static void row(Sheet s, int i, CellStyle style, String... values) {
        Row r = s.createRow(i);
        for (int c = 0; c < values.length; c++) {
            Cell cell = r.createCell(c);
            cell.setCellValue(values[c]);
            if (style != null) {
                cell.setCellStyle(style);
            }
        }
    }

    private static void moneyRow(Sheet s, int i, CellStyle money, String label, long v) {
        Row r = s.createRow(i);
        r.createCell(0).setCellValue(label);
        cell(r, 1, money, v);
    }

    private static void cell(Row r, int c, CellStyle money, long v) {
        Cell cell = r.createCell(c);
        cell.setCellValue(v);
        cell.setCellStyle(money);
    }

    private static void widths(Sheet s, int n) {
        for (int i = 0; i < n; i++) {
            s.setColumnWidth(i, (i == 0 ? 26 : 18) * 256);
        }
    }

    /** Dọn báo cáo hết hạn (JOB-11, mỗi giờ). */
    public void cleanupExpired() {
        for (Report r : reports.findByExpiresAtBefore(clock.instant())) {
            storage.delete(r.getStoragePath());
            reports.delete(r);
        }
    }
}
