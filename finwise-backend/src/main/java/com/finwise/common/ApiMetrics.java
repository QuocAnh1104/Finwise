package com.finwise.common;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;

/** Số liệu API trong bộ nhớ (24 giờ gần nhất): thời gian phản hồi, tỷ lệ lỗi, uptime (ADM-05). */
@Component
public class ApiMetrics {

    private static final long WINDOW_MS = 24L * 3600 * 1000;

    private record Sample(long at, int millis, boolean error) {
    }

    private final ConcurrentLinkedDeque<Sample> samples = new ConcurrentLinkedDeque<>();
    private final AtomicLong healthChecks = new AtomicLong();
    private final AtomicLong healthFailures = new AtomicLong();
    private final Clock clock;
    private final Instant startedAt;

    public ApiMetrics(Clock clock) {
        this.clock = clock;
        this.startedAt = clock.instant();
    }

    public void record(int millis, int status) {
        long now = clock.millis();
        samples.addLast(new Sample(now, millis, status >= 500));
        while (!samples.isEmpty() && now - samples.peekFirst().at() > WINDOW_MS) {
            samples.pollFirst();
        }
        // giới hạn bộ nhớ
        while (samples.size() > 200_000) {
            samples.pollFirst();
        }
    }

    public void recordHealth(boolean ok) {
        healthChecks.incrementAndGet();
        if (!ok) {
            healthFailures.incrementAndGet();
        }
    }

    public record Snapshot(long p50, long p95, double errorRatePercent, double uptimePercent, long count) {
    }

    public Snapshot snapshot() {
        long now = clock.millis();
        List<Integer> durations = new ArrayList<>();
        long errors = 0;
        for (Sample s : samples) {
            if (now - s.at() <= WINDOW_MS) {
                durations.add(s.millis());
                if (s.error()) {
                    errors++;
                }
            }
        }
        durations.sort(Integer::compare);
        long p50 = percentile(durations, 0.50);
        long p95 = percentile(durations, 0.95);
        double errorRate = durations.isEmpty() ? 0 : Math.round(errors * 1000.0 / durations.size()) / 10.0;
        long checks = healthChecks.get();
        double uptime = checks == 0 ? 100.0 : Math.round((checks - healthFailures.get()) * 10000.0 / checks) / 100.0;
        return new Snapshot(p50, p95, errorRate, uptime, durations.size());
    }

    private static long percentile(List<Integer> sorted, double p) {
        if (sorted.isEmpty()) {
            return 0;
        }
        int idx = (int) Math.ceil(p * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(idx, sorted.size() - 1)));
    }

    public Instant startedAt() {
        return startedAt;
    }
}
