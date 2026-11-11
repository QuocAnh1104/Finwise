package com.finwise.service.report;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Viết PDF đơn giản (tiêu đề, đoạn văn, bảng) bằng PDFBox với phông Be Vietnam Pro (hỗ trợ dấu tiếng Việt). */
public class PdfReportWriter implements AutoCloseable {

    private static final float MARGIN = 48;
    private static final Color PRIMARY = new Color(37, 99, 235);
    private static final Color MUTED = new Color(107, 114, 128);
    private static final Color LINE = new Color(229, 231, 235);

    private final PDDocument doc = new PDDocument();
    private final PDFont regular;
    private final PDFont bold;
    private PDPageContentStream cs;
    private float y;

    public PdfReportWriter() throws IOException {
        regular = load("/fonts/BeVietnamPro-Regular.ttf");
        bold = load("/fonts/BeVietnamPro-Bold.ttf");
        newPage();
    }

    private PDFont load(String path) throws IOException {
        try (InputStream in = PdfReportWriter.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("Thiếu phông chữ " + path);
            }
            return PDType0Font.load(doc, in);
        }
    }

    private void newPage() throws IOException {
        if (cs != null) {
            cs.close();
        }
        PDPage page = new PDPage(PDRectangle.A4);
        doc.addPage(page);
        cs = new PDPageContentStream(doc, page);
        y = PDRectangle.A4.getHeight() - MARGIN;
    }

    private float width() {
        return PDRectangle.A4.getWidth() - 2 * MARGIN;
    }

    private void ensure(float needed) throws IOException {
        if (y - needed < MARGIN) {
            newPage();
        }
    }

    private void text(String s, PDFont font, float size, float x, float yPos, Color color) throws IOException {
        cs.beginText();
        cs.setFont(font, size);
        cs.setNonStrokingColor(color);
        cs.newLineAtOffset(x, yPos);
        cs.showText(s == null ? "" : s.replace('\n', ' ').replace('\t', ' '));
        cs.endText();
    }

    public void title(String s, String subtitle) throws IOException {
        ensure(60);
        text(s, bold, 20, MARGIN, y - 20, PRIMARY);
        y -= 30;
        if (subtitle != null) {
            for (String line : wrap(subtitle, regular, 10, width())) {
                text(line, regular, 10, MARGIN, y - 10, MUTED);
                y -= 14;
            }
        }
        y -= 8;
    }

    public void heading(String s) throws IOException {
        ensure(40);
        y -= 10;
        text(s, bold, 13, MARGIN, y - 13, Color.BLACK);
        y -= 20;
    }

    public void paragraph(String s) throws IOException {
        for (String line : wrap(s, regular, 10, width())) {
            ensure(16);
            text(line, regular, 10, MARGIN, y - 10, Color.DARK_GRAY);
            y -= 14;
        }
        y -= 4;
    }

    /** Bảng: hàng đầu là tiêu đề; {@code widths} là tỷ lệ cột; cột từ thứ 2 căn phải nếu {@code rightAlign}. */
    public void table(List<List<String>> rows, float[] widths, boolean rightAlign) throws IOException {
        float total = 0;
        for (float w : widths) {
            total += w;
        }
        float[] cols = new float[widths.length];
        for (int i = 0; i < widths.length; i++) {
            cols[i] = widths[i] / total * width();
        }
        for (int r = 0; r < rows.size(); r++) {
            ensure(20);
            List<String> row = rows.get(r);
            PDFont f = r == 0 ? bold : regular;
            float x = MARGIN;
            for (int c = 0; c < row.size() && c < cols.length; c++) {
                String cell = fit(row.get(c), f, 9.5f, cols[c] - 6);
                float tx = x + 3;
                if (rightAlign && c > 0) {
                    tx = x + cols[c] - 3 - f.getStringWidth(cell) / 1000 * 9.5f;
                }
                text(cell, f, 9.5f, tx, y - 12, r == 0 ? MUTED : Color.BLACK);
                x += cols[c];
            }
            y -= 17;
            cs.setStrokingColor(LINE);
            cs.moveTo(MARGIN, y + 2);
            cs.lineTo(MARGIN + width(), y + 2);
            cs.stroke();
        }
        y -= 8;
    }

    private static String fit(String s, PDFont font, float size, float max) throws IOException {
        String v = s == null ? "" : s;
        if (font.getStringWidth(v) / 1000 * size <= max) {
            return v;
        }
        while (v.length() > 1 && font.getStringWidth(v + "…") / 1000 * size > max) {
            v = v.substring(0, v.length() - 1);
        }
        return v + "…";
    }

    private static List<String> wrap(String s, PDFont font, float size, float max) throws IOException {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : (s == null ? "" : s).split("\\s+")) {
            String candidate = line.isEmpty() ? word : line + " " + word;
            if (font.getStringWidth(candidate) / 1000 * size > max && !line.isEmpty()) {
                lines.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(candidate);
            }
        }
        if (!line.isEmpty()) {
            lines.add(line.toString());
        }
        return lines;
    }

    public byte[] finish() throws IOException {
        cs.close();
        cs = null;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.save(out);
        return out.toByteArray();
    }

    @Override
    public void close() throws IOException {
        if (cs != null) {
            cs.close();
        }
        doc.close();
    }
}
