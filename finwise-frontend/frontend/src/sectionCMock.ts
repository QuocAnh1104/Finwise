import type { BankAccount } from './banking';
import type { Category, Entry, Period } from './sectionC';
import { dateWindow, isoDay } from './sectionC';

const categories: Category[] = [
    { id: 'cat_food', name: 'Ăn uống' }, { id: 'cat_move', name: 'Di chuyển' },
    { id: 'cat_shop', name: 'Mua sắm' }, { id: 'cat_ent', name: 'Giải trí' },
    { id: 'cat_other', name: 'Khác' }, { id: 'cat_home', name: 'Nhà ở' }, { id: 'cat_income', name: 'Thu nhập' },
];
const category = (id: string) => categories.find((item) => item.id === id)!;
const examples = [
    ['Grab Food', 'cat_food', -150_000, 0, 0], ['Grab Ride', 'cat_move', -45_000, 0, 0],
    ['Chuyển khoản tiền nhà', 'cat_home', -2_500_000, 1, 0], ['Highland Coffee', 'cat_food', -65_000, 1, 0],
    ['Lương', 'cat_income', 15_000_000, 1, 0], ['ABC Store', 'cat_shop', -5_000_000, 1, 0],
    ['Winmart', 'cat_shop', -312_000, 2, 2], ['Spotify Premium', 'cat_ent', -59_000, 2, 2],
    ['Bún chả Hương Liên', 'cat_food', -85_000, 3, 0], ['Netflix', 'cat_ent', -260_000, 4, 1],
    ['Trả góp laptop', 'cat_other', -1_500_000, 5, 1],
] as const;
type Edit = { categoryId?: string; note?: string };
type EditState = { entries: Record<string, Edit>; merchants: Record<string, string> };
const memory = new Map<string, EditState>();

function editsFor(profile: string) {
    const key = `finwise.transactions.v1${profile}`;
    const existing = memory.get(key);
    if (existing) return existing;
    let state: EditState = { entries: {}, merchants: {} };
    try { state = JSON.parse(localStorage.getItem(key) || 'null') ?? state; } catch { /* Demo vẫn chạy trong bộ nhớ. */ }
    memory.set(key, state);
    return state;
}

function mockEntries(accounts: BankAccount[], profile: string): Entry[] {
    const now = new Date();
    const primary = accounts.find((a) => a.id === 'acc_vcb') ?? accounts[0];
    if (!primary) return [];
    const state = editsFor(profile);
    function build(account: BankAccount, merchantName: string, categoryId: string, amount: number, date: Date, suffix: string): Entry {
        const id = `${account.id}-tx-${suffix}`;
        const edit = state.entries[id];
        const day = isoDay(date);
        return {
            id, accountId: account.id, accountLabel: `${account.institutionName}${account.mask ? ` ****${account.mask}` : ''}`,
            merchantName, description: merchantName, amount, date: day, datetime: `${day}T12:34:00+07:00`,
            status: 'posted', category: category(edit?.categoryId ?? state.merchants[merchantName] ?? categoryId),
            externalId: suffix === '0' ? 'FT26313-884201' : id, note: edit?.note ?? '',
            needsReview: merchantName === 'ABC Store',
        };
    }
    const dateAgo = (days: number) => new Date(now.getFullYear(), now.getMonth(), Math.max(1, now.getDate() - days));
    const items = examples.map(([name, cat, amount, days, account], index) => build(
        accounts.find((item) => item.id === ['acc_vcb', 'acc_tcb', 'acc_mb'][account]) ?? primary,
        name === 'Lương' ? `Lương T${now.getMonth() + 1}` : name, cat, amount, dateAgo(days), String(index),
    ));
    for (let month = 1; month <= 5; month++) {
        const date = new Date(now.getFullYear(), now.getMonth() - month, 8);
        const label = `T${date.getMonth() + 1}`;
        items.push(build(primary, `Lương ${label}`, 'cat_income', 15_000_000, date, `salary-${isoDay(date)}`));
        if (month === 2 || month === 5) {
            items.push(build(primary, month === 2 ? 'Thưởng quý 3' : 'Freelance thiết kế', 'cat_income',
                month === 2 ? 2_500_000 : 2_000_000, date, `bonus-${isoDay(date)}`));
        }
        categories.slice(0, 5).forEach((cat, index) => {
            const amount = [2_800_000, 2_100_000, 1_100_000, 900_000, 500_000][index];
            const multiplier = [1, 1, 1.22, 1.03, 1.11, .96][month];
            items.push(build(accounts[index % accounts.length], cat.name, cat.id,
                -Math.round(amount * multiplier), date, `expense-${month}-${index}`));
        });
    }
    return items.sort((a, b) => b.date.localeCompare(a.date));
}

