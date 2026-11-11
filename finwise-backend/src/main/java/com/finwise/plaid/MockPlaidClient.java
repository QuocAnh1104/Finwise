package com.finwise.plaid;

import com.finwise.common.Ids;
import com.finwise.common.Times;
import com.finwise.plaid.PlaidModels.Exchange;
import com.finwise.plaid.PlaidModels.Institution;
import com.finwise.plaid.PlaidModels.LinkToken;
import com.finwise.plaid.PlaidModels.PlaidAccount;
import com.finwise.plaid.PlaidModels.PlaidLiability;
import com.finwise.plaid.PlaidModels.PlaidRecurring;
import com.finwise.plaid.PlaidModels.PlaidTxn;
import com.finwise.plaid.PlaidModels.SyncPage;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Plaid giả lập (PLAID_ENV=mock): dữ liệu ngân hàng Việt Nam bằng VND, sinh tất định theo ngày để đồng bộ nhiều lần
 * cho cùng kết quả. Mô phỏng đủ hành vi cần kiểm thử: cursor, pending → posted (pending_transaction_id),
 * ITEM_LOGIN_REQUIRED, liabilities của thẻ tín dụng.
 *
 * <p>Plaid chưa phủ ngân hàng Việt Nam (API_CONTRACT §14 điểm 2) nên đây là luồng demo mặc định.
 */
public class MockPlaidClient implements PlaidClient {

    public static final int HISTORY_DAYS = 180;

    public static final Map<String, Institution> INSTITUTIONS = Map.of(
            "ins_vcb", new Institution("ins_vcb", "Vietcombank", "https://cdn.finwise.app/banks/vcb.png"),
            "ins_tcb", new Institution("ins_tcb", "Techcombank", "https://cdn.finwise.app/banks/tcb.png"),
            "ins_mb", new Institution("ins_mb", "MB Bank", "https://cdn.finwise.app/banks/mb.png"),
            "ins_bidv", new Institution("ins_bidv", "BIDV", "https://cdn.finwise.app/banks/bidv.png"),
            "ins_vpb", new Institution("ins_vpb", "VPBank", "https://cdn.finwise.app/banks/vpb.png"),
            "ins_acb", new Institution("ins_acb", "ACB", "https://cdn.finwise.app/banks/acb.png"));

    private final Clock clock;
    private final Set<String> broken = ConcurrentHashMap.newKeySet();

    public MockPlaidClient(Clock clock) {
        this.clock = clock;
    }

    @Override
    public boolean mock() {
        return true;
    }

    @Override
    public String mode() {
        return "mock";
    }

    /** Giả lập ngân hàng yêu cầu đăng nhập lại (dùng cho dữ liệu mẫu và kiểm thử). */
    public void breakItem(String accessToken) {
        broken.add(accessToken);
    }

    private void ensureHealthy(String accessToken) {
        if (accessToken == null || !accessToken.startsWith("access-mock-")) {
            throw new PlaidException("INVALID_ACCESS_TOKEN", "Access token không hợp lệ");
        }
        if (broken.contains(accessToken)) {
            throw new PlaidException(PlaidException.LOGIN_REQUIRED, "Ngân hàng yêu cầu đăng nhập lại");
        }
    }

    @Override
    public LinkToken createLinkToken(String userId, String accessToken) {
        if (accessToken != null) {
            // Chế độ update: coi như người dùng đã đăng nhập lại thành công trong Plaid Link
            broken.remove(accessToken);
        }
        return new LinkToken("link-mock-" + Ids.token(12), clock.instant().plusSeconds(1800));
    }

    @Override
    public Exchange exchangePublicToken(String publicToken) {
        if (publicToken == null || !publicToken.startsWith("public-mock-")) {
            throw new PlaidException("INVALID_PUBLIC_TOKEN", "public_token không hợp lệ (chế độ mock cần public-mock-<institutionId>-…)");
        }
        String institution = institutionOf(publicToken.substring("public-mock-".length()));
        String item = Ids.uuid();
        return new Exchange("access-mock-" + institution + "-" + item, "item-mock-" + item, institution);
    }

