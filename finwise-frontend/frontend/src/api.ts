import { mockTransactionPatch, mockTransactionCsv } from './bankMock';
import { mockBalances, mockBankDelete, mockBankGet, mockBankPost } from './bankMock';
import { mockChatRequest, mockChatStream } from './chatMock';
import type { ChatInput } from './chatTypes';
import { mockDebtList, mockDebtRequest } from './debtMock';
import { mockAlertRequest, mockForecast, mockNotifications } from './alertMock';
import { beginMockSession, endMockSession, issueMockEmailLink, lockMockLogin, mockAccountRequest, mockLoginCheck, mockLoginLocked, mockMfaCode, registerMockAccount, resetMockPassword, consumeMockBackupCode, verifyMockEmail } from './accountMock';
import type { MfaMethod } from './account';
import { strongPassword } from './account';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
export type ApiBody = any;

export const USE_MOCK = import.meta.env.VITE_USE_MOCK === 'true';
const wait = () => new Promise((r) => setTimeout(r, 400));
let pendingLogin: { email: string; method: MfaMethod; token: string; attempts: number; expiresAt: number; resendAt: number } | null = null;
const emailLinkRequests = new Map<string, number[]>();
const emailPattern = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const invalidToken = () => ({ status: 400, body: { error: { code: 'TOKEN_INVALID', message: 'Liên kết không hợp lệ hoặc đã hết hạn.' } } });
const locked = (temporary = true) => ({ status: 403, body: { error: {
    code: 'ACCOUNT_LOCKED', message: temporary ? 'Tài khoản tạm khóa 15 phút.' : 'Tài khoản đã bị khóa hoặc vô hiệu hóa.',
    details: temporary ? [{ retryAfter: 900 }] : [],
} } });
const limited = () => ({ status: 429, body: { error: { code: 'RATE_LIMITED', message: 'Vui lòng đợi trước khi thử lại.' } } });

function mockValidation(field: string, code: string, message: string) {
    return { status: 422, body: { error: { code: 'VALIDATION_ERROR', message, details: [{ field, code, message }] } } };
}

async function adminMock(path: string, method: string, payload?: unknown) {
    const { mockAdminRequest } = await import('./adminMock');
    await wait();
    return await mockAdminRequest(path, method, payload) ?? { status: 404, body: { error: { message: 'Không tìm thấy.' } } };
}

