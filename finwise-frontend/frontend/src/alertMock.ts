import { alertTypes, budgetThresholds, validAlertAmount, validDaysBefore } from './alerts';
import type { AlertConfig, AlertSettings, Forecast, Notification, NotificationList } from './alerts';
import { mockBalances, mockBankGet, mockBankProfile } from './bankMock';
import { money, dateLabel } from './banking';
import { mockDebtList } from './debtMock';
import { isoDate, monthDate } from './debts';
import type { EntryGroup, Spending } from './sectionC';

type UnreadNotification = Omit<Notification, 'read'>;
type State = {
    startedAt: string; readAt: Record<string, string>; settings?: AlertSettings; isDefault?: boolean;
    evaluateRules?: boolean; generated?: Record<string, UnreadNotification>;
};
const states = new Map<string, State>();
const ok = (data: unknown) => ({ status: 200, body: { data } });
const fail = (status: number, code: string, message: string) => ({ status, body: { error: { code, message } } });

function storage() {
    const key = `finwise.alerts.v1${mockBankProfile()}`;
    const save = (state: State) => {
        states.set(key, state);
        try { localStorage.setItem(key, JSON.stringify(state)); } catch { /* Dùng dữ liệu trong phiên. */ }
    };
    let state = states.get(key);
    try { state = JSON.parse(localStorage.getItem(key) ?? 'null') ?? state; } catch { /* Dùng dữ liệu trong phiên. */ }
    if (!state) {
        state = { startedAt: new Date().toISOString(), readAt: {} };
        save(state);
    }
    return { state, save: () => save(state) };
}

function daysFrom(date: Date, offset: number) {
    const day = new Date(date);
    day.setDate(day.getDate() + offset);
    return day;
}

export function mockNotifications(): Notification[] {
    const { state, save } = storage();
    const profile = mockBankProfile();
    const sample = profile ? [] : seededNotifications(state.startedAt);
    const settings = state.evaluateRules || profile ? configuration(state).settings : undefined;
    if (settings?.channels.inApp) {
        const events = simulatedNotifications(settings);
        const generated = state.generated ??= {};
        const newEvents = events.filter(({ id }) => !Object.hasOwn(generated, id));
        if (newEvents.length) {
            for (const item of newEvents) generated[item.id] = item;
            save();
        }
    }
    return [...sample, ...Object.values(state.generated ?? {})]
        .sort((a, b) => b.createdAt.localeCompare(a.createdAt))
        .map((item) => ({ ...item, read: item.id === 'n_04' || Boolean(state.readAt[item.id]) }));
}

function seededNotifications(startedAt: string): UnreadNotification[] {
    const start = new Date(startedAt);
    const todayAt = (hoursAgo: number) => {
        const midnight = new Date(start.getFullYear(), start.getMonth(), start.getDate()).getTime();
        return new Date(Math.max(midnight, start.getTime() - hoursAgo * 3600_000)).toISOString();
    };
    const pastAt = (daysAgo: number, hour: number, minute: number) => {
        const date = daysFrom(start, -daysAgo);
        date.setHours(hour, minute, 0, 0);
        return date.toISOString();
    };
    const due = monthDate(isoDate(start), start.getDate() > 15 ? 1 : 0, 15);
    return [
        { id: 'n_01', type: 'budget', severity: 'warning', title: 'Vượt ngân sách Ăn uống', body: 'Bạn đã chi 3.200.000 đ / 3.000.000 đ (107%)',
            createdAt: todayAt(2), target: { type: 'category', id: 'cat_food', route: '/analytics?category=cat_food' } },
        { id: 'n_02', type: 'reminder', severity: 'info', title: 'Nhắc thanh toán: trả nợ laptop', body: `1.500.000 đ · Hạn thanh toán ${dateLabel(due)}`,
            createdAt: todayAt(5), target: { type: 'debt', id: 'debt_laptop', route: '/debts/debt_laptop' } },
        { id: 'n_03', type: 'anomaly', severity: 'critical', title: 'Giao dịch bất thường',
            body: '−5.000.000 đ tại “ABC Store” · VCB ****1234 · cao bất thường so với thói quen',
            createdAt: pastAt(1, 14, 32), target: { type: 'transaction', id: 'acc_vcb-tx-5', route: '/transactions/acc_vcb-tx-5' } },
        { id: 'n_04', type: 'budget', severity: 'info', title: 'Sắp chạm ngân sách Mua sắm', body: 'Bạn đã chi 1.500.000 đ / 1.600.000 đ (94%)',
            createdAt: pastAt(5, 9, 10), target: { type: 'category', id: 'cat_shop', route: '/analytics?category=cat_shop' } },
    ];
}

