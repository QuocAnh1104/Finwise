package com.finwise.service;

import com.finwise.config.AppProperties;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gửi email tiếng Việt (xác thực, đặt lại mật khẩu, mã 2FA, cảnh báo). Chưa cấu hình SMTP:
 * ở profile dev thư được in ra log để thử nghiệm; profile khác chỉ ghi cảnh báo, không in nội dung.
 * Có BREVO_API_KEY → gửi qua API HTTPS của Brevo thay cho SMTP (dùng khi nhà cung cấp hosting chặn cổng SMTP,
 * ví dụ gói Free của Render chặn 25/465/587).
 */
@Slf4j
@Service
public class MailService {

    private final ObjectProvider<JavaMailSender> sender;
    private final AppProperties props;
    private final ExecutorService executor;
    private final boolean dev;

    public MailService(ObjectProvider<JavaMailSender> sender, AppProperties props, ExecutorService backgroundExecutor,
                       Environment env) {
        this.sender = sender;
        this.props = props;
        this.executor = backgroundExecutor;
        this.dev = Arrays.asList(env.getActiveProfiles()).contains("dev");
        String host = env.getProperty("spring.mail.host", "");
        this.smtpConfigured = !host.isBlank();
        this.brevoKey = env.getProperty("BREVO_API_KEY", "").trim();
    }

    private final boolean smtpConfigured;
    private final String brevoKey;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private static final Pattern FROM = Pattern.compile("^\s*(.*?)\s*<([^>]+)>\s*$");

    public void send(String to, String subject, String html) {
        executor.submit(() -> deliver(to, subject, html));
    }

    private void deliver(String to, String subject, String html) {
        if (!brevoKey.isEmpty()) {
            deliverBrevo(to, subject, html);
            return;
        }
        JavaMailSender mail = smtpConfigured ? sender.getIfAvailable() : null;
        if (mail == null) {
            if (dev) {
                log.info("[DEV MAIL] Tới: {} | Tiêu đề: {}\n{}", to, subject, html.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " "));
            } else {
                log.warn("Chưa cấu hình SMTP: không gửi được email \"{}\"", subject);
            }
            return;
        }
        try {
            MimeMessage message = mail.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
            helper.setFrom(props.getMail().getFrom());
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(layout(subject, html), true);
            mail.send(message);
            log.info("Đã gửi email \"{}\"", subject);
        } catch (Exception e) {
            log.warn("Gửi email thất bại: {}", e.getMessage());
        }
    }

    private void deliverBrevo(String to, String subject, String html) {
        try {
            String from = props.getMail().getFrom();
            Matcher m = FROM.matcher(from);
            Map<String, Object> sender = m.matches()
                    ? Map.of("name", m.group(1).isEmpty() ? "Finwise" : m.group(1), "email", m.group(2).trim())
                    : Map.of("name", "Finwise", "email", from.trim());
            String body = JSON.writeValueAsString(Map.of(
                    "sender", sender,
                    "to", List.of(Map.of("email", to)),
                    "subject", subject,
                    "htmlContent", layout(subject, html)));
            HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.brevo.com/v3/smtp/email"))
                    .timeout(Duration.ofSeconds(20))
                    .header("api-key", brevoKey)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 == 2) {
                log.info("Đã gửi email \"{}\" qua Brevo", subject);
            } else {
                log.warn("Brevo từ chối email \"{}\": HTTP {} {}", subject, res.statusCode(), res.body());
            }
        } catch (Exception e) {
            log.warn("Gửi email qua Brevo thất bại: {}", e.getMessage());
        }
    }

    private static String layout(String title, String body) {
        return """
                <div style="font-family:Arial,sans-serif;max-width:560px;margin:auto;color:#111827">
                  <h2 style="color:#2563EB">Finwise</h2>
                  <h3>%s</h3>
                  %s
                  <p style="color:#6B7280;font-size:12px;margin-top:24px">Email tự động từ Finwise, vui lòng không trả lời.</p>
                </div>""".formatted(title, body);
    }

    public void verifyEmail(String to, String name, String link) {
        send(to, "Xác thực tài khoản Finwise", "<p>Chào %s,</p><p>Bấm vào liên kết dưới đây để xác thực email (hạn 24 giờ):</p><p><a href=\"%s\">%s</a></p>"
                .formatted(escape(name), link, link));
    }

    public void resetPassword(String to, String name, String link) {
        send(to, "Đặt lại mật khẩu Finwise", "<p>Chào %s,</p><p>Bấm vào liên kết để đặt mật khẩu mới (hạn 30 phút):</p><p><a href=\"%s\">%s</a></p><p>Nếu bạn không yêu cầu, hãy bỏ qua email này.</p>"
                .formatted(escape(name), link, link));
    }

    public void mfaCode(String to, String code) {
        send(to, "Mã xác thực Finwise", "<p>Mã xác thực của bạn là:</p><p style=\"font-size:28px;letter-spacing:6px\"><b>%s</b></p><p>Mã có hiệu lực trong 5 phút.</p>"
                .formatted(code));
    }

    public void alert(String to, String title, String body) {
        send(to, title, "<p>%s</p><p><a href=\"%s\">Mở Finwise</a></p>".formatted(escape(body), props.getFrontendUrl()));
    }

    static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