// ---------- Mock POST ----------
async function mockPost(path: string, p: ApiBody): Promise<{ status: number; body: ApiBody }> {
    await wait();
    const chat = mockChatRequest(path, 'POST', p);
    if (chat) return chat;
    const debt = mockDebtRequest(path, 'POST', p);
    if (debt) return debt;
    const alert = mockAlertRequest(path, 'POST', p);
    if (alert) return alert;
    const account = await mockAccountRequest(path, 'POST', p);
    if (account) return account;
    const bank = mockBankPost(path, p);
    if (bank) return bank;
    switch (path) {
        case '/auth/register': {
            const email = p.email.trim().toLowerCase();
            if (!emailPattern.test(email)) return mockValidation('email', 'INVALID_FORMAT', 'Email chưa đúng định dạng.');
            if (!p.fullName?.trim()) return mockValidation('fullName', 'REQUIRED', 'Nhập họ và tên.');
            if (!strongPassword(p.password)) return mockValidation('password', 'WEAK_PASSWORD', 'Mật khẩu chưa đủ mạnh.');
            if (p.password !== p.confirmPassword) return mockValidation('confirmPassword', 'MISMATCH', 'Mật khẩu xác nhận chưa khớp.');
            if (!p.acceptTerms) return mockValidation('acceptTerms', 'REQUIRED', 'Bạn cần đồng ý với điều khoản và chính sách bảo mật.');
            const user = await registerMockAccount(email, p.fullName.trim(), p.password);
            if (!user) return { status: 409, body: { error: { code: 'EMAIL_ALREADY_EXISTS', message: 'Email này đã được sử dụng.' } } };
            const { addMockAdminUser } = await import('./adminMock');
            addMockAdminUser(user);
            const demoToken = issueMockEmailLink(email, 'verify');
            return { status: 201, body: { data: { userId: user.id, email, emailVerificationRequired: true, demoToken } } };
        }
        case '/auth/verify-email':
            return verifyMockEmail(p.token) ? { status: 200, body: { data: { verified: true } } } : invalidToken();
        case '/auth/resend-verification':
        case '/auth/forgot-password': {
            const email = p.email.trim().toLowerCase();
            const requestKey = `${path}:${email}`;
            const now = Date.now();
            const recent = (emailLinkRequests.get(requestKey) ?? []).filter((time) => time > now - 3_600_000);
            if (recent.length >= 3) return limited();
            emailLinkRequests.set(requestKey, [...recent, now]);
            const demoToken = issueMockEmailLink(email, path === '/auth/forgot-password' ? 'reset' : 'verify');
            return { status: 202, body: { data: { sent: true, demoToken } } };
        }
        case '/auth/login': {
            pendingLogin = null;
            const email = p.email.trim().toLowerCase();
            const security = await mockLoginCheck(email, p.password);
            if (!security) {
                return { status: 401, body: { error: { code: 'AUTH_INVALID_CREDENTIALS', message: 'Email hoặc mật khẩu không đúng.' } } };
            }
            const status = (await import('./adminMock')).mockAdminUserStatus(email);
            if (status && status !== 'active') return locked(false);
            if (mockLoginLocked(email)) return locked();
            if (!security.user.emailVerified) {
                return { status: 403, body: { error: { code: 'EMAIL_NOT_VERIFIED', message: 'Email chưa được xác thực.' } } };
            }
            if (!security.twoFactorEnabled) {
                beginMockSession(email);
                return { status: 200, body: { data: { mfaRequired: false, user: { ...security.user, hasBankConnection: Boolean(mockBalances().accounts.length) } } } };
            }
            const method = security.method ?? 'email';
            pendingLogin = { email, method, token: crypto.randomUUID(), attempts: 5, expiresAt: Date.now() + 300_000, resendAt: Date.now() + 60_000 };
            return {
                status: 200,
                body: { data: { mfaRequired: true, mfaToken: pendingLogin.token, method, resendAfterSeconds: 60, maskedEmail: email[0] + '****@' + email.split('@')[1] } },
            };
        }
        case '/auth/2fa/verify': {
            const challenge = pendingLogin;
            if (!challenge || p.mfaToken !== challenge.token || Date.now() >= challenge.expiresAt) return invalidToken();
            const code = String(p.code ?? '');
            const valid = await mockMfaCode(code, challenge.method) || await consumeMockBackupCode(challenge.email, code);
            if (pendingLogin !== challenge) return invalidToken();
            if (valid) {
                pendingLogin = null;
                beginMockSession(challenge.email);
                const { body } = await mockAccountRequest('/me', 'GET') ?? { body: null };
                const data = (body as ApiBody)?.data;
                return { status: 200, body: { data: { mfaRequired: false, user: { ...data?.user, hasBankConnection: data?.hasBankConnection } } } };
            }
            challenge.attempts -= 1;
            if (challenge.attempts <= 0) {
                pendingLogin = null;
                lockMockLogin(challenge.email);
                return locked();
            }
            return {
                status: 422,
                body: { error: { code: 'MFA_CODE_INVALID', message: 'Mã không đúng.', details: [{ remainingAttempts: challenge.attempts }] } },
            };
        }
        case '/auth/2fa/resend':
            if (!pendingLogin || pendingLogin.token !== p.mfaToken || Date.now() >= pendingLogin.expiresAt) return invalidToken();
            if (pendingLogin.method !== 'email' || pendingLogin.resendAt > Date.now()) return limited();
            pendingLogin.resendAt = Date.now() + 60_000;
            return { status: 200, body: { data: { resendAfterSeconds: 60 } } };
        case '/auth/logout':
            pendingLogin = null;
            endMockSession();
            return { status: 204, body: null };
        case '/auth/reset-password':
            if (!strongPassword(p.newPassword)) return mockValidation('newPassword', 'WEAK_PASSWORD', 'Mật khẩu mới chưa đủ mạnh.');
            if (p.newPassword !== p.confirmPassword) return mockValidation('confirmPassword', 'MISMATCH', 'Mật khẩu xác nhận chưa khớp.');
            if (await resetMockPassword(p.token, p.newPassword)) {
                pendingLogin = null;
                return { status: 200, body: { data: { reset: true } } };
            }
            return invalidToken();
        default:
            return { status: 404, body: { error: { code: 'NOT_FOUND', message: 'Không tìm thấy.' } } };
    }
}

