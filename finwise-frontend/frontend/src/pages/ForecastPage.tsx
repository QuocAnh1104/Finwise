import { useText } from '../accountState';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { USE_MOCK } from '../api';
import type { Forecast } from '../alerts';
import { money } from '../banking';
import { AppShell } from '../components/AppShell';
import { BankIcon, IconBubble } from '../components/bankingUi';
import { DebtError, DebtHeading, DebtTable, DebtTitle } from '../components/DebtUi';
import { useSectionData } from '../sectionC';
import './sectionF.css';

const monthNumber = (month: string) => Number(month.slice(5));
const millions = (amount: number, minimumFractionDigits = 0, maximumFractionDigits = 2) => (amount / 1_000_000)
    .toLocaleString('vi-VN', { minimumFractionDigits, maximumFractionDigits });

export default function ForecastPage() {
    const tr = useText();
    const [params] = useSearchParams();
    const month = params.get('month');
    const [revision, setRevision] = useState(0);
    const result = useSectionData<{ data: Forecast }>(month ? `/forecast/spending?month=${encodeURIComponent(month)}` : '/forecast/spending', revision);
    const forecast = result?.data?.data;
    return <AppShell banking><div className="bank-page section-f">
        <DebtHeading title={tr("Dự báo chi tiêu")} subtitle={forecast ? tr("Ước tính tháng {0}/{1} từ lịch sử 3 tháng gần nhất", undefined, monthNumber(forecast.month), forecast.month.slice(0, 4)) : undefined}
            back={{ to: '/alerts', label: tr("Thông báo") }} />
        {!result && <p className="bank-copy" role="status">{tr("Đang tải dự báo…")}</p>}
        {result?.code === 'INSUFFICIENT_DATA' ? <section className="bank-card bank-stack bank-empty">
            <IconBubble name="fChart" size={56} /><h2>{tr("Cần thêm dữ liệu để dự báo")}</h2>
            <p className="bank-copy">{tr("Finwise cần ít nhất 2 tháng dữ liệu giao dịch để ước tính chi tiêu.")}</p>
            <Link to="/accounts" className="bank-text-link">{tr("Xem tài khoản")}</Link>
        </section> : result?.error && <DebtError error={tr(result.error)} retry={() => setRevision((value) => value + 1)} />}
        {forecast && <ForecastContent forecast={forecast} />}
    </div></AppShell>;
}

function ForecastContent({ forecast }: { forecast: Forecast }) {
    const tr = useText();
    const { chart, month, summary, byCategory, aiInsight } = forecast;
    const latest = chart.actual.at(-1);
    const action = aiInsight?.suggestedAction;
    const actionRoute = action?.route && /^\/alert-settings(?:\?|$)/.test(action.route) ? action.route : undefined;
    return <div className="f-grid f-forecast-grid">
        <div className="bank-stack f-forecast-stack">
            <section className="bank-card f-chart-card">
                <div className="bank-between f-chart-heading">
                    <div><DebtTitle icon="fChart">{tr("Chi tiêu thực tế và dự báo")}</DebtTitle><p className="bank-copy">{tr("Đơn vị: triệu đồng")}</p></div>
                    <div className="f-chart-legend"><span><i />{tr("Thực tế")}</span><span><i />{tr("Dự báo")}</span></div>
                </div>
                <ForecastChart chart={chart} />
            </section>
            <section className="bank-card f-forecast-table">
                <header><DebtTitle icon="eBreakdown">{tr("Dự báo theo danh mục")}</DebtTitle></header>
                <DebtTable headings={[tr("Danh mục"), tr("TB 3 tháng"), tr("Dự báo T{0}", undefined, monthNumber(month)), tr("Xu hướng")]}
                    rows={byCategory.map((item) => ({ id: item.category.id, cells: [
                        tr(item.category.name), <span className="bank-mono">{money(item.average3m)}</span>,
                        <span className="bank-mono">{money(item.forecast)}</span>, <ChangeBadge change={item.changePercent} high={item.flag === 'high'} />,
                    ] }))} />
                {!byCategory.length && <p className="bank-copy f-no-categories">{tr("Chưa có dự báo theo danh mục.")}</p>}
            </section>
        </div>
        <aside className="bank-stack f-forecast-stack">
            <section className="bank-card f-forecast-total">
                <DebtTitle icon="calendar" small>{tr("Dự kiến chi tiêu tháng ")}{monthNumber(month)}</DebtTitle>
                <strong className="bank-mono bank-amount">{money(summary.expectedSpending)}</strong>
                {latest && <div className="bank-inline f-forecast-change">
                    <ChangeBadge change={summary.changePercentVsCurrent} high={(summary.changePercentVsCurrent ?? 0) > 0} />
                    <span>{tr("so với tháng ")}{monthNumber(latest.month)} ({money(latest.amount)})</span>
                </div>}
                <hr className="bank-rule" />
                <dl className="bank-details">
                    <div className="bank-between"><dt>{tr("Thu nhập dự kiến")}</dt><dd className="bank-mono">{money(summary.expectedIncome)}</dd></div>
                    <div className="bank-between"><dt>{tr("Có thể tiết kiệm")}</dt><dd className="bank-mono">~{money(summary.potentialSavings)}</dd></div>
                </dl>
            </section>
            {aiInsight && <section className="bank-stack f-insight">
                <div className="bank-inline"><IconBubble name="sparkles" tone="white" size={28} /><h2>{USE_MOCK ? tr("Nhận định từ AI · demo") : tr("Nhận định từ AI")}</h2></div>
                <p>{aiInsight.text}</p>
                {action && actionRoute && <Link className="bank-button bank-button--primary" to={actionRoute}>{tr(action.label)}<BankIcon name="arrow" /></Link>}
            </section>}
            <p className="bank-muted">{tr(forecast.disclaimer)}</p>
        </aside>
    </div>;
}

