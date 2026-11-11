package com.finwise.common;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Chuẩn hóa văn bản tiếng Việt cho tìm kiếm không dấu ("an uong" khớp "ăn uống"). */
public final class Text {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    private Text() {
    }

    public static String fold(String s) {
        if (s == null) {
            return "";
        }
        String n = Normalizer.normalize(s.replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD);
        return MARKS.matcher(n).replaceAll("").toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    /** Khóa merchant: bỏ dấu, ký tự đặc biệt, cụm số (mã cửa hàng). */
    public static String merchantKey(String s) {
        String f = fold(s).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\b\\d+\\b", " ").replaceAll("\\s+", " ").trim();
        return f.isEmpty() ? fold(s) : f;
    }

    public static String truncate(String s, int max) {
        if (s == null || s.length() <= max) {
            return s;
        }
        return s.substring(0, Math.max(0, max - 1)).trim() + "…";
    }

    public static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
