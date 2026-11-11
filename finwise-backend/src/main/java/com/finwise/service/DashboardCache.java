package com.finwise.service;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** Cache 60 giây theo người dùng cho DASH-01; tự xóa khi có đồng bộ mới hoặc người dùng sửa dữ liệu. */
@Component
public class DashboardCache {

    private static final long TTL_MS = 60_000;

    private record Entry(long until, Object value) {
    }

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Clock clock;

    public DashboardCache(Clock clock) {
        this.clock = clock;
    }

    @SuppressWarnings("unchecked")
    public <T> T get(String userId, String key, Supplier<T> loader) {
        String k = userId + "|" + key;
        Entry e = entries.get(k);
        long now = clock.millis();
        if (e != null && e.until() > now) {
            return (T) e.value();
        }
        T value = loader.get();
        entries.put(k, new Entry(now + TTL_MS, value));
        return value;
    }

    public void evict(String userId) {
        entries.keySet().removeIf(k -> k.startsWith(userId + "|"));
    }

    @EventListener
    public void onSync(SyncCompletedEvent event) {
        evict(event.userId());
    }
}