// ---------- Mock dữ liệu ----------
const DASHBOARD_MOCK = {
    hasBankConnection: true,
    lastUpdatedAt: '2026-11-10T08:15:00+07:00',
    balance: {
        total: 49230000,
        changeAmount: 3100000,
        changePercent: 6.7,
        accounts: [
            { id: 'acc_vcb', label: 'Vietcombank ****1234', balance: 25000000 },
            { id: 'acc_tcb', label: 'Techcombank ****5678', balance: 20500000 },
            { id: 'acc_mb', label: 'MB Bank ****9012', balance: 3730000 },
        ],
        trend30d: Array.from({ length: 30 }, (_, i) => ({
            date: String(i),
            balance: Math.round(46130000 + (3100000 * i) / 29 + (i % 5 === 0 && i > 0 ? -300000 : 0)),
        })),
    },
    spending: {
        month: '2026-11',
        total: 8500000,
        byCategory: [
            { categoryId: 'cat_food', name: 'Ăn uống', amount: 3200000, percent: 37.6 },
            { categoryId: 'cat_move', name: 'Di chuyển', amount: 1800000, percent: 21.2 },
            { categoryId: 'cat_shop', name: 'Mua sắm', amount: 1500000, percent: 17.6 },
            { categoryId: 'cat_ent', name: 'Giải trí', amount: 800000, percent: 9.4 },
            { categoryId: 'cat_other', name: 'Khác', amount: 1200000, percent: 14.1 },
        ],
    },
    incomeExpense6m: [
        { month: '2026-06', income: 17000000, expense: 7900000 },
        { month: '2026-07', income: 15000000, expense: 8100000 },
        { month: '2026-08', income: 15000000, expense: 7800000 },
        { month: '2026-09', income: 17500000, expense: 9000000 },
        { month: '2026-10', income: 15000000, expense: 8200000 },
        { month: '2026-11', income: 15000000, expense: 8500000 },
    ],
    debt: {
        remaining: 52500000,
        paidPercent: 65.0,
        nextPayment: { debtId: 'debt_laptop', name: 'Vay mua laptop', amount: 1500000, dueDate: '2026-11-15' },
    },
    recentTransactions: [
        { id: 'tx_901', merchantName: 'Grab Food', amount: -150000, date: '2026-11-10', category: { id: 'cat_food', name: 'Ăn uống' } },
        { id: 'tx_902', merchantName: 'Grab Ride', amount: -45000, date: '2026-11-10', category: { id: 'cat_move', name: 'Di chuyển' } },
        { id: 'tx_903', merchantName: 'Chuyển khoản tiền nhà', amount: -2500000, date: '2026-11-09', category: { id: 'cat_home', name: 'Nhà ở' } },
        { id: 'tx_904', merchantName: 'Highland Coffee', amount: -65000, date: '2026-11-09', category: { id: 'cat_food', name: 'Ăn uống' } },
        { id: 'tx_905', merchantName: 'Lương T11', amount: 15000000, date: '2026-11-09', category: { id: 'cat_income', name: 'Thu nhập' } },
    ],
    aiInsight: {
        text: 'Chi tiêu Ăn uống tháng này đã vượt ngân sách 7%. Bạn có thể giảm 2–3 bữa ăn ngoài mỗi tuần để về mức kế hoạch.',
        generatedAt: '2026-11-10T06:00:00+07:00',
        chatPrompt: 'Phân tích chi tiêu tháng 11 của tôi',
    },
};

