import { useText } from '../accountState';
import { useState } from 'react';
import { adminDate, formatAdminNumber as number } from '../admin';
import type { AdminConversations, AdminHealth, AdminMetrics, AdminQuestion, Granularity, NewUsers } from '../admin';
import { AdminHeading, AdminLoad, AdminTitle } from '../components/AdminUi';
import { BankIcon } from '../components/bankingUi';
import { useSectionData } from '../sectionC';

const metricLabels = { totalUsers: 'Tổng người dùng', activeToday: 'Hoạt động hôm nay', aiConversations: 'Hội thoại AI', connectedBankAccounts: 'Tài khoản NH kết nối' };
const granularities = [['day', 'Ngày', 14], ['week', 'Tuần', 12], ['month', 'Tháng', 6]] as const;
const weekdays = ['CN', 'T2', 'T3', 'T4', 'T5', 'T6', 'T7'];
const time = new Intl.DateTimeFormat('vi-VN', { hour: '2-digit', minute: '2-digit' });

export default function AdminOverviewPage() {
    const tr = useText();
    const [revision, setRevision] = useState(0);
    const [granularity, setGranularity] = useState<Granularity>('week');
    const [expanded, setExpanded] = useState(false);
    const [updated] = useState(() => new Date());
    const limit = granularities.find(([key]) => key === granularity)![2];
    const metrics = useSectionData<{ data: AdminMetrics }>('/admin/stats/overview?range=30d', revision);
    const newUsers = useSectionData<{ data: NewUsers }>(`/admin/stats/new-users?granularity=${granularity}&limit=${limit}`, revision);
    const conversations = useSectionData<{ data: AdminConversations }>('/admin/stats/conversations?days=7', revision);
    const questions = useSectionData<{ data: AdminQuestion[] }>('/admin/stats/top-questions?limit=10&days=30', revision);
    const health = useSectionData<{ data: AdminHealth }>('/admin/stats/system-health', revision);
    const retry = () => setRevision((n) => n + 1);
    return <>
        <AdminHeading title={tr("Tổng quan hệ thống")} description={tr("Số liệu cập nhật lúc {0}, {1}", undefined, updated.toLocaleDateString('vi-VN'), time.format(updated))} />
        <AdminLoad result={metrics} label={tr("Đang tải chỉ số…")} retry={retry} />
        {metrics?.data && <section className="h-metrics" aria-label={tr("Chỉ số hệ thống")}>
            {(Object.keys(metricLabels) as (keyof AdminMetrics)[]).map((key) => {
                const value = metrics.data!.data[key];
                return <article className="bank-card h-metric" key={key}>
                    <span>{tr(metricLabels[key])}</span><strong className="bank-mono">{number(value.value)}</strong>
                    <span className={`bank-inline ${value.changePercent < 0 ? 'h-negative' : 'h-positive'}`}>
                        <BankIcon name={value.changePercent < 0 ? 'hDown' : 'trend'} />
                        {value.changePercent > 0 ? '+' : ''}{number(value.changePercent)}% {key === 'activeToday' ? tr("so với hôm qua") : tr("so với tháng trước")}
                    </span>
                </article>;
            })}
        </section>}
        <div className="h-grid h-overview-charts">
            <section className="bank-card h-chart-card">
                <header className="bank-between h-chart-heading">
                    <div><AdminTitle icon="hUsers">{tr("Người dùng đăng ký mới")}</AdminTitle>
                        {newUsers?.data && <p className="bank-copy">{newUsers.data.data.points.length} {granularities.find(([key]) => key === granularity)?.[1].toLowerCase()}{tr(" gần nhất")}{' · '}{number(newUsers.data.data.points.reduce((total, point) => total + point.count, 0))}{tr(" người dùng mới")}</p>}</div>
                    <div className="h-tabs" aria-label={tr("Khoảng thời gian đăng ký")}>
                        {granularities.map(([key, label]) => <button type="button" key={key} aria-pressed={granularity === key} onClick={() => setGranularity(key)}>{tr(label)}</button>)}
                    </div>
                </header>
                <AdminLoad result={newUsers} label={tr("Đang tải biểu đồ…")} retry={retry} />
                {newUsers?.data && <RegistrationChart series={newUsers.data.data} />}
            </section>
            <section className="bank-card h-chart-card h-conversations">
                <header><AdminTitle icon="hChat" small>{tr("Hội thoại AI theo ngày")}</AdminTitle><p className="bank-copy">{tr("7 ngày gần nhất")}</p></header>
                <AdminLoad result={conversations} label={tr("Đang tải biểu đồ…")} retry={retry} />
                {conversations?.data && <ConversationChart data={conversations.data.data} />}
            </section>
        </div>
        <div className="h-grid h-overview-lower">
            <section className="bank-card h-table-card">
                <header className="bank-between h-card-head">
                    <div><AdminTitle icon="hQuestions">{tr("Câu hỏi phổ biến nhất gửi cho AI")}</AdminTitle><p className="bank-copy">{tr("30 ngày gần nhất")}</p></div>
                    <button type="button" className="bank-text-link h-text-button" aria-expanded={expanded} onClick={() => setExpanded(!expanded)}>
                        {expanded ? tr("Thu gọn") : 'Xem top 10'}<BankIcon name="cNext" />
                    </button>
                </header>
                <AdminLoad result={questions} label={tr("Đang tải câu hỏi…")} retry={retry} />
                {questions?.data && <div className="h-table-scroll"><table className="h-table h-questions">
                    <thead><tr><th scope="col">#</th><th scope="col">{tr("Câu hỏi")}</th><th scope="col">{tr("Lượt hỏi")}</th></tr></thead>
                    <tbody>{questions.data.data.slice(0, expanded ? 10 : 6).map((item, i) => <tr key={item.question}>
                        <td>{i + 1}</td><td>{item.question}</td><td className="bank-mono">{number(item.count)}</td></tr>)}</tbody>
                </table>{!questions.data.data.length && <p className="h-load">{tr("Chưa có câu hỏi trong kỳ này.")}</p>}</div>}
            </section>
            <section className="bank-card h-health">
                <div className="bank-between"><AdminTitle icon="hHealth" small>{tr("Sức khỏe hệ thống")}</AdminTitle>
                    {health?.data && <span className={`bank-badge bank-badge--${Object.values(health.data.data.dependencies).every((status) => status === 'ok') ? 'ok' : 'warning'}`}>
                        {Object.values(health.data.data.dependencies).every((status) => status === 'ok') ? tr("Hoạt động tốt") : tr("Có dịch vụ cần kiểm tra")}</span>}</div>
                <AdminLoad result={health} label={tr("Đang tải sức khỏe hệ thống…")} retry={retry} />
                {health?.data && <HealthRows data={health.data.data} />}
            </section>
        </div>
    </>;
}

