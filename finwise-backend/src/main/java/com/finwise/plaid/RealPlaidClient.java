package com.finwise.plaid;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finwise.common.Ids;
import com.finwise.common.Times;
import com.finwise.config.AppProperties;
import com.finwise.plaid.PlaidModels.Exchange;
import com.finwise.plaid.PlaidModels.Institution;
import com.finwise.plaid.PlaidModels.LinkToken;
import com.finwise.plaid.PlaidModels.PlaidAccount;
import com.finwise.plaid.PlaidModels.PlaidLiability;
import com.finwise.plaid.PlaidModels.PlaidRecurring;
import com.finwise.plaid.PlaidModels.PlaidTxn;
import com.finwise.plaid.PlaidModels.SyncPage;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Jwks;
import io.jsonwebtoken.security.PublicJwk;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Gọi Plaid REST API (sandbox / development / production) bằng HTTP thuần. Không log access_token hay nội dung.
 */
@Slf4j
public class RealPlaidClient implements PlaidClient {

    private final AppProperties.Plaid props;
    private final RestClient http;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final Map<String, PublicKey> webhookKeys = new ConcurrentHashMap<>();

    public RealPlaidClient(AppProperties.Plaid props, RestClient.Builder builder, ObjectMapper mapper, Clock clock) {
        this.props = props;
        this.mapper = mapper;
        this.clock = clock;
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(Duration.ofSeconds(10));
        f.setReadTimeout(Duration.ofSeconds(60));
        this.http = builder.requestFactory(f).baseUrl(props.baseUrl()).build();
    }

    @Override
    public boolean mock() {
        return false;
    }

    @Override
    public String mode() {
        return props.getEnv();
    }

