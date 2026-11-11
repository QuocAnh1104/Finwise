package com.finwise.common;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Giới hạn tốc độ theo cửa sổ cố định, lưu trong bộ nhớ (một máy chủ). Nhiều máy chủ thì thay bằng Redis.
 */
@Component
public class RateLimiter {

    private record Window(long startMillis, int count, long lengthMillis) {
    }

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;

    public RateLimiter(Clock clock) {
        this.clock = clock;
    }

    /** Tăng bộ đếm; vượt {@code limit} trong {@code window} thì ném 429 kèm Retry-After. */
    public void check(String key, int limit, Duration window) {
        long now = clock.millis();
        long len = window.toMillis();
        Window w = windows.compute(key, (k, old) -> old == null || now - old.startMillis() >= old.lengthMillis()
                ? new Window(now, 1, len) : new Window(old.startMillis(), old.count() + 1, len));
        if (w.count() > limit) {
            throw ApiException.rateLimited((w.startMillis() + len - now + 999) / 1000);
        }
    }

    /** Chỉ kiểm tra, không tăng (dùng cho bộ đếm đăng nhập sai). */
    public boolean exceeded(String key, int limit) {
        Window w = windows.get(key);
        return w != null && clock.millis() - w.startMillis() < w.lengthMillis() && w.count() >= limit;
    }

    public long retryAfterSeconds(String key) {
        Window w = windows.get(key);
        return w == null ? 1 : Math.max(1, (w.startMillis() + w.lengthMillis() - clock.millis() + 999) / 1000);
    }

    public void increment(String key, Duration window) {
        long now = clock.millis();
        long len = window.toMillis();
        windows.compute(key, (k, old) -> old == null || now - old.startMillis() >= old.lengthMillis()
                ? new Window(now, 1, len) : new Window(old.startMillis(), old.count() + 1, len));
    }

    public void reset(String key) {
        windows.remove(key);
    }

    @Scheduled(fixedDelay = 300_000)
    void cleanup() {
        long now = clock.millis();
        windows.entrySet().removeIf(e -> now - e.getValue().startMillis() >= e.getValue().lengthMillis());
    }
}
