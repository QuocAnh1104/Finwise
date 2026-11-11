# Finwise Backend

Backend cho hệ thống **AI Chatbot RAG hỗ trợ quản lý và tư vấn tài chính**, viết theo `FEATURE_LIST.md`,
`BACKEND_MODULES_AND_APIS.md` và `API_CONTRACT.md`. Đủ 10 module M0–M9 và toàn bộ API của contract (cộng 1 API dev).

| Thành phần | Lựa chọn |
|---|---|
| Ngôn ngữ / framework | Java 21, Spring Boot 3.5 (Web, Security, Data JPA, Mail) |
| CSDL | H2 file (mặc định, không cần Docker) hoặc PostgreSQL 16 + pgvector; migration Flyway |
| AI | Lớp AI lấy từ repo `AI-RAG-Financial-Management-System` (OpenAiCompatibleClient → Vilao AI, TextExtractor, TextChunker, QueryEmbeddings, Retriever, cách xử lý intent / prompt) |
| Ngân hàng | **Plaid thật** (Sandbox mặc định, đổi sang production bằng biến môi trường); bản giả lập VND chỉ khi đặt `PLAID_ENV=mock` |
| Báo cáo | PDFBox (phông Be Vietnam Pro, OFL) và Apache POI |

## Chạy

Cần **JDK 21** (không cần cài Maven).

```powershell
# File .env cạnh pom.xml (đã tạo sẵn, KHÔNG commit):
#   VILAO_API_KEY=...  PLAID_ENV=sandbox  PLAID_CLIENT_ID=...  PLAID_SECRET=...
.\mvnw.cmd spring-boot:run
```

- API: `http://localhost:8080/api/v1` · Swagger UI: `http://localhost:8080/swagger-ui.html`
- Profile mặc định `dev`: H2 lưu ở `./data`, tệp ở `./storage`, cookie refresh không bắt buộc HTTPS, email in ra log.
- Dữ liệu mẫu tạo tự động lần đầu:
  - Người dùng: `minhanh@gmail.com` / `Finwise@2026` — liên kết **First Platypus Bank qua Plaid Sandbox thật**
    (người dùng sandbox `user_transactions_dynamic`: ~90 ngày giao dịch, thẻ tín dụng, vay sinh viên từ `/liabilities/get`),
    thêm 2 khoản nợ nhập tay, ngân sách, thông báo. Số tiền USD của Plaid được quy đổi sang VND (25.000 đ/USD).
  - Admin: `admin@finwise.app` / `Admin@2026` (đổi bằng `ADMIN_PASSWORD`).
  - Kho tri thức: 6 tài liệu tài chính tiếng Việt trong `src/main/resources/seed/knowledge/`, index bằng `dg/text-embedding-3-large`.
- Muốn làm lại từ đầu: tắt app, xóa thư mục `data/` và `storage/`.
- PostgreSQL: `docker compose up -d postgres` rồi chạy với `--spring.profiles.active=dev,postgres`.
- Test: `.\mvnw.cmd test`.

### Biến môi trường chính

| Biến | Ý nghĩa |
|---|---|
| `VILAO_API_KEY` | Khóa Vilao AI (chat, embedding) |
| `AI_CHAT_MODEL` | Mặc định `chib/gemini-3.8-flash`; dự phòng `AI_FALLBACK_MODEL` = `chib/deepseek-v4.1-flash` |
| `AI_STT_MODEL` | Trống (API key hiện chưa có model giọng nói) → CHAT-08 trả `502 LLM_UNAVAILABLE`; FE dùng Web Speech API |
| `JWT_SECRET` | ≥ 32 ký tự, **bắt buộc** khi triển khai thật |
| `PLAID_ENV`, `PLAID_CLIENT_ID`, `PLAID_SECRET`, `PLAID_TOKEN_KEY` | Dùng Plaid thật (`sandbox`/`production`); thiếu thì chạy giả lập |
| `PLAID_USD_VND_RATE` | Quy đổi USD (Plaid sandbox) sang VND, mặc định 25000 |
| `SMTP_HOST`, `SMTP_USERNAME`, `SMTP_PASSWORD` | Gửi email thật |
| `FRONTEND_URL`, `CORS_ORIGINS` | Link trong email và origin được phép (mặc định `http://localhost:5173`) |
| `COOKIE_SECURE` | `true` khi chạy HTTPS (mặc định `false` ở dev) |

## Ghi chú tích hợp cho FE

- **Plaid Link (luồng thật, Màn 8):** BANK-01 trả `linkToken` dạng `link-sandbox-…` → FE mở Plaid Link (thư viện `react-plaid-link`)
  → chọn ngân hàng bất kỳ, đăng nhập sandbox bằng `user_good` / `pass_good` (hoặc `user_transactions_dynamic` / mật khẩu bất kỳ để có
  nhiều giao dịch) → `onSuccess(publicToken, metadata)` → gửi vào BANK-02 → poll BANK-05 đến khi `completed`.
