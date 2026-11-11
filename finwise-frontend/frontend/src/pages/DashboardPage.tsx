import { useEffect, useState } from 'react';
import type { CSSProperties, ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { apiGet } from '../api';
import { AppShell } from '../components/AppShell';
import type { ActiveStrategy, FinanceHealth } from '../debts';
import { BankIcon, IconBubble } from '../components/bankingUi';
import { transactionIcon } from '../banking';
import { C } from '../components/authStyles';
import { Donut } from '../components/Donut';
import { useAccount, useText } from '../accountState';
import { accountDisplayIdentity } from '../account';
import type { Translate } from '../accountState';

const MONO = "'JetBrains Mono', ui-monospace, monospace";
const CHART = ['var(--chart-blue)', 'var(--chart-teal)', '#d58a0c', '#db6a4b', '#7e8f3a'];
const WEEKDAYS = ['Chủ nhật', 'Thứ Hai', 'Thứ Ba', 'Thứ Tư', 'Thứ Năm', 'Thứ Sáu', 'Thứ Bảy'];

type Dash = {
    hasBankConnection: boolean;
    lastUpdatedAt?: string;
    balance?: {
        total: number;
        changePercent: number;
        accounts: { id: string; label: string; balance: number }[];
        trend30d: { balance: number }[];
    };
    spending?: { month: string; total: number; byCategory: { categoryId: string; name: string; amount: number; percent: number }[] };
    recentAlerts?: { id: string; type: string; title: string; message?: string; createdAt: string; read: boolean }[];
    incomeExpense6m?: { month: string; income: number; expense: number }[];
    debt?: { remaining: number; paidPercent: number; paidAmount?: number; nextPayment: { name: string; amount: number; dueDate: string } | null } | null;
    forecast?: { month: string; expectedSpending: number } | null;
    recentTransactions?: { id: string; merchantName: string; amount: number; date: string; category: { name: string } | null }[];
    aiInsight?: { text: string; chatPrompt: string } | null;
};

const card: CSSProperties = {
    background: 'var(--bg-surface)',
    border: `1px solid ${C.borderDefault}`,
    borderRadius: 12,
    padding: 20,
    display: 'flex',
    flexDirection: 'column',
    gap: 16,
    boxSizing: 'border-box',
    minWidth: 0,
};

const muted: CSSProperties = { fontSize: 12, color: 'var(--text-muted)' };
const vnd = (n: number) => `${n.toLocaleString('vi-VN')} đ`;

function ymdToDmy(s: string) {
    const [y, m, d] = s.split('-');
    return `${d}/${m}/${y}`;
}

function dayKey(d: Date) {
    return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

function dayLabel(iso: string) {
    const today = new Date();
    const yesterday = new Date(today);
    yesterday.setDate(today.getDate() - 1);
    if (iso === dayKey(today)) return 'Hôm nay';
    if (iso === dayKey(yesterday)) return 'Hôm qua';
    return ymdToDmy(iso).slice(0, 5);
}

function updatedAgo(iso: string, tr: Translate) {
    const m = Math.max(0, Math.round((Date.now() - new Date(iso).getTime()) / 60000));
    return m < 60 ? tr('{0} phút trước', '{0} minutes ago', m) : tr('{0} giờ trước', '{0} hours ago', Math.round(m / 60));
}

function greeting(h: number) {
    return h < 12 ? 'Chào buổi sáng' : h < 18 ? 'Chào buổi chiều' : 'Chào buổi tối';
}

export default function DashboardPage() {
    const tr = useText();
    const { user } = useAccount();
    const [data, setData] = useState<Dash | null>(null);
    const [error, setError] = useState<string | null>(null);
    const [attempt, setAttempt] = useState(0);
    const [strategy, setStrategy] = useState<ActiveStrategy | null>(null);
    const [health, setHealth] = useState<FinanceHealth | null>(null);

    useEffect(() => {
        let active = true;
        apiGet('/dashboard')
            .then(({ status, body }) => {
                if (!active) return;
                if (status === 200) setData(body.data);
                else setError(body?.error?.message ?? 'Không tải được dữ liệu.');
            })
            .catch(() => { if (active) setError('Không kết nối được máy chủ.'); });
        apiGet('/debts/strategies/active').then(({ status, body }) => {
            if (active && status === 200) setStrategy(body?.data ?? null);
        }).catch(() => {});
        apiGet('/finance/health').then(({ status, body }) => {
            if (active && status === 200) setHealth(body?.data ?? null);
        }).catch(() => {});
        return () => { active = false; };
    }, [attempt]);

    const now = new Date();
    const dateLine = `${tr(WEEKDAYS[now.getDay()])}, ${String(now.getDate()).padStart(2, '0')}/${String(now.getMonth() + 1).padStart(2, '0')}/${now.getFullYear()}`;

    return (
        <AppShell banking>
            <div className="bank-page">
                <div>
                    <h1 style={{ fontSize: 28, fontWeight: 700, lineHeight: '36px', margin: 0, color: C.text }}>
                        {tr(greeting(now.getHours()))}, {accountDisplayIdentity(user).name || 'Minh Anh'}
                    </h1>
                    <p style={{ fontSize: 14, lineHeight: '22px', color: C.textSecondary, margin: '4px 0 0' }}>
                        {dateLine}
                        {data?.lastUpdatedAt ? tr(" · Dữ liệu cập nhật {0}", undefined, updatedAgo(data.lastUpdatedAt, tr)) : ''}
                    </p>
                </div>

                {error && <div className="bank-inline" role="alert">
                    <p className="bank-error">{tr(error)}</p>
                    <button className="bank-button" onClick={() => { setError(null); setAttempt((n) => n + 1); }}>{tr("Tải lại")}</button>
                </div>}
                {!data && !error && <p style={{ color: C.textSecondary, margin: 0 }}>{tr("Đang tải...")}</p>}
                {data && !data.hasBankConnection && <EmptyBank />}
                {data && data.hasBankConnection && <Content d={data} />}
                {data && health && (data.hasBankConnection || health.netWorth.liabilities > 0) && <FinancialHealth health={health} />}
                {strategy && <section className="bank-card bank-stack">
                    <h2>{tr("Chiến lược trả nợ đang áp dụng")}</h2>
                    <p className="bank-copy">{strategy.strategy === 'avalanche' ? 'Avalanche' : 'Snowball'}{tr(" · trả thêm ")}{vnd(strategy.extraMonthly)}{tr("/tháng")}</p>
                    <ul style={{ margin: 0, paddingLeft: 20, fontSize: 14, lineHeight: '24px' }}>
                        {strategy.roadmap.map((item) => <li key={item.debtId}>{item.name} · {item.payoffMonth}</li>)}
                    </ul>
                    <Link className="bank-text-link" style={{ justifySelf: 'start' }} to="/debts/strategies">{tr("Xem chiến lược")}</Link>
                </section>}
            </div>
        </AppShell>
    );
}

function FinancialHealth({ health }: { health: FinanceHealth }) {
    const tr = useText();
    const { netWorth, dti } = health;
    const percent = new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 1 });
    return <div className="dashboard-row dashboard-row--split" aria-label={tr("Sức khỏe tài chính")}>
        <section className="bank-card bank-stack">
            <h2>{tr("Tài sản ròng")}</h2>
            <strong style={{ fontFamily: MONO, fontSize: 24 }}>{vnd(netWorth.value)}</strong>
            <p className="bank-copy">{tr("Tài sản ")}{vnd(netWorth.assets)}{tr(" · Dư nợ ")}{vnd(netWorth.liabilities)}</p>
        </section>
        <section className="bank-card bank-stack">
            <h2>{tr("Tỷ lệ nợ trên thu nhập")}</h2>
            {dti ? <>
                <strong style={{ fontFamily: MONO, fontSize: 24 }}>{percent.format(dti.ratio)}%</strong>
                <p className="bank-copy">{tr(dti.message)}</p>
                <p className="bank-muted">{tr("Trả nợ ")}{vnd(dti.monthlyDebtPayment)}{tr("/tháng · Thu nhập bình quân ")}{vnd(dti.monthlyIncome)}{tr("/tháng")}</p>
            </> : <p className="bank-copy">{tr("Chưa đủ dữ liệu thu nhập để tính tỷ lệ.")}</p>}
        </section>
    </div>;
}

