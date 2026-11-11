import { mockCsv, mockSectionGet, updateMockEntry } from './sectionCMock';
import type { BankAccount, BankConnection } from './banking';

type MockAccount = BankAccount & { connectionId: string; currentBalance: number; availableBalance: number };
type MockConnection = BankConnection & { startedAt?: number; importedTransactions?: number };
type BankState = { accounts: MockAccount[]; connections: MockConnection[] };
type Result = { status: number; body: unknown };

const storageKey = 'finwise.bank-mock.v1';
function stored(key: string) {
    try { return localStorage.getItem(key); } catch { return null; }
}

let profile = stored(`${storageKey}.profile`) ?? '';
export const mockBankProfile = () => profile;
const seeds = [
    { id: 'vcb', name: 'Vietcombank', mask: '1234', balance: 25_000_000, available: 24_350_000 },
    { id: 'tcb', name: 'Techcombank', mask: '5678', balance: 20_500_000, available: 20_500_000 },
    { id: 'mb', name: 'MB Bank', mask: '9012', balance: 3_730_000, available: 3_730_000 },
];
const initialAccounts = seeds.map((seed, i): MockAccount => ({
    id: `acc_${seed.id}`, connectionId: `conn_0${i + 1}`, institutionName: seed.name, mask: seed.mask,
    type: 'depository', subtype: i === 1 ? 'savings' : 'checking',
    currentBalance: seed.balance, availableBalance: seed.available,
    syncStatus: i === 2 ? 'login_required' : 'synced',
    lastSyncedAt: new Date(Date.now() - (i === 2 ? 5 * 86400_000 : 5 * 60_000)).toISOString(),
}));

function initialState(): BankState {
    return {
        accounts: initialAccounts,
        connections: initialAccounts.map((account) => ({
            id: account.connectionId, institutionName: account.institutionName,
            status: account.syncStatus === 'login_required' ? 'login_required' : 'healthy',
            syncStatus: account.syncStatus, lastSyncedAt: account.lastSyncedAt ?? null, accountIds: [account.id],
        })),
    };
}

function loadState(): BankState {
    try {
        const saved = stored(`${storageKey}${profile}`);
        if (saved) return JSON.parse(saved) as BankState;
    } catch {
        // Trình duyệt có thể chặn localStorage.
    }
    return profile ? { accounts: [], connections: [] } : initialState();
}

let state = loadState();
function save() {
    try { localStorage.setItem(`${storageKey}${profile}`, JSON.stringify(state)); } catch { /* Vẫn dùng dữ liệu trong phiên. */ }
}

const registered = new Set<string>();
export function registerMockBankUser(email: string) {
    registered.add(email);
    try { localStorage.setItem(`${storageKey}.registered.${email}`, 'true'); } catch { /* Vẫn dùng dữ liệu trong phiên. */ }
}

export function selectMockBankUser(email: string) {
    profile = mockBankProfileForEmail(email);
    try { localStorage.setItem(`${storageKey}.profile`, profile); } catch { /* Vẫn dùng dữ liệu trong phiên. */ }
    state = loadState();
}

export function mockBankProfileForEmail(email: string) {
    return registered.has(email) || stored(`${storageKey}.registered.${email}`) === 'true' ? `.${email}` : '';
}

const ok = (data: unknown, status = 200): Result => ({ status, body: { data } });
const fail = (status: number, message: string, code = 'NOT_FOUND'): Result => ({ status, body: { error: { code, message } } });
const missing = () => fail(404, 'Không tìm thấy tài khoản hoặc kết nối.');

const syncTime = () => new Date().toISOString();
const activeAccounts = () => state.accounts.filter((account) => account.syncStatus !== 'disconnected');
const depositoryTotal = (accounts: MockAccount[]) =>
    accounts.filter((account) => account.type === 'depository').reduce((sum, account) => sum + account.currentBalance, 0);

function complete(connection: MockConnection) {
    connection.status = 'healthy';
    connection.syncStatus = 'completed';
    connection.lastSyncedAt = syncTime();
    delete connection.startedAt;
    for (const account of state.accounts.filter((item) => item.connectionId === connection.id)) {
        account.syncStatus = 'synced';
        account.lastSyncedAt = connection.lastSyncedAt;
    }
    save();
}

function advanceSync() {
    for (const connection of state.connections) {
        if (connection.startedAt && Date.now() - connection.startedAt >= 4500) complete(connection);
    }
}

export function mockBalances() {
    advanceSync();
    const accounts = activeAccounts();
    return {
        accounts,
        total: depositoryTotal(accounts),
        lastUpdatedAt: accounts.map((item) => item.lastSyncedAt).filter(Boolean).sort().at(-1),
    };
}

