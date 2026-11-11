import { adminDate, adminUserStatuses, logEvents, maskAdminIp, ragFileTypes, ragSizeLimit } from './admin';
import type { AdminLog, AdminUserDetail, AdminUserStatus, ChatbotConfig, Granularity, RagDocument } from './admin';
import { demoAdminEmail, mockIsAdmin } from './accountMock';
import type { UserProfile } from './account';

type StoredDoc = RagDocument & { hash?: string; content?: string; readyAt?: number };
type AdminData = {
    users: AdminUserDetail[]; documents: StoredDoc[]; categories: { id: string; name: string }[];
    audit: AdminLog[]; config: ChatbotConfig; indexedAt: string; seededAt: number;
    job?: { jobId: string; status: 'running'; total: number; done: number };
};
const storeKey = 'finwise.admin.v1';
const ok = (data: unknown, status = 200) => ({ status, body: { data } });
const fail = (status: number, code: string, message: string) => ({ status, body: { error: { code, message } } });
const missing = () => fail(404, 'NOT_FOUND', 'Không tìm thấy dữ liệu.');
const noContent = { status: 204, body: null };
const timestamp = () => new Date().toISOString();
const sample = [
    ['Nguyễn Minh Anh', 'minhanh@gmail.com', '2026-03-12', 3, 'active', '0912 345 678'],
    ['Trần Quốc Huy', 'huy.tran@gmail.com', '2026-03-28', 2, 'active', '0987 654 321'],
    ['Lê Thu Hà', 'thuha.le@outlook.com', '2026-04-15', 1, 'active'],
    ['Phạm Đức Anh', 'ducanh.pham@gmail.com', '2026-05-10', 4, 'active'],
    ['Võ Thanh Tâm', 'tam.vo@yahoo.com', '2026-06-08', 0, 'inactive'],
    ['Đặng Gia Bảo', 'giabao.dang@gmail.com', '2026-06-17', 2, 'locked'],
    ['Bùi Ngọc Lan', 'ngoclan.bui@gmail.com', '2026-08-03', 1, 'active'],
    ['Hoàng Minh Khôi', 'khoi.hoang@gmail.com', '2026-09-14', 0, 'inactive'],
] as const;
const bankNames = ['MB Bank', 'Techcombank', 'Vietcombank', 'ACB'];
const categoryNames = ['Kiến thức tài chính', 'Luật thuế', 'Đầu tư cơ bản', 'Quản lý nợ', 'Khác'];
const questions = [
    ['Tháng này tôi chi nhiều nhất vào đâu?', 214], ['Tôi nên trả nợ khoản nào trước?', 187],
    ['Cách lập ngân sách theo quy tắc 50/30/20', 156], ['So sánh chi tiêu tháng này với tháng trước', 141],
    ['Lãi suất vay mua xe được tính thế nào?', 98], ['Dự báo chi tiêu tháng sau', 87],
    ['Làm sao để lập quỹ dự phòng?', 75], ['Tỷ lệ nợ trên thu nhập là gì?', 66],
    ['Cách theo dõi giao dịch định kỳ', 61], ['Tôi có thể tiết kiệm bao nhiêu mỗi tháng?', 54],
] as const;
const assistantModelExamples = ['claude-sonnet-5-5', 'claude-haiku-5-5'];
let memory: AdminData | undefined;
let snapshot: string | null = null;
function save(data: AdminData) {
    memory = data;
    try {
        const serialized = JSON.stringify(data);
        localStorage.setItem(storeKey, serialized);
        snapshot = serialized;
    } catch { /* Dùng dữ liệu trong phiên demo. */ }
}
function initial(): AdminData {
    const now = Date.now();
    const categories = categoryNames.map((name, index) => ({ id: `rc_${index + 1}`, name }));
    const user = (index: number): AdminUserDetail => {
        const fixture = sample[index];
        const fullName = fixture?.[0] ?? `Người dùng demo ${index + 1}`;
        const bankAccountCount = fixture?.[3] ?? index % 4;
        return { id: `u_${String(index + 1).padStart(2, '0')}`, fullName, email: fixture?.[1] ?? `demo${index + 1}@example.test`,
            createdAt: `${fixture?.[2] ?? `2026-${String(3 + index % 8).padStart(2, '0')}-${String(1 + index % 28).padStart(2, '0')}`}T09:00:00+07:00`,
            bankAccountCount, status: fixture?.[4] ?? (index < 1105 ? 'active' : 'inactive'), role: 'user', phone: fixture?.[5],
            conversationCount: index === 0 ? 128 : index % 23, lastActiveAt: new Date(now - (index + 1) * 600_000).toISOString(),
            bankConnections: bankNames.slice(0, bankAccountCount).map((institutionName, i) => ({ institutionName, mask: ['9012', '5678', '1234', '6082'][i], status: 'healthy' })) };
    };
    const docSeeds = [
        ['Quy-tac-quan-ly-chi-tieu-50-30-20.pdf', 1_250_000, '2026-11-05', 48, 0],
        ['Luat-thue-thu-nhap-ca-nhan-2025.pdf', 3_980_000, '2026-11-02', 212, 1],
        ['Dau-tu-co-ban-cho-nguoi-moi.docx', 880_640, '2026-10-30', 96, 2],
        ['Chien-luoc-tra-no-snowball-avalanche.md', 43_008, '2026-10-28', 18, 3],
        ['Lai-suat-vay-tieu-dung-2026.pdf', 2_200_000, '2026-11-09', 0, 0],
        ['Bao-cao-thi-truong-tai-chinh.pdf', 5_870_000, '2026-11-08', 0, 4],
    ] as const;
    const extraCategories = [10, 7, 9, 6, 4].flatMap((count, index) => Array<number>(count).fill(index));
    const documents: StoredDoc[] = Array.from({ length: 42 }, (_, index) => {
        const [fileName, sizeBytes, date, chunkCount, category] = docSeeds[index]
            ?? [`Tai-lieu-demo-${index + 1}.md`, 8192, '2026-10-20', index < 10 ? 29 : 28, extraCategories[index - docSeeds.length]];
        const status = index === 4 ? 'processing' : index === 5 ? 'failed' : 'indexed';
        return { id: `doc_${index + 1}`, fileName, title: fileName.replace(/\.[^.]+$/, ''), fileType: fileName.split('.').at(-1)!,
            sizeBytes, category: categories[category], uploadedAt: `${date}T08:30:00+07:00`, chunkCount, status,
            errorMessage: status === 'failed' ? 'Không trích xuất được văn bản từ tệp' : null,
            readyAt: status === 'processing' ? now + 35_000 : undefined };
    });
    return { users: Array.from({ length: 1248 }, (_, index) => user(index)), documents, categories, audit: [],
        seededAt: now, indexedAt: '2026-11-09T08:30:00+07:00',
        config: { version: 7, llmModel: assistantModelExamples[0], availableModels: assistantModelExamples,
            promptTemplate: 'Bạn là trợ lý tài chính Finwise. Hãy trả lời dựa trên dữ liệu được phép sử dụng.\n{{user_context}}\n{{retrieved_chunks}}',
            confidenceThreshold: .6, retrievalTopK: 5, updatedAt: '2026-11-08T10:00:00+07:00', updatedBy: demoAdminEmail } };
}
function state() {
    try {
        const saved = localStorage.getItem(storeKey);
        if (saved !== snapshot) { memory = saved ? JSON.parse(saved) : undefined; snapshot = saved; }
    } catch { /* Khởi tạo dữ liệu demo. */ }
    if (!memory) save(initial());
    return memory!;
}