function filtered(items: Entry[], query: URLSearchParams) {
    const ids = query.getAll('accountId');
    const categoryIds = query.getAll('categoryId');
    const q = (query.get('q') ?? '').trim().toLocaleLowerCase('vi');
    const from = query.get('dateFrom') || '';
    const to = query.get('dateTo') || '9999';
    const type = query.get('type');
    return items.filter((item) => item.date >= from && item.date <= to
        && (!ids.length || ids.includes(item.accountId))
        && (!categoryIds.length || categoryIds.includes(item.category?.id ?? ''))
        && (type !== 'income' || item.amount > 0) && (type !== 'expense' || item.amount < 0)
        && (!query.has('status') || query.get('status') === item.status)
        && Math.abs(item.amount) >= Number(query.get('amountMin') || 0)
        && Math.abs(item.amount) <= Number(query.get('amountMax') || Infinity)
        && (!q || (/^\d+$/.test(q) ? Math.abs(item.amount) === Number(q)
            : `${item.merchantName} ${item.description ?? ''}`.toLocaleLowerCase('vi').includes(q))));
}

const total = (items: Entry[]) => items.reduce((sum, item) => sum + item.amount, 0);
const expense = (items: Entry[]) => items.filter((item) => item.amount < 0);
const income = (items: Entry[]) => items.filter((item) => item.amount > 0);
const change = (now: number, previous: number) => previous ? (now / previous - 1) * 100 : null;
const ok = (data: unknown, meta?: unknown) => ({ status: 200, body: { data, meta } });
const error = (status: number, message: string) => ({ status, body: { error: { message } } });

function groupedExpenses(items: Entry[]) {
    const spending = expense(items);
    const sum = -total(spending);
    return categories.flatMap((category) => {
        const rows = spending.filter((item) => item.category?.id === category.id);
        const amount = -total(rows);
        return rows.length ? [{ category, amount, percent: amount / sum * 100, transactionCount: rows.length }] : [];
    });
}

export function mockSectionGet(url: URL, accounts: BankAccount[], profile: string) {
    const { pathname, searchParams: query } = url;
    if (pathname === '/categories') return ok(categories);
    if (!pathname.startsWith('/transactions') && !pathname.startsWith('/analytics/')) return;
    const items = mockEntries(accounts, profile);
    if (pathname === '/transactions') {
        const matches = filtered(items, query);
        const page = Math.max(1, Number(query.get('page')) || 1);
        const pageSize = Math.max(1, Number(query.get('pageSize')) || 10);
        const grouped = new Map<string, Entry[]>();
        for (const item of matches.slice((page - 1) * pageSize, page * pageSize)) {
            const group = grouped.get(item.date);
            if (group) group.push(item);
            else grouped.set(item.date, [item]);
        }
        return ok(Array.from(grouped, ([date, items]) => ({ date, items, dayTotal: total(matches.filter((entry) => entry.date === date)) })), {
            page, pageSize, total: matches.length, totalPages: Math.ceil(matches.length / pageSize),
            totals: { income: total(income(matches)), expense: total(expense(matches)) },
        });
    }
    if (pathname === '/transactions/summary-by-category') {
        const matches = filtered(items, query);
        return ok({ total: total(expense(matches)), categories: groupedExpenses(matches) });
    }
    if (pathname === '/transactions/recurring') {
        const recurring = items.filter((item) => /Netflix|Spotify|tiền nhà|laptop|Coffee/.test(item.merchantName))
            .map((item) => {
                const weekly = item.merchantName.includes('Coffee');
                const next = new Date(`${item.date}T12:00:00`);
                if (weekly) next.setDate(next.getDate() + 7); else next.setMonth(next.getMonth() + 1);
                return { id: item.id, merchantName: item.merchantName, category: item.category, frequency: weekly ? 'weekly' : 'monthly',
                    averageAmount: Math.abs(item.amount), lastDate: item.date, nextExpectedDate: isoDay(next), autoDetected: true };
            });
        return ok(recurring);
    }
    if (pathname.startsWith('/transactions/')) {
        const item = items.find((row) => row.id === decodeURIComponent(pathname.split('/')[2]));
        return item ? ok(item) : error(404, 'Không tìm thấy giao dịch.');
    }

    const type = query.get('period') ?? 'month';
    const bounds = type === 'custom' ? { from: query.get('dateFrom') ?? '', to: query.get('dateTo') ?? '' } : dateWindow(type);
    const period: Period = { ...bounds, type, label: bounds.from.slice(0, 7) };
    const matches = filtered(items, new URLSearchParams([...query, ['dateFrom', bounds.from], ['dateTo', bounds.to]]));
    const scoped = filtered(items, new URLSearchParams(query.getAll('accountId').map((id) => ['accountId', id])));
    const start = new Date(`${bounds.from}T12:00:00`);
    const end = new Date(`${bounds.to}T12:00:00`);
    const duration = Math.round((end.getTime() - start.getTime()) / 86_400_000) + 1;
    const series = Array.from({ length: 6 }, (_, index) => {
        const offset = 5 - index;
        const months = type === 'year' ? 12 : type === 'quarter' ? 3 : type === 'month' ? 1 : 0;
        const from = months ? new Date(start.getFullYear(), start.getMonth() - months * offset, 1) : new Date(start);
        const to = months ? new Date(from.getFullYear(), from.getMonth() + months, 0) : new Date(end);
        if (!months) {
            from.setDate(from.getDate() - duration * offset);
            to.setDate(to.getDate() - duration * offset);
        }
        const rows = scoped.filter((row) => row.date >= isoDay(from) && row.date <= isoDay(to));
        const month = isoDay(from).slice(0, 7);
        return { month, from: isoDay(from), label: months ? `T${from.getMonth() + 1}` : `${from.getDate()}/${from.getMonth() + 1}`,
            income: total(income(rows)), expense: -total(expense(rows)), rows };
    });
    if (pathname === '/analytics/spending') {
        const previous = series[4];
        const value = -total(expense(matches));
        const byCategory = groupedExpenses(matches).map((item) => {
            const previousAmount = -total(expense(previous.rows).filter((row) => row.category?.id === item.category.id));
            return { ...item, previousAmount, changePercent: change(item.amount, previousAmount) };
        });
        return ok({ period, total: value, previousTotal: previous.expense, changePercent: change(value, previous.expense),
            byCategory, trend: series.map(({ label, from, expense }) => ({ label, from, amount: expense })) });
    }
    if (pathname === '/analytics/income') {
        const value = total(income(matches));
        const breakdown = (rows: Entry[]) => ['Lương', 'Freelance', 'Thưởng'].flatMap((source) => {
            const amount = total(rows.filter((item) => item.merchantName.startsWith(source)));
            return amount ? [{ source, amount, percent: amount / total(rows) * 100 }] : [];
        });
        return ok({ period, total: value, bySource: breakdown(income(series.flatMap((item) => item.rows))),
            trend: series.map(({ label, from, income: amount, rows }) => ({ label, from, amount, bySource: breakdown(income(rows)) })) });
    }
    const months = series.map(({ month, income, expense }) => ({ month, income, expense, net: income - expense }));
    return ok({ period, months, totalNet: months.reduce((sum, item) => sum + item.net, 0) });
}

