import { mockBalances, mockBankGet, mockBankProfile } from './bankMock';
import { daysLeft, debtTypes, isoDate, monthDate, monthlyInterest, payoff, strategySimulation, vn } from './debts';
import type { ActiveStrategy, CalcInput, Debt, DebtDetail, DebtInput, DebtList, FinanceHealth, Payment, StrategyKey } from './debts';

type State = { debts: (DebtInput & { id: string; source: Debt['source']; payments: Payment[] })[]; strategy: { strategy: StrategyKey; extraMonthly: number; appliedAt: string } | null };
const cache = new Map<string, State>();
const today = () => isoDate(new Date());
const due = (day: number, from = today()) => {
    const candidate = monthDate(from, 0, day);
    return candidate >= from ? candidate : monthDate(from, 1, day);
};
function seed(): State {
    return { strategy: null, debts: [
        { id: 'debt_laptop', name: 'Vay mua laptop', type: 'personal_loan', lender: 'Techcombank', source: 'manual', principal: 30_000_000, paidAmount: 18_000_000,
            interestRate: 12, startDate: monthDate(today(), -12, 15), termMonths: 24, monthlyPayment: 1_500_000, paymentDay: 15,
            payments: [12_000_000, 13_366_000, 14_719_000].map((balanceAfter, i) => ({
                id: `pay_laptop_${i}`, date: monthDate(today(), -1 - i, 15), amount: 1_500_000, principalPart: [1_366_000, 1_353_000, 1_339_000][i],
                interestPart: [134_000, 147_000, 161_000][i], balanceAfter,
            })) },
        { id: 'debt_vcb_card', name: 'Thẻ tín dụng VCB', type: 'credit_card', lender: 'Vietcombank', source: 'plaid', principal: 5_000_000, paidAmount: 0,
            interestRate: 18, monthlyPayment: 500_000, paymentDay: 25, payments: [] },
        { id: 'debt_car', name: 'Vay mua xe', type: 'car_loan', lender: 'VPBank', source: 'manual', principal: 115_000_000, paidAmount: 79_500_000,
            interestRate: 14, startDate: monthDate(today(), -35, 20), termMonths: 60, monthlyPayment: 2_300_000, paymentDay: 20, payments: [] },
    ] };
}
function storage() {
    const profile = mockBankProfile();
    const key = `finwise.debts.v1${profile}`;
    let state = cache.get(key);
    if (!state) {
        try { state = JSON.parse(localStorage.getItem(key) ?? 'null') ?? undefined; } catch { /* Dùng bộ nhớ. */ }
        state ??= profile ? { debts: [], strategy: null } : seed();
        cache.set(key, state);
    }
    const data = state;
    return { data, save: () => { try { localStorage.setItem(key, JSON.stringify(data)); } catch { /* Dùng bộ nhớ. */ } } };
}
const ok = (data: unknown, status = 200) => ({ status, body: { data } });
const fail = (status: number, message: string) => ({ status, body: { error: { message } } });
const sum = (values: number[]) => values.reduce((total, value) => total + value, 0);
const validMoney = (value: number) => Number.isSafeInteger(value) && value >= 0;
const validRate = (rate: number) => Number.isFinite(rate) && rate >= 0 && rate <= 100;

function derive({ payments, ...input }: State['debts'][number]): Debt {
    const remaining = input.principal - input.paidAmount;
    const paidPercent = input.principal ? input.paidAmount / input.principal * 100 : 0;
    const lastPaid = payments[0]?.date;
    const paymentDay = input.paymentDay ?? Number(input.startDate?.slice(-2) ?? 0);
    const earliest = lastPaid && lastPaid.slice(0, 7) >= today().slice(0, 7) ? monthDate(lastPaid, 1, 1) : today();
    const nextDueDate = remaining > 0 && paymentDay && input.monthlyPayment ? due(paymentDay, earliest) : null;
    const monthPayment = input.monthlyPayment ?? 0;
    let remainingTerms: number | null = remaining ? null : 0;
    let expectedPayoffDate: string | null = null;
    if (remaining && monthPayment > monthlyInterest(remaining, input.interestRate)) {
        try {
            const plan = payoff(remaining, input.interestRate, monthPayment, nextDueDate ?? monthDate(today(), 1), paymentDay || undefined);
            remainingTerms = plan.months;
            expectedPayoffDate = plan.payoffDate;
        } catch { /* Khoản nợ chưa có lịch trả khả thi. */ }
    }
    return { ...input, remaining, paidPercent, nextDueDate, remainingTerms, expectedPayoffDate,
        status: remaining ? 'active' : 'paid_off', daysUntilDue: nextDueDate ? daysLeft(nextDueDate) : undefined };
}