export function mockAdminUserStatus(email: string) {
    if (!memory) {
        try { if (!localStorage.getItem(storeKey)) return undefined; } catch { return undefined; }
    }
    return state().users.find((user) => user.email.toLowerCase() === email)?.status;
}

export function addMockAdminUser(user: UserProfile) {
    const data = state();
    const index = data.users.findIndex((item) => item.email.toLowerCase() === user.email.toLowerCase());
    if (data.users[index]?.id === user.id) return;
    const registered: AdminUserDetail = {
        id: user.id, email: user.email, fullName: user.fullName, createdAt: user.createdAt ?? timestamp(), role: 'user',
        status: 'active', bankAccountCount: 0, conversationCount: 0, bankConnections: [],
    };
    if (index < 0) data.users.push(registered);
    else data.users[index] = registered;
    save(data);
}
function audit(data: AdminData, event: string, description: string) {
    data.audit.unshift({ id: crypto.randomUUID(), timestamp: timestamp(), user: { id: 'admin_01', fullName: 'Quản trị viên', email: demoAdminEmail },
        event, description, ip: '127.0.xx.xx', level: 'info' });
    save(data);
}
function paginated<T>(items: T[], query: URLSearchParams, size = 20) {
    const page = Math.max(1, Math.trunc(Number(query.get('page'))) || 1);
    const pageSize = Math.max(1, Math.min(100, Math.trunc(Number(query.get('pageSize'))) || size));
    return { status: 200, body: { data: items.slice((page - 1) * pageSize, page * pageSize),
        meta: { page, pageSize, total: items.length, totalPages: Math.ceil(items.length / pageSize) } } };
}
const normalize = (value: string) => value.toLocaleLowerCase('vi').normalize('NFD').replace(/\p{M}/gu, '').replace(/đ/g, 'd');
function csv(headers: string[], rows: (string | number)[][]) {
    const escape = (value: string | number) => {
        const str = String(value);
        const safe = typeof value === 'string' && /^\s*[=+@-]|^[\t\r\n]/.test(str) ? `'${str}` : str;
        return `"${safe.replace(/"/g, '""')}"`;
    };
    const body = new Blob(['\uFEFF', [headers, ...rows].map((row) => row.map(escape).join(',')).join('\r\n')], { type: 'text/csv;charset=utf-8' });
    return { status: 200, body };
}