function RegistrationChart({ series }: { series: NewUsers }) {
    const tr = useText();
    const { points, granularity } = series;
    if (!points.length) return <p className="bank-copy">{tr("Chưa có dữ liệu đăng ký.")}</p>;
    const max = Math.max(10, Math.ceil(Math.max(...points.map((p) => p.count)) / 10) * 10);
    const x = (index: number) => points.length > 1 ? 97 * index / (points.length - 1) : 50;
    const y = (count: number) => 100 - 100 * count / max;
    const coords = points.map((point, i) => `${x(i)},${y(point.count)}`).join(' ');
    const latest = points.at(-1)!;
    const period = granularity === 'week' ? 'tuần' : granularity === 'month' ? 'tháng' : 'ngày';
    return <div className="h-line-chart" role="img" aria-label={tr("Người dùng đăng ký mới theo {0}. {1}", undefined, period, points.map((item) => `${adminDate(item.from)}: ${item.count}`).join('. '))}>
        <div className="h-line-plot">
            <svg viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true">
                {[0, 50, 100].map((row) => <line key={row} x1="0" y1={row} x2="100" y2={row} />)}
                <polygon points={`0,100 ${coords} ${x(points.length - 1)},100`} />
                <polyline points={coords} />
            </svg>
            {[max, max / 2, 0].map((value, i) => <span className="h-line-y" key={value} style={{ top: `${i * 50}%` }}>{value}</span>)}
            <span className="h-line-marker" style={{ left: `${x(points.length - 1)}%`, top: `${y(latest.count)}%` }}>
                <small>{number(latest.count)}</small><BankIcon name="hPoint" /></span>
            <div className="h-line-x"><span>{points.length} {period}{tr(" trước")}</span><span>{Math.ceil(points.length / 2)} {period}{tr(" trước")}</span><span>{period[0].toUpperCase() + period.slice(1)}{tr(" này")}</span></div>
        </div>
    </div>;
}
function ConversationChart({ data }: { data: AdminConversations }) {
    const tr = useText();
    if (!data.points.length) return <p className="bank-copy">{tr("Chưa có dữ liệu hội thoại.")}</p>;
    const max = Math.max(...data.points.map((p) => p.count), 1);
    return <div className="h-bar-chart" role="img" aria-label={tr("Hội thoại AI theo ngày. {0}", undefined, data.points.map((p) => `${adminDate(p.date)}: ${p.count}`).join('. '))}>
        {data.points.map((point, index) => <div key={point.date} className="h-bar-col">
            <div className="h-bar-plot"><div className={`h-bar${index === data.points.length - 1 ? ' h-bar-latest' : ''}`}
                style={{ height: `${100 * point.count / max}%` }}><span>{number(point.count)}</span></div></div>
            <small>{weekdays[new Date(`${point.date}T12:00:00`).getDay()]}</small>
        </div>)}
    </div>;
}
function HealthRows({ data }: { data: AdminHealth }) {
    const tr = useText();
    const rows = [
        ['Thời gian phản hồi API', `${number(data.api.p95Ms)} ms`, data.api.p95Ms / 5, `p95 trong ${data.windowHours} giờ`],
        ['Tỷ lệ lỗi', `${number(data.errorRatePercent)}%`, data.errorRatePercent, `Trong ${data.windowHours} giờ`],
        [`Uptime ${data.windowHours} giờ`, `${number(data.uptimePercent)}%`, data.uptimePercent, 'Thời gian hệ thống hoạt động'],
    ] as const;
    return <dl>{rows.map(([label, value, percent, note]) => <div key={label} className="h-health-row">
        <div className="bank-between"><dt>{tr(label)}</dt><dd className="bank-mono">{value}</dd></div>
        <div className="h-health-track" aria-hidden="true"><i style={{ width: `${Math.min(100, Math.max(percent > 0 ? 3 : 0, percent))}%` }} /></div>
        <small>{note}</small>
    </div>)}</dl>;
}