function EmptyBank() {
    const tr = useText();
    const steps = [
        ['Kết nối ngân hàng', 'Đồng bộ giao dịch và số dư'],
        ['Đặt ngân sách theo danh mục', 'Nhận cảnh báo khi sắp vượt mức'],
        ['Hỏi trợ lý AI', 'Phân tích chi tiêu bằng tiếng Việt'],
    ];
    return <div className="dashboard-onboarding">
        <section className="bank-card bank-stack dashboard-empty">
            <IconBubble name="emptyBank" tone="neutral" size={72} />
            <h2>{tr("Hãy kết nối tài khoản ngân hàng để bắt đầu")}</h2>
            <p className="bank-copy">{tr("Finwise sẽ tự động đồng bộ giao dịch, phân loại chi tiêu và giúp bạn đặt ngân sách. Dữ liệu được mã hóa, chúng tôi không lưu mật khẩu ngân hàng.")}</p>
            <Link className="bank-button bank-button--primary" to="/accounts/connect">{tr("Kết nối ngân hàng ngay")}</Link>
        </section>
        <section className="bank-card bank-stack">
            <div><h2>{tr("Bắt đầu với Finwise")}</h2><p className="bank-copy">{tr("3 bước để có bức tranh tài chính đầy đủ")}</p></div>
            <ol className="dashboard-steps">
                {steps.map(([title, description], index) => <li key={title}>
                    <span className={`bank-stepper-number ${index === 0 ? 'bank-stepper-number--active' : ''}`}>{index + 1}</span>
                    <div><strong>{tr(title)}</strong><p className="bank-muted">{tr(description)}</p></div>
                </li>)}
            </ol>
        </section>
    </div>;
}
function Content({ d }: { d: Dash }) {
    return (
        <>
            <div className="dashboard-row dashboard-row--summary">
                {d.balance && <BalanceCard b={d.balance} />}
                {d.spending && <SpendingCard s={d.spending} series={d.incomeExpense6m ?? []} />}
                {d.recentAlerts && <AlertsCard alerts={d.recentAlerts} />}
            </div>

            <div className="dashboard-row dashboard-row--split">
                {d.incomeExpense6m && <IncomeCard items={d.incomeExpense6m} />}
                <DebtCard debt={d.debt ?? null} />
            </div>

            <div className="dashboard-row dashboard-row--split">
                {d.recentTransactions && <TransactionsCard items={d.recentTransactions} />}
                <div className="bank-stack" style={{ gap: 24 }}>
                    {d.forecast && <ForecastCard month={d.forecast.month} expected={d.forecast.expectedSpending} current={d.spending?.total ?? 0} />}
                    {d.aiInsight && <AiCard text={d.aiInsight.text} prompt={d.aiInsight.chatPrompt} />}
                </div>
            </div>
        </>
    );
}

