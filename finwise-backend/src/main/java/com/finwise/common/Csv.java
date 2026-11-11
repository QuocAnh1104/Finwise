package com.finwise.common;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** Tạo CSV UTF-8 có BOM (Excel đọc đúng tiếng Việt). */
public final class Csv {

    private final StringBuilder sb = new StringBuilder("﻿");
    private int rows;

    public Csv row(Object... values) {
        return row(java.util.Arrays.asList(values));
    }

    public Csv row(List<?> values) {
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            Object v = values.get(i);
            String s = v == null ? "" : v.toString();
            // Chống CSV injection khi mở bằng Excel (giữ số âm)
            if (!s.isEmpty() && "=+@".indexOf(s.charAt(0)) >= 0) {
                s = "'" + s;
            }
            if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
                s = "\"" + s.replace("\"", "\"\"") + "\"";
            }
            sb.append(s);
        }
        sb.append("\r\n");
        rows++;
        return this;
    }

    public int rows() {
        return rows;
    }

    public ResponseEntity<byte[]> response(String filename) {
        return file(sb.toString().getBytes(StandardCharsets.UTF_8), filename, new MediaType("text", "csv", StandardCharsets.UTF_8));
    }

    public static ResponseEntity<byte[]> file(byte[] body, String filename, MediaType type) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .contentType(type)
                .body(body);
    }
}