function ChangeBadge({ change, high }: { change: number | null; high: boolean }) {
    const tr = useText();
    if (change == null) return <span className="bank-muted">—</span>;
    const rounded = Math.round(Math.abs(change));
    return <span className={`bank-badge${high ? ' f-high' : ''}`}>{rounded ? `${change < 0 ? tr("Giảm") : tr("Tăng")} ${rounded}%` : tr("Ổn định")}</span>;
}

function ForecastChart({ chart }: { chart: Forecast['chart'] }) {
    const tr = useText();
    const all = [...chart.actual, ...chart.forecast];
    const months = [...new Set(all.map((point) => point.month))].sort();
    if (!months.length) return <p className="bank-copy">{tr("Chưa có dữ liệu biểu đồ.")}</p>;
    const peak = Math.max(1, ...all.map((item) => item.amount));
    const targetStep = peak / 4;
    const unit = 10 ** Math.floor(Math.log10(targetStep));
    const step = [1, 2, 2.5, 5, 10].find((size) => size >= targetStep / unit) ?? 10;
    const max = step * unit * 4;
    const x = (month: string) => months.length > 1 ? 3 + 94 * months.indexOf(month) / (months.length - 1) : 50;
    const y = (amount: number) => 100 - 100 * amount / max;
    const coords = (rows: Forecast['chart']['actual']) => rows.map((item) => `${x(item.month)},${y(item.amount)}`).join(' ');
    const actualMonths = new Set(chart.actual.map((item) => item.month));
    const forecastOnly = chart.forecast.filter((item) => !actualMonths.has(item.month));
    const ticks = [1, .75, .5, .25, 0];
    return <div className="f-chart" role="img" aria-label={tr("Biểu đồ chi tiêu thực tế và dự báo")}>
        <div className="f-chart-plot">
            <svg viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true">
                {ticks.map((tick) => <line key={tick} x1="0" x2="100" y1={y(max * tick)} y2={y(max * tick)} className="f-grid-line" />)}
                <polyline points={coords(chart.actual)} className="f-actual-line" />
                <polyline points={coords(chart.forecast)} className="f-forecast-line" />
            </svg>
            {ticks.map((tick) => <span key={tick} className="f-chart-y" style={{ top: `${y(max * tick)}%` }}>{millions(max * tick)}</span>)}
            {[...chart.actual, ...forecastOnly].map((item) => {
                const predicted = !actualMonths.has(item.month);
                return <span className={`f-point${predicted ? ' f-predicted' : ''}`} key={item.month}
                    style={{ left: `${x(item.month)}%`, top: `${y(item.amount)}%` }}>
                    <span className="f-point-value">{millions(item.amount, 1, predicted ? 2 : 1)}</span><BankIcon name={predicted ? 'fForecastPoint' : 'fActualPoint'} />
                </span>;
            })}
            {months.map((month, index) => <span key={month} className={`f-chart-x${actualMonths.has(month) ? '' : ' f-predicted'}`}
                style={{ left: `${x(month)}%` }} data-edge={index === 0 ? 'start' : index === months.length - 1 ? 'end' : undefined}>{tr("Tháng ")}{monthNumber(month)}{actualMonths.has(month) ? '' : tr(" (dự báo)")}
            </span>)}
        </div>
    </div>;
}