function CardTitle({ icon, title, right, flex }: { icon: string; title: string; right?: ReactNode; flex?: boolean }) {
    return (
        <div style={{ display: 'flex', alignItems: 'center', gap: 8, width: '100%', minWidth: 0 }}>
            <IconBubble name={icon} size={['analytics', 'receipt'].includes(icon) ? 32 : 28} />
            <span style={{ fontSize: ['analytics', 'receipt'].includes(icon) ? 18 : 15, fontWeight: 600, color: C.text, flex: flex ? 1 : undefined }}>{title}</span>
            {right}
        </div>
    );
}

function BalanceCard({ b }: { b: NonNullable<Dash['balance']> }) {
    const tr = useText();
    const W = 390;
    const H = 72;
    const pts = b.trend30d;
    const min = Math.min(...pts.map((p) => p.balance));
    const max = Math.max(...pts.map((p) => p.balance));
    const x = (i: number) => (pts.length < 2 ? 0 : (i * W) / (pts.length - 1));
    const y = (v: number) => (max === min ? H / 2 : 52 - ((v - min) / (max - min)) * 36);
    const line = pts.map((p, i) => `${i === 0 ? 'M' : 'L'}${x(i).toFixed(1)},${y(p.balance).toFixed(1)}`).join(' ');
    const area = `${line} L${W},${H} L0,${H} Z`;

    return (
        <div style={{ ...card, padding: 24 }}>
            <CardTitle
                icon="wallet"
                title={tr("Tổng số dư")}
                flex
                right={
                    <Link to="/accounts" aria-label={tr("Xem tài khoản")} style={{ display: 'flex' }}>
                        <BankIcon name="chevron" />
                    </Link>
                }
            />
            <div>
                <div style={{ fontFamily: MONO, fontSize: 36, fontWeight: 700, lineHeight: '44px', color: C.text }}>{vnd(b.total)}</div>
                <div style={{ display: 'flex', alignItems: 'center', gap: 6, marginTop: 8, color: b.changePercent >= 0 ? C.income : C.expense, fontSize: 13, fontWeight: 500 }}>
                    {b.changePercent >= 0 && <BankIcon name="trend" />}
                    {b.changePercent > 0 ? '+' : ''}{b.changePercent.toLocaleString('vi-VN')}{tr("% so với tháng trước")}</div>
            </div>
            <div style={{ height: 1, background: C.borderDefault }} />
            <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                {b.accounts.map((a) => (
                    <div key={a.id} style={{ display: 'flex', justifyContent: 'space-between', fontSize: 13 }}>
                        <Link className="bank-account-link" to={`/accounts/${encodeURIComponent(a.id)}`}>{tr(a.label)}</Link>
                        <span style={{ fontFamily: MONO, fontWeight: 500 }}>{vnd(a.balance)}</span>
                    </div>
                ))}
            </div>
            <div>
                <div style={muted}>{tr("Biến động 30 ngày")}</div>
                {pts.length > 0 && <svg width="100%" height={H} viewBox={`0 0 ${W} ${H}`} preserveAspectRatio="none" style={{ display: 'block', marginTop: 8 }}>
                    <path d={area} fill={C.brandSubtle} />
                    <path d={line} fill="none" stroke="var(--brand-text)" strokeWidth={2} vectorEffect="non-scaling-stroke" />
                </svg>}
            </div>
        </div>
    );
}

