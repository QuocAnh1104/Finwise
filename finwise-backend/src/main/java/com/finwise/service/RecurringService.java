package com.finwise.service;

import com.finwise.common.Text;
import com.finwise.common.Times;
import com.finwise.entity.Account;
import com.finwise.entity.RecurringStream;
import com.finwise.entity.Txn;
import com.finwise.plaid.PlaidModels.PlaidRecurring;
import com.finwise.repo.RecurringStreamRepo;
import com.finwise.repo.TxnRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * F15 — Giao dịch định kỳ. Nguồn chính: Plaid /transactions/recurring/get; Plaid giả lập hoặc không có dữ liệu thì
 * tự phát hiện từ lịch sử (cùng merchant, khoảng cách đều, số tiền ổn định). Luồng không phát sinh 2 kỳ liên tiếp → ended.
 */
@Service
public class RecurringService {

    private final RecurringStreamRepo streams;
    private final TxnRepo txns;
    private final CategoryService categories;
    private final CurrencyConverter fx;
    private final Clock clock;

    public RecurringService(RecurringStreamRepo streams, TxnRepo txns, CategoryService categories, CurrencyConverter fx, Clock clock) {
        this.streams = streams;
        this.txns = txns;
        this.categories = categories;
        this.fx = fx;
        this.clock = clock;
    }

    /** Ghi luồng định kỳ từ Plaid (thay các luồng tự phát hiện cùng merchant). */
    @Transactional
    public void applyPlaid(String userId, List<PlaidRecurring> list, Map<String, Account> accountsByPlaidId) {
        Map<String, RecurringStream> existing = streams.findByUserId(userId).stream()
                .filter(s -> s.getExternalStreamId() != null)
                .collect(Collectors.toMap(RecurringStream::getExternalStreamId, s -> s, (a, b) -> a));
        Set<String> markIds = new HashSet<>();
        for (PlaidRecurring p : list) {
            if (!accountsByPlaidId.containsKey(p.accountId())) {
                continue;
            }
            RecurringStream s = existing.getOrDefault(p.streamId(), new RecurringStream());
            s.setUserId(userId);
            s.setExternalStreamId(p.streamId());
            s.setMerchantName(p.merchantName());
            s.setMerchantKey(Text.merchantKey(p.merchantName()));
            s.setCategoryId(categories.map(p.pfcPrimary(), null, -1, p.merchantName()));
            s.setFrequency(frequency(p.frequency()));
            s.setAverageAmount(fx.toVnd(p.averageAmount(), p.currency()));
            s.setLastDate(p.lastDate() == null ? Times.today(clock) : p.lastDate());
            s.setNextExpectedDate(p.predictedNextDate());
            s.setStatus(p.active() ? "active" : "ended");
            s.setAutoDetected(true);
            s.setUpdatedAt(clock.instant());
            streams.save(s);
            markIds.addAll(p.transactionIds());
        }
        if (!markIds.isEmpty()) {
            for (Txn t : txns.findByUserIdAndExternalIdIn(userId, markIds)) {
                t.setRecurring(true);
            }
        }
    }

    static String frequency(String plaid) {
        return switch (plaid == null ? "" : plaid) {
            case "WEEKLY" -> "weekly";
            case "BIWEEKLY", "SEMI_MONTHLY" -> "biweekly";
            case "ANNUALLY" -> "yearly";
            default -> "monthly";
        };
    }