async function mockGet(path: string): Promise<{ status: number; body: ApiBody }> {
    await wait();
    if (path === '/dashboard') {
        const { accounts, total, lastUpdatedAt } = mockBalances();
        if (!accounts.length) return { status: 200, body: { data: { hasBankConnection: false } } };
        const { summary, upcoming } = mockDebtList();
        const next = upcoming[0];
        const forecast = mockForecast();
        return { status: 200, body: { data: {
            ...DASHBOARD_MOCK,
            recentAlerts: mockNotifications().slice(0, 3).map(({ body, ...item }) => ({ ...item, message: body })),
            forecast: forecast ? { month: forecast.month, expectedSpending: forecast.summary.expectedSpending } : null,
            debt: summary.totalPrincipal ? { remaining: summary.remaining, paidAmount: summary.paidAmount, paidPercent: summary.paidPercent,
                nextPayment: next ? { debtId: next.debtId, name: next.name, amount: next.amount, dueDate: next.dueDate } : null } : null,
            lastUpdatedAt,
            balance: {
                ...DASHBOARD_MOCK.balance,
                total,
                accounts: accounts.map((account) => ({
                    id: account.id, label: `${account.institutionName} ****${account.mask}`, balance: account.currentBalance,
                })),
                trend30d: DASHBOARD_MOCK.balance.trend30d.map((point) => ({
                    ...point, balance: Math.round(point.balance / DASHBOARD_MOCK.balance.total * total),
                })),
            },
        } } };
    }
    return mockChatRequest(path, 'GET') ?? mockDebtRequest(path, 'GET') ?? mockAlertRequest(path, 'GET')
        ?? await mockAccountRequest(path, 'GET') ?? mockBankGet(path)
        ?? { status: 404, body: { error: { code: 'NOT_FOUND', message: 'Không tìm thấy.' } } };
}
// ---------- API thật và chọn mock ----------
const baseUrl = (import.meta.env.VITE_API_BASE_URL || '/api/v1').replace(/\/$/, '');
let accessToken: string | null = null;
let refreshInFlight: Promise<boolean> | null = null;

async function request(path: string, method: string, payload?: unknown, binary: boolean | 'stream' = false, signal?: AbortSignal, idempotencyKey?: string) {
    const headers = new Headers({ 'Accept-Language': document.documentElement.lang === 'en' ? 'en' : 'vi' });
    const form = payload instanceof FormData ? payload : null;
    if (payload !== undefined && !form) headers.set('Content-Type', 'application/json');
    if (binary === 'stream') headers.set('Accept', 'text/event-stream');
    if (idempotencyKey) headers.set('Idempotency-Key', idempotencyKey);
    if (accessToken) headers.set('Authorization', `Bearer ${accessToken}`);
    const response = await fetch(`${baseUrl}${path}`, {
        method, headers, credentials: 'include', signal,
        body: form ?? (payload === undefined ? undefined : JSON.stringify(payload)),
    });
    const body: ApiBody = binary && response.ok ? binary === 'stream' ? response : await response.blob()
        : response.status === 204 ? null : await response.json().catch(() => null);
    return { status: response.status, body };
}

function refreshSession() {
    refreshInFlight ??= request('/auth/refresh', 'POST')
        .then(({ status, body }) => {
            accessToken = status === 200 ? body?.data?.accessToken ?? null : null;
            return Boolean(accessToken);
        })
        .finally(() => { refreshInFlight = null; });
    return refreshInFlight;
}

async function authenticatedRequest(path: string, method: string, payload?: unknown, binary: boolean | 'stream' = false, signal?: AbortSignal, idempotencyKey?: string) {
    const originalToken = accessToken;
    let result = await request(path, method, payload, binary, signal, idempotencyKey);
    if (result.status === 401 && (!originalToken || result.body?.error?.code === 'TOKEN_EXPIRED')
        && result.body?.error?.code !== 'AUTH_INVALID_CREDENTIALS') {
        const renewed = accessToken && accessToken !== originalToken;
        if (renewed || await refreshSession()) result = await request(path, method, payload, binary, signal, idempotencyKey);
        else window.location.assign('/login');
    }
    if (result.status === 403 && result.body?.error?.code === 'ACCOUNT_LOCKED') {
        accessToken = null;
        window.location.assign('/login?locked=1');
    }
    return result;
}