- **Kết nối lại (BANK-03):** mở Plaid Link với `linkToken` chế độ update; khi `onSuccess` gọi `TX-08` rồi BANK-05.
- **API chỉ dùng khi phát triển (không thuộc contract, bị chặn ở production):**
  - `POST /plaid/sandbox/public-token {"institutionId":"ins_109508"}` — tạo `publicToken` không cần giao diện Plaid Link (dùng cho test / Postman).
  - `POST /plaid/sandbox/reset-login {"connectionId":"…"}` — giả lập ngân hàng yêu cầu đăng nhập lại để thử banner "Cần kết nối lại".
- **Webhook (BANK-07):** Plaid chỉ gọi được địa chỉ công khai. Khi chạy local, đặt `PLAID_WEBHOOK_URL` (ví dụ qua ngrok:
  `https://xxx.ngrok.app/api/v1/plaid/webhook`); không có webhook thì job tự đồng bộ theo `syncFrequency` (mặc định 6 giờ) và `TX-08`.
- **Refresh token:** cookie `refresh_token` có `Path=/api/v1/auth`; FE gọi AUTH-04/05/07/08 với `credentials: "include"`.
- **CHAT-06:** mặc định trả SSE (`message.created → status → token… → sources → message.completed`, hoặc `error`);
  gửi `Accept: application/json` để nhận JSON.
- **USER-04:** có cả `DELETE /me` (kèm body) và `POST /me/delete`.

## Cách hiểu một số điểm trong contract

| Điểm | Cách làm |
|---|---|
| "422 OUT_OF_RANGE", "422 WEAK_PASSWORD", "422 FIELD_READ_ONLY", "PAYMENT_TOO_LOW" | `error.code = "VALIDATION_ERROR"`, mã cụ thể nằm ở `details[].code` (theo bảng mã lỗi §3) |
| `syncStatus` | BANK-04 / ACC-* trả `synced`; BANK-05 trả `completed` khi đồng bộ xong (đúng điều kiện poll của FE) |
| Số liệu phân tích | Chỉ tính giao dịch `posted`, loại chuyển khoản giữa các tài khoản của chính người dùng (§14 điểm 13) |
| Thẻ tín dụng từ Plaid | `principal` = hạn mức, `paidAmount` = phần hạn mức còn trống |
| FC-01 `changePercentVsCurrent` | So với tháng đã trọn gần nhất (trả thêm `comparedMonth`), vì tháng hiện tại chưa kết thúc |
| Ngưỡng confidence RAG | Mặc định 0,45 (đo cho `text-embedding-3-large` ở repo AI); chỉnh ở ADM-21 |
| Thông báo "Cần kết nối lại" | Dùng `type="reminder"` (enum contract chưa có loại riêng) |
| Định kỳ | Lấy từ `/transactions/recurring/get`; Plaid chưa có dữ liệu thì Backend tự phát hiện từ lịch sử |
| Danh mục | Ánh xạ `personal_finance_category`; Plaid trả `OTHER` thì đoán theo tên merchant (Amazon → Mua sắm…) |
| Lần đồng bộ đầu | Plaid trả lịch sử theo 2 đợt → Backend chờ khi Plaid chưa sẵn sàng và đồng bộ lại sau 30 giây |
| Hàng đợi / Redis | Chạy một máy chủ: job nền dùng virtual threads + `@Scheduled`, giới hạn tốc độ và cache trong bộ nhớ |

## Cấu trúc

```
src/main/java/com/finwise/
├── common/   ApiResponse, ApiException, ErrorCode, Checks, RateLimiter, RequestIdFilter, GlobalExceptionHandler…
├── config/   AppProperties, AiProperties, CoreConfig (prefix /api/v1, CORS, Jackson +07:00), SecurityConfig
├── security/ JwtService, JwtAuthFilter, Totp
├── entity/ repo/
├── plaid/    PlaidClient, RealPlaidClient, MockPlaidClient, TokenVault (AES-256-GCM)
├── ai/       client/ (từ repo AI), rag/ (từ repo AI + VectorStore), IntentRouter, ChatTools, ChatOrchestrator, Narrator
├── service/  Auth, User, Bank, Sync, Transaction, SpendingQuery, Analytics, Dashboard, Debt (+ debt/Amortization,
│             StrategySimulator), FinanceHealth, AlertSettings, AlertEngine, Notification, Forecast, Insight, Chat,
│             Rag, Admin, Report, Audit, Mail, Storage…
├── jobs/     ScheduledJobs (JOB-01…12), StartupSeeder
└── web/      Controller theo mã API (AUTH, USER/SEC/SET, BANK/ACC, TX, DASH/AN/NOTI/ALRT/FC, DEBT/FIN, CHAT, REP, ADM)
```