    private static String institutionOf(String rest) {
        for (String id : INSTITUTIONS.keySet()) {
            if (rest.equals(id) || rest.startsWith(id + "-")) {
                return id;
            }
        }
        return "ins_bidv";
    }

    @Override
    public Institution institution(String institutionId, String fallbackName) {
        Institution i = INSTITUTIONS.get(institutionId);
        return i != null ? i : new Institution(institutionId, fallbackName == null ? "Ngân hàng" : fallbackName, null);
    }

    private static String inst(String accessToken) {
        return institutionOf(accessToken.substring("access-mock-".length()));
    }

    private static String item(String accessToken) {
        String rest = accessToken.substring("access-mock-".length());
        return rest.substring(rest.indexOf('-', 4) + 1);
    }

    @Override
    public List<PlaidAccount> accounts(String accessToken) {
        ensureHealthy(accessToken);
        String inst = inst(accessToken);
        String item = item(accessToken);
        List<PlaidAccount> list = new ArrayList<>();
        switch (inst) {
            case "ins_vcb" -> {
                list.add(new PlaidAccount(item + "-chk", "Tài khoản thanh toán", "1234", "depository", "checking", 25_000_000.0, 24_800_000.0, null, "VND"));
                list.add(new PlaidAccount(item + "-cc", "Thẻ tín dụng VCB", "4321", "credit", "credit card", 20_500_000.0, 69_500_000.0, 90_000_000.0, "VND"));
            }
            case "ins_tcb" -> list.add(new PlaidAccount(item + "-chk", "Tài khoản thanh toán", "5678", "depository", "checking", 18_230_000.0, 18_230_000.0, null, "VND"));
            case "ins_mb" -> list.add(new PlaidAccount(item + "-chk", "Tài khoản thanh toán", "9012", "depository", "checking", 6_000_000.0, 6_000_000.0, null, "VND"));
            default -> list.add(new PlaidAccount(item + "-chk", "Tài khoản thanh toán", String.valueOf(1000 + Math.abs(inst.hashCode()) % 9000),
                    "depository", "checking", 10_000_000.0, 10_000_000.0, null, "VND"));
        }
        return list;
    }

    @Override
    public List<PlaidAccount> balances(String accessToken) {
        return accounts(accessToken);
    }

