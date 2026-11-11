import { avatarLimit, avatarTypes, defaultPreferences, strongPassword, validPhone } from './account';
import type { MfaMethod, Preferences, Security, Session, UserProfile } from './account';
import { mockAlertChannels, mockNotifications } from './alertMock';
import { mockBalances, mockBankProfile, mockBankProfileForEmail, registerMockBankUser, selectMockBankUser } from './bankMock';

const prefix = 'finwise.account.v1';
const sampleEmail = 'minhanh@gmail.com';
const demoPassword = 'Finwise@2026';
export const demoAdminEmail = 'admin@finwise.app';
const adminProfile = `.${demoAdminEmail}`;
const adminSessionKey = `${prefix}.adminSession`;
const secret = 'JBSWY3DPEHPK3PXP';
type Credential = { salt: string; hash: string };
type RecordData = {
    user: UserProfile; security: Security; sessions: Session[];
    preferences: Omit<Preferences, 'notifyInApp' | 'notifyEmail'>; credential?: Credential;
    backupCodeHashes?: string[];
};
const cache = new Map<string, RecordData>();
let signedOut = false;
let adminSession = false;
let setup: { profile: string; method: MfaMethod; expiresAt: number; retryAt: number } | null = null;
const ok = (data: unknown, status = 200) => ({ status, body: { data } });
const fail = (status: number, code: string, message: string) => ({ status, body: { error: { code, message } } });
const invalidPassword = () => fail(401, 'AUTH_INVALID_CREDENTIALS', 'Mật khẩu hiện tại không đúng.');
const noContent = { status: 204, body: null };

function read(key: string) {
    try { return localStorage.getItem(key); } catch { return null; }
}
function write(key: string, value: string) {
    try { localStorage.setItem(key, value); } catch { /* Dùng dữ liệu trong phiên. */ }
}
function remove(key: string) {
    try { localStorage.removeItem(key); } catch { /* Dùng dữ liệu trong phiên. */ }
}

function initial(profile: string, fullName?: string): RecordData {
    const demo = profile === '';
    const admin = profile === adminProfile;
    const now = new Date();
    const lastActive = (daysAgo: number) => new Date(now.getTime() - daysAgo * 86_400_000).toISOString();
    const { theme, language, syncFrequency } = defaultPreferences;
    return {
        user: { id: demo ? 'u_01' : admin ? 'admin_01' : crypto.randomUUID(),
            fullName: fullName ?? (demo ? 'Nguyễn Minh Anh' : admin ? 'Quản trị viên' : profile.slice(1).split('@')[0]),
            email: demo ? sampleEmail : profile.slice(1), emailVerified: true, currency: 'VND', role: admin ? 'admin' : 'user',
            createdAt: demo ? '2026-03-01T09:00:00+07:00' : now.toISOString(),
            ...(demo ? { phone: '0912345678', dateOfBirth: '2002-03-15', gender: 'female', address: 'Cầu Giấy, Hà Nội' } : {}) },
        security: { twoFactorEnabled: true, method: demo ? 'totp' : 'email', backupCodesRemaining: demo ? 8 : 0 },
        preferences: { theme, language, syncFrequency },
        sessions: [
            { id: 'ses_current', device: demo ? 'MacBook Pro 14"' : 'Trình duyệt hiện tại', browser: demo ? 'Chrome 130' : 'Web', ip: demo ? '113.190.xx.xx' : '—', lastActiveAt: lastActive(0), current: true },
            ...(demo ? [
                { id: 'ses_phone', device: 'iPhone 15', browser: 'Safari Mobile', ip: '14.161.xx.xx', lastActiveAt: lastActive(4), current: false },
                { id: 'ses_pc', device: 'Windows PC', browser: 'Edge 130', ip: '27.72.xx.xx', lastActiveAt: lastActive(9), current: false },
            ] : []),
        ],
    };
}
function save(profile: string, data: RecordData) {
    cache.set(profile, data);
    write(prefix + profile, JSON.stringify(data));
}
function record(profile = mockBankProfile()) {
    const existing = cache.get(profile);
    if (existing) return existing;
    const saved = read(prefix + profile);
    let data = initial(profile);
    try { if (saved) data = JSON.parse(saved); } catch { /* Dữ liệu demo bị hỏng. */ }
    if (profile === adminProfile && data.user.role !== 'admin') data = initial(profile);
    save(profile, data);
    return data;
}
async function hashPassword(salt: string, password: string) {
    const value = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(salt + password));
    return Array.from(new Uint8Array(value), (byte) => byte.toString(16).padStart(2, '0')).join('');
}
async function makeCredential(password: string) {
    const salt = crypto.randomUUID();
    return { salt, hash: await hashPassword(salt, password) };
}
async function matches(data: RecordData, password: string) {
    const stored = data.credential;
    return stored ? stored.hash === await hashPassword(stored.salt, password) : password === demoPassword;
}