export function mockDebtList(): DebtList {
    const { data } = storage();
    const debts = data.debts.map(derive);
    const remaining = sum(debts.map((item) => item.remaining));
    const paidAmount = sum(debts.map((item) => item.paidAmount));
    const totalPrincipal = remaining + paidAmount;
    const upcoming = debts.filter((item) => item.nextDueDate && (item.daysUntilDue ?? 31) <= 30)
        .sort((a, b) => a.nextDueDate!.localeCompare(b.nextDueDate!))
        .map((item) => ({ debtId: item.id, name: item.name, amount: item.monthlyPayment ?? 0, dueDate: item.nextDueDate! }));
    return { debts, upcoming, summary: { remaining, paidAmount, totalPrincipal, paidPercent: totalPrincipal ? paidAmount / totalPrincipal * 100 : 0,
        averageInterestRate: remaining ? sum(debts.map((item) => item.remaining * item.interestRate)) / remaining : 0,
        monthlyMinimum: sum(debts.filter((item) => item.remaining > 0).map((item) => item.monthlyPayment ?? 0)) } };
}

function detail(row: State['debts'][number]): DebtDetail {
    const debt = derive(row);
    const start = row.startDate ?? row.payments.at(-1)?.date ?? today();
    const observed = new Map(row.payments.map((payment) => [payment.date.slice(0, 7), payment.balanceAfter]));
    observed.set(today().slice(0, 7), debt.remaining);
    const historyMonths = Math.max(0, Math.min(1200, (Number(today().slice(0, 4)) - Number(start.slice(0, 4))) * 12 + Number(today().slice(5, 7)) - Number(start.slice(5, 7))));
    const elapsed = Math.max(historyMonths + (debt.remainingTerms ?? 6), row.termMonths ?? 0);
    const balanceChart = Array.from({ length: elapsed + 1 }, (_, i) => {
        const month = monthDate(start, i).slice(0, 7);
        const term = row.termMonths ?? elapsed;
        const planned = term ? Math.max(0, row.principal * (1 - i / term)) : 0;
        const actual = observed.get(month) ?? (i === 0 ? row.principal : null);
        return { month, planned: Math.round(planned), actual };
    });
    return { debt, progress: { remaining: debt.remaining, paidPercent: debt.paidPercent, remainingTerms: debt.remainingTerms,
        expectedPayoffDate: debt.expectedPayoffDate }, balanceChart, payments: row.payments.slice(0, 24) };
}

function calc(debt: Debt, input: Partial<CalcInput>) {
    const balance = input.currentBalance ?? debt.remaining;
    const rate = input.interestRate ?? debt.interestRate;
    const payment = input.monthlyPayment ?? debt.monthlyPayment ?? 0;
    if (!validMoney(balance) || !validMoney(payment) || !validRate(rate)) throw new Error('Kiểm tra lại dư nợ, lãi suất và số tiền trả hàng tháng.');
    const date = debt.nextDueDate ?? monthDate(today(), 1);
    const plan = payoff(balance, rate, payment, date, debt.paymentDay ?? undefined);
    const extras = [0, 500_000, 1_000_000];
    const plans = extras.map((extraMonthly) => payoff(balance, rate, payment + extraMonthly, date, debt.paymentDay ?? undefined));
    const best = plans.reduce((winner, row, i) => row.totalInterest < plans[winner].totalInterest || (row.totalInterest === plans[winner].totalInterest && row.months < plans[winner].months) ? i : winner, 0);
    return {
        result: { months: plan.months, totalInterest: plan.totalInterest, totalPayment: balance + plan.totalInterest, payoffDate: plan.payoffDate },
        comparison: extras.map((extraMonthly, i) => ({ label: extraMonthly ? `Trả thêm ${vn(extraMonthly)} đ` : 'Hiện tại',
            extraMonthly, monthlyPayment: payment + extraMonthly, months: plans[i].months, totalInterest: plans[i].totalInterest, recommended: i === best && i > 0 })),
        breakdownChart: plan.schedule.map(({ no, principal, interest, balance }) => ({ month: no, principal, interest, balance })),
        schedule: input.includeSchedule ? plan.schedule : undefined,
    };
}

