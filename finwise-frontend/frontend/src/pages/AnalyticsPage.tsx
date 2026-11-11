import { useEffect, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { apiDownload, apiGet, apiPost } from '../api';
import { useText } from '../accountState';
import { dateLabel, money, signedMoney } from '../banking';
import type { AccountList } from '../banking';
import { AppShell } from '../components/AppShell';
import { BankDialog, BankIcon, IconBubble } from '../components/bankingUi';
import { Donut } from '../components/Donut';
import { categoryColors, dateWindow, downloadFile, useSectionData } from '../sectionC';
import type { Cashflow, EntryGroup, Income, Period, Spending, Trend } from '../sectionC';
import type { ChatContext } from '../chatTypes';
import './sectionC.css';

const tabs = [['spending', 'Chi tiêu'], ['income', 'Thu nhập'], ['cashflow', 'Dòng tiền']] as const;
const periods = [['week', 'Tuần này'], ['month', 'Tháng này'], ['quarter', 'Quý'], ['year', 'Năm'], ['custom', 'Tùy chỉnh']] as const;
type Tab = typeof tabs[number][0];
type Window = { from: string; to: string };
const periodText = (period: Period, tr: ReturnType<typeof useText>) => period.type === 'month' && period.from
    ? tr('tháng {0}', 'month {0}', Number(period.from.slice(5, 7))) : tr('kỳ này', 'this period');
const percent = (value: number) => `${Math.round(value).toLocaleString('vi-VN')}%`;
const millions = (value: number) => (value / 1_000_000).toLocaleString('vi-VN', { maximumFractionDigits: 1 });
const average = (values: number[]) => values.length ? values.reduce((sum, value) => sum + value, 0) / values.length : 0;

export default function AnalyticsPage() {
    const tr = useText();
    const [search] = useSearchParams();
    const [tab, setTab] = useState<Tab>('spending');
    const [period, setPeriod] = useState<string>('month');
    const [custom, setCustom] = useState(() => dateWindow('month'));
    const [accountId, setAccountId] = useState('');
    const [report, setReport] = useState(false);
    const [revision, setRevision] = useState(0);
    const accounts = useSectionData<{ data: AccountList }>('/accounts')?.data?.data.accounts ?? [];
    const bounds = period === 'custom' ? custom : dateWindow(period);
    const valid = Boolean(bounds.from && bounds.to && bounds.from <= bounds.to);
    const params = new URLSearchParams({ period });
    if (period === 'month') params.set('month', bounds.from.slice(0, 7));
    if (period === 'custom' && valid) { params.set('dateFrom', bounds.from); params.set('dateTo', bounds.to); }
    if (accountId) params.set('accountId', accountId);
    const query = params.toString();
    const spending = useSectionData<{ data: Spending }>(tab === 'spending' && valid ? `/analytics/spending?${query}` : null, revision);
    const income = useSectionData<{ data: Income }>(tab === 'income' && valid ? `/analytics/income?${query}` : null, revision);
    const cash = useSectionData<{ data: Cashflow }>(tab === 'cashflow' && valid ? `/analytics/cashflow?${query}` : null, revision);
    const result = tab === 'spending' ? spending : tab === 'income' ? income : cash;
    const tx = new URLSearchParams({ dateFrom: bounds.from, dateTo: bounds.to, type: 'expense' });
    if (accountId) tx.set('accountId', accountId);

    return <AppShell banking>
        <div className="bank-page section-c">
            <header className="bank-between c-page-head">
                <h1>{tr("Thống kê và phân tích")}</h1>
                <button className="bank-button" disabled={!valid} onClick={() => setReport(true)}><BankIcon name="cDownload" />{tr("Xuất báo cáo")}</button>
            </header>
            <nav className="c-tabs" aria-label={tr("Chế độ phân tích")}>
                {tabs.map(([key, label]) => <button key={key} aria-pressed={tab === key} onClick={() => setTab(key)}>{tr(label)}</button>)}
            </nav>
            <div className="bank-between c-analysis-filters">
                <div className="c-chips">{periods.map(([key, label]) => <button key={key} aria-pressed={period === key} onClick={() => setPeriod(key)}>{tr(label)}</button>)}</div>
                <label className="c-select c-account-filter"><BankIcon name="cBank" />
                    <select aria-label={tr("Tài khoản phân tích")} value={accountId} onChange={(event) => setAccountId(event.target.value)}>
                        <option value="">{tr("Tất cả tài khoản")}</option>
                        {accounts.map((account) => <option key={account.id} value={account.id}>{account.institutionName}{account.mask ? ` ****${account.mask}` : ''}</option>)}
                    </select><BankIcon name="cDown" />
                </label>
            </div>
            {period === 'custom' && <div className="bank-card bank-actions c-custom">
                <label>{tr("Từ ngày ")}<input type="date" value={custom.from} onChange={(event) => setCustom({ ...custom, from: event.target.value })} /></label>
                <label>{tr("Đến ngày ")}<input type="date" value={custom.to} onChange={(event) => setCustom({ ...custom, to: event.target.value })} /></label>
            </div>}
            {!valid ? <p role="alert" className="bank-error">{tr("Chọn ngày bắt đầu và ngày kết thúc hợp lệ.")}</p>
                : result?.error ? <div className="bank-inline" role="alert"><span className="bank-error">{tr(result.error)}</span><button className="bank-button" onClick={() => setRevision((n) => n + 1)}>{tr("Tải lại")}</button></div>
                    : !result?.data ? <div className="bank-card c-analysis-loading" role="status">{tr("Đang tải phân tích…")}</div> : null}
            {tab === 'spending' && spending?.data && <SpendingView data={spending.data.data} transactions={`/transactions?${tx}`} focusCategory={search.get('category')} />}
            {tab === 'income' && income?.data && <IncomeView data={income.data.data} bounds={bounds} accountId={accountId} />}
            {tab === 'cashflow' && cash?.data && <CashView data={cash.data.data} />}
        </div>
        {report && <ReportDialog bounds={bounds} accountId={accountId} onClose={() => setReport(false)} />}
    </AppShell>;
}

function CardTitle({ icon, children, small }: { icon: string; children: React.ReactNode; small?: boolean }) {
    return <h2 className={`bank-inline c-card-title${small ? ' c-card-title-small' : ''}`}><IconBubble name={icon} size={small ? 28 : 32} />{children}</h2>;
}

function Insight({ children, prompt, context }: { children: React.ReactNode; prompt: string; context?: ChatContext }) {
    const tr = useText();
    return <aside className="c-insight bank-between">
        <div className="bank-inline"><IconBubble name="cInsight" size={36} tone="white" /><span>{children}</span></div>
        <Link className="bank-button" to="/chat" state={{ prompt, context }}>{tr("Nhờ AI phân tích chi tiết ")}<BankIcon name="arrow" /></Link>
    </aside>;
}

function SpendingView({ data, transactions, focusCategory }: { data: Spending; transactions: string; focusCategory: string | null }) {
    const tr = useText();
    const category = data.byCategory;
    useEffect(() => {
        if (focusCategory) document.getElementById(`spending-${focusCategory}`)?.focus();
    }, [focusCategory]);
    const label = periodText(data.period, tr);
    const trend = data.trend;
    const trendTitle = data.period.type === 'month' ? 'Xu hướng chi tiêu theo tháng' : 'Xu hướng chi tiêu theo kỳ';
    return <>
        <div className="c-analysis-grid c-spending-grid">
            <section className="bank-card c-analysis-card">
                <CardTitle icon="pie" small>{tr("Chi tiêu theo danh mục")}</CardTitle>
                {category.length ? <div className="c-donut-layout">
                    <div className="c-donut" role="img" aria-label={tr("Tổng chi {0}", undefined, money(data.total))}>
                        <Donut size={180} strokeWidth={17} data={category.map((item, i) => ({ pct: item.percent, color: categoryColors[i % categoryColors.length] }))} />
                        <span><strong className="bank-mono">{money(data.total)}</strong><small>{tr("tổng chi ")}{tr(label)}</small></span>
                    </div>
                    <div className="c-donut-legend">
                        {category.map((item, i) => <div key={item.category.id} title={`${item.category.name}: ${money(item.amount)} · ${percent(item.percent)}`}>
                            <span><Dot color={categoryColors[i % categoryColors.length]} />{i + 1}. {tr(item.category.name)}</span>
                            <span className="bank-mono">{money(item.amount)}</span><span>{percent(item.percent)}</span>
                        </div>)}
                    </div>
                </div> : <p className="bank-copy">{tr("Chưa có khoản chi trong kỳ này.")}</p>}
            </section>
            <section className="bank-card c-analysis-card">
                <div className="bank-between">
                    <div><CardTitle icon="cTrend" small>{tr(trendTitle)}</CardTitle><p className="bank-muted">{tr("6 kỳ gần nhất · trung bình ")}{millions(average(trend.map((item) => item.amount)))}{tr(" triệu/kỳ")}</p></div>
                    <Change value={data.changePercent} />
                </div>
                <BarChart items={trend} />
            </section>
        </div>
        <section className="bank-card c-list c-table-scroll">
            <div className="bank-between c-section-head"><CardTitle icon="analytics">{data.period.type === 'month' ? tr("So sánh với tháng trước") : tr("So sánh với kỳ trước")}</CardTitle>
                <Link to={transactions} className="bank-text-link">{tr("Xem giao dịch ")}<BankIcon name="footerArrow" /></Link></div>
            <table className="c-table c-compare">
                <thead><tr><th>{tr("Danh mục")}</th><th>{data.period.type === 'month' ? tr("Tháng này") : tr("Kỳ này")}</th><th>{data.period.type === 'month' ? tr("Tháng trước") : tr("Kỳ trước")}</th><th>{tr("Thay đổi")}</th></tr></thead>
                <tbody>{category.map((item, i) => <tr key={item.category.id} id={`spending-${item.category.id}`}
                    tabIndex={focusCategory === item.category.id ? -1 : undefined}
                    style={focusCategory === item.category.id ? { background: 'var(--brand-subtle)' } : undefined}>
                    <td><span className="bank-inline"><Dot color={categoryColors[i % categoryColors.length]} />{tr(item.category.name)}</span></td>
                    <td className="bank-mono">{money(item.amount)}</td><td className="bank-mono">{money(item.previousAmount)}</td><td><Change value={item.changePercent} /></td>
                </tr>)}</tbody>
                <tfoot><tr><th>{tr("Tổng chi tiêu")}</th><td className="bank-mono">{money(data.total)}</td><td className="bank-mono">{money(data.previousTotal)}</td><td><Change value={data.changePercent} /></td></tr></tfoot>
            </table>
        </section>
        <Insight prompt={tr("Phân tích chi tiêu từ {0} đến {1}. Tổng chi {2}.", undefined, data.period.from, data.period.to, money(data.total))}
            context={data.period.type === 'month' ? { type: 'spending', month: data.period.from.slice(0, 7) } : undefined}>{tr("Chi tiêu ")}{tr(label)}{tr(" là ")}{money(data.total)}{tr(". Bạn muốn tôi phân tích nguyên nhân và gợi ý cách điều chỉnh?")}</Insight>
    </>;
}

function Change({ value }: { value: number | null | undefined }) {
    if (value == null) return <span className="bank-muted">—</span>;
    return <span className={`c-change ${value > 0 ? 'c-change-up' : 'c-change-down'}`}>
        <BankIcon name={value > 0 ? 'cUp' : 'cTrendDown'} />{value > 0 ? '+' : ''}{percent(value)}
    </span>;
}
function Dot({ color }: { color: string }) { return <i className="c-dot" style={{ backgroundColor: color }} aria-hidden="true" />; }

const sourceColors: Record<string, string> = { Lương: '#2e5fd0', Freelance: '#d58a0c', Thưởng: '#db6a4b' };

function BarChart({ items, income }: { items: Trend[]; income?: boolean }) {
    const tr = useText();
    if (!items.length) return <p className="bank-muted">{tr("Chưa có dữ liệu xu hướng.")}</p>;
    const peak = Math.max(...items.map((item) => item.amount), 1);
    const interval = peak >= 10_000_000 ? 10_000_000 : peak >= 2_000_000 ? 5_000_000 : 500_000;
    const max = Math.max(interval * 2, Math.ceil(peak / interval) * interval);
    return <div className="c-bar-chart" aria-label={income ? tr("Biểu đồ thu nhập") : tr("Biểu đồ chi tiêu")}>
        <div className="c-bar-axis bank-muted"><span>{millions(max)}</span><span>{millions(max / 2)}</span><span>0</span></div>
        <div className="c-bars">
            {items.map((item, i) => <div className="c-bar-column" key={item.from}>
                <div className="c-bar-space"><div className={`c-bar ${income || i === items.length - 1 ? 'c-bar-blue' : ''}`}
                    tabIndex={0} style={{ height: `${item.amount / max * 100}%` }} aria-label={`${item.label}: ${money(item.amount)}`}>
                    {item.bySource?.map((source) => <span className="c-bar-segment" key={source.source}
                        style={{ height: `${source.amount / item.amount * 100}%`, backgroundColor: sourceColors[source.source] }} />)}
                    <span className="c-chart-hover">{tr(item.label)} · {money(item.amount)}</span>
                </div></div>
                <small>{tr(item.label)}</small>
            </div>)}
        </div>
    </div>;
}

function IncomeView({ data, bounds, accountId }: { data: Income; bounds: Window; accountId: string }) {
    const tr = useText();
    const tx = new URLSearchParams({ type: 'income', pageSize: '4', dateTo: bounds.to });
    if (accountId) tx.set('accountId', accountId);
    const latest = useSectionData<{ data: EntryGroup[] }>(`/transactions?${tx}`);
    const peak = data.trend.reduce<Trend | undefined>((max, item) => !max || max.amount < item.amount ? item : max, undefined);
    const source = [...data.bySource].sort((a, b) => b.amount - a.amount)[0];
    const previous = data.trend.at(-2)?.amount;
    const delta = previous ? (data.total / previous - 1) * 100 : null;
    return <>
        <div className="c-analysis-grid c-income-grid">
            <section className="bank-card c-analysis-card">
                <CardTitle icon="cBanknote" small>{tr("Thu nhập ")}{periodText(data.period, tr)}</CardTitle>
                <strong className="bank-mono bank-amount">{money(data.total)}</strong>
                <p className="bank-inline bank-muted"><BankIcon name="cStable" />{delta == null ? tr("Chưa có dữ liệu kỳ trước")
                    : delta === 0 ? tr("Không đổi so với kỳ trước") : tr("{0} {1} so với kỳ trước", undefined, delta > 0 ? 'Tăng' : 'Giảm', percent(Math.abs(delta)))}</p>
                <hr className="bank-rule" />
                <dl className="c-brief">
                    <div><dt>{tr("Trung bình 6 kỳ")}</dt><dd>{money(Math.round(average(data.trend.map((item) => item.amount))))}</dd></div>
                    <div><dt>{tr("Cao nhất")}</dt><dd>{peak ? `${money(peak.amount)} · ${peak.label}` : '—'}</dd></div>
                    <div><dt>{tr("Nguồn chính")}</dt><dd>{source ? `${source.source} · ${percent(source.percent)}` : '—'}</dd></div>
                </dl>
            </section>
            <section className="bank-card c-analysis-card">
                <div className="bank-between c-income-chart-head">
                    <div><CardTitle icon="analytics">{tr("Thu nhập theo tháng và nguồn")}</CardTitle><p className="bank-muted">{tr("6 kỳ gần nhất · triệu đồng")}</p></div>
                    {data.trend.some((item) => item.bySource?.length) && <div className="bank-inline bank-muted">
                        {Object.entries(sourceColors).map(([source, color]) => <span key={source}><Dot color={color} />{source}</span>)}
                    </div>}
                </div>
                <BarChart items={data.trend} income />
            </section>
        </div>
        <div className="c-analysis-grid c-income-lower">
            <section className="bank-card c-analysis-card">
                <CardTitle icon="pie" small>{tr("Theo nguồn thu")}</CardTitle>
                {data.bySource.length ? data.bySource.map((item, i) => <div key={item.source} className="c-source">
                    <div className="bank-between"><span>{item.source}</span><span className="bank-mono">{money(item.amount)}</span></div>
                    <div className="c-meter"><span style={{ width: `${item.percent}%`, backgroundColor: sourceColors[item.source] ?? categoryColors[i % categoryColors.length] }} /></div>
                </div>) : <p className="bank-muted">{tr("Chưa có nguồn thu trong kỳ.")}</p>}
            </section>
            <section className="bank-card c-list">
                <div className="c-section-head"><CardTitle icon="receipt">{tr("Khoản thu gần đây")}</CardTitle></div>
                {latest?.error ? <p className="c-section-head bank-error" role="alert">{tr(latest.error)}</p> : !latest?.data ? <p className="c-section-head bank-muted" role="status">{tr("Đang tải…")}</p>
                    : !latest.data.data.length ? <p className="c-section-head bank-muted">{tr("Chưa có khoản thu.")}</p>
                        : latest.data.data.flatMap((group) => group.items).map((item) => <div className="bank-between c-transaction-row" key={item.id}>
                            <span className="bank-inline"><IconBubble name="income" tone="neutral" size={40} />
                                <span className="c-entry-label"><strong>{item.merchantName}</strong><small>{tr("Thu nhập · ")}{dateLabel(item.date)}</small></span></span>
                            <span className="bank-mono bank-income">{signedMoney(item.amount)}</span>
                        </div>)}
            </section>
        </div>
        <Insight prompt={tr("Phân tích nguồn thu nhập của tôi từ {0} đến {1}.", undefined, bounds.from, bounds.to)}>{tr("Bạn muốn tôi gợi ý cách phân bổ thu nhập để tăng khoản tiết kiệm hàng tháng?")}</Insight>
    </>;
}

function CashView({ data }: { data: Cashflow }) {
    const tr = useText();
    const months = data.months;
    const current = months.at(-1);
    const net = current?.net ?? 0;
    const incomeTotal = months.reduce((sum, item) => sum + item.income, 0);
    const scale = Math.max(...months.map((item) => Math.abs(item.net)), 1);
    return <>
        <div className="c-analysis-grid c-cash-grid">
            <section className="bank-card c-analysis-card">
                <div className="bank-between">
                    <div><CardTitle icon="cTrend">{tr("Thu nhập trừ chi tiêu")}</CardTitle><p className="bank-muted">{tr("Triệu đồng · vùng tô là phần dư")}</p></div>
                    <div className="bank-inline bank-muted"><span><Dot color="#2e5fd0" />{tr(" Thu nhập")}</span><span><Dot color="#14877f" />{tr(" Chi tiêu")}</span></div>
                </div>
                <CashChart months={months} />
            </section>
            <section className="bank-card c-analysis-card">
                <CardTitle icon="cWallet" small>{tr("Dòng tiền ròng ")}{periodText(data.period, tr)}</CardTitle>
                <strong className={`bank-mono bank-amount ${net >= 0 ? 'bank-income' : 'bank-error'}`}>{signedMoney(net)}</strong>
                <p className="bank-inline bank-muted"><BankIcon name="cSave" />{tr("Tỷ lệ tiết kiệm: ")}{incomeTotal ? percent(data.totalNet / incomeTotal * 100) : '—'}</p>
                <hr className="bank-rule" />
                <div className="c-cash-list">
                    {[...months].reverse().map((item, i) => <div key={`${item.month}-${i}`}>
                        <span>{monthLabel(item.month)}</span><span className="c-meter"><span style={{ width: `${Math.abs(item.net) / scale * 100}%`, backgroundColor: item.net >= 0 ? 'var(--income-fg)' : 'var(--expense-fg)' }} /></span>
                        <span className={`bank-mono ${item.net >= 0 ? 'bank-income' : 'bank-error'}`}>{item.net > 0 ? '+' : ''}{millions(item.net)} tr</span>
                    </div>)}
                </div>
            </section>
        </div>
        <Insight prompt={tr("Phân tích dòng tiền và gợi ý cách phân bổ tiền giữa tiết kiệm và trả nợ.")}>{tr("Dòng tiền ròng trung bình mỗi kỳ là ")}{signedMoney(Math.round(average(months.map((item) => item.net))))}{tr(". Bạn muốn tôi đề xuất cách phân bổ?")}</Insight>
    </>;
}

function monthLabel(month: string) { return `T${Number(month.slice(5, 7))}`; }

function CashChart({ months }: { months: Cashflow['months'] }) {
    const tr = useText();
    const [hover, setHover] = useState<number | null>(null);
    if (!months.length) return <p className="bank-muted">{tr("Chưa có dữ liệu dòng tiền.")}</p>;
    const max = Math.max(5_000_000, Math.ceil(Math.max(...months.flatMap((item) => [item.income, item.expense])) / 5_000_000) * 5_000_000);
    const x = (i: number) => 20 + i * 600 / Math.max(1, months.length - 1);
    const y = (value: number) => 220 - value / max * 220;
    const line = (key: 'income' | 'expense') => months.map((item, i) => `${x(i)},${y(item[key])}`);
    const expenseLine = line('expense');
    const incomeLine = line('income');
    const selected = hover == null ? undefined : months[hover];
    return <div className="c-cash-chart">
        <div className="c-cash-axis bank-muted">{[1, .75, .5, .25, 0].map((n) => <span key={n}>{millions(max * n)}</span>)}</div>
        <div className="c-cash-plot" onPointerLeave={() => setHover(null)}>
            <svg viewBox="0 0 640 220" preserveAspectRatio="none" role="img" aria-label={tr("Biểu đồ thu nhập và chi tiêu")}>
                {[0, 55, 110, 165, 220].map((n) => <line key={n} x1="0" x2="640" y1={n} y2={n} stroke="var(--border-default)" />)}
                <polygon points={[...incomeLine, ...[...expenseLine].reverse()].join(' ')} fill="var(--income-surface)" />
                <polyline points={incomeLine.join(' ')} fill="none" stroke="var(--chart-blue)" strokeWidth="2" vectorEffect="non-scaling-stroke" />
                <polyline points={expenseLine.join(' ')} fill="none" stroke="var(--chart-teal)" strokeWidth="2" vectorEffect="non-scaling-stroke" />
                {months.map((item, i) => <g key={i}><circle cx={x(i)} cy={y(item.income)} r="3" fill="var(--chart-blue)" stroke="var(--bg-surface)" />
                    <circle cx={x(i)} cy={y(item.expense)} r="3" fill="var(--chart-teal)" stroke="var(--bg-surface)" /></g>)}
            </svg>
            <div className="c-cash-targets">{months.map((item, i) => <button key={i} style={{ left: `${x(i) / 640 * 100}%` }} onPointerEnter={() => setHover(i)}
                onFocus={() => setHover(i)} onBlur={() => setHover(null)} onClick={() => setHover(i)} aria-label={`${monthLabel(item.month)}: Thu ${money(item.income)}, chi ${money(item.expense)}`} />)}</div>
            {selected && <span className="c-chart-hover c-cash-hover" role="status">{monthLabel(selected.month)} · Thu {money(selected.income)} · Chi {money(selected.expense)}</span>}
            <div className="c-cash-labels bank-muted">{months.map((item, i) => <span key={i}>{monthLabel(item.month)}</span>)}</div>
        </div>
    </div>;
}

export function ReportDialog({ bounds, accountId, onClose }: { bounds: Window; accountId: string; onClose: () => void }) {
    const tr = useText();
    const label = tr('Xuất báo cáo', 'Export report');
    const sections = ['spending', 'budget', 'debt', 'net_worth'];
    const [format, setFormat] = useState('pdf');
    const [job, setJob] = useState<string | null>(null);
    const [file, setFile] = useState<string | null>(null);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState('');
    const submission = useRef<{ body: string; key: string } | null>(null);
    useEffect(() => {
        if (!job || file) return;
        let active = true;
        const deadline = Date.now() + 60_000;
        let timer: number;
        async function poll() {
            try {
                const result = await apiGet(`/reports/${encodeURIComponent(job!)}`);
                if (!active) return;
                const data = result.body?.data;
                if (result.status !== 200 || data?.status === 'failed') throw new Error(data?.errorMessage || result.body?.error?.message || 'Không tạo được báo cáo.');
                if (data?.status === 'ready') setFile(data.fileName || `finwise-bao-cao.${format}`);
                else if (Date.now() >= deadline) throw new Error('Báo cáo chưa sẵn sàng. Vui lòng thử lại.');
                else timer = window.setTimeout(poll, 2000);
            } catch (e) {
                if (active) { setError((e as Error).message); setJob(null); }
            }
        }
        timer = window.setTimeout(poll, 2000);
        return () => { active = false; window.clearTimeout(timer); };
    }, [job, file, format]);

    async function create() {
        setError('');
        setBusy(true);
        try {
            const payload = { format, ...bounds, sections, accountIds: accountId ? [accountId] : [] };
            const body = JSON.stringify(payload);
            if (submission.current?.body !== body) submission.current = { body, key: crypto.randomUUID() };
            const result = await apiPost('/reports', payload, undefined, submission.current.key);
            if (result.status !== 201 || !result.body?.data?.id) throw new Error(result.body?.error?.message || 'Không tạo được báo cáo.');
            submission.current = null;
            setJob(result.body.data.id);
        } catch (e) { setError((e as Error).message); }
        finally { setBusy(false); }
    }
    async function download() {
        if (!job || !file) return;
        setBusy(true);
        setError('');
        try {
            downloadFile(await apiDownload(`/reports/${encodeURIComponent(job)}/download`), file);
        } catch (e) { setError((e as Error).message); }
        finally { setBusy(false); }
    }
    return <BankDialog label={tr(label)} onClose={onClose} busy={busy}>
        <h2>{tr(label)}</h2>
        <p>{dateLabel(bounds.from)} – {dateLabel(bounds.to)}</p>
            <label className="c-select"><select aria-label={tr('Định dạng báo cáo', 'Report format')} value={format} disabled={busy || Boolean(job)} onChange={(event) => setFormat(event.target.value)}>
                <option value="pdf">PDF</option><option value="xlsx">Excel</option>
            </select><BankIcon name="cDown" /></label>
            {error && <p className="bank-error" role="alert">{tr(error)}</p>}
            {job && !file && <p role="status">{tr('Đang tạo báo cáo…', 'Generating report…')}</p>}
        <div className="bank-actions bank-actions--end">
            <button className="bank-button" disabled={busy} onClick={onClose}>{tr('Đóng', 'Close')}</button>
            <button className="bank-button bank-button--primary" disabled={busy || Boolean(job && !file)}
                onClick={() => void (file ? download() : create())}>{file ? tr('Tải báo cáo', 'Download report') : tr('Tạo báo cáo', 'Generate report')}</button>
        </div>
    </BankDialog>;
}