function ymd(daysAgo: number) {
    const now = new Date();
    now.setDate(now.getDate() - daysAgo);
    return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`;
}

export function mockBankGet(path: string): Result | undefined {
    advanceSync();
    const url = new URL(path, 'https://finwise.mock');
    const parts = url.pathname.split('/');
    const [, resource, rawId, action] = parts;
    const id = rawId && decodeURIComponent(rawId);
    const section = mockSectionGet(url, state.accounts, profile);
    if (section) return section;
    if (resource === 'bank-connections') {
        if (!id) return ok(state.connections);
        const connection = state.connections.find((item) => item.id === id);
        if (!connection) return missing();
        return ok({
            ...connection, initialSyncDays: 90,
            syncProgress: { phase: 'transactions', percent: connection.startedAt ? Math.min(99, Math.floor((Date.now() - connection.startedAt) / 45)) : 100 },
        });
    }
    if (resource !== 'accounts') return;
    const active = activeAccounts();
    if (!id) {
        const accounts = url.searchParams.get('includeDisconnected') === 'true' ? state.accounts : active;
        const totalBalance = depositoryTotal(active);
        return ok({
            accounts: accounts.map((account) => ({
                ...account,
                sharePercent: totalBalance && account.syncStatus !== 'disconnected' ? account.currentBalance / totalBalance * 100 : 0,
            })),
            totalBalance, currency: 'VND',
            alerts: active.filter((account) => account.syncStatus === 'login_required').map((account) => ({
                connectionId: account.connectionId, type: account.syncStatus,
                message: `${account.institutionName} ****${account.mask} cần kết nối lại`,
            })),
        });
    }
    const account = active.find((item) => item.id === id);
    if (!account) return missing();
    if (action === 'balance-history') {
        const range = url.searchParams.get('range') || '30d';
        const days = parseInt(range);
        const fractions = [0.72, 0.69, 0.63, 0.64, 0.57, 0.53, 0.48, 0.44, 0.41, 0.38, 1.003, 1];
        const steps = Math.min(days, fractions.length);
        const points = Array.from({ length: steps }, (_, index) => ({
            date: ymd(Math.round((steps - 1 - index) * (days - 1) / (steps - 1))),
            balance: Math.round(account.currentBalance * fractions[fractions.length - steps + index]),
        }));
        const first = points[0]?.balance ?? 0;
        const changeAmount = account.currentBalance - first;
        return ok({ range, points, changeAmount, changePercent: first ? Number((changeAmount / Math.abs(first) * 100).toFixed(1)) : null });
    }
    if (action) return missing();
    return ok({ account, switchList: active.map((item) => ({ ...item, selected: item.id === id })) });
}

type MockExchange = {
    institution: { id: string; name: string };
    accounts?: { mask?: string; subtype?: string; type?: string }[];
};

export function mockBankPost(path: string, payload: unknown): Result | undefined {
    advanceSync();
    if (path === '/plaid/link-token') return ok({ linkToken: 'link-sandbox-mock' });
    if (path === '/plaid/exchange-token') {
        const { institution, accounts } = payload as MockExchange;
        if (institution.id === 'bidv') return fail(502, 'Không thể kết nối lúc này. Vui lòng thử lại.', 'PLAID_UNAVAILABLE');
        const existing = activeAccounts().find((item) => item.institutionName === institution.name);
        if (existing) return fail(409, 'Tài khoản này đã được liên kết.', 'CONFLICT');
        const seed = seeds.find((item) => item.id === institution.id);
        const saved = state.accounts.find((item) => item.id === `acc_${institution.id}`);
        const connection: MockConnection = {
            id: saved?.connectionId ?? `conn_${institution.id}`, institutionName: institution.name, status: 'healthy',
            syncStatus: 'syncing', lastSyncedAt: null, accountIds: [`acc_${institution.id}`],
            startedAt: Date.now(), importedTransactions: 214,
        };
        const account: MockAccount = {
            id: connection.accountIds[0], connectionId: connection.id, institutionName: institution.name,
            type: accounts?.[0]?.type ?? 'depository', subtype: seed?.id === 'tcb' ? 'savings' : accounts?.[0]?.subtype ?? 'checking',
            mask: seed?.mask ?? accounts?.[0]?.mask ?? '4821', currentBalance: seed?.balance ?? 8_450_000,
            availableBalance: seed?.available ?? 8_450_000, syncStatus: 'syncing', lastSyncedAt: null,
        };
        state = { accounts: [...state.accounts.filter((item) => item.id !== account.id), account], connections: [...state.connections, connection] };
        save();
        return ok({ connection, accounts: [account] }, 201);
    }
    const link = path.match(/^\/bank-connections\/([^/]+)\/link-token$/);
    if (link) return state.connections.some((item) => item.id === decodeURIComponent(link[1]))
        ? ok({ linkToken: 'link-sandbox-update' }) : missing();
    if (path === '/sync') {
        const id = (payload as { connectionId?: string } | undefined)?.connectionId;
        const connection = state.connections.find((item) => item.id === id);
        if (!connection) return missing();
        connection.syncStatus = 'syncing';
        connection.startedAt = Date.now();
        save();
        return ok({ jobId: `job_${connection.id}`, status: 'running', startedAt: syncTime() }, 202);
    }
    const refresh = path.match(/^\/accounts\/([^/]+)\/refresh$/);
    if (refresh) {
        const account = activeAccounts().find((item) => item.id === decodeURIComponent(refresh[1]));
        if (!account) return missing();
        if (account.syncStatus === 'login_required') return fail(409, 'Vui lòng kết nối lại ngân hàng trước khi làm mới.', 'PLAID_ITEM_LOGIN_REQUIRED');
        account.lastSyncedAt = syncTime();
        save();
        return ok({ account, refreshedAt: account.lastSyncedAt });
    }
}

export function mockBankDelete(path: string): Result {
    const match = path.match(/^\/bank-connections\/([^/]+)$/);
    if (!match) return missing();
    const id = decodeURIComponent(match[1]);
    state.connections = state.connections.filter((item) => item.id !== id);
    for (const account of state.accounts) {
        if (account.connectionId === id) account.syncStatus = 'disconnected';
    }
    save();
    return { status: 204, body: null };
}

export function mockTransactionPatch(path: string, payload: unknown) {
    return updateMockEntry(path, payload, state.accounts, profile);
}

export function mockTransactionCsv(path: string) {
    return mockCsv(path, state.accounts, profile);
}
