export const debtTypes = {
    personal_loan: 'Vay ngân hàng', credit_card: 'Thẻ tín dụng', car_loan: 'Vay mua xe',
    student_loan: 'Vay học tập', mortgage: 'Vay mua nhà', other: 'Khác',
};
export type DebtType = keyof typeof debtTypes;
export type DebtInput = {
    name: string; type: DebtType; lender: string; principal: number; paidAmount: number; interestRate: number;
    startDate?: string | null; termMonths?: number | null; monthlyPayment?: number | null; paymentDay?: number | null; note?: string | null;
};
export type Debt = DebtInput & {
    id: string; source: 'manual' | 'plaid'; remaining: number; paidPercent: number; remainingTerms?: number | null;
    nextDueDate?: string | null; expectedPayoffDate?: string | null; status?: string; daysUntilDue?: number;
};
export type Payment = { id: string; date: string; amount: number; principalPart: number; interestPart: number; balanceAfter: number; note?: string | null };
export type DebtDetail = {
    debt: Debt;
    progress: { remaining: number; paidPercent: number; remainingTerms?: number | null; expectedPayoffDate?: string | null };
    balanceChart: { month: string; planned: number; actual: number | null }[];
    payments: Payment[];
};
export type DebtList = {
    summary: { remaining: number; paidAmount: number; totalPrincipal: number; paidPercent: number; averageInterestRate: number; monthlyMinimum: number };
    debts: Debt[];
    upcoming: { debtId: string; name: string; amount: number; dueDate: string }[];
};
export type Schedule = { no: number; date: string; payment: number; principal: number; interest: number; balance: number };
export type CalcInput = { currentBalance: number; interestRate: number; monthlyPayment: number; includeSchedule: boolean };
export type Calculation = {
    result: { months: number; totalInterest: number; totalPayment: number; payoffDate: string | null };
    comparison: { label: string; extraMonthly: number; monthlyPayment: number; months: number; totalInterest: number; recommended: boolean }[];
    breakdownChart: { month: number; principal: number; interest: number; balance: number }[];
    schedule?: Schedule[];
};
export type StrategyKey = 'snowball' | 'avalanche';
export type Strategy = {
    key: StrategyKey; label: string; description: string; months: number | null; totalInterest: number | null; interestSaved: number | null;
    firstPaidOff: string; order: string[]; recommended: boolean;
};
export type StrategyComparison = {
    summary: { totalRemaining: number; monthlyMinimum: number; extraMonthly: number };
    baseline: { months: number; totalInterest: number } | null;
    strategies: Strategy[];
    aiAdvice?: { text: string; sources?: { id: string; title: string }[] } | null;
};
export type ActiveStrategy = {
    strategy: StrategyKey; extraMonthly: number; appliedAt: string;
    roadmap: { debtId: string; name: string; payoffMonth: string; extraAllocated: number }[];
};
export type FinanceHealth = {
    netWorth: { assets: number; liabilities: number; value: number; changeAmount?: number | null; changePercent?: number | null };
    dti: { monthlyDebtPayment: number; monthlyIncome: number; ratio: number; level: 'good' | 'fair' | 'risky'; message: string } | null;
};

export const debtPath = (id: string) => `/debts/${encodeURIComponent(id)}`;
export const vn = (value: number) => value.toLocaleString('vi-VN', { maximumFractionDigits: 1 });
export const debtType = (value: DebtType) => debtTypes[value] ?? 'Khác';
export const daysLeft = (date: string, today = new Date()) => Math.round((Date.parse(date) - Date.parse(isoDate(today))) / 86_400_000);
export const monthlyInterest = (balance: number, rate: number) => Math.round(balance * rate / 1200);

export function debtSubmissionKey(previous: { body: string; key: string } | null, payload: unknown) {
    const body = JSON.stringify(payload);
    return previous?.body === body ? previous : { body, key: crypto.randomUUID() };
}

export function isoDate(date: Date) {
    return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;
}
export function monthDate(start: string, offset: number, day?: number) {
    const date = new Date(`${start}T12:00:00`);
    const first = new Date(date.getFullYear(), date.getMonth() + offset, 1);
    const last = new Date(first.getFullYear(), first.getMonth() + 1, 0).getDate();
    first.setDate(Math.min(day ?? date.getDate(), last));
    return isoDate(first);
}

export function payoff(balance: number, rate: number, payment: number, firstDate: string, day?: number) {
    if (balance && payment <= monthlyInterest(balance, rate)) throw new Error('Số tiền trả phải cao hơn tiền lãi của tháng đầu.');
    const schedule: Schedule[] = [];
    let totalInterest = 0;
    for (let no = 1; balance > 0 && no <= 1200; no++) {
        const interest = monthlyInterest(balance, rate);
        const principal = Math.min(balance, payment - interest);
        balance -= principal;
        totalInterest += interest;
        schedule.push({ no, date: monthDate(firstDate, no - 1, day), payment: principal + interest, principal, interest, balance });
    }
    if (balance > 0) throw new Error('Thời gian trả vượt giới hạn tính toán. Hãy tăng số tiền trả mỗi tháng.');
    return { schedule, totalInterest, months: schedule.length, payoffDate: schedule.at(-1)?.date ?? null };
}

export function strategySimulation(debts: Debt[], extra: number, key?: StrategyKey) {
    const first = debts.filter((item) => item.remaining > 0);
    const rows = first.map((item) => ({ ...item, balance: item.remaining }));
    const minimum = rows.reduce((sum, item) => sum + (item.monthlyPayment ?? 0), 0);
    const order = [...rows].sort((a, b) => key === 'avalanche' ? b.interestRate - a.interestRate || a.balance - b.balance : a.balance - b.balance);
    const completions: { debtId: string; name: string; month: number }[] = [];
    let totalInterest = 0;
    let months = 0;
    while (rows.some((item) => item.balance > 0) && months < 1200) {
        months++;
        let pool = minimum + extra;
        const outstanding = rows.filter((item) => item.balance > 0);
        for (const item of outstanding) {
            const interest = monthlyInterest(item.balance, item.interestRate);
            item.balance += interest;
            totalInterest += interest;
            const payment = Math.min(item.monthlyPayment ?? 0, item.balance);
            item.balance -= payment;
            pool -= payment;
        }
        if (key) for (const item of order) {
            const payment = Math.min(item.balance, pool);
            item.balance -= payment;
            pool -= payment;
        }
        for (const item of outstanding) if (item.balance === 0) completions.push({ debtId: item.id, name: item.name, month: months });
    }
    const settled = rows.every((item) => item.balance === 0);
    return { settled, months, totalInterest, order: order.map((item) => item.id), completions };
}