function stats(data: AdminData, path: string, query: URLSearchParams) {
    if (path === '/stats/overview') {
        const month = query.get('range') === '30d';
        return ok({ totalUsers: { value: data.users.length, changePercent: month ? 8 : 4.2 }, activeToday: { value: 186, changePercent: 12 },
            aiConversations: { value: 5732, changePercent: 12 }, connectedBankAccounts: { value: 2019, changePercent: -1 } });
    }
    const today = new Date();
    const date = (offset: number, month = false) => {
        const when = new Date(today);
        if (month) { when.setDate(1); when.setMonth(when.getMonth() + offset); }
        else when.setDate(when.getDate() + offset);
        return when.toISOString().slice(0, 10);
    };
    if (path === '/stats/new-users') {
        const granularity = (query.get('granularity') ?? 'day') as Granularity;
        const count = Math.max(1, Math.min(90, Number(query.get('limit')) || 14));
        const values = { day: [12, 16, 11, 18, 19, 13, 17, 23, 14, 21, 24, 17, 21, 25],
            week: [18, 22, 19, 27, 31, 26, 34, 29, 38, 41, 36, 45], month: [61, 86, 72, 109, 127, 158] };
        const series = values[granularity] ?? values.day;
        const points = Array.from({ length: count }, (_, i) => ({ from: date((i - count + 1) * (granularity === 'week' ? 7 : 1), granularity === 'month'),
            count: series[i % series.length] }));
        return ok({ granularity, points });
    }
    if (path === '/stats/conversations') {
        const series = [540, 610, 575, 690, 380, 330, 720];
        const days = Math.max(1, Math.min(90, Number(query.get('days')) || 7));
        return ok({ points: Array.from({ length: days }, (_, i) => ({ date: date(i - days + 1), count: series[i % series.length] })), positiveFeedbackPercent: 87.5 });
    }
    if (path === '/stats/top-questions') return ok(questions.slice(0, query.get('limit') === '10' ? 10 : 5).map(([question, count]) => ({ question, count })));
    if (path === '/stats/system-health') return ok({ api: { p50Ms: 98, p95Ms: 142 }, errorRatePercent: .3, uptimePercent: 99.98, windowHours: 24,
        dependencies: { database: 'ok', plaid: 'ok', llm: 'ok', vectorStore: 'ok' } });
}
function publicUser({ id, fullName, email, createdAt, bankAccountCount, status, role }: AdminUserDetail) {
    return { id, fullName, email, createdAt, bankAccountCount, status, role };
}
function users(data: AdminData, path: string, method: string, query: URLSearchParams, payload: unknown) {
    if (method === 'GET' && (path === '/users' || path === '/users/export')) {
        const q = normalize(query.get('q') ?? '');
        const status = query.get('status');
        const from = query.get('registeredFrom') ?? '';
        const to = query.get('registeredTo') ?? '9999-12-31';
        const matches = data.users.filter((item) => (!q || normalize(`${item.fullName} ${item.email}`).includes(q))
            && (!status || status === 'all' || status === item.status) && item.createdAt.slice(0, 10) >= from && item.createdAt.slice(0, 10) <= to);
        if (query.get('sort') === 'createdAt:desc') matches.sort((a, b) => b.createdAt.localeCompare(a.createdAt));
        if (path === '/users/export') return csv(['Họ tên', 'Email', 'Ngày đăng ký', 'Số tài khoản ngân hàng', 'Trạng thái'],
            matches.map((item) => [item.fullName, item.email, adminDate(item.createdAt), item.bankAccountCount, adminUserStatuses[item.status]]));
        return paginated(matches.map(publicUser), query);
    }
    const [, , id, operation] = path.split('/');
    const item = data.users.find((row) => row.id === id);
    if (!item) return missing();
    if (method === 'GET' && !operation) return ok(item);
    if (method === 'PATCH' && operation === 'status') {
        if (item.role === 'admin' || item.id === 'admin_01') return fail(403, 'FORBIDDEN', 'Không thể đổi trạng thái quản trị viên.');
        const { status, reason } = payload as { status: AdminUserStatus; reason?: string };
        if (!Object.hasOwn(adminUserStatuses, status) || (status === 'locked' && !reason?.trim())) return fail(422, 'VALIDATION_ERROR', 'Trạng thái hoặc lý do khóa chưa hợp lệ.');
        if (status !== item.status) {
            item.status = status;
            audit(data, 'admin.user_status', `${adminUserStatuses[status]} · ${item.email}`);
        }
        return ok({ id, status, updatedAt: timestamp() });
    }
    return missing();
}