    private JsonNode post(String path, Map<String, Object> body) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("client_id", props.getClientId());
        payload.put("secret", props.getSecret());
        payload.putAll(body);
        try {
            JsonNode node = http.post().uri(path).contentType(MediaType.APPLICATION_JSON).body(payload).retrieve().body(JsonNode.class);
            if (node == null) {
                throw new PlaidException("EMPTY_RESPONSE", "Plaid trả phản hồi rỗng");
            }
            return node;
        } catch (RestClientResponseException e) {
            String code = "PLAID_ERROR";
            try {
                JsonNode err = mapper.readTree(e.getResponseBodyAsString());
                code = err.path("error_code").asText(code);
            } catch (Exception ignored) {
                // giữ mã mặc định
            }
            log.warn("Plaid {} trả lỗi HTTP {} ({})", path, e.getStatusCode().value(), code);
            throw new PlaidException(code, "Plaid lỗi " + code);
        } catch (RestClientException e) {
            log.warn("Không gọi được Plaid {}: {}", path, e.getClass().getSimpleName());
            throw new PlaidException("PLAID_UNREACHABLE", "Không gọi được Plaid");
        }
    }

    private List<String> countryCodes() {
        return Arrays.stream(props.getCountryCodes().split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    @Override
    public LinkToken createLinkToken(String userId, String accessToken) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("client_name", "Finwise");
        body.put("language", "en");
        body.put("country_codes", countryCodes());
        body.put("user", Map.of("client_user_id", userId));
        if (props.getWebhookUrl() != null && !props.getWebhookUrl().isBlank()) {
            body.put("webhook", props.getWebhookUrl());
        }
        if (accessToken != null) {
            body.put("access_token", accessToken);
        } else {
            body.put("products", List.of("transactions"));
            body.put("optional_products", List.of("liabilities"));
            body.put("transactions", Map.of("days_requested", 90));
        }
        JsonNode r = post("/link/token/create", body);
        Instant exp = parseInstant(r.path("expiration").asText(null));
        return new LinkToken(r.path("link_token").asText(), exp == null ? clock.instant().plusSeconds(1800) : exp);
    }

    @Override
    public Exchange exchangePublicToken(String publicToken) {
        JsonNode r = post("/item/public_token/exchange", Map.of("public_token", publicToken));
        String accessToken = r.path("access_token").asText();
        String institutionId = null;
        try {
            institutionId = post("/item/get", Map.of("access_token", accessToken)).path("item").path("institution_id").asText(null);
        } catch (PlaidException e) {
            log.debug("Không lấy được institution_id của Item: {}", e.plaidCode());
        }
        return new Exchange(accessToken, r.path("item_id").asText(), institutionId);
    }

    @Override
    public Institution institution(String institutionId, String fallbackName) {
        if (institutionId == null) {
            return new Institution(null, fallbackName, null);
        }
        try {
            JsonNode r = post("/institutions/get_by_id", Map.of("institution_id", institutionId, "country_codes", countryCodes(),
                    "options", Map.of("include_optional_metadata", true)));
            JsonNode ins = r.path("institution");
            String logo = ins.path("logo").isTextual() && !ins.path("logo").asText().isBlank()
                    ? "data:image/png;base64," + ins.path("logo").asText() : null;
            return new Institution(institutionId, ins.path("name").asText(fallbackName), logo);
        } catch (PlaidException e) {
            return new Institution(institutionId, fallbackName, null);
        }
    }

    @Override
    public List<PlaidAccount> accounts(String accessToken) {
        return parseAccounts(post("/accounts/get", Map.of("access_token", accessToken)));
    }

    @Override
    public List<PlaidAccount> balances(String accessToken) {
        return parseAccounts(post("/accounts/balance/get", Map.of("access_token", accessToken)));
    }

    private static List<PlaidAccount> parseAccounts(JsonNode r) {
        List<PlaidAccount> list = new ArrayList<>();
        for (JsonNode a : r.path("accounts")) {
            JsonNode b = a.path("balances");
            list.add(new PlaidAccount(a.path("account_id").asText(), a.path("name").asText(), text(a, "mask"),
                    a.path("type").asText("other"), a.path("subtype").asText("other"), num(b, "current"), num(b, "available"),
                    num(b, "limit"), b.path("iso_currency_code").asText(b.path("unofficial_currency_code").asText("USD"))));
        }
        return list;
    }

    @Override
    public SyncPage transactionsSync(String accessToken, String cursor) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("access_token", accessToken);
        if (cursor != null) {
            body.put("cursor", cursor);
        }
        body.put("count", 500);
        body.put("options", Map.of("include_personal_finance_category", true, "days_requested", 90));
        JsonNode r = post("/transactions/sync", body);
        List<PlaidTxn> added = new ArrayList<>();
        r.path("added").forEach(t -> added.add(parseTxn(t)));
        List<PlaidTxn> modified = new ArrayList<>();
        r.path("modified").forEach(t -> modified.add(parseTxn(t)));
        List<String> removed = new ArrayList<>();
        r.path("removed").forEach(t -> removed.add(t.path("transaction_id").asText()));
        return new SyncPage(added, modified, removed, r.path("next_cursor").asText(null), r.path("has_more").asBoolean(false),
                r.path("transactions_update_status").asText(null));
    }

    private static PlaidTxn parseTxn(JsonNode t) {
        JsonNode pfc = t.path("personal_finance_category");
        Instant dt = parseInstant(text(t, "datetime"));
        if (dt == null) {
            dt = parseInstant(text(t, "authorized_datetime"));
        }
        return new PlaidTxn(t.path("transaction_id").asText(), t.path("account_id").asText(), t.path("amount").asDouble(),
                t.path("iso_currency_code").asText(t.path("unofficial_currency_code").asText("USD")),
                LocalDate.parse(t.path("date").asText()), dt, t.path("name").asText(""), text(t, "merchant_name"),
                t.path("pending").asBoolean(false), text(t, "pending_transaction_id"),
                pfc.path("primary").asText(null), pfc.path("detailed").asText(null));
    }

    @Override
    public List<PlaidRecurring> recurring(String accessToken) {
        JsonNode r = post("/transactions/recurring/get", Map.of("access_token", accessToken,
                "options", Map.of("include_personal_finance_category", true)));
        List<PlaidRecurring> list = new ArrayList<>();
        for (JsonNode s : r.path("outflow_streams")) {
            List<String> ids = new ArrayList<>();
            s.path("transaction_ids").forEach(i -> ids.add(i.asText()));
            String merchant = text(s, "merchant_name");
            list.add(new PlaidRecurring(s.path("stream_id").asText(), s.path("account_id").asText(),
                    merchant != null && !merchant.isBlank() ? merchant : s.path("description").asText("Định kỳ"), s.path("frequency").asText("MONTHLY"),
                    Math.abs(s.path("average_amount").path("amount").asDouble()),
                    s.path("average_amount").path("iso_currency_code").asText("USD"),
                    parseDate(text(s, "last_date")), parseDate(text(s, "predicted_next_date")), s.path("is_active").asBoolean(true),
                    s.path("personal_finance_category").path("primary").asText(null), ids));
        }
        return list;
    }

    @Override
    public List<PlaidLiability> liabilities(String accessToken) {
        JsonNode r;
        try {
            r = post("/liabilities/get", Map.of("access_token", accessToken));
        } catch (PlaidException e) {
            if ("PRODUCTS_NOT_SUPPORTED".equals(e.plaidCode()) || "PRODUCT_NOT_READY".equals(e.plaidCode())
                    || "NO_LIABILITY_ACCOUNTS".equals(e.plaidCode()) || "INVALID_PRODUCT".equals(e.plaidCode())) {
                return List.of();
            }
            throw e;
        }
        Map<String, JsonNode> accounts = new LinkedHashMap<>();
        r.path("accounts").forEach(a -> accounts.put(a.path("account_id").asText(), a));
        List<PlaidLiability> list = new ArrayList<>();
        JsonNode l = r.path("liabilities");
        for (JsonNode c : l.path("credit")) {
            JsonNode acc = accounts.get(c.path("account_id").asText());
            double apr = 0;
            for (JsonNode a : c.path("aprs")) {
                if ("purchase_apr".equals(a.path("apr_type").asText())) {
                    apr = a.path("apr_percentage").asDouble();
                }
            }
            double balance = c.path("last_statement_balance").asDouble(acc == null ? 0 : acc.path("balances").path("current").asDouble());
            list.add(new PlaidLiability(c.path("account_id").asText(), "credit", acc == null ? "Thẻ tín dụng" : acc.path("name").asText("Thẻ tín dụng"),
                    null, balance, null, acc == null ? null : num(acc.path("balances"), "limit"), apr,
                    num(c, "minimum_payment_amount"), parseDate(text(c, "next_payment_due_date")), null, null,
                    acc == null ? "USD" : acc.path("balances").path("iso_currency_code").asText("USD")));
        }
        for (JsonNode s : l.path("student")) {
            JsonNode acc = accounts.get(s.path("account_id").asText());
            double outstanding = s.path("outstanding_interest_amount").asDouble(0)
                    + (acc == null ? 0 : acc.path("balances").path("current").asDouble());
            list.add(new PlaidLiability(s.path("account_id").asText(), "student", s.path("loan_name").asText("Vay sinh viên"),
                    text(s, "servicer_address") == null ? null : "Student loan servicer", outstanding,
                    num(s, "origination_principal_amount"), null, s.path("interest_rate_percentage").asDouble(),
                    num(s, "minimum_payment_amount"), parseDate(text(s, "next_payment_due_date")),
                    parseDate(text(s, "origination_date")), null,
                    acc == null ? "USD" : acc.path("balances").path("iso_currency_code").asText("USD")));
        }
        for (JsonNode m : l.path("mortgage")) {
            JsonNode acc = accounts.get(m.path("account_id").asText());
            Integer term = null;
            String termText = text(m, "loan_term");
            if (termText != null && termText.matches("\\d+\\s*year.*")) {
                term = Integer.parseInt(termText.replaceAll("\\D.*", "")) * 12;
            }
            list.add(new PlaidLiability(m.path("account_id").asText(), "mortgage", acc == null ? "Vay thế chấp" : acc.path("name").asText("Vay thế chấp"),
                    null, acc == null ? 0 : acc.path("balances").path("current").asDouble(),
                    num(m, "origination_principal_amount"), null, m.path("interest_rate").path("percentage").asDouble(),
                    num(m, "next_monthly_payment"), parseDate(text(m, "next_payment_due_date")),
                    parseDate(text(m, "origination_date")), term,
                    acc == null ? "USD" : acc.path("balances").path("iso_currency_code").asText("USD")));
        }
        return list;
    }

    @Override
    public void removeItem(String accessToken) {
        post("/item/remove", Map.of("access_token", accessToken));
    }

    /**
     * Xác minh webhook: header Plaid-Verification là JWT ES256; lấy khóa theo kid qua /webhook_verification_key/get,
     * kiểm tra chữ ký, iat ≤ 5 phút và request_body_sha256 khớp body.
     */
    @Override
    public boolean verifyWebhook(String body, String header) {
        if (header == null || header.isBlank()) {
            return false;
        }
        try {
            String headerJson = new String(Base64.getUrlDecoder().decode(header.split("\\.")[0]), StandardCharsets.UTF_8);
            JsonNode h = mapper.readTree(headerJson);
            if (!"ES256".equals(h.path("alg").asText())) {
                return false;
            }
            String kid = h.path("kid").asText();
            PublicKey key = webhookKeys.computeIfAbsent(kid, k -> {
                JsonNode r = post("/webhook_verification_key/get", Map.of("key_id", k));
                try {
                    PublicJwk<?> jwk = (PublicJwk<?>) Jwks.parser().build().parse(mapper.writeValueAsString(r.path("key")));
                    return (PublicKey) jwk.toKey();
                } catch (Exception e) {
                    throw new PlaidException("WEBHOOK_KEY", "Không đọc được khóa webhook");
                }
            });
            Claims claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(header).getPayload();
            Instant iat = claims.getIssuedAt().toInstant();
            if (iat.isBefore(clock.instant().minusSeconds(300))) {
                return false;
            }
            return Ids.sha256(body).equalsIgnoreCase(String.valueOf(claims.get("request_body_sha256")));
        } catch (Exception e) {
            log.warn("Webhook Plaid không hợp lệ: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public String sandboxPublicToken(String institutionId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("institution_id", institutionId == null || institutionId.isBlank() ? "ins_109508" : institutionId);
        body.put("initial_products", List.of("transactions", "liabilities"));
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("override_username", "user_transactions_dynamic");
        options.put("override_password", "pass_good");
        options.put("transactions", Map.of("days_requested", 90));
        if (props.getWebhookUrl() != null && !props.getWebhookUrl().isBlank()) {
            options.put("webhook", props.getWebhookUrl());
        }
        body.put("options", options);
        try {
            return post("/sandbox/public_token/create", body).path("public_token").asText();
        } catch (PlaidException e) {
            if (!"PRODUCTS_NOT_SUPPORTED".equals(e.plaidCode())) {
                throw e;
            }
            // Ngân hàng sandbox không hỗ trợ liabilities → chỉ lấy giao dịch
            body.put("initial_products", List.of("transactions"));
            return post("/sandbox/public_token/create", body).path("public_token").asText();
        }
    }

    @Override
    public void sandboxResetLogin(String accessToken) {
        post("/sandbox/item/reset_login", Map.of("access_token", accessToken));
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.isMissingNode() || v.isNull() ? null : v.asText();
    }

    private static Double num(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.isMissingNode() || v.isNull() ? null : v.asDouble();
    }

    private static LocalDate parseDate(String s) {
        try {
            return s == null ? null : LocalDate.parse(s);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Instant parseInstant(String s) {
        if (s == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(s).toInstant();
        } catch (RuntimeException e) {
            try {
                return Instant.parse(s);
            } catch (RuntimeException e2) {
                return null;
            }
        }
    }

    @SuppressWarnings("unused")
    private static String vnDate(Instant i) {
        return Times.date(i).toString();
    }
}