function simulatedNotifications(settings: AlertSettings): UnreadNotification[] {
    const events: UnreadNotification[] = [];
    const now = new Date();
    const day = isoDate(now);
    const month = day.slice(0, 7);
    const { accounts } = mockBalances();
    function add(event: Omit<UnreadNotification, 'createdAt'>) {
        events.push({ ...event, createdAt: now.toISOString() });
    }

    if (settings.budget.enabled && accounts.length) {
        const spending = (mockBankGet('/analytics/spending?period=month&status=posted')?.body as { data?: Spending })?.data;
        for (const { categoryId, name, monthlyLimit } of settings.budget.categories) {
            if (monthlyLimit <= 0) continue;
            const amount = spending?.byCategory.find(({ category }) => category.id === categoryId)?.amount ?? 0;
            const percent = amount / monthlyLimit * 100;
            if (percent < settings.budget.thresholdPercent) continue;
            const over = percent >= 100;
            add({
                id: `budget-${categoryId}-${month}-${over ? 'over' : 'near'}`, type: 'budget', severity: over ? 'warning' : 'info',
                title: `${over ? 'Đã chạm hoặc vượt ngân sách' : 'Sắp chạm ngân sách'} ${name}`,
                body: `Bạn đã chi ${money(amount)} / ${money(monthlyLimit)} (${Math.round(percent)}%)`,
                target: { type: 'category', id: categoryId, route: `/analytics?category=${encodeURIComponent(categoryId)}` },
            });
        }
    }
    if (settings.anomaly.enabled && accounts.length) {
        const groups = (mockBankGet('/transactions?status=posted&type=expense&pageSize=1000')?.body as { data?: EntryGroup[] })?.data ?? [];
        const expenses = groups.flatMap(({ items }) => items).sort((a, b) => (a.datetime ?? a.date).localeCompare(b.datetime ?? b.date));
        const merchants = new Set<string>();
        const localHour = new Intl.DateTimeFormat('en-GB', { timeZone: 'Asia/Ho_Chi_Minh', hour: '2-digit', hourCycle: 'h23' });
        for (const item of expenses) {
            const merchant = item.merchantName.trim().toLocaleLowerCase('vi');
            const newMerchant = merchant && !merchants.has(merchant);
            merchants.add(merchant);
            if (!item.date.startsWith(month)) continue;
            const hour = item.datetime ? Number(localHour.format(new Date(item.datetime))) : 12;
            const large = Math.abs(item.amount) > settings.anomaly.amountThreshold;
            if (!large && !(settings.anomaly.newMerchant && newMerchant) && !(settings.anomaly.unusualTime && (hour < 6 || hour >= 23))) continue;
            add({
                id: `anomaly-${item.id}-${item.date}`, type: 'anomaly', severity: large ? 'critical' : 'warning',
                title: 'Giao dịch bất thường', body: `${money(Math.abs(item.amount))} · ${item.merchantName} · ${item.accountLabel}`,
                target: { type: 'transaction', id: item.id, route: `/transactions/${encodeURIComponent(item.id)}` },
            });
        }
    }
    if (settings.reminder.enabled) {
        const end = isoDate(daysFrom(now, settings.reminder.daysBefore));
        for (const { id, name, monthlyPayment, nextDueDate, remaining } of mockDebtList().debts) {
            if (remaining <= 0 || !nextDueDate || nextDueDate < day || nextDueDate > end || !settings.reminder.debtIds.includes(id)) continue;
            add({
                id: `reminder-${id}-${nextDueDate}`, type: 'reminder', severity: 'info', title: `Nhắc thanh toán: ${name}`,
                body: `${money(Math.min(monthlyPayment ?? remaining, remaining))} · Hạn thanh toán ${dateLabel(nextDueDate)}`,
                target: { type: 'debt', id, route: `/debts/${encodeURIComponent(id)}` },
            });
        }
    }
    if (settings.lowBalance.enabled) {
        const { threshold, accountIds } = settings.lowBalance;
        for (const account of accounts) {
            if (account.currentBalance >= threshold || (accountIds.length && !accountIds.includes(account.id))) continue;
            add({
                id: `low-balance-${account.id}-${day}`, type: 'low_balance', severity: 'warning', title: 'Số dư thấp',
                body: `${account.institutionName} ****${account.mask} · ${money(account.currentBalance)} / ${money(threshold)}`,
                target: { type: 'account', id: account.id, route: `/accounts/${encodeURIComponent(account.id)}` },
            });
        }
    }
    return events;
}

