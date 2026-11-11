package com.finwise.common;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Đọc body JSON dạng Map và gom lỗi kiểu dữ liệu vào {@link Checks} (422 INVALID_FORMAT theo trường).
 * Dùng Map thay DTO để phân biệt "không gửi" và "gửi null" ở các API PATCH.
 */
public final class Body {

    private final Map<String, Object> map;
    private final Checks checks;

    public Body(Map<String, Object> map, Checks checks) {
        this.map = map == null ? Map.of() : map;
        this.checks = checks;
    }

    public boolean has(String field) {
        return map.containsKey(field);
    }

    public Map<String, Object> raw() {
        return map;
    }

    public String str(String field) {
        Object v = map.get(field);
        if (v == null) {
            return null;
        }
        if (v instanceof Map || v instanceof List) {
            checks.invalid(field, field + " phải là chuỗi", field + " must be a string");
            return null;
        }
        String s = v.toString().trim();
        return s.isEmpty() ? null : s;
    }

    public Long lng(String field) {
        Object v = map.get(field);
        if (v == null) {
            return null;
        }
        if (v instanceof Number n) {
            double d = n.doubleValue();
            if (d != Math.rint(d)) {
                checks.invalid(field, field + " phải là số nguyên (đồng)", field + " must be an integer");
                return null;
            }
            return n.longValue();
        }
        try {
            return Long.parseLong(v.toString().trim());
        } catch (NumberFormatException e) {
            checks.invalid(field, field + " phải là số nguyên", field + " must be an integer");
            return null;
        }
    }

    public Integer intg(String field) {
        Long l = lng(field);
        if (l == null) {
            return null;
        }
        if (l > Integer.MAX_VALUE || l < Integer.MIN_VALUE) {
            checks.outOfRange(field, field + " quá lớn", field + " is too large");
            return null;
        }
        return l.intValue();
    }

    public Double dbl(String field) {
        Object v = map.get(field);
        if (v == null) {
            return null;
        }
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return Double.parseDouble(v.toString().trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            checks.invalid(field, field + " phải là số", field + " must be a number");
            return null;
        }
    }

    public Boolean bool(String field) {
        Object v = map.get(field);
        if (v == null) {
            return null;
        }
        if (v instanceof Boolean b) {
            return b;
        }
        String s = v.toString().trim().toLowerCase();
        if (s.equals("true") || s.equals("false")) {
            return Boolean.parseBoolean(s);
        }
        checks.invalid(field, field + " phải là true/false", field + " must be boolean");
        return null;
    }

    public LocalDate date(String field) {
        String s = str(field);
        if (s == null) {
            return null;
        }
        try {
            return LocalDate.parse(s);
        } catch (RuntimeException e) {
            checks.invalid(field, "Ngày phải có dạng YYYY-MM-DD", "Date must be YYYY-MM-DD");
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public List<Object> list(String field) {
        Object v = map.get(field);
        if (v == null) {
            return null;
        }
        if (v instanceof List<?> l) {
            return (List<Object>) l;
        }
        checks.invalid(field, field + " phải là mảng", field + " must be an array");
        return null;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> obj(String field) {
        Object v = map.get(field);
        if (v == null) {
            return null;
        }
        if (v instanceof Map<?, ?> m) {
            return (Map<String, Object>) m;
        }
        checks.invalid(field, field + " phải là object", field + " must be an object");
        return null;
    }
}
