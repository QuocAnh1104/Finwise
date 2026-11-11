-- Ánh xạ danh mục Plaid sát hơn với dữ liệu thật: phí ngân hàng là hóa đơn / phí dịch vụ, không phải nợ;
-- GENERAL_SERVICES chỉ là giáo dục khi detailed = GENERAL_SERVICES_EDUCATION (xử lý trong CategoryService).
UPDATE categories SET plaid_primary = 'LOAN_PAYMENTS' WHERE id = 'cat_debt';
UPDATE categories SET plaid_primary = 'RENT_AND_UTILITIES,BANK_FEES' WHERE id = 'cat_bills';
UPDATE categories SET plaid_primary = '' WHERE id = 'cat_edu';
UPDATE categories SET plaid_primary = 'GOVERNMENT_AND_NON_PROFIT,GENERAL_SERVICES,OTHER' WHERE id = 'cat_other';
UPDATE transactions SET category_id = 'cat_bills' WHERE plaid_category = 'BANK_FEES' AND category_source = 'plaid';