function advanceIndex(data: AdminData) {
    const now = Date.now();
    const ready = data.documents.filter((item) => item.readyAt && item.readyAt <= now);
    for (const item of ready) {
        item.readyAt = undefined;
        const unreadable = item.id === 'doc_6' || (item.content !== undefined && !item.content.trim());
        item.status = unreadable ? 'failed' : 'indexed';
        item.errorMessage = unreadable ? 'Không trích xuất được văn bản từ tệp' : null;
        item.chunkCount = unreadable ? 0 : item.chunkCount || (item.content ? Math.ceil(item.content.length / 600) : 24);
    }
    if (ready.length) {
        if (ready.some((item) => item.status === 'indexed')) data.indexedAt = timestamp();
        if (data.job && !data.documents.some((item) => item.readyAt)) data.job = undefined;
        save(data);
    }
}
function documentView(item: StoredDoc): RagDocument {
    const { id, title, fileName, fileType, sizeBytes, category, uploadedAt, status, chunkCount, errorMessage } = item;
    return { id, title, fileName, fileType, sizeBytes, category, uploadedAt, status, chunkCount, errorMessage };
}
async function rag(data: AdminData, path: string, method: string, query: URLSearchParams, payload: unknown) {
    advanceIndex(data);
    const counts = (status: string) => data.documents.filter((item) => item.status === status).length;
    if (method === 'GET' && path === '/rag/stats') return ok({ documentCount: data.documents.length,
        chunkCount: data.documents.filter((item) => item.status === 'indexed').reduce((sum, item) => sum + item.chunkCount, 0),
        lastIndexedAt: data.indexedAt, coveragePercent: data.documents.length ? Math.round(counts('indexed') / data.documents.length * 100) : 0,
        failedCount: counts('failed'), processingCount: counts('processing') });
    if (method === 'GET' && path === '/rag/categories') return ok(data.categories.map((item) => ({ ...item,
        documentCount: data.documents.filter((doc) => doc.category?.id === item.id).length })));
    if (method === 'POST' && path === '/rag/categories') {
        const name = (payload as { name?: string })?.name?.trim();
        if (!name) return fail(422, 'VALIDATION_ERROR', 'Nhập tên danh mục.');
        if (data.categories.some((item) => normalize(item.name) === normalize(name))) return fail(409, 'CONFLICT', 'Danh mục đã tồn tại.');
        const item = { id: crypto.randomUUID(), name };
        data.categories.push(item);
        audit(data, 'rag.document', `Thêm danh mục ${name}`);
        return ok({ ...item, documentCount: 0 }, 201);
    }
    if (method === 'POST' && path === '/rag/reindex-all') {
        if (data.job) return ok(data.job, 202);
        if (!data.documents.length) return fail(422, 'VALIDATION_ERROR', 'Chưa có tài liệu để index lại.');
        data.job = { jobId: crypto.randomUUID(), status: 'running', total: data.documents.length, done: 0 };
        data.documents.forEach((item, i) => { item.status = 'processing'; item.readyAt = Date.now() + 1800 + i % 5 * 300; item.errorMessage = null; });
        audit(data, 'rag.document', 'Index lại tất cả tài liệu');
        return ok(data.job, 202);
    }
    if (method === 'GET' && path === '/rag/documents') {
        const status = query.get('status');
        const categoryId = query.get('categoryId');
        const q = normalize(query.get('q') ?? '');
        return paginated(data.documents.filter((item) => (!status || status === 'all' || status === item.status)
            && (!categoryId || item.category?.id === categoryId) && (!q || normalize(`${item.title} ${item.fileName}`).includes(q))).map(documentView), query);
    }
    if (method === 'POST' && path === '/rag/documents' && payload instanceof FormData) {
        const file = payload.get('file');
        const fileType = file instanceof File ? file.name.split('.').at(-1)?.toLowerCase() ?? '' : '';
        if (!(file instanceof File) || !ragFileTypes.includes(fileType)) return fail(415, 'UNSUPPORTED_MEDIA_TYPE', 'Chọn tệp PDF, TXT, MD hoặc DOCX.');
        if (file.size > ragSizeLimit) return fail(413, 'PAYLOAD_TOO_LARGE', 'Tệp vượt quá 20 MB.');
        const category = data.categories.find((item) => item.id === payload.get('categoryId'));
        if (!category) return fail(422, 'VALIDATION_ERROR', 'Chọn danh mục tài liệu.');
        const hash = Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256', await file.arrayBuffer())), (value) => value.toString(16).padStart(2, '0')).join('');
        const content = fileType === 'txt' || fileType === 'md' ? (await file.text()).slice(0, 48_000) : undefined;
        const latest = state();
        if (latest.documents.some((item) => item.hash === hash)) return fail(409, 'CONFLICT', 'Nội dung tài liệu đã có trong kho.');
        const item: StoredDoc = { id: crypto.randomUUID(), title: String(payload.get('title') ?? '').trim() || file.name,
            fileName: file.name, fileType, sizeBytes: file.size, category, uploadedAt: timestamp(), status: 'processing',
            chunkCount: 0, readyAt: Date.now() + 2200, hash, content };
        latest.documents.unshift(item);
        audit(latest, 'rag.document', `Tải tài liệu ${file.name}`);
        return ok(documentView(item), 202);
    }
    const [, , , id, operation] = path.split('/');
    const item = data.documents.find((doc) => doc.id === id);
    if (!item) return missing();
    if (method === 'GET' && !operation) {
        const page = Math.max(1, Math.trunc(Number(query.get('page'))) || 1);
        const size = Math.min(100, Math.max(1, Math.trunc(Number(query.get('pageSize'))) || 20));
        const start = (page - 1) * size;
        const chunks = item.status === 'indexed' ? Array.from({ length: Math.max(0, Math.min(size, item.chunkCount - start)) }, (_, i) => {
            const index = start + i;
            const text = item.content?.slice(index * 600, (index + 1) * 600) || `Đoạn minh họa ${index + 1} của tài liệu ${item.title}.`;
            return { index, text, tokenCount: Math.ceil(text.length / 4) };
        }) : [];
        return ok({ document: documentView(item), chunks });
    }
    if (method === 'PATCH' && !operation) {
        const { title, categoryId } = payload as { title?: string; categoryId?: string };
        const category = data.categories.find((item) => item.id === categoryId);
        if (title !== undefined && !title.trim() || categoryId !== undefined && !category) return fail(422, 'VALIDATION_ERROR', 'Kiểm tra tên hoặc danh mục tài liệu.');
        if (title !== undefined) item.title = title.trim();
        if (category) item.category = category;
        audit(data, 'rag.document', `Cập nhật ${item.fileName}`);
        return ok({ document: documentView(item) });
    }
    if (method === 'POST' && operation === 'reindex') {
        if (item.status === 'processing') return fail(409, 'DOCUMENT_BUSY', 'Tài liệu đang được xử lý.');
        item.status = 'processing'; item.readyAt = Date.now() + 2300; item.errorMessage = null;
        audit(data, 'rag.document', `Index lại ${item.fileName}`);
        return ok({ id, status: 'processing' }, 202);
    }
    if (method === 'DELETE' && !operation) {
        data.documents = data.documents.filter((doc) => doc.id !== id);
        if (data.job && !data.documents.some((doc) => doc.readyAt)) data.job = undefined;
        audit(data, 'rag.document', `Xóa ${item.fileName}`);
        return noContent;
    }
    return missing();
}