function knownProfile(email: string) {
    if (read(`${prefix}.deleted.${email}`)) return null;
    if (email === demoAdminEmail) return adminProfile;
    return mockBankProfileForEmail(email) || (email === sampleEmail ? '' : null);
}

type LinkPurpose = 'verify' | 'reset';
type EmailLink = { token: string; email: string; purpose: LinkPurpose; expiresAt: number };
const emailLinksKey = `${prefix}.emailLinks`;

function emailLinks(): EmailLink[] {
    try { return JSON.parse(read(emailLinksKey) ?? '[]'); } catch { return []; }
}

export function issueMockEmailLink(email: string, purpose: LinkPurpose) {
    const profile = knownProfile(email);
    if (profile === null || (purpose === 'verify' && record(profile).user.emailVerified)) return;
    const token = crypto.randomUUID();
    const links = emailLinks().filter((link) => link.expiresAt > Date.now() && (link.email !== email || link.purpose !== purpose));
    links.push({ token, email, purpose, expiresAt: Date.now() + (purpose === 'reset' ? 30 * 60_000 : 24 * 60 * 60_000) });
    write(emailLinksKey, JSON.stringify(links));
    return token;
}

function consumeMockEmailLink(token: string, purpose: LinkPurpose) {
    const links = emailLinks().filter((link) => link.expiresAt > Date.now());
    const link = links.find((item) => item.token === token && item.purpose === purpose);
    if (!link) return null;
    write(emailLinksKey, JSON.stringify(links.filter((item) => item !== link)));
    return knownProfile(link.email);
}

export function verifyMockEmail(token: string) {
    const profile = consumeMockEmailLink(token, 'verify');
    if (profile === null) return false;
    const data = record(profile);
    data.user.emailVerified = true;
    save(profile, data);
    return true;
}

export async function resetMockPassword(token: string, password: string) {
    const credential = await makeCredential(password);
    const profile = consumeMockEmailLink(token, 'reset');
    if (profile === null) return false;
    const data = record(profile);
    data.credential = credential;
    data.security.passwordChangedAt = new Date().toISOString();
    data.sessions = [];
    save(profile, data);
    if (mockBankProfile() === profile) endMockSession();
    return true;
}