    /** Tự phát hiện từ 180 ngày giao dịch chi đã ghi sổ. */
    @Transactional
    public void detect(String userId) {
        LocalDate today = Times.today(clock);
        List<Txn> history = txns.posted(userId, today.minusDays(400), today).stream()
                .filter(t -> t.getAmount() < 0 && !t.isTransfer())
                .toList();
        Map<String, List<Txn>> byMerchant = history.stream().collect(Collectors.groupingBy(Txn::getMerchantKey, LinkedHashMap::new, Collectors.toList()));
        Map<String, RecurringStream> existing = streams.findByUserId(userId).stream()
                .filter(s -> s.getExternalStreamId() == null)
                .collect(Collectors.toMap(RecurringStream::getMerchantKey, s -> s, (a, b) -> a));
        Set<String> seen = new HashSet<>();
        for (Map.Entry<String, List<Txn>> e : byMerchant.entrySet()) {
            List<Txn> list = new ArrayList<>(e.getValue());
            list.sort(Comparator.comparing(Txn::getDate));
            Detected d = analyse(list);
            if (d == null) {
                continue;
            }
            seen.add(e.getKey());
            RecurringStream s = existing.getOrDefault(e.getKey(), new RecurringStream());
            Txn last = list.get(list.size() - 1);
            s.setUserId(userId);
            s.setMerchantName(last.getMerchantName());
            s.setMerchantKey(e.getKey());
            s.setCategoryId(last.getCategoryId());
            s.setFrequency(d.frequency());
            s.setAverageAmount(d.average());
            s.setLastDate(last.getDate());
            s.setNextExpectedDate(last.getDate().plusDays(d.intervalDays()));
            // Không phát sinh 2 kỳ liên tiếp → kết thúc
            s.setStatus(today.isAfter(last.getDate().plusDays(2L * d.intervalDays() + 3)) ? "ended" : "active");
            s.setAutoDetected(true);
            s.setUpdatedAt(clock.instant());
            streams.save(s);
            for (Txn t : list) {
                if (Math.abs(Math.abs(t.getAmount()) - d.average()) <= Math.max(d.average() * 0.25, 20_000)) {
                    t.setRecurring(true);
                }
            }
        }
        // Luồng tự phát hiện cũ không còn khớp → kết thúc
        existing.forEach((key, s) -> {
            if (!seen.contains(key)) {
                s.setStatus("ended");
            }
        });
    }

    record Detected(String frequency, int intervalDays, long average) {
    }

    static Detected analyse(List<Txn> list) {
        if (list.size() < 2) {
            return null;
        }
        List<Long> gaps = new ArrayList<>();
        for (int i = 1; i < list.size(); i++) {
            gaps.add(ChronoUnit.DAYS.between(list.get(i - 1).getDate(), list.get(i).getDate()));
        }
        List<Long> sorted = gaps.stream().sorted().toList();
        long median = sorted.get(sorted.size() / 2);
        String freq;
        int interval;
        if (median >= 6 && median <= 8) {
            freq = "weekly";
            interval = 7;
        } else if (median >= 13 && median <= 16) {
            freq = "biweekly";
            interval = 14;
        } else if (median >= 27 && median <= 33) {
            freq = "monthly";
            interval = 30;
        } else if (median >= 350 && median <= 380) {
            freq = "yearly";
            interval = 365;
        } else {
            return null;
        }
        int minCount = "weekly".equals(freq) ? 4 : "yearly".equals(freq) ? 2 : 3;
        if (list.size() < minCount) {
            return null;
        }
        long regular = gaps.stream().filter(g -> Math.abs(g - median) <= Math.max(3, median / 5)).count();
        if (regular < gaps.size() * 0.75) {
            return null;
        }
        double avg = list.stream().mapToLong(t -> Math.abs(t.getAmount())).average().orElse(0);
        double maxDev = list.stream().mapToDouble(t -> Math.abs(Math.abs(t.getAmount()) - avg)).max().orElse(0);
        if (avg == 0 || maxDev > avg * 0.35) {
            return null;
        }
        return new Detected(freq, interval, Math.round(avg / 1000.0) * 1000);
    }

    /** Quy đổi về số tiền mỗi tháng. */
    public static long monthly(RecurringStream s) {
        return switch (s.getFrequency()) {
            case "weekly" -> Math.round(s.getAverageAmount() * 52 / 12.0);
            case "biweekly" -> Math.round(s.getAverageAmount() * 26 / 12.0);
            case "yearly" -> Math.round(s.getAverageAmount() / 12.0);
            default -> s.getAverageAmount();
        };
    }
}