export async function apiPost(path: string, payload?: unknown, signal?: AbortSignal, idempotencyKey?: string): Promise<{ status: number; body: ApiBody }> {
    if (USE_MOCK && path.startsWith('/admin/')) return adminMock(path, 'POST', payload);
    if (USE_MOCK && path === '/reports') return (await import('./reportMock')).createMockReport(payload as Parameters<typeof import('./reportMock').createMockReport>[0]);
    if (USE_MOCK) return mockPost(path, payload);
    if (!path.startsWith('/auth/') || path === '/auth/logout') {
        const response = await authenticatedRequest(path, 'POST', payload, false, signal, idempotencyKey);
        if (path === '/auth/logout' && response.status === 204) accessToken = null;
        return response;
    }
    const response = await request(path, 'POST', payload);
    if (response.status === 200 && ['/auth/login', '/auth/2fa/verify', '/auth/refresh'].includes(path)) {
        accessToken = response.body?.data?.accessToken ?? null;
    }
    return response;
}

export async function apiGet(path: string): Promise<{ status: number; body: ApiBody }> {
    if (USE_MOCK && path.startsWith('/admin/')) return adminMock(path, 'GET');
    if (USE_MOCK && path.startsWith('/reports/')) return (await import('./reportMock')).readMockReport(path);
    return USE_MOCK ? mockGet(path) : authenticatedRequest(path, 'GET');
}

export async function apiDelete(path: string, payload?: unknown): Promise<{ status: number; body: ApiBody }> {
    if (USE_MOCK && path.startsWith('/admin/')) return adminMock(path, 'DELETE', payload);
    if (USE_MOCK) {
        await wait();
        return mockChatRequest(path, 'DELETE') ?? mockDebtRequest(path, 'DELETE') ?? await mockAccountRequest(path, 'DELETE', payload) ?? mockBankDelete(path);
    }
    const response = await authenticatedRequest(path, 'DELETE', payload);
    if (path === '/me' && response.status === 204) accessToken = null;
    return response;
}

export async function apiPatch(path: string, payload: unknown): Promise<{ status: number; body: ApiBody }> {
    if (USE_MOCK && path.startsWith('/admin/')) return adminMock(path, 'PATCH', payload);
    if (USE_MOCK) {
        await wait();
        return mockChatRequest(path, 'PATCH', payload) ?? mockDebtRequest(path, 'PATCH', payload) ?? await mockAccountRequest(path, 'PATCH', payload)
            ?? mockTransactionPatch(path, payload);
    }
    return authenticatedRequest(path, 'PATCH', payload);
}

export async function apiDownload(path: string): Promise<Blob> {
    if (USE_MOCK && path.startsWith('/transactions/export')) return mockTransactionCsv(path);
    const result: { status: number; body: ApiBody } = USE_MOCK && path.startsWith('/admin/')
        ? await adminMock(path, 'GET')
        : USE_MOCK && path.startsWith('/reports/') ? (await import('./reportMock')).readMockReport(path)
        : await authenticatedRequest(path, 'GET', undefined, true);
    if (result.status !== 200 || !(result.body instanceof Blob)) {
        throw new Error(result.body?.error?.message || 'Không tải được tệp. Vui lòng thử lại.');
    }
    return result.body;
}

export async function apiPut(path: string, payload: unknown): Promise<{ status: number; body: ApiBody }> {
    if (USE_MOCK && path.startsWith('/admin/')) return adminMock(path, 'PUT', payload);
    if (USE_MOCK) {
        await wait();
        return mockDebtRequest(path, 'PUT', payload) ?? mockAlertRequest(path, 'PUT', payload)
            ?? await mockAccountRequest(path, 'PUT', payload)
            ?? { status: 404, body: { error: { message: 'Không tìm thấy.' } } };
    }
    return authenticatedRequest(path, 'PUT', payload);
}

export async function apiStream(path: string, payload: ChatInput, signal: AbortSignal): Promise<Response> {
    if (USE_MOCK) return mockChatStream(path, payload, signal);
    const result = await authenticatedRequest(path, 'POST', payload, 'stream', signal);
    if (result.status !== 200 || !(result.body instanceof Response)) throw new Error(result.body?.error?.message || 'Không gửi được câu hỏi.');
    if (!result.body.headers.get('Content-Type')?.includes('text/event-stream')) throw new Error('Máy chủ không trả về luồng hội thoại.');
    return result.body;
}
