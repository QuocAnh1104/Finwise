-- =====================================================================
-- Finwise — lược đồ dữ liệu (dùng chung PostgreSQL và H2 chế độ PostgreSQL).
-- Nguyên tắc (BACKEND_MODULES_AND_APIS §7): mọi bảng của người dùng có user_id + chỉ mục; tiền là số nguyên VND;
-- thời điểm lưu UTC; xóa người dùng xóa dây chuyền, trừ audit_logs (ẩn danh hóa user_id).
-- =====================================================================

-- ---------- M1 Identity ----------
CREATE TABLE users (
    id                   VARCHAR(36)  PRIMARY KEY,
    full_name            VARCHAR(120) NOT NULL,
    email                VARCHAR(200) NOT NULL UNIQUE,
    email_verified       BOOLEAN      NOT NULL DEFAULT FALSE,
    password_hash        VARCHAR(100) NOT NULL,
    phone                VARCHAR(20),
    date_of_birth        DATE,
    gender               VARCHAR(10),
    address              VARCHAR(300),
    avatar_url           VARCHAR(500),
    avatar_version       INTEGER      NOT NULL DEFAULT 0,
    currency             VARCHAR(3)   NOT NULL DEFAULT 'VND',
    language             VARCHAR(5)   NOT NULL DEFAULT 'vi',
    role                 VARCHAR(10)  NOT NULL DEFAULT 'user',
    status               VARCHAR(10)  NOT NULL DEFAULT 'active',
    status_reason        VARCHAR(500),
    two_factor_enabled   BOOLEAN      NOT NULL DEFAULT FALSE,
    mfa_method           VARCHAR(10),
    totp_secret          VARCHAR(64),
    pending_mfa_method   VARCHAR(10),
    pending_totp_secret  VARCHAR(64),
    password_changed_at  TIMESTAMP WITH TIME ZONE,
    locked_until         TIMESTAMP WITH TIME ZONE,
    last_active_at       TIMESTAMP WITH TIME ZONE,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE user_preferences (
    user_id         VARCHAR(36) PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    theme           VARCHAR(10) NOT NULL DEFAULT 'light',
    language        VARCHAR(5)  NOT NULL DEFAULT 'vi',
    notify_in_app   BOOLEAN     NOT NULL DEFAULT TRUE,
    notify_email    BOOLEAN     NOT NULL DEFAULT FALSE,
    sync_frequency  VARCHAR(5)  NOT NULL DEFAULT '6h',
    last_auto_sync_at TIMESTAMP WITH TIME ZONE
);

-- Token dùng một lần: xác thực email, đặt lại mật khẩu
CREATE TABLE email_tokens (
    id          VARCHAR(36) PRIMARY KEY,
    user_id     VARCHAR(36) NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    purpose     VARCHAR(20) NOT NULL,
    token_hash  VARCHAR(64) NOT NULL UNIQUE,
    expires_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at     TIMESTAMP WITH TIME ZONE,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_email_tokens_user ON email_tokens (user_id);

-- Thử thách 2FA: đăng nhập (mfaToken) hoặc bật 2FA bằng email
CREATE TABLE mfa_challenges (
    id              VARCHAR(36) PRIMARY KEY,
    user_id         VARCHAR(36) NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    purpose         VARCHAR(10) NOT NULL,
    token_hash      VARCHAR(64) UNIQUE,
    method          VARCHAR(10) NOT NULL,
    code_hash       VARCHAR(64),
    code_expires_at TIMESTAMP WITH TIME ZONE,
    attempts        INTEGER     NOT NULL DEFAULT 0,
    last_sent_at    TIMESTAMP WITH TIME ZONE,
    remember_me     BOOLEAN     NOT NULL DEFAULT FALSE,
    expires_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at         TIMESTAMP WITH TIME ZONE,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_mfa_challenges_user ON mfa_challenges (user_id);

CREATE TABLE mfa_backup_codes (
    id         VARCHAR(36) PRIMARY KEY,
    user_id    VARCHAR(36) NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    code_hash  VARCHAR(64) NOT NULL,
    used_at    TIMESTAMP WITH TIME ZONE
);
CREATE INDEX idx_backup_codes_user ON mfa_backup_codes (user_id);

CREATE TABLE sessions (
    id                   VARCHAR(36)  PRIMARY KEY,
    user_id              VARCHAR(36)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    refresh_token_hash   VARCHAR(64)  NOT NULL UNIQUE,
    previous_token_hash  VARCHAR(64),
    device               VARCHAR(100),
    browser              VARCHAR(100),
    ip                   VARCHAR(64),
    location             VARCHAR(100),
    remember_me          BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    last_active_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at           TIMESTAMP WITH TIME ZONE
);
CREATE INDEX idx_sessions_user ON sessions (user_id);
CREATE INDEX idx_sessions_prev ON sessions (previous_token_hash);

-- Ngày hoạt động của người dùng (thống kê "Hoạt động hôm nay", ADM-01)
CREATE TABLE user_activity_days (
    user_id        VARCHAR(36) NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    activity_date  DATE        NOT NULL,
    PRIMARY KEY (user_id, activity_date)
);

-- ---------- M2 Banking ----------
CREATE TABLE bank_connections (
    id                     VARCHAR(36)  PRIMARY KEY,
    user_id                VARCHAR(36)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    plaid_item_id          VARCHAR(100) NOT NULL,
    access_token_enc       VARCHAR(1000),
    institution_id         VARCHAR(100),
    institution_name       VARCHAR(200) NOT NULL,
    institution_logo_url   VARCHAR(500),
    status                 VARCHAR(20)  NOT NULL,
    sync_status            VARCHAR(20)  NOT NULL,
    sync_phase             VARCHAR(20),
    sync_percent           INTEGER      NOT NULL DEFAULT 0,
    sync_cursor            VARCHAR(2000),
    imported_transactions  INTEGER      NOT NULL DEFAULT 0,
    initial_sync_days      INTEGER      NOT NULL DEFAULT 90,
    products               VARCHAR(200),
    last_error             VARCHAR(500),
    last_synced_at         TIMESTAMP WITH TIME ZONE,
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    disconnected_at        TIMESTAMP WITH TIME ZONE
);
CREATE INDEX idx_connections_user ON bank_connections (user_id);
CREATE INDEX idx_connections_item ON bank_connections (plaid_item_id);

CREATE TABLE accounts (
    id                   VARCHAR(36)  PRIMARY KEY,
    user_id              VARCHAR(36)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    connection_id        VARCHAR(36)  NOT NULL REFERENCES bank_connections (id) ON DELETE CASCADE,
    plaid_account_id     VARCHAR(100) NOT NULL,
    institution_name     VARCHAR(200) NOT NULL,
    name                 VARCHAR(200) NOT NULL,
    mask                 VARCHAR(10),
    type                 VARCHAR(20)  NOT NULL,
    subtype              VARCHAR(20)  NOT NULL,
    current_balance      BIGINT       NOT NULL DEFAULT 0,
    available_balance    BIGINT,
    credit_limit         BIGINT,
    currency             VARCHAR(3)   NOT NULL DEFAULT 'VND',
    status               VARCHAR(20)  NOT NULL DEFAULT 'active',
    low_balance_alerted  BOOLEAN      NOT NULL DEFAULT FALSE,
    last_synced_at       TIMESTAMP WITH TIME ZONE,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_accounts_user ON accounts (user_id);
CREATE INDEX idx_accounts_connection ON accounts (connection_id);

CREATE TABLE balance_snapshots (
    account_id     VARCHAR(36) NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    snapshot_date  DATE        NOT NULL,
    user_id        VARCHAR(36) NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    balance        BIGINT      NOT NULL,
    PRIMARY KEY (account_id, snapshot_date)
);
CREATE INDEX idx_balance_snapshots_user ON balance_snapshots (user_id, snapshot_date);

-- ---------- M3 Transactions ----------
CREATE TABLE categories (
    id             VARCHAR(36)  PRIMARY KEY,
    category_key   VARCHAR(40)  NOT NULL UNIQUE,
    name           VARCHAR(100) NOT NULL,
    icon           VARCHAR(40)  NOT NULL,
    color          VARCHAR(10)  NOT NULL,
    kind           VARCHAR(10)  NOT NULL,
    plaid_primary  VARCHAR(500),
    sort_order     INTEGER      NOT NULL DEFAULT 0
);

CREATE TABLE transactions (
    id                   VARCHAR(36)  PRIMARY KEY,
    user_id              VARCHAR(36)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    account_id           VARCHAR(36)  NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    external_id          VARCHAR(100) NOT NULL,
    merchant_name        VARCHAR(200) NOT NULL,
    merchant_key         VARCHAR(200) NOT NULL,
    description          VARCHAR(500),
    amount               BIGINT       NOT NULL,
    currency             VARCHAR(3)   NOT NULL DEFAULT 'VND',
    txn_date             DATE         NOT NULL,
    txn_datetime         TIMESTAMP WITH TIME ZONE,
    status               VARCHAR(10)  NOT NULL,
    category_id          VARCHAR(36)  NOT NULL REFERENCES categories (id),
    category_source      VARCHAR(10)  NOT NULL,
    plaid_category       VARCHAR(100),
    note                 VARCHAR(500),
    is_recurring         BOOLEAN      NOT NULL DEFAULT FALSE,
    is_transfer          BOOLEAN      NOT NULL DEFAULT FALSE,
    search_text          VARCHAR(1000) NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_transactions_external UNIQUE (user_id, external_id)
);
CREATE INDEX idx_transactions_user_date ON transactions (user_id, txn_date DESC);
CREATE INDEX idx_transactions_account_date ON transactions (account_id, txn_date DESC);
CREATE INDEX idx_transactions_user_merchant ON transactions (user_id, merchant_key);

CREATE TABLE merchant_category_rules (
    user_id       VARCHAR(36)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    merchant_key  VARCHAR(200) NOT NULL,
    category_id   VARCHAR(36)  NOT NULL REFERENCES categories (id),
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (user_id, merchant_key)
);

CREATE TABLE recurring_streams (
    id                  VARCHAR(36)  PRIMARY KEY,
    user_id             VARCHAR(36)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    merchant_name       VARCHAR(200) NOT NULL,
    merchant_key        VARCHAR(200) NOT NULL,
    category_id         VARCHAR(36)  NOT NULL REFERENCES categories (id),
    frequency           VARCHAR(10)  NOT NULL,
    average_amount      BIGINT       NOT NULL,
    last_date           DATE         NOT NULL,
    next_expected_date  DATE,
    status              VARCHAR(10)  NOT NULL,
    auto_detected       BOOLEAN      NOT NULL DEFAULT TRUE,
    external_stream_id  VARCHAR(100),
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_recurring_user ON recurring_streams (user_id);

CREATE TABLE sync_jobs (
    id             VARCHAR(36) PRIMARY KEY,
    user_id        VARCHAR(36) NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    connection_id  VARCHAR(36),
    status         VARCHAR(10) NOT NULL,
    error          VARCHAR(500),
    started_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    finished_at    TIMESTAMP WITH TIME ZONE
);
CREATE INDEX idx_sync_jobs_user ON sync_jobs (user_id);

-- ---------- M4 Analytics ----------
CREATE TABLE ai_insights (
    user_id       VARCHAR(36)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    insight_type  VARCHAR(20)  NOT NULL,
    insight_date  DATE         NOT NULL,
    content       VARCHAR(4000) NOT NULL,
    chat_prompt   VARCHAR(500),
    generated_by  VARCHAR(10)  NOT NULL,
    generated_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (user_id, insight_type, insight_date)
);

-- ---------- M5 Debt ----------
CREATE TABLE debts (
    id               VARCHAR(36)  PRIMARY KEY,
    user_id          VARCHAR(36)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name             VARCHAR(200) NOT NULL,
    type             VARCHAR(20)  NOT NULL,
    lender           VARCHAR(200) NOT NULL,
    source           VARCHAR(10)  NOT NULL,
    external_id      VARCHAR(100),
    principal        BIGINT       NOT NULL,
    paid_amount      BIGINT       NOT NULL,
    interest_rate    DOUBLE PRECISION NOT NULL,
    start_date       DATE,
    term_months      INTEGER,
    monthly_payment  BIGINT,
    payment_day      INTEGER,
    next_due_override DATE,
    note             VARCHAR(500),
    status           VARCHAR(10)  NOT NULL DEFAULT 'active',
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_debts_user ON debts (user_id);

CREATE TABLE debt_payments (
    id              VARCHAR(36) PRIMARY KEY,
    debt_id         VARCHAR(36) NOT NULL REFERENCES debts (id) ON DELETE CASCADE,
    user_id         VARCHAR(36) NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    payment_date    DATE        NOT NULL,
    amount          BIGINT      NOT NULL,
    principal_part  BIGINT      NOT NULL,
    interest_part   BIGINT      NOT NULL,
    balance_after   BIGINT      NOT NULL,
    note            VARCHAR(500),
    source          VARCHAR(10) NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_debt_payments_debt ON debt_payments (debt_id, payment_date DESC);

CREATE TABLE debt_strategy_active (
    user_id        VARCHAR(36) PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    strategy       VARCHAR(10) NOT NULL,
    extra_monthly  BIGINT      NOT NULL,
    applied_at     TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE dismissed_liabilities (
    user_id      VARCHAR(36)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    external_id  VARCHAR(100) NOT NULL,
    PRIMARY KEY (user_id, external_id)
);

CREATE TABLE net_worth_snapshots (
    user_id        VARCHAR(36) NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    snapshot_date  DATE        NOT NULL,
    assets         BIGINT      NOT NULL,
    liabilities    BIGINT      NOT NULL,
    net_value      BIGINT      NOT NULL,
    PRIMARY KEY (user_id, snapshot_date)
);

-- ---------- M6 Alerts ----------
CREATE TABLE alert_settings (
    user_id        VARCHAR(36)   PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    settings_json  VARCHAR(20000) NOT NULL,
    updated_at     TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE notifications (
    id            VARCHAR(36)  PRIMARY KEY,
    user_id       VARCHAR(36)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    type          VARCHAR(20)  NOT NULL,
    severity      VARCHAR(10)  NOT NULL,
    title         VARCHAR(200) NOT NULL,
    body          VARCHAR(1000) NOT NULL,
    target_type   VARCHAR(20),
    target_id     VARCHAR(36),
    target_route  VARCHAR(300),
    read_at       TIMESTAMP WITH TIME ZONE,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_notifications_user ON notifications (user_id, created_at DESC);

-- Khóa chống báo trùng: mỗi (loại, đối tượng, kỳ, ngưỡng) tối đa một lần
CREATE TABLE alert_events (
    user_id     VARCHAR(36)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    dedup_key   VARCHAR(200) NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (user_id, dedup_key)
);

-- ---------- M7 Chatbot ----------
CREATE TABLE conversations (
    id               VARCHAR(36)  PRIMARY KEY,
    user_id          VARCHAR(36)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    title            VARCHAR(120) NOT NULL,
    title_auto       BOOLEAN      NOT NULL DEFAULT TRUE,
    context_json     VARCHAR(2000),
    search_text      VARCHAR(100000) NOT NULL DEFAULT '',
    message_count    INTEGER      NOT NULL DEFAULT 0,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    last_message_at  TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_conversations_user ON conversations (user_id, last_message_at DESC);

CREATE TABLE messages (
    id                 VARCHAR(36)  PRIMARY KEY,
    conversation_id    VARCHAR(36)  NOT NULL REFERENCES conversations (id) ON DELETE CASCADE,
    user_id            VARCHAR(36)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role               VARCHAR(10)  NOT NULL,
    content            VARCHAR(100000) NOT NULL,
    input_mode         VARCHAR(10),
    intent             VARCHAR(40),
    sources_json       VARCHAR(20000),
    retrieval_json     VARCHAR(50000),
    feedback_rating    VARCHAR(5),
    feedback_comment   VARCHAR(500),
    client_message_id  VARCHAR(100),
    latency_ms         INTEGER,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_messages_conversation ON messages (conversation_id, created_at);
CREATE INDEX idx_messages_user_created ON messages (user_id, created_at);

CREATE TABLE tool_call_logs (
    id           VARCHAR(36) PRIMARY KEY,
    user_id      VARCHAR(36) NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    message_id   VARCHAR(36),
    tool         VARCHAR(40) NOT NULL,
    duration_ms  INTEGER     NOT NULL,
    error        VARCHAR(200),
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL
);

-- ---------- M8 Admin / RAG ----------
CREATE TABLE rag_categories (
    id          VARCHAR(36)  PRIMARY KEY,
    name        VARCHAR(100) NOT NULL,
    name_key    VARCHAR(100) NOT NULL UNIQUE,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE rag_documents (
    id             VARCHAR(36)  PRIMARY KEY,
    title          VARCHAR(300) NOT NULL,
    file_name      VARCHAR(300) NOT NULL,
    file_type      VARCHAR(10)  NOT NULL,
    size_bytes     BIGINT       NOT NULL,
    category_id    VARCHAR(36)  REFERENCES rag_categories (id),
    storage_path   VARCHAR(500) NOT NULL,
    content_hash   VARCHAR(64)  NOT NULL UNIQUE,
    status         VARCHAR(12)  NOT NULL,
    chunk_count    INTEGER      NOT NULL DEFAULT 0,
    error_message  VARCHAR(500),
    uploaded_by    VARCHAR(36),
    uploaded_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    indexed_at     TIMESTAMP WITH TIME ZONE
);

CREATE TABLE rag_chunks (
    id           VARCHAR(36)  PRIMARY KEY,
    document_id  VARCHAR(36)  NOT NULL REFERENCES rag_documents (id) ON DELETE CASCADE,
    chunk_index  INTEGER      NOT NULL,
    heading      VARCHAR(500),
    page_number  INTEGER,
    content      VARCHAR(20000) NOT NULL,
    token_count  INTEGER      NOT NULL
);
CREATE INDEX idx_rag_chunks_document ON rag_chunks (document_id, chunk_index);

CREATE TABLE chatbot_config_versions (
    version               INTEGER      PRIMARY KEY,
    llm_model             VARCHAR(100) NOT NULL,
    prompt_template       VARCHAR(20000) NOT NULL,
    confidence_threshold  DOUBLE PRECISION NOT NULL,
    retrieval_top_k       INTEGER      NOT NULL,
    updated_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by            VARCHAR(200) NOT NULL
);

CREATE TABLE audit_logs (
    id           VARCHAR(36)  PRIMARY KEY,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    user_id      VARCHAR(36),
    user_name    VARCHAR(120),
    user_email   VARCHAR(200),
    event        VARCHAR(40)  NOT NULL,
    description  VARCHAR(500) NOT NULL,
    ip           VARCHAR(64),
    level        VARCHAR(10)  NOT NULL,
    detail_json  VARCHAR(20000)
);
CREATE INDEX idx_audit_logs_created ON audit_logs (created_at DESC);
CREATE INDEX idx_audit_logs_user ON audit_logs (user_id);

-- ---------- M0 Platform ----------
CREATE TABLE idempotency_keys (
    user_id          VARCHAR(36)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    idem_key         VARCHAR(100) NOT NULL,
    endpoint         VARCHAR(100) NOT NULL,
    response_status  INTEGER      NOT NULL,
    response_body    VARCHAR(100000) NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (user_id, idem_key, endpoint)
);

-- ---------- M9 Reports ----------
CREATE TABLE reports (
    id             VARCHAR(36)  PRIMARY KEY,
    user_id        VARCHAR(36)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    format         VARCHAR(5)   NOT NULL,
    status         VARCHAR(12)  NOT NULL,
    from_date      DATE         NOT NULL,
    to_date        DATE         NOT NULL,
    sections       VARCHAR(100) NOT NULL,
    account_ids    VARCHAR(2000),
    file_name      VARCHAR(200),
    storage_path   VARCHAR(500),
    size_bytes     BIGINT,
    error_message  VARCHAR(500),
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at     TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_reports_user ON reports (user_id);

-- ---------- Dữ liệu hệ thống ----------
INSERT INTO categories (id, category_key, name, icon, color, kind, plaid_primary, sort_order) VALUES
 ('cat_food',      'food_drink',     'Ăn uống',         'utensils',   '#F59E0B', 'expense',  'FOOD_AND_DRINK', 1),
 ('cat_move',      'transport',      'Di chuyển',       'car',        '#3B82F6', 'expense',  'TRANSPORTATION,TRAVEL', 2),
 ('cat_shop',      'shopping',       'Mua sắm',         'bag',        '#EC4899', 'expense',  'GENERAL_MERCHANDISE,HOME_IMPROVEMENT', 3),
 ('cat_ent',       'entertainment',  'Giải trí',        'film',       '#8B5CF6', 'expense',  'ENTERTAINMENT', 4),
 ('cat_bills',     'bills',          'Hóa đơn & Tiện ích', 'bolt',    '#14B8A6', 'expense',  'RENT_AND_UTILITIES', 5),
 ('cat_health',    'health',         'Sức khỏe',        'heart',      '#EF4444', 'expense',  'MEDICAL,PERSONAL_CARE', 6),
 ('cat_edu',       'education',      'Giáo dục',        'book',       '#0EA5E9', 'expense',  'GENERAL_SERVICES', 7),
 ('cat_debt',      'debt',           'Nợ',              'credit-card','#F97316', 'expense',  'LOAN_PAYMENTS,BANK_FEES', 8),
 ('cat_other',     'other',          'Khác',            'dots',       '#6B7280', 'expense',  'GOVERNMENT_AND_NON_PROFIT,OTHER', 9),
 ('cat_salary',    'salary',         'Lương',           'wallet',     '#10B981', 'income',   'INCOME_WAGES', 20),
 ('cat_income',    'other_income',   'Thu nhập khác',   'coins',      '#22C55E', 'income',   'INCOME', 21),
 ('cat_transfer',  'transfer',       'Chuyển khoản nội bộ', 'swap',   '#94A3B8', 'transfer', 'TRANSFER_IN,TRANSFER_OUT', 30);