export async function registerMockAccount(email: string, fullName: string, password: string) {
    const credential = await makeCredential(password);
    if (knownProfile(email) !== null) return null;
    registerMockBankUser(email);
    const profile = mockBankProfileForEmail(email);
    const data = initial(profile, fullName);
    data.user.emailVerified = false;
    data.security = { twoFactorEnabled: false, method: null, backupCodesRemaining: 0 };
    data.sessions = [];
    data.credential = credential;
    remove(`${prefix}.deleted.${email}`);
    save(profile, data);
    return data.user;
}
export async function mockLoginCheck(email: string, password: string) {
    const profile = knownProfile(email);
    if (profile === null) return null;
    const data = record(profile);
    return await matches(data, password) ? { ...data.security, user: data.user } : null;
}
export function mockSignedOut() { return signedOut || read(`${prefix}.signedOut`) === 'true'; }
export function mockIsAdmin() {
    if (mockSignedOut() || mockBankProfile() !== adminProfile) return false;
    try { return localStorage.getItem(adminSessionKey) === 'true'; } catch { return adminSession; }
}
export function beginMockSession(email: string) {
    if (email === demoAdminEmail) registerMockBankUser(email);
    selectMockBankUser(email);
    signedOut = false;
    remove(`${prefix}.signedOut`);
    adminSession = email === demoAdminEmail;
    if (adminSession) write(adminSessionKey, 'true');
    else remove(adminSessionKey);
    const data = record();
    if (!data.sessions.some((item) => item.current)) {
        data.sessions.push(initial(mockBankProfile()).sessions[0]);
    }
    data.sessions = data.sessions.map((item) => item.current ? { ...item, lastActiveAt: new Date().toISOString() } : item);
    save(mockBankProfile(), data);
}
export function endMockSession() {
    setup = null;
    signedOut = true;
    adminSession = false;
    remove(adminSessionKey);
    write(`${prefix}.signedOut`, 'true');
}
export async function mockMfaCode(code: string, method: MfaMethod) {
    if (code === '123456') return true;
    if (method !== 'totp') return false;
    const key = await crypto.subtle.importKey('raw', new Uint8Array([72, 101, 108, 108, 111, 33, 222, 173, 190, 239]),
        { name: 'HMAC', hash: 'SHA-1' }, false, ['sign']);
    const step = Math.floor(Date.now() / 30_000);
    for (const delta of [0, -1, 1]) {
        const counter = new DataView(new ArrayBuffer(8));
        counter.setBigUint64(0, BigInt(step + delta));
        const digest = new DataView(await crypto.subtle.sign('HMAC', key, counter.buffer));
        const offset = digest.getUint8(digest.byteLength - 1) & 15;
        const number = (digest.getUint32(offset) & 0x7fffffff) % 1_000_000;
        if (String(number).padStart(6, '0') === code) return true;
    }
    return false;
}

export async function consumeMockBackupCode(email: string, code: string) {
    const profile = knownProfile(email);
    if (profile === null) return false;
    const normalized = code.trim().toUpperCase().replace('-', '');
    if (!/^[A-Z0-9]{8}$/.test(normalized)) return false;
    const hash = await hashPassword(profile, normalized);
    const data = record(profile);
    const codes = data.backupCodeHashes ?? [];
    if (!data.security.twoFactorEnabled || !codes.includes(hash)) return false;
    data.backupCodeHashes = codes.filter((stored) => stored !== hash);
    data.security.backupCodesRemaining = data.backupCodeHashes.length;
    save(profile, data);
    return true;
}

export function mockLoginLocked(email: string) {
    return Number(read(`${prefix}.locked.${email}`)) > Date.now();
}

export function lockMockLogin(email: string) {
    write(`${prefix}.locked.${email}`, String(Date.now() + 900_000));
}
function preferences(data: RecordData): Preferences {
    const { inApp, email } = mockAlertChannels();
    return { ...data.preferences, notifyInApp: inApp, notifyEmail: email };
}