function SpendingCard({ s, series }: { s: NonNullable<Dash['spending']>; series: NonNullable<Dash['incomeExpense6m']> }) {
    const tr = useText();
    const data = s.byCategory.map((c, i) => ({ color: CHART[i % CHART.length], pct: c.percent }));
    const monthNo = Number(s.month.slice(5));
    const previousMonth = new Date(Number(s.month.slice(0, 4)), monthNo - 2, 1);
    const previous = series.find((item) => item.month === dayKey(previousMonth).slice(0, 7));
    const change = previous?.expense ? Math.round((s.total / Math.abs(previous.expense) - 1) * 100) : null;
    return (
        <div style={{ ...card, padding: 20 }}>
            <CardTitle icon="pie" title={tr("Chi tiêu tháng {0}", undefined, monthNo)} flex right={change == null ? null
                : <span className={`bank-badge ${change > 0 ? 'dashboard-spending-up' : 'bank-badge--ok'}`}>{change > 0 ? '+' : ''}{change}%</span>} />
            <div style={{ position: 'relative', width: 132, height: 132, margin: '4px auto' }}>
                <Donut size={132} data={data} />
                <div style={{ position: 'absolute', inset: 0, display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center' }}>
                    <span style={{ fontFamily: MONO, fontWeight: 500, fontSize: 14, color: C.text }}>{s.total.toLocaleString('vi-VN')}</span>
                    <span style={muted}>{tr("đã chi")}</span>
                </div>
            </div>
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                {s.byCategory.map((c, i) => (
                    <div key={c.categoryId} style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 13 }}>
                        <span style={{ width: 8, height: 8, borderRadius: 4, background: CHART[i % CHART.length] }} />
                        <span style={{ flex: 1, color: C.textSecondary }}>{c.name}</span>
                        <span style={{ fontWeight: 500 }}>{Math.round(c.percent).toLocaleString('vi-VN')}%</span>
                    </div>
                ))}
            </div>
        </div>
    );
}