function activeStrategy(state: State): ActiveStrategy | null {
    if (!state.strategy) return null;
    const { strategy, extraMonthly, appliedAt } = state.strategy;
    const list = state.debts.map(derive).filter((item) => item.remaining > 0);
    if (!list.length) return null;
    const plan = strategySimulation(list, extraMonthly, strategy);
    if (!plan.settled) return null;
    return { strategy, extraMonthly, appliedAt, roadmap: plan.completions.map(({ debtId, name, month }, i) => ({
        debtId, name, payoffMonth: monthDate(today(), month).slice(0, 7), extraAllocated: i === 0 ? extraMonthly : 0,
    })) };
}

export function mockFinanceHealth(list = mockDebtList()): FinanceHealth {
    const assets = mockBalances().total;
    const incomeResult = mockBankGet('/analytics/income?period=month');
    const trend = (incomeResult?.body as { data?: { trend: { amount: number }[] } } | undefined)?.data?.trend.slice(-3) ?? [];
    const income = trend.length ? Math.round(sum(trend.map((point) => point.amount)) / trend.length) : 0;
    const ratio = income > 0 ? Math.round(list.summary.monthlyMinimum / income * 1000) / 10 : null;
    return {
        netWorth: { assets, liabilities: list.summary.remaining, value: assets - list.summary.remaining },
        dti: ratio == null ? null : { ratio, monthlyDebtPayment: list.summary.monthlyMinimum, monthlyIncome: income,
            level: ratio < 36 ? 'good' : ratio <= 43 ? 'fair' : 'risky', message: 'Tỷ lệ nợ trên thu nhập bình quân ba tháng.' },
    };
}

