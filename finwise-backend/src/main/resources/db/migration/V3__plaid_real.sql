-- Plaid thật trả logo ngân hàng dạng base64 (~5 KB) → mở rộng cột.
ALTER TABLE bank_connections ALTER COLUMN institution_logo_url SET DATA TYPE VARCHAR(100000);
