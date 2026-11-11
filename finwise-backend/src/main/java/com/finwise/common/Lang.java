package com.finwise.common;

/** Ngôn ngữ của request hiện tại (Accept-Language: vi | en, mặc định vi). */
public final class Lang {

    private static final ThreadLocal<String> CURRENT = ThreadLocal.withInitial(() -> "vi");

    private Lang() {
    }

    public static String current() {
        return CURRENT.get();
    }

    public static void set(String header) {
        CURRENT.set(header != null && header.toLowerCase().startsWith("en") ? "en" : "vi");
    }

    public static void clear() {
        CURRENT.remove();
    }

    /** Chọn chuỗi theo ngôn ngữ hiện tại. */
    public static String t(String vi, String en) {
        return "en".equals(current()) ? en : vi;
    }
}