function AlertsCard({ alerts }: { alerts: NonNullable<Dash['recentAlerts']> }) {
    const tr = useText();
    const unread = alerts.filter((a) => !a.read).length;
    return (
        <div className="dashboard-alerts" style={{ ...card, padding: 0, gap: 0 }}>
            <div style={{ padding: '20px 20px 12px', borderBottom: `1px solid ${C.borderDefault}` }}>
                <CardTitle
                    icon="cardBell"
                    title={tr("Cảnh báo gần đây")}
                    flex
                    right={
                        unread > 0 ? (
                            <span style={{ background: C.expenseSubtle, color: C.expense, fontSize: 12, fontWeight: 500, padding: '2px 8px', borderRadius: 6 }}>
                                {unread}{tr(" mới")}</span>
                        ) : null
                    }
                />
            </div>
            {alerts.slice(0, 3).map((a) => (
                <AlertRow key={a.id} a={a} />
            ))}
            <div style={{ display: 'flex', justifyContent: 'flex-end', padding: '12px 20px', marginTop: 'auto' }}>
                <Link to="/alerts" style={{ display: 'flex', alignItems: 'center', gap: 6, color: 'var(--brand-text)', fontSize: 13, fontWeight: 500, textDecoration: 'none' }}>{tr("Xem tất cả ")}<BankIcon name="footerArrow" />
                </Link>
            </div>
        </div>
    );
}

function AlertRow({ a }: { a: { type: string; title: string; message?: string; createdAt: string; read: boolean } }) {
    const tr = useText();
    const icon = a.type === 'anomaly' ? 'alertAnomaly' : a.type === 'reminder' ? 'alertReminder' : 'alertBudget';
    const bg = a.type === 'anomaly' ? C.expenseSubtle : a.type === 'reminder' ? C.brandSubtle : C.warningSubtle;
    const time = new Date(a.createdAt).toLocaleString('vi-VN', { hour: '2-digit', minute: '2-digit', day: '2-digit', month: '2-digit' });
    return (
        <Link to="/alerts" className="dashboard-alert-row" style={{ minHeight: a.type === 'anomaly' ? 117 : 97 }}>
            <span style={{ width: 40, height: 40, borderRadius: 20, background: bg, display: 'flex', alignItems: 'center', justifyContent: 'center', flexShrink: 0 }}>
                <BankIcon name={icon} />
            </span>
            <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 2 }}>
                <span style={{ fontSize: 14, fontWeight: 600, color: C.text }}>{a.title}</span>
                {a.message && <span style={{ fontSize: 13, color: C.textSecondary }}>{tr(a.message)}</span>}
                <span style={muted}>{time}</span>
            </div>
            {!a.read && <span style={{ width: 8, height: 8, borderRadius: 4, background: C.brand, marginTop: 6 }} />}
        </Link>
    );
}