    @Override
    public SyncPage transactionsSync(String accessToken, String cursor) {
        ensureHealthy(accessToken);
        LocalDate today = Times.today(clock);
        String inst = inst(accessToken);
        String item = item(accessToken);
        String accountId = item + "-chk";
        List<PlaidTxn> added = new ArrayList<>();
        LocalDate from;
        if (cursor == null || !cursor.startsWith("mock:")) {
            from = today.minusDays(HISTORY_DAYS - 1);
        } else {
            LocalDate last = LocalDate.parse(cursor.substring(5));
            if (last.isBefore(today)) {
                // Giao dịch pending của ngày cũ nay đã ghi sổ: bản posted mang pending_transaction_id
                for (PlaidTxn t : day(inst, item, accountId, last, false)) {
                    added.add(t);
                }
            }
            from = last.plusDays(1);
        }
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            added.addAll(day(inst, item, accountId, d, d.equals(today)));
        }
        return new SyncPage(added, List.of(), List.of(), "mock:" + today, false, "HISTORICAL_UPDATE_COMPLETE");
    }

    /** Giao dịch của một ngày (posted, hoặc pending nếu là hôm nay). */
    List<PlaidTxn> day(String inst, String item, String accountId, LocalDate d, boolean pending) {
        Random r = new Random(Objects.hash(inst, d.toEpochDay()));
        List<Object[]> raw = new ArrayList<>();
        int dom = d.getDayOfMonth();
        boolean lastDayOfMonth = dom == YearMonth.from(d).lengthOfMonth();
        switch (inst) {
            case "ins_vcb" -> {
                if (dom == 5) raw.add(tx(-15_000_000, "Công ty TNHH ABC - Lương tháng", "INCOME", "INCOME_WAGES", 9, r));
                if (dom == 18 && r.nextInt(3) == 0) raw.add(tx(-1_000_000, "Hoàn tiền Shopee", "INCOME", "INCOME_OTHER_INCOME", 10, r));
                if (dom == 3) raw.add(tx(220_000, "Viettel Internet", "RENT_AND_UTILITIES", "RENT_AND_UTILITIES_INTERNET_AND_CABLE", 8, r));
                if (dom == 20) raw.add(tx(round(380_000 + r.nextInt(320_000)), "EVN Điện lực HCM", "RENT_AND_UTILITIES", "RENT_AND_UTILITIES_GAS_AND_ELECTRICITY", 9, r));
                if (dom == 9) raw.add(tx(260_000, "Netflix", "ENTERTAINMENT", "ENTERTAINMENT_TV_AND_MOVIES", 1, r));
                if (dom == 12) raw.add(tx(59_000, "Spotify", "ENTERTAINMENT", "ENTERTAINMENT_MUSIC_AND_AUDIO", 1, r));
                if (dom == 15) raw.add(tx(1_500_000, "FE Credit - Trả góp laptop", "LOAN_PAYMENTS", "LOAN_PAYMENTS_PERSONAL_LOAN_PAYMENT", 10, r));
                if (dom == 20) raw.add(tx(1_000_000, "VPBank - Trả góp xe máy", "LOAN_PAYMENTS", "LOAN_PAYMENTS_CAR_PAYMENT", 10, r));
                if (dom == 6) raw.add(tx(2_000_000, "Chuyển khoản sang Techcombank", "TRANSFER_OUT", "TRANSFER_OUT_ACCOUNT_TRANSFER", 20, r));
                if (lastDayOfMonth && r.nextInt(2) == 0) raw.add(tx(round(90_000 + r.nextInt(90_000)), "CGV Cinemas", "ENTERTAINMENT", "ENTERTAINMENT_TV_AND_MOVIES", 19, r));
                food(raw, r, 0.85);
                if (d.equals(Times.today(clock).minusDays(1))) {
                    raw.add(new Object[]{5_000_000L, "ABC Store", "GENERAL_MERCHANDISE", "GENERAL_MERCHANDISE_OTHER_GENERAL_MERCHANDISE", 14, 32});
                }
            }
            case "ins_tcb" -> {
                if (dom == 6) raw.add(tx(-2_000_000, "Nhận chuyển khoản từ Vietcombank", "TRANSFER_IN", "TRANSFER_IN_ACCOUNT_TRANSFER", 20, r));
                if (r.nextInt(100) < 22) {
                    String[] shops = {"Shopee", "Lazada", "Tiki", "Uniqlo", "Điện Máy Xanh", "Thế Giới Di Động"};
                    raw.add(tx(round(120_000 + r.nextInt(480_000)), shops[r.nextInt(shops.length)], "GENERAL_MERCHANDISE", "GENERAL_MERCHANDISE_ONLINE_MARKETPLACES", 13 + r.nextInt(9), r));
                }
                if (r.nextInt(100) < 25) raw.add(tx(round(45_000 + r.nextInt(30_000)), "Highlands Coffee", "FOOD_AND_DRINK", "FOOD_AND_DRINK_COFFEE", 15, r));
                if (dom == 25 && r.nextInt(2) == 0) raw.add(tx(round(200_000 + r.nextInt(300_000)), "Pharmacity", "MEDICAL", "MEDICAL_PHARMACIES_AND_SUPPLEMENTS", 18, r));
            }
            case "ins_mb" -> {
                if (r.nextInt(100) < 45) raw.add(tx(round(28_000 + r.nextInt(90_000)), "Grab", "TRANSPORTATION", "TRANSPORTATION_TAXIS_AND_RIDE_SHARES", 7 + r.nextInt(14), r));
                if (d.getDayOfWeek().getValue() == 6) raw.add(tx(round(80_000 + r.nextInt(70_000)), "Petrolimex", "TRANSPORTATION", "TRANSPORTATION_GAS", 8, r));
                if (r.nextInt(100) < 10) raw.add(tx(round(15_000 + r.nextInt(25_000)), "Gửi xe Vincom", "TRANSPORTATION", "TRANSPORTATION_PARKING", 18, r));
            }
            default -> {
                food(raw, r, 0.5);
                if (r.nextInt(100) < 10) raw.add(tx(round(100_000 + r.nextInt(300_000)), "Shopee", "GENERAL_MERCHANDISE", "GENERAL_MERCHANDISE_ONLINE_MARKETPLACES", 20, r));
            }
        }
        List<PlaidTxn> out = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            Object[] o = raw.get(i);
            long amount = (Long) o[0];
            String name = (String) o[1];
            int hour = (Integer) o[4];
            int minute = o.length > 5 ? (Integer) o[5] : 0;
            String baseId = "mtx-" + item + "-" + d + "-" + i;
            var dt = d.atTime(LocalTime.of(Math.min(hour, 23), minute)).atZone(Times.VN).toInstant();
            out.add(new PlaidTxn(pending ? baseId + "-p" : baseId, accountId, amount, "VND", d, dt,
                    name.toUpperCase().replace(' ', '*'), name, pending, pending ? null : baseId + "-p",
                    (String) o[2], (String) o[3]));
        }
        return out;
    }

    /** Ăn uống: trung bình ~1,1 khoản / ngày. */
    private static void food(List<Object[]> raw, Random r, double weight) {
        String[][] places = {{"Grab Food", "80000", "140000"}, {"Phở Hòa", "45000", "25000"}, {"Cơm tấm Cali", "40000", "25000"},
                {"Circle K", "20000", "60000"}, {"Highlands Coffee", "45000", "25000"}, {"The Coffee House", "50000", "25000"},
                {"ShopeeFood", "70000", "110000"}, {"Bách Hóa Xanh", "120000", "250000"}};
        int n = r.nextDouble() < weight ? 1 + (r.nextInt(100) < 30 ? 1 : 0) : 0;
        for (int k = 0; k < n; k++) {
            String[] p = places[r.nextInt(places.length)];
            long amount = round(Long.parseLong(p[1]) + r.nextInt(Integer.parseInt(p[2])));
            raw.add(new Object[]{amount, p[0], "FOOD_AND_DRINK", "FOOD_AND_DRINK_RESTAURANT", 11 + r.nextInt(10), r.nextInt(60)});
        }
    }

    private static Object[] tx(long amount, String name, String primary, String detailed, int hour, Random r) {
        return new Object[]{amount, name, primary, detailed, hour, r.nextInt(60)};
    }

    private static long round(long v) {
        return Math.round(v / 1000.0) * 1000;
    }

    @Override
    public List<PlaidRecurring> recurring(String accessToken) {
        ensureHealthy(accessToken);
        return null; // bản giả lập: Backend tự phát hiện từ lịch sử giao dịch
    }

    @Override
    public List<PlaidLiability> liabilities(String accessToken) {
        ensureHealthy(accessToken);
        if (!"ins_vcb".equals(inst(accessToken))) {
            return List.of();
        }
        LocalDate today = Times.today(clock);
        LocalDate due = Times.dayOf(YearMonth.from(today), 25);
        if (due.isBefore(today)) {
            due = Times.dayOf(YearMonth.from(today).plusMonths(1), 25);
        }
        return List.of(new PlaidLiability(item(accessToken) + "-cc", "credit", "Thẻ tín dụng VCB", "Vietcombank",
                20_500_000, null, 90_000_000.0, 21.0, 1_800_000.0, due, null, null, "VND"));
    }

    @Override
    public void removeItem(String accessToken) {
        broken.remove(accessToken);
    }

    @Override
    public boolean verifyWebhook(String body, String verificationHeader) {
        return true;
    }

    @Override
    public void sandboxResetLogin(String accessToken) {
        breakItem(accessToken);
    }

    @Override
    public String sandboxPublicToken(String institutionId) {
        String inst = INSTITUTIONS.containsKey(institutionId) ? institutionId : "ins_vcb";
        return "public-mock-" + inst + "-" + Ids.token(8);
    }
}