function notificationsResponse(items: Notification[], query: URLSearchParams): NotificationList {
    const type = query.get('type');
    const matches = items.filter((item) => (!type || type === item.type) && (query.get('unreadOnly') !== 'true' || !item.read));
    const page = Math.max(1, Math.trunc(Number(query.get('page'))) || 1);
    const pageSize = Math.max(1, Math.min(100, Math.trunc(Number(query.get('pageSize'))) || 20));
    const groups = [{ group: 'today', label: 'Hôm nay', items: [] as Notification[] },
        { group: 'yesterday', label: 'Hôm qua', items: [] as Notification[] }, { group: 'earlier', label: 'Trước đó', items: [] as Notification[] }];
    const today = new Date();
    const yesterday = isoDate(daysFrom(today, -1));
    const todayKey = isoDate(today);
    for (const item of matches.slice((page - 1) * pageSize, page * pageSize)) {
        const key = isoDate(new Date(item.createdAt));
        groups[key === todayKey ? 0 : key === yesterday ? 1 : 2].items.push(item);
    }
    const countsByType = { all: items.length, budget: 0, anomaly: 0, reminder: 0, low_balance: 0 };
    const thisWeek = { budget: 0, anomaly: 0, reminder: 0, low_balance: 0 };
    const weekStart = isoDate(daysFrom(today, -6));
    for (const item of items) {
        countsByType[item.type]++;
        if (isoDate(new Date(item.createdAt)) >= weekStart && (item.type !== 'budget' || item.severity !== 'info')) thisWeek[item.type]++;
    }
    return { data: groups.filter((group) => group.items.length), meta: {
        page, totalPages: Math.ceil(matches.length / pageSize), totalAll: items.length,
        unreadCount: items.filter((item) => !item.read).length, countsByType, thisWeek,
    } };
}

const budgetCategories = [
    { categoryId: 'cat_food', name: 'Ăn uống', monthlyLimit: 3_000_000 },
    { categoryId: 'cat_move', name: 'Di chuyển', monthlyLimit: 1_500_000 },
    { categoryId: 'cat_shop', name: 'Mua sắm', monthlyLimit: 1_600_000 },
    { categoryId: 'cat_ent', name: 'Giải trí', monthlyLimit: 1_000_000 },
];

function configuration(state: State): AlertConfig {
    const availableDebts = mockDebtList().debts.filter((item) => item.remaining > 0)
        .map(({ id, name, monthlyPayment, paymentDay }) => ({ id, name, monthlyPayment, paymentDay }));
    const defaults: AlertSettings = {
        budget: { enabled: true, thresholdPercent: 90, categories: budgetCategories },
        anomaly: { enabled: true, amountThreshold: 5_000_000, newMerchant: true, unusualTime: false },
        reminder: { enabled: true, daysBefore: 3, debtIds: availableDebts.map(({ id }) => id) },
        lowBalance: { enabled: true, threshold: 500_000, accountIds: [] },
        channels: { inApp: true, email: false },
    };
    const settings = state.settings ?? defaults;
    return { availableDebts, isDefault: state.isDefault ?? !state.settings, settings: {
        ...settings, reminder: { ...settings.reminder, debtIds: settings.reminder.debtIds.filter((id) => availableDebts.some((item) => item.id === id)) },
    } };
}

export function mockAlertChannels(channels?: AlertSettings['channels']) {
    const { state, save } = storage();
    const config = configuration(state);
    if (channels) {
        state.settings = { ...config.settings, channels };
        state.isDefault = false;
        save();
    }
    return channels ?? config.settings.channels;
}

export function mockForecast(month?: string | null): Forecast | null {
    if (!mockBalances().accounts.length) return null;
    const now = isoDate(new Date());
    const nextMonth = monthDate(now, 1, 1).slice(0, 7);
    const target = month ?? nextMonth;
    const actual = [9_000_000, 7_390_000, 8_500_000].map((amount, i) => ({ month: monthDate(now, i - 2, 1).slice(0, 7), amount }))
        .filter((point) => point.month < target);
    if (actual.length < 2) return null;
    const byCategory = [
        ...budgetCategories.map(({ categoryId, name }) => ({ id: categoryId, name })), { id: 'cat_other', name: 'Khác' },
    ].map((category, i) => {
        const average3m = [3_000_000, 1_900_000, 1_500_000, 900_000, 1_000_000][i];
        const forecast = [3_400_000, 1_800_000, 1_600_000, 800_000, 1_160_000][i];
        const changePercent = (forecast / average3m - 1) * 100;
        return { category, average3m, forecast, changePercent, trend: changePercent > 0 ? 'up' : 'down', flag: changePercent >= 10 ? 'high' : null };
    });
    const expectedSpending = byCategory.reduce((sum, item) => sum + item.forecast, 0);
    const expectedIncome = 15_000_000;
    const last = actual.at(-1)!;
    return {
        month: target, summary: { expectedSpending, changePercentVsCurrent: (expectedSpending / last.amount - 1) * 100,
            expectedIncome, potentialSavings: expectedIncome - expectedSpending },
        chart: { actual, forecast: [last, { month: target, amount: expectedSpending }] }, byCategory,
        aiInsight: { text: `Chi tiêu Ăn uống có xu hướng tăng lên ${money(byCategory[0].forecast)}. Cân nhắc đặt ngân sách chặt hơn cho tháng ${Number(target.slice(5))}.`,
            suggestedAction: { label: 'Đặt ngân sách Ăn uống', route: '/alert-settings?focus=budget&category=cat_food' } },
        disclaimer: 'Dự báo là ước tính từ dữ liệu quá khứ, không phải cam kết về số tiền thực tế.',
    };
}