export function mockDebtRequest(path: string, method: string, payload?: unknown) {
    const url = new URL(path, 'https://finwise.mock');
    const { pathname } = url;
    if (!/^\/debts(?:\/|$)|^\/finance\/health$/.test(pathname)) return;
    const { data: state, save } = storage();
    const list = mockDebtList();
    if (pathname === '/finance/health' && method === 'GET') return ok(mockFinanceHealth(list));
    if (pathname === '/debts' && method === 'GET') return ok(list);
    if (pathname === '/debts/sync-liabilities' && method === 'POST') return ok({ created: 0, updated: 0, skipped: 0, debts: [] });
    try {
        if (pathname === '/debts/strategies/compare' && method === 'POST') {
            const extra = (payload as { extraMonthly?: number })?.extraMonthly ?? 1_000_000;
            if (!validMoney(extra)) return fail(422, 'Số tiền trả thêm phải là số nguyên không âm.');
            if (list.debts.filter((item) => item.remaining > 0).length < 2) return fail(422, 'Cần ít nhất hai khoản nợ còn dư để so sánh chiến lược.');
            const current = strategySimulation(list.debts, 0);
            const baseline = current.settled ? { months: current.months, totalInterest: current.totalInterest } : null;
            const snowball = strategySimulation(list.debts, extra, 'snowball');
            const avalanche = strategySimulation(list.debts, extra, 'avalanche');
            const avalancheBetter = avalanche.totalInterest < snowball.totalInterest
                || (avalanche.totalInterest === snowball.totalInterest && avalanche.months <= snowball.months);
            const recommended = avalanche.settled && (!snowball.settled || avalancheBetter) ? 'avalanche' : snowball.settled ? 'snowball' : null;
            const strategies = (['snowball', 'avalanche'] as const).map((key) => {
                const plan = key === 'snowball' ? snowball : avalanche;
                return { key, label: key === 'snowball' ? 'Snowball' : 'Avalanche', description: key === 'snowball' ? 'Trả khoản nhỏ nhất trước' : 'Trả lãi suất cao nhất trước',
                    months: plan.settled ? plan.months : null, totalInterest: plan.settled ? plan.totalInterest : null,
                    interestSaved: baseline && plan.settled ? baseline.totalInterest - plan.totalInterest : null,
                    firstPaidOff: plan.completions[0]?.name ?? '', order: plan.order, recommended: recommended === key };
            });
            const best = strategies.find((row) => row.recommended);
            return ok({ summary: { totalRemaining: list.summary.remaining, monthlyMinimum: list.summary.monthlyMinimum, extraMonthly: extra },
                baseline, strategies, aiAdvice: best ? { text: `Theo ước tính từ các khoản nợ đã nhập, ${best.label} là phương án được đề xuất. Khoản tất toán đầu tiên là ${best.firstPaidOff}.` } : null });
        }
        if (pathname === '/debts/strategies/active') {
            if (method === 'GET') {
                try { return ok(activeStrategy(state)); } catch { return ok(null); }
            }
            if (method === 'PUT') {
                const { strategy, extraMonthly } = payload as { strategy: StrategyKey; extraMonthly: number };
                if (!['snowball', 'avalanche'].includes(strategy) || !validMoney(extraMonthly) || list.debts.filter((item) => item.remaining > 0).length < 2) return fail(422, 'Chưa đủ dữ liệu để áp dụng chiến lược.');
                const candidate = { strategy, extraMonthly, appliedAt: new Date().toISOString() };
                const result = activeStrategy({ ...state, strategy: candidate });
                if (!result) return fail(422, 'Mức trả này chưa cho lịch tất toán. Hãy tăng mức trả thêm hoặc cập nhật số tiền trả định kỳ.');
                state.strategy = candidate;
                save();
                return ok(result);
            }
        }
        const [, , rawId, action] = pathname.split('/');
        const id = rawId && decodeURIComponent(rawId);
        const index = state.debts.findIndex((item) => item.id === id);
        const row = state.debts[index];
        if ((pathname === '/debts' && method === 'POST') || (row && method === 'PATCH')) {
            const patch = payload as Partial<DebtInput>;
            if (row?.source === 'plaid' && Object.keys(patch).some((key) => key !== 'note' && key !== 'paymentDay')) return fail(422, 'Khoản nợ đồng bộ chỉ cho sửa ghi chú và ngày thanh toán.');
            const next = row ? { ...row, ...patch } : { ...patch as DebtInput, id: crypto.randomUUID(), source: 'manual' as const, payments: [] };
            if (!next.name?.trim() || !next.lender?.trim() || !(next.type in debtTypes) || !validMoney(next.principal) || !next.principal
                || !validMoney(next.paidAmount) || next.paidAmount > next.principal || !validRate(next.interestRate)
                || (next.monthlyPayment != null && !validMoney(next.monthlyPayment))) return fail(422, 'Thông tin khoản nợ không hợp lệ.');
            const debt = derive(next);
            if (row) state.debts[index] = next;
            else state.debts.push(next);
            save();
            return ok({ debt, preview: { monthlyInterestEstimate: monthlyInterest(debt.remaining, debt.interestRate), expectedPayoffDate: debt.expectedPayoffDate } }, row ? 200 : 201);
        }
        if (!row) return fail(404, 'Không tìm thấy khoản nợ.');
        if (action === 'calculate' && method === 'POST') return ok(calc(derive(row), payload as Partial<CalcInput> ?? {}));
        if (action === 'payments' && method === 'POST') {
            const { amount, date, note } = payload as { amount: number; date: string; note?: string };
            const debt = derive(row);
            const interestPart = monthlyInterest(debt.remaining, debt.interestRate);
            if (!validMoney(amount) || amount <= interestPart || amount > debt.remaining + interestPart) return fail(422, 'Số tiền thanh toán phải lớn hơn tiền lãi và không vượt quá dư nợ cộng lãi.');
            if (!/^\d{4}-\d{2}-\d{2}$/.test(date) || date > today() || (row.startDate && date < row.startDate) || (row.payments[0] && date < row.payments[0].date)) return fail(422, 'Ngày thanh toán phải từ lần thanh toán gần nhất đến hôm nay.');
            const principalPart = amount - interestPart;
            const payment = { id: crypto.randomUUID(), date, amount, interestPart, principalPart, balanceAfter: debt.remaining - principalPart, note };
            row.paidAmount += principalPart;
            row.payments.unshift(payment);
            if (state.debts.every((item) => item.principal === item.paidAmount)) state.strategy = null;
            save();
            return ok({ payment, debt: derive(row) }, 201);
        }
        if (method === 'DELETE' && !action) {
            state.debts.splice(index, 1);
            if (state.debts.every((item) => item.principal === item.paidAmount)) state.strategy = null;
            save();
            return { status: 204, body: null };
        }
        if (method === 'GET' && !action) return ok(detail(row));
        return fail(404, 'Không tìm thấy thao tác.');
    } catch (e) { return fail(422, (e as Error).message); }
}
