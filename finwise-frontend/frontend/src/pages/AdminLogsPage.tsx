import { useText } from '../accountState';
import { Fragment, useEffect, useRef, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { adminLogDescription, logEvents, logLevels, maskAdminIp } from '../admin';
import type { AdminLog, AdminPageData, AdminUser, AdminUserDetail } from '../admin';
import { apiGet, USE_MOCK } from '../api';
import { AdminBadge, AdminError, AdminExport, AdminHeading, AdminLoad, AdminPager, AdminSelect } from '../components/AdminUi';
import { AccountSwitch } from '../components/AccountUi';
import { BankIcon } from '../components/bankingUi';
import { useSectionData } from '../sectionC';

const ranges = { '24h': 24, '7d': 168, '30d': 720 };
const labels = { '24h': '24 giờ qua', '7d': '7 ngày qua', '30d': '30 ngày qua' };
const dateTime = new Intl.DateTimeFormat('vi-VN', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit' });
function logTime(value: string) {
    const parts = Object.fromEntries(dateTime.formatToParts(new Date(value)).map((part) => [part.type, part.value]));
    return `${parts.day}/${parts.month} ${parts.hour}:${parts.minute}:${parts.second}`;
}

export default function AdminLogsPage() {
    const tr = useText();
    const [params, setParams] = useSearchParams();
    const [auto, setAuto] = useState(true);
    const [anchor, setAnchor] = useState(() => Date.now());
    const level = Object.hasOwn(logLevels, params.get('level') ?? '') ? params.get('level')! : 'all';
    const event = params.get('event') ?? '';
    const userId = params.get('userId') ?? '';
    const range = Object.hasOwn(ranges, params.get('range') ?? '') ? params.get('range') as keyof typeof ranges : '24h';
    const page = Math.max(1, Math.trunc(Number(params.get('page'))) || 1);
    const query = new URLSearchParams({ from: new Date(anchor - ranges[range] * 3600_000).toISOString() });
    if (event) query.set('event', event);
    if (userId) query.set('userId', userId);
    if (level !== 'all') query.set('level', level);
    const listQuery = new URLSearchParams(query);
    listQuery.set('page', String(page)); listQuery.set('pageSize', '50');

    function update(key: string, value: string) {
        const next = new URLSearchParams(params);
        if (key !== 'page') next.delete('page');
        if (value && value !== 'all' && !(key === 'range' && value === '24h')) next.set(key, value);
        else next.delete(key);
        if (key === 'range') setAnchor(Date.now());
        setParams(next, { replace: true });
    }
    return <>
        <AdminHeading title={tr("Nhật ký hoạt động")} description={tr("Theo dõi đăng nhập, kết nối ngân hàng, hội thoại AI và lỗi hệ thống")}>
            <AdminExport path={`/admin/logs/export?${query}`} fileName="finwise-nhat-ky.csv">{tr("Xuất CSV")}</AdminExport>
        </AdminHeading>
        <div className="bank-actions h-log-filters">
            <AdminSelect name={tr("Sự kiện")} value={event} change={(value) => update('event', value)}>
                <option value="">{tr("Sự kiện: Tất cả")}</option>{Object.entries(logEvents).map(([key, label]) => <option value={key} key={key}>{tr(label)}</option>)}
            </AdminSelect>
            <LogUserPicker userId={userId} change={(value) => update('userId', value)} />
            <AdminSelect name={tr("Khoảng thời gian")} value={range} change={(value) => update('range', value)} icon="cCalendar">
                {Object.entries(labels).map(([key, label]) => <option value={key} key={key}>{tr(label)}</option>)}
            </AdminSelect>
            <div className="bank-range h-chips" aria-label={tr("Mức độ sự kiện")}>
                {Object.entries({ all: tr("Tất cả"), ...logLevels }).map(([key, label]) => <button type="button" key={key} aria-pressed={key === level}
                    onClick={() => update('level', key)}>{tr(label)}</button>)}
            </div>
            <label className="bank-inline h-live-label">{tr("Tự làm mới mỗi 30 giây")}<AccountSwitch label={tr("Tự làm mới mỗi 30 giây")} checked={auto} change={setAuto} /></label>
        </div>
        <LogTable key={listQuery.toString()} query={listQuery.toString()} auto={auto && page === 1} defaultOpen={USE_MOCK && !event && !userId && level === 'all' && page === 1}
            noun={tr("sự kiện trong {0}", undefined, labels[range])} changePage={(value) => update('page', String(value))} />
    </>;
}
function LogUserPicker({ userId, change }: { userId: string; change: (id: string) => void }) {
    const tr = useText();
    const [open, setOpen] = useState(false);
    const [q, setQ] = useState('');
    const [revision, setRevision] = useState(0);
    const details = useRef<HTMLDetailsElement>(null);
    const users = useSectionData<AdminPageData<AdminUser>>(open ? `/admin/users?pageSize=20&q=${encodeURIComponent(q)}` : null, revision);
    const selected = useSectionData<{ data: AdminUserDetail }>(userId ? `/admin/users/${encodeURIComponent(userId)}` : null)?.data?.data;
    function pick(value: string) {
        change(value);
        if (details.current) details.current.open = false;
    }
    return <details ref={details} className="h-log-user-picker" onToggle={(event) => setOpen(event.currentTarget.open)}>
        <summary className="bank-button"><span>{userId ? selected?.fullName ?? tr("Đã chọn người dùng") : tr("Người dùng: Tất cả")}</span><BankIcon name="cDown" /></summary>
        <div className="bank-card bank-stack h-date-popup">
            <label className="h-field">{tr("Tìm người dùng")}<input type="search" value={q} onChange={(event) => setQ(event.target.value)} /></label>
            <button type="button" className="bank-text-link h-text-button h-start" onClick={() => pick('')}>{tr("Tất cả người dùng")}</button>
            <AdminLoad result={users} label={tr("Đang tải người dùng…")} retry={() => setRevision((n) => n + 1)} />
            <ul>{users?.data?.data.map((item) => <li key={item.id}><button type="button" aria-pressed={userId === item.id}
                onClick={() => pick(item.id)}>{item.fullName}<small>{item.email}</small></button></li>)}</ul>
        </div>
    </details>;
}

function LogTable({ query, auto, defaultOpen, noun, changePage }: {
    query: string; auto: boolean; defaultOpen: boolean; noun: string; changePage: (page: number) => void;
}) {
    const tr = useText();
    const [revision, setRevision] = useState(0);
    const [expanded, setExpanded] = useState<string | null | undefined>(undefined);
    const [pollError, setPollError] = useState('');
    const [copy, setCopy] = useState('');
    const result = useSectionData<AdminPageData<AdminLog>>(`/admin/logs?${query}`, revision, undefined, true);
    const list = result?.data;
    const expandedId = expanded === undefined && defaultOpen ? list?.data.find((row) => row.event === 'bank.sync' && row.detail)?.id : expanded;
    useEffect(() => {
        if (!auto || !list) return;
        let active = true;
        let polling = false;
        const baseline = new Set(list.data.map((item) => item.id));
        async function poll() {
            if (polling || document.visibilityState !== 'visible') return;
            polling = true;
            const params = new URLSearchParams(query);
            if (list?.data[0]) params.set('from', list.data[0].timestamp);
            try {
                const { status, body } = await apiGet(`/admin/logs?${params}`);
                if (!active) return;
                if (status !== 200) throw new Error(body?.error?.message ?? 'Không tự làm mới được nhật ký.');
                setPollError('');
                if ((body.data as AdminLog[]).some((row) => !baseline.has(row.id))) setRevision((n) => n + 1);
            } catch (e) { if (active) setPollError((e as Error).message); }
            finally { polling = false; }
        }
        const timer = window.setInterval(() => void poll(), 30_000);
        return () => { active = false; window.clearInterval(timer); };
    }, [auto, list, query]);
    async function copyDetails(id: string, value: string) {
        try { await navigator.clipboard.writeText(value); setCopy(id); }
        catch { setCopy('error'); }
    }
    return <section className="bank-card h-table-card">
        <AdminLoad result={result} label={tr("Đang tải nhật ký…")} retry={() => setRevision((n) => n + 1)} />
        {pollError && <AdminError error={pollError} retry={() => setRevision((n) => n + 1)} />}
        {list && <>
            <div className="h-table-scroll h-logs-scroll" tabIndex={0} aria-label={tr("Bảng nhật ký")}>
                <table className="h-table h-logs"><thead><tr>{[tr("Thời gian"), tr("Người dùng"), tr("Sự kiện"), tr("Mô tả"), 'IP', tr("Mức độ")]
                    .map((label) => <th key={label} scope="col">{tr(label)}</th>)}</tr></thead>
                    <tbody>{list.data.map((row) => {
                        const chat = row.event === 'chat.message';
                        const isOpen = expandedId === row.id && !chat;
                        return <Fragment key={row.id}><tr className={isOpen ? 'h-log-open' : undefined}>
                            <td><div className="bank-inline h-log-time">
                                <button type="button" className="bank-icon-button" aria-label={tr("{0} chi tiết sự kiện {1}", undefined, isOpen ? 'Thu gọn' : 'Mở', row.id)}
                                    disabled={chat || !row.detail} aria-expanded={isOpen} onClick={() => { setExpanded(isOpen ? null : row.id); setCopy(''); }}>
                                    <BankIcon name={isOpen ? 'chevronDown' : 'chevron'} /></button>
                                <time className="bank-mono" dateTime={row.timestamp}>{logTime(row.timestamp)}</time></div></td>
                            <td>{row.user?.email ?? tr("Hệ thống")}</td><td><span className="bank-badge">{logEvents[row.event] ?? row.event}</span></td>
                            <td>{adminLogDescription(row)}</td><td className="bank-mono">{maskAdminIp(row.ip)}</td>
                            <td><AdminBadge value={row.level} /></td>
                        </tr>
                            {isOpen && row.detail && <tr className="h-log-detail"><td colSpan={6}><div>
                                <div className="bank-between"><strong>{tr("Chi tiết yêu cầu / phản hồi")}</strong><button type="button" className="bank-text-link h-text-button"
                                    onClick={() => void copyDetails(row.id, requestDetails(row.detail!))}>{copy === row.id ? tr("Đã sao chép") : tr("Sao chép")}</button></div>
                                <pre className="bank-mono">{requestDetails(row.detail)}</pre>
                                {copy === 'error' && <p className="bank-error" role="status">{tr("Trình duyệt chưa cho phép sao chép. Bạn có thể chọn nội dung để sao chép.")}</p>}
                            </div></td></tr>}
                        </Fragment>;
                    })}</tbody>
                </table>
                {!list.data.length && <p className="h-load">{tr("Không có sự kiện trong khoảng lọc này.")}</p>}
            </div>
            <AdminPager meta={list.meta} change={changePage} noun={noun} numbered={false} visible={list.data.length} />
        </>}
    </section>;
}

function requestDetails(detail: NonNullable<AdminLog['detail']>) {
    const json = (value: unknown) => value == null ? '' : JSON.stringify(value, (key, item: unknown) =>
        /password|token$|secret|authorization|cookie|^otp$|account_?number|^content$/i.test(key) ? '[đã ẩn]' : item);
    const request = detail.request;
    const response = detail.response;
    const error = response?.error as { code?: string } | undefined;
    return [request && [request.method, request.path?.split('?')[0]].filter(Boolean).join(' '), json(request?.body),
        response && ['←', response.status, error?.code].filter(Boolean).join(' '), json(response?.body ?? (error?.code ? undefined : response?.error))]
        .filter(Boolean).join('\n');
}