function IncomeCard({ items }: { items: NonNullable<Dash['incomeExpense6m']> }) {
    const tr = useText();
    const peak = Math.max(...items.flatMap((m) => [m.income, Math.abs(m.expense)]), 0);
    const max = Math.max(2_000_000, Math.ceil(peak / 5_000_000) * 5_000_000);
    return (
        <div style={{ ...card, flex: 1, padding: 20 }}>
            <div style={{ display: 'flex', alignItems: 'flex-start', gap: 16 }}>
                <div style={{ flex: 1, display: 'flex', flexDirection: 'column', gap: 2 }}>
                    <CardTitle icon="analytics" title={tr("Thu nhập và chi tiêu")} flex />
                    <span style={muted}>{tr("6 tháng gần nhất · triệu đồng")}</span>
                </div>
                <div style={{ display: 'flex', gap: 16, fontSize: 12, color: C.textSecondary }}>
                    <span style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
                        <span style={{ width: 8, height: 8, background: CHART[0], borderRadius: 2 }} />{tr(" Thu nhập")}</span>
                    <span style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
                        <span style={{ width: 8, height: 8, background: CHART[1], borderRadius: 2 }} />{tr(" Chi tiêu")}</span>
                </div>
            </div>
            <div className="dashboard-bars"><div className="dashboard-bars-axis bank-muted"><span>{max / 1_000_000}</span><span>{max / 2_000_000}</span><span>0</span></div>
                {items.map((m) => (
                    <div key={m.month} style={{ flex: 1, display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 8 }}>
                        <div style={{ display: 'flex', gap: 6, alignItems: 'flex-end', height: 160 }}>
                            <div style={{ width: "clamp(8px, 2vw, 24px)", height: (m.income / max) * 160, background: CHART[0], borderRadius: '4px 4px 0 0' }} />
                            <div style={{ width: "clamp(8px, 2vw, 24px)", height: (Math.abs(m.expense) / max) * 160, background: CHART[1], borderRadius: '4px 4px 0 0' }} />
                        </div>
                        <span style={{ fontSize: 12, color: 'var(--text-muted)' }}>T{Number(m.month.slice(5))}</span>
                    </div>
                ))}
            </div>
        </div>
    );
}

function DebtCard({ debt }: { debt: NonNullable<Dash['debt']> | null }) {
    const tr = useText();
    if (!debt) {
        return (
            <div style={{ ...card }}>
                <CardTitle icon="debt" title={tr("Tình hình nợ")} flex />
                <p style={{ fontSize: 14, color: C.textSecondary, margin: 0 }}>{tr("Chưa có khoản nợ nào.")}</p>
            </div>
        );
    }
    const paid = debt.paidAmount ?? (debt.paidPercent < 100 ? Math.round(debt.remaining * debt.paidPercent / (100 - debt.paidPercent)) : null);
    return (
        <div style={{ ...card }}>
            <CardTitle
                icon="debt"
                title={tr("Tình hình nợ")}
                flex
                right={
                    <Link to="/debts" aria-label={tr("Xem khoản nợ")} style={{ display: 'flex' }}>
                        <BankIcon name="chevron" />
                    </Link>
                }
            />
            <div>
                <div style={muted}>{tr("Còn lại")}</div>
                <div style={{ fontFamily: MONO, fontSize: 28, fontWeight: 700, color: C.text }}>{vnd(debt.remaining)}</div>
            </div>
            <div style={{ height: 8, background: C.borderDefault, borderRadius: 4, overflow: 'hidden' }}>
                <div style={{ width: `${debt.paidPercent}%`, height: 8, background: C.brand, borderRadius: 4 }} />
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: 13 }}>
                <span style={{ color: C.textSecondary }}>{paid == null ? tr("Đã trả hết") : tr("Đã trả {0}", undefined, vnd(paid))}</span>
                <span style={{ fontWeight: 500 }}>{debt.paidPercent.toLocaleString('vi-VN')}%</span>
            </div>
            <div style={{ height: 1, background: C.borderDefault }} />
            <div>
                <div style={muted}>{tr("Kỳ trả tiếp theo")}</div>
                <div style={{ fontSize: 14, fontWeight: 500 }}>
                    {debt.nextPayment ? `${vnd(debt.nextPayment.amount)} · ${ymdToDmy(debt.nextPayment.dueDate)}` : tr("Không có kỳ trả tiếp theo")}
                </div>
            </div>
        </div>
    );
}