export function mockAlertRequest(path: string, method: string, payload?: unknown) {
    const { pathname, searchParams } = new URL(path, 'https://finwise.mock');
    if (pathname === '/forecast/spending' && method === 'GET') {
        const month = searchParams.get('month');
        if (month && !/^\d{4}-(0[1-9]|1[0-2])$/.test(month)) return fail(422, 'VALIDATION_ERROR', 'Tháng dự báo không hợp lệ.');
        const forecast = mockForecast(month);
        return forecast ? ok(forecast) : fail(422, 'INSUFFICIENT_DATA', 'Cần thêm dữ liệu để dự báo');
    }
    if (pathname === '/notifications' || pathname.startsWith('/notifications/')) {
        const items = mockNotifications();
        const unread = items.filter((item) => !item.read);
        if (pathname === '/notifications' && method === 'GET') return { status: 200, body: notificationsResponse(items, searchParams) };
        if (pathname === '/notifications/unread-count' && method === 'GET') return ok({ unreadCount: unread.length });
        if (method !== 'POST') return;
        const { state, save } = storage();
        const now = new Date().toISOString();
        if (pathname === '/notifications/read-all') {
            const type = (payload as { type?: string } | undefined)?.type;
            if (type && !alertTypes.some(([key]) => key === type)) return fail(422, 'VALIDATION_ERROR', 'Loại thông báo không hợp lệ.');
            const updated = unread.filter((item) => !type || item.type === type);
            updated.forEach((item) => { state.readAt[item.id] = now; });
            save();
            return ok({ updated: updated.length, unreadCount: unread.length - updated.length });
        }
        const match = pathname.match(/^\/notifications\/([^/]+)\/read$/);
        if (match) {
            const item = items.find((row) => row.id === decodeURIComponent(match[1]));
            if (!item) return fail(404, 'NOT_FOUND', 'Không tìm thấy thông báo.');
            state.readAt[item.id] ??= item.read ? item.createdAt : now;
            save();
            return ok({ id: item.id, read: true, readAt: state.readAt[item.id], unreadCount: unread.length - Number(!item.read) });
        }
    }
    if (pathname !== '/alert-settings' && pathname !== '/alert-settings/reset') return;
    const { state, save } = storage();
    if (pathname === '/alert-settings' && method === 'GET') return ok(configuration(state));
    if (pathname === '/alert-settings/reset' && method === 'POST') {
        state.settings = undefined;
        state.isDefault = true;
        save();
        return ok(configuration(state));
    }
    if (pathname === '/alert-settings' && method === 'PUT') {
        const settings = payload as AlertSettings;
        if (!settings?.budget || !settings.anomaly || !settings.reminder || !settings.lowBalance || !settings.channels
            || !Array.isArray(settings.budget.categories) || !Array.isArray(settings.reminder.debtIds) || !Array.isArray(settings.lowBalance.accountIds)) {
            return fail(422, 'VALIDATION_ERROR', 'Thiếu cài đặt cảnh báo.');
        }
        if (!budgetThresholds.includes(settings.budget.thresholdPercent) || !validDaysBefore(settings.reminder.daysBefore)
            || !settings.budget.categories.every((item) => validAlertAmount(item.monthlyLimit))
            || !validAlertAmount(settings.anomaly.amountThreshold) || !validAlertAmount(settings.lowBalance.threshold)) {
            return fail(422, 'OUT_OF_RANGE', 'Kiểm tra lại số ngày nhắc, số tiền và ngưỡng cảnh báo.');
        }
        const debtIds = new Set(configuration(state).availableDebts.map((item) => item.id));
        if (!settings.reminder.debtIds.every((id) => debtIds.has(id))) {
            return fail(422, 'VALIDATION_ERROR', 'Có khoản nợ không còn khả dụng. Hãy tải lại cài đặt.');
        }
        state.settings = settings;
        state.isDefault = false;
        state.evaluateRules = true;
        save();
        return ok({ settings, savedAt: new Date().toISOString() });
    }
}
