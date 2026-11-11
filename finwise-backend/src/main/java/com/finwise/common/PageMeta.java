package com.finwise.common;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** meta phân trang: page (từ 1), pageSize (≤ 100), total, totalPages. */
public final class PageMeta {

    private PageMeta() {
    }

    public record Req(int page, int pageSize) {
        public int offset() {
            return (page - 1) * pageSize;
        }

        public <T> List<T> slice(List<T> all) {
            int from = Math.min(offset(), all.size());
            return all.subList(from, Math.min(from + pageSize, all.size()));
        }
    }

    public static Req req(Integer page, Integer pageSize, int defaultSize) {
        int p = page == null || page < 1 ? 1 : page;
        int s = pageSize == null || pageSize < 1 ? defaultSize : Math.min(pageSize, 100);
        return new Req(p, s);
    }

    public static Map<String, Object> meta(Req req, long total) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("page", req.page());
        m.put("pageSize", req.pageSize());
        m.put("total", total);
        m.put("totalPages", total == 0 ? 0 : (int) ((total + req.pageSize() - 1) / req.pageSize()));
        return m;
    }
}