function TransactionsCard({ items }: { items: NonNullable<Dash['recentTransactions']> }) {
    const tr = useText();
    return (
        <div style={{ ...card, flex: 1, padding: '0 0 32px', gap: 0 }}>
            <div style={{ padding: '20px 20px 12px', borderBottom: `1px solid ${C.borderDefault}` }}>
                <CardTitle
                    icon="receipt"
                    title={tr("Giao dịch gần đây")}
                    flex
                    right={
                        <Link to="/transactions" style={{ display: 'flex', alignItems: 'center', gap: 6, color: 'var(--brand-text)', fontSize: 13, fontWeight: 500, textDecoration: 'none' }}>{tr("Xem tất cả ")}<BankIcon name="footerArrow" />
                        </Link>
                    }
                />
            </div>
            {items.map((t) => {
                const income = t.amount > 0;
                return (
                    <div key={t.id} style={{ display: 'flex', alignItems: 'center', gap: 12, height: 64, padding: '0 16px', borderBottom: `1px solid ${C.borderDefault}` }}>
                        <IconBubble name={transactionIcon(t)} tone="neutral" size={40} />
                        <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 2 }}>
                            <span style={{ fontSize: 14, fontWeight: 500 }}>{t.merchantName}</span>
                            <span style={muted}>
                                {t.category?.name ?? tr("Chưa phân loại")} · {dayLabel(t.date)}
                            </span>
                        </div>
                        <span style={{ fontFamily: MONO, fontWeight: 500, fontSize: 13, color: income ? C.income : C.text }}>
                            {income ? '+' : '−'}
                            {vnd(Math.abs(t.amount))}
                        </span>
                    </div>
                );
            })}
        </div>
    );
}

function ForecastCard({ month, expected, current }: { month: string; expected: number; current: number }) {
    const tr = useText();
    const change = current ? ((expected - current) / current) * 100 : 0;
    const up = change > 0;
    return (
        <Link to={`/forecast?month=${encodeURIComponent(month)}`} aria-label={tr("Xem dự báo chi tiêu")} style={{ ...card, textDecoration: 'none' }}>
            <CardTitle
                icon="calendar"
                title={tr("Dự báo tháng {0}", undefined, Number(month.slice(5)))}
                flex
                right={
                    <BankIcon name="chevron" />
                }
            />
            <div style={{ fontFamily: MONO, fontSize: 28, fontWeight: 700, color: C.text }}>{vnd(expected)}</div>
            <div style={{ display: 'flex', alignItems: 'center', gap: 6, fontSize: 13, fontWeight: 500, color: up ? C.warning : C.income }}>
                {up && <BankIcon name="forecastTrend" />}
                {up ? tr("Tăng") : tr("Giảm")} {Math.abs(change).toFixed(0)}{tr("% so với tháng này")}</div>
            <p style={{ ...muted, margin: 0, lineHeight: '18px' }}>{tr("Dựa trên chi tiêu 6 tháng gần nhất và các khoản định kỳ.")}</p>
        </Link>
    );
}

function AiCard({ text, prompt }: { text: string; prompt: string }) {
    const tr = useText();
    return (
        <div style={{ background: C.aiSubtle, borderRadius: 12, padding: 20, display: 'flex', flexDirection: 'column', gap: 12 }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                <span style={{ width: 28, height: 28, borderRadius: 14, background: 'var(--bg-surface)', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                    <BankIcon name="sparkles" />
                </span>
                <span style={{ fontSize: 13, fontWeight: 500, color: 'var(--teal-text)' }}>{tr("Gợi ý từ trợ lý AI")}</span>
            </div>
            <p style={{ fontSize: 14, lineHeight: '22px', color: C.text, margin: 0 }}>{tr(text)}</p>
            <Link
                to="/chat"
                state={{ prompt, context: { type: 'dashboard' } }}
                style={{
                    alignSelf: 'flex-start',
                    height: 40,
                    padding: '0 16px',
                    borderRadius: 6,
                    background: 'var(--bg-surface)',
                    border: `1px solid ${C.border}`,
                    color: C.text,
                    fontSize: 14,
                    fontWeight: 600,
                    display: 'inline-flex',
                    alignItems: 'center',
                    gap: 8,
                    textDecoration: 'none',
                    boxSizing: 'border-box',
                }}
            >{tr("Phân tích ngay ")}<BankIcon name="arrow" />
            </Link>
        </div>
    );
}