const logFixtures = [
    [0, 'chat.message', 'Đã gửi một câu hỏi cho trợ lý AI', '113.190.xx.xx', 'info'],
    [1, 'auth.login', 'Đăng nhập thành công (xác thực 2 lớp)', '14.161.xx.xx', 'info'],
    [5, 'auth.login_failed', 'Đăng nhập thất bại 3 lần liên tiếp', '27.72.xx.xx', 'warning'],
    [0, 'bank.sync', 'Đồng bộ MB Bank ****9012 thất bại: cần đăng nhập lại', '113.190.xx.xx', 'error'],
    [2, 'bank.connected', 'Kết nối Techcombank ****5678 thành công', '42.113.xx.xx', 'info'],
    [3, 'chat.message', 'Đã gửi một câu hỏi cho trợ lý AI', '116.96.xx.xx', 'info'],
    [6, 'auth.logout', 'Đăng xuất khỏi thiết bị iPhone', '171.248.xx.xx', 'info'],
] as const;
function logs(data: AdminData, path: string, query: URLSearchParams) {
    const entries: AdminLog[] = Array.from({ length: 1842 }, (_, i) => {
        const [userIndex, event, description, ip, level] = logFixtures[i % logFixtures.length];
        const user = data.users[userIndex];
        return { id: `log_${i + 1}`, timestamp: new Date(data.seededAt - (1 + i) * 42_000).toISOString(),
            user: { id: user.id, email: user.email, fullName: user.fullName }, event, description, ip, level,
            detail: event === 'bank.sync' ? { request: { method: 'POST', path: '/api/plaid/sync', body: { user_id: 'u_01', item_id: 'item_mb_9012' } },
                response: { status: 502, error: { code: 'PLAID_ITEM_LOGIN_REQUIRED' }, body: { error_code: 'ITEM_LOGIN_REQUIRED', request_id: '5c1f9a' } } } : null };
    });
    const level = query.get('level');
    const event = query.get('event');
    const userId = query.get('userId');
    const from = Date.parse(query.get('from') ?? '') || -Infinity;
    const to = Date.parse(query.get('to') ?? '') || Infinity;
    const matches = [...data.audit, ...entries].filter((entry) => (!level || level === 'all' || entry.level === level)
        && (!event || event === entry.event) && (!userId || userId === entry.user?.id) && Date.parse(entry.timestamp) >= from && Date.parse(entry.timestamp) <= to);
    if (path === '/logs/export') return csv(['Thời gian', 'Người dùng', 'Sự kiện', 'Mô tả', 'IP', 'Mức độ'],
        matches.map((entry) => [entry.timestamp, entry.user?.email ?? '', logEvents[entry.event] ?? entry.event, entry.description, maskAdminIp(entry.ip), entry.level]));
    return paginated(matches, query, 50);
}
function chatbot(data: AdminData, method: string, payload: unknown) {
    if (method === 'GET') return ok(data.config);
    if (method !== 'PUT') return missing();
    const { llmModel, promptTemplate, confidenceThreshold, retrievalTopK, expectedVersion } = payload as
        Pick<ChatbotConfig, 'llmModel' | 'promptTemplate' | 'confidenceThreshold' | 'retrievalTopK'> & { expectedVersion: number };
    if (expectedVersion !== data.config.version) return fail(409, 'CONFLICT', 'Cấu hình đã được cập nhật. Tải lại để xem phiên bản mới.');
    if (!data.config.availableModels.includes(llmModel) || !promptTemplate.includes('{{user_context}}') || !promptTemplate.includes('{{retrieved_chunks}}')
        || !Number.isFinite(confidenceThreshold) || confidenceThreshold < 0 || confidenceThreshold > 1
        || !Number.isInteger(retrievalTopK) || retrievalTopK < 1 || retrievalTopK > 20) return fail(422, 'VALIDATION_ERROR', 'Cấu hình chưa hợp lệ.');
    data.config = { ...data.config, llmModel, promptTemplate, confidenceThreshold, retrievalTopK, version: data.config.version + 1, updatedAt: timestamp(), updatedBy: demoAdminEmail };
    audit(data, 'admin.chatbot_config', 'Cập nhật cấu hình chatbot');
    return ok(data.config);
}
export async function mockAdminRequest(url: string, method: string, payload?: unknown) {
    if (!url.startsWith('/admin/')) return;
    if (!mockIsAdmin()) return fail(403, 'FORBIDDEN', 'Bạn cần quyền quản trị viên.');
    const { pathname, searchParams } = new URL(url, 'https://finwise.mock');
    const path = pathname.slice('/admin'.length);
    const data = state();
    if (method === 'GET' && path.startsWith('/stats/')) return stats(data, path, searchParams) ?? missing();
    if (path.startsWith('/users')) return users(data, path, method, searchParams, payload);
    if (path.startsWith('/rag/')) return rag(data, path, method, searchParams, payload);
    if (method === 'GET' && (path === '/logs' || path === '/logs/export')) return logs(data, path, searchParams);
    if (path === '/chatbot-config') return chatbot(data, method, payload);
    return missing();
}