export function updateMockEntry(path: string, payload: unknown, accounts: BankAccount[], profile: string) {
    const item = mockEntries(accounts, profile).find((entry) => path === `/transactions/${encodeURIComponent(entry.id)}`);
    if (!item) return error(404, 'Không tìm thấy giao dịch.');
    const patch = payload as Edit & { applyToMerchant?: boolean };
    if ((patch.note?.length ?? 0) > 500) return error(422, 'Ghi chú tối đa 500 ký tự.');
    if (patch.categoryId && !category(patch.categoryId)) return error(422, 'Danh mục không hợp lệ.');
    const state = editsFor(profile);
    let affected = 1;
    if (patch.applyToMerchant && patch.categoryId) {
        const matches = mockEntries(accounts, profile).filter((row) => row.merchantName === item.merchantName);
        state.merchants[item.merchantName] = patch.categoryId;
        for (const row of matches) state.entries[row.id] = { ...state.entries[row.id], categoryId: patch.categoryId };
        affected = matches.length;
    }
    state.entries[item.id] = { ...state.entries[item.id], ...patch };
    try { localStorage.setItem(`finwise.transactions.v1${profile}`, JSON.stringify(state)); } catch { /* Vẫn lưu trong bộ nhớ. */ }
    return ok({ transaction: mockEntries(accounts, profile).find((row) => row.id === item.id), affectedTransactions: affected });
}

export function mockCsv(path: string, accounts: BankAccount[], profile: string) {
    const items = filtered(mockEntries(accounts, profile), new URL(path, 'https://finwise.mock').searchParams);
    const quote = (value: string | number) => {
        const raw = typeof value === 'string' && /^[=+@\-\t\r]/.test(value) ? `'${value}` : String(value);
        return `"${raw.replaceAll('"', '""')}"`;
    };
    const rows = items.map((item) => [item.date, item.accountLabel, item.merchantName, item.description ?? '', item.amount,
        item.category?.name ?? '', item.status, item.note ?? ''].map(quote).join(','));
    return new Blob(['\uFEFFNgày,Tài khoản,Merchant,Mô tả,Số tiền,Danh mục,Trạng thái,Ghi chú\r\n', rows.join('\r\n')], { type: 'text/csv;charset=utf-8' });
}