export async function mockAccountRequest(path: string, method: string, payload?: unknown) {
    if (path !== '/me' && !path.startsWith('/me/')) return;
    const profile = mockBankProfile();
    if (mockSignedOut() || (profile === adminProfile && !mockIsAdmin())) return fail(401, 'UNAUTHENTICATED', 'Bạn cần đăng nhập.');
    const data = record(profile);
    const user = () => ({ ...data.user, language: data.preferences.language, twoFactorEnabled: data.security.twoFactorEnabled });
    const input = payload as Record<string, unknown> | undefined;
    if (path === '/me' && method === 'GET') {
        const { accounts } = mockBalances();
        return ok({ user: user(), hasBankConnection: Boolean(accounts.length), unreadNotifications: mockNotifications().filter((item) => !item.read).length,
            needsReconnect: accounts.filter((item) => item.syncStatus === 'login_required')
                .map(({ connectionId, institutionName, mask }) => ({ connectionId, institutionName, mask })) });
    }
    if (path === '/me' && method === 'PATCH' && input) {
        if ('email' in input || 'currency' in input) return fail(422, 'FIELD_READ_ONLY', 'Email và tiền tệ chỉ đọc.');
        if (typeof input.phone === 'string' && input.phone && !validPhone(input.phone)) return fail(422, 'INVALID_FORMAT', 'Số điện thoại không hợp lệ.');
        if ('fullName' in input && (typeof input.fullName !== 'string' || !input.fullName.trim())) return fail(422, 'VALIDATION_ERROR', 'Họ và tên là bắt buộc.');
        for (const field of ['fullName', 'phone', 'dateOfBirth', 'gender', 'address'] as const) {
            if (typeof input[field] === 'string') data.user[field] = input[field];
            else if (field !== 'fullName' && input[field] === null) data.user[field] = null;
        }
        save(profile, data);
        return ok({ user: user() });
    }
    if (path === '/me/avatar' && method === 'PUT' && payload instanceof FormData) {
        const file = payload.get('file');
        if (!(file instanceof File) || !avatarTypes.includes(file.type)) return fail(415, 'UNSUPPORTED_MEDIA_TYPE', 'Chọn ảnh JPG hoặc PNG.');
        if (file.size > avatarLimit) return fail(413, 'PAYLOAD_TOO_LARGE', 'Ảnh không được vượt quá 2 MB.');
        const avatarUrl = await new Promise<string>((resolve, reject) => {
            const reader = new FileReader();
            reader.onload = () => resolve(String(reader.result));
            reader.onerror = () => reject(new Error('Không đọc được ảnh.'));
            reader.readAsDataURL(file);
        });
        data.user.avatarUrl = avatarUrl;
        save(profile, data);
        return ok({ avatarUrl });
    }
    if (path === '/me/preferences' && method === 'GET') return ok(preferences(data));
    if (path === '/me/preferences' && method === 'PATCH' && input) {
        const patch = input as Partial<Preferences>;
        const next = { ...preferences(data), ...patch };
        if (!['light', 'dark'].includes(next.theme) || !['vi', 'en'].includes(next.language) || !['6h', '12h'].includes(next.syncFrequency)
            || typeof next.notifyInApp !== 'boolean' || typeof next.notifyEmail !== 'boolean') return fail(422, 'OUT_OF_RANGE', 'Tùy chọn không hợp lệ.');
        const { notifyInApp, notifyEmail, theme, language, syncFrequency } = next;
        if ('notifyInApp' in patch || 'notifyEmail' in patch) mockAlertChannels({ inApp: notifyInApp, email: notifyEmail });
        data.preferences = { theme, language, syncFrequency };
        save(profile, data);
        return ok(next);
    }
    if (path === '/me/security' && method === 'GET') return ok(data.security);
    if (path === '/me/password' && method === 'POST' && input) {
        if (!await matches(data, String(input.currentPassword ?? ''))) return invalidPassword();
        const password = String(input.newPassword ?? '');
        if (!strongPassword(password)) return fail(422, 'WEAK_PASSWORD', 'Mật khẩu mới chưa đủ mạnh.');
        if (password !== input.confirmPassword) return fail(422, 'MISMATCH', 'Mật khẩu xác nhận chưa khớp.');
        data.credential = await makeCredential(password);
        data.security.passwordChangedAt = new Date().toISOString();
        const revoked = data.sessions.filter((item) => !item.current).length;
        data.sessions = data.sessions.filter((item) => item.current);
        save(profile, data);
        return ok({ changed: true, otherSessionsRevoked: revoked });
    }
    if (path === '/me/2fa/enable' && method === 'POST') {
        const next = input?.method;
        if (data.security.twoFactorEnabled || (next !== 'totp' && next !== 'email')) return fail(422, 'VALIDATION_ERROR', 'Hãy tắt phương thức đang dùng trước khi thiết lập lại.');
        const now = Date.now();
        if (next === 'email' && setup?.method === 'email' && setup.profile === profile && setup.retryAt > now) return fail(429, 'RATE_LIMITED', 'Vui lòng đợi trước khi gửi lại mã.');
        setup = { profile, method: next, expiresAt: now + 300_000, retryAt: now + 60_000 };
        return ok(next === 'email' ? { method: next, resendAfterSeconds: 60 } : { method: next, secret,
            otpauthUri: `otpauth://totp/Finwise:Demo?secret=${secret}&issuer=Finwise`, qrCodeDataUrl: `${import.meta.env.BASE_URL}figma-banking/gDemoTotp.png` });
    }
    if (path === '/me/2fa/confirm' && method === 'POST') {
        const current = setup;
        if (!current || current.profile !== profile || current.expiresAt <= Date.now()) return fail(422, 'MFA_CODE_INVALID', 'Thiết lập đã hết hạn. Hãy bắt đầu lại.');
        if (!await mockMfaCode(String(input?.code ?? ''), current.method)) return fail(422, 'MFA_CODE_INVALID', 'Mã xác thực không đúng.');
        const codes = Array.from({ length: 10 }, () => crypto.randomUUID().slice(0, 8).toUpperCase());
        const hashes = await Promise.all(codes.map((code) => hashPassword(profile, code)));
        if (setup !== current || mockBankProfile() !== profile) return fail(422, 'MFA_CODE_INVALID', 'Thiết lập đã thay đổi. Hãy bắt đầu lại.');
        const method = current.method;
        setup = null;
        data.backupCodeHashes = hashes;
        data.security = { ...data.security, twoFactorEnabled: true, method, backupCodesRemaining: codes.length };
        save(profile, data);
        return ok({ twoFactorEnabled: true, method, backupCodes: codes.map((code) => code.replace(/^(....)/, '$1-')) });
    }
    if (path === '/me/2fa/disable' && method === 'POST') {
        if (!await matches(data, String(input?.password ?? ''))) return invalidPassword();
        setup = null;
        delete data.backupCodeHashes;
        data.security = { ...data.security, twoFactorEnabled: false, method: null, backupCodesRemaining: 0 };
        save(profile, data);
        return ok({ twoFactorEnabled: false });
    }
    if (path === '/me/sessions' && method === 'GET') return ok(data.sessions);
    if (path === '/me/sessions' && method === 'DELETE') {
        const revoked = data.sessions.filter((item) => !item.current).length;
        data.sessions = data.sessions.filter((item) => item.current);
        save(profile, data);
        return ok({ revoked });
    }
    if (path.startsWith('/me/sessions/') && method === 'DELETE') {
        const id = decodeURIComponent(path.slice('/me/sessions/'.length));
        const item = data.sessions.find((entry) => entry.id === id);
        if (!item) return fail(404, 'NOT_FOUND', 'Phiên đăng nhập không còn hoạt động.');
        if (item.current) return fail(422, 'VALIDATION_ERROR', 'Không thể thu hồi phiên hiện tại từ đây.');
        data.sessions = data.sessions.filter((entry) => entry.id !== id);
        save(profile, data);
        return noContent;
    }
    if (path === '/me' && method === 'DELETE') {
        if (String(input?.email ?? '').trim().toLowerCase() !== data.user.email.toLowerCase() || input?.confirm !== true) {
            return fail(422, 'VALIDATION_ERROR', 'Email hoặc xác nhận xóa tài khoản không hợp lệ.');
        }
        if (!await matches(data, String(input.password ?? ''))) return invalidPassword();
        write(`${prefix}.deleted.${data.user.email}`, 'true');
        for (const key of [prefix, 'finwise.alerts.v1', 'finwise.bank-mock.v1', 'finwise.chat.v1', 'finwise.debts.v1', 'finwise.transactions.v1']) remove(key + profile);
        cache.delete(profile);
        endMockSession();
        return noContent;
    }
    return fail(404, 'NOT_FOUND', 'Không tìm thấy thao tác.');
}
