export type AdminPageData<T> = { data: T[]; meta?: { page: number; pageSize: number; total: number; totalPages: number } };
export type AdminUserStatus = 'active' | 'inactive' | 'locked';
export type AdminUser = {
    id: string; fullName: string; email: string; createdAt: string; bankAccountCount: number; status: AdminUserStatus; role?: string;
};
export type AdminUserDetail = AdminUser & {
    phone?: string | null; lastActiveAt?: string | null; conversationCount: number;
    bankConnections: { institutionName: string; mask?: string; status: string }[];
};
export type AdminMetrics = Record<'totalUsers' | 'activeToday' | 'aiConversations' | 'connectedBankAccounts', { value: number; changePercent: number }>;
export type Granularity = 'day' | 'week' | 'month';
export type NewUsers = { granularity: Granularity; points: { from: string; count: number }[] };
export type AdminConversations = { points: { date: string; count: number }[]; positiveFeedbackPercent: number };
export type AdminQuestion = { question: string; count: number };
export type AdminHealth = {
    api: { p50Ms: number; p95Ms: number }; errorRatePercent: number; uptimePercent: number; windowHours: number; dependencies: Record<string, string>;
};
export type RagStatus = 'processing' | 'indexed' | 'failed';
export type RagCategory = { id: string; name: string; documentCount: number };
export type RagDocument = {
    id: string; title: string; fileName: string; fileType: string; sizeBytes: number; category?: Pick<RagCategory, 'id' | 'name'> | null;
    uploadedAt: string; status: RagStatus; chunkCount: number; errorMessage?: string | null;
};
export type RagStats = {
    documentCount: number; chunkCount: number; lastIndexedAt: string | null; coveragePercent: number; failedCount: number; processingCount: number;
};
export type RagDetail = { document: RagDocument; chunks: { index: number; text: string; tokenCount: number }[] };
export type LogLevel = 'info' | 'warning' | 'error';
export type AdminLog = {
    id: string; timestamp: string; user?: Pick<AdminUser, 'id' | 'email' | 'fullName'> | null;
    event: string; description: string; ip?: string | null; level: LogLevel;
    detail?: { request?: { method?: string; path?: string; body?: unknown }; response?: { status?: number; error?: unknown; body?: unknown } } | null;
};
export type ChatbotConfig = {
    version: number; llmModel: string; availableModels: string[]; promptTemplate: string; confidenceThreshold: number; retrievalTopK: number;
    updatedAt: string; updatedBy: string;
};

export const adminUserStatuses = { active: 'Hoạt động', inactive: 'Không hoạt động', locked: 'Bị khóa' };
export const ragStatuses = { indexed: 'Đã index', processing: 'Đang xử lý', failed: 'Lỗi' };
export const logLevels = { info: 'Info', warning: 'Warning', error: 'Error' };
export const logEvents: Record<string, string> = {
    'auth.login': 'Login', 'auth.login_failed': 'Login thất bại', 'auth.logout': 'Logout',
    'bank.connected': 'Plaid Connect', 'bank.sync': 'Plaid Sync', 'chat.message': 'Chat',
    'admin.user_status': 'Trạng thái người dùng', 'rag.document': 'Tài liệu RAG', 'admin.chatbot_config': 'Cấu hình chatbot', 'system.error': 'Lỗi hệ thống',
};
export const adminLogDescription = (log: AdminLog) => log.event === 'chat.message' ? 'Đã gửi một câu hỏi cho trợ lý AI' : log.description;
export const ragFileTypes = ['pdf', 'txt', 'md', 'docx'];
export const ragSizeLimit = 20 * 1024 * 1024;
export const formatAdminNumber = (value: number) => value.toLocaleString('vi-VN', { maximumFractionDigits: 2 });
export const adminDate = (value: string) => value.slice(0, 10).split('-').reverse().join('/');
export const maskAdminIp = (ip?: string | null) => ip?.replace(/^(\d+\.\d+)\.\d+\.\d+$/, '$1.xx.xx') ?? '—';
