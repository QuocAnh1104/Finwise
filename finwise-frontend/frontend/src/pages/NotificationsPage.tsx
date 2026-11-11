import { useText } from '../accountState';
import { useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import type { MouseEvent } from 'react';
import { apiPost } from '../api';
import { useAlertBadge } from '../alertBadge';
import { alertIcons, alertTypes } from '../alerts';
import type { AlertType, Notification, NotificationList } from '../alerts';
import { AppShell } from '../components/AppShell';
import { BankIcon, IconBubble } from '../components/bankingUi';
import { DebtError, DebtHeading, DebtTitle } from '../components/DebtUi';
import { useSectionData } from '../sectionC';
import './sectionF.css';

const weeklyLabels: Record<AlertType, string> = {
    budget: 'Vượt ngân sách', anomaly: 'Giao dịch bất thường', reminder: 'Nhắc thanh toán', low_balance: 'Số dư thấp',
};

export default function NotificationsPage() {
    const tr = useText();
    const [params, setParams] = useSearchParams();
    const type = alertTypes.find(([key]) => key === params.get('type'))?.[0] ?? 'all';
    const page = Math.max(1, Math.trunc(Number(params.get('page'))) || 1);
    const [revision, setRevision] = useState(0);
    const [busy, setBusy] = useState(false);
    const [actionError, setActionError] = useState('');
    const lock = useRef(false);
    const navigate = useNavigate();
    const { update } = useAlertBadge();
    const query = new URLSearchParams({ page: String(page) });
    if (type !== 'all') query.set('type', type);
    const result = useSectionData<NotificationList>(`/notifications?${query}`, revision);
    const list = result?.data;
    const meta = list?.meta;
    const empty = meta?.totalAll === 0;
    const read = meta?.unreadCount === 0;
    const subtitle = empty ? tr('Thông báo mới sẽ xuất hiện ở đây') : read ? tr('Bạn đã đọc hết thông báo')
        : meta ? tr('{0} thông báo chưa đọc', '{0} unread notifications', meta.unreadCount) : undefined;

    function filter(nextType: AlertType | 'all', nextPage = 1) {
        const query = new URLSearchParams();
        if (nextType !== 'all') query.set('type', nextType);
        if (nextPage > 1) query.set('page', String(nextPage));
        setActionError('');
        setParams(query);
    }
    async function mark(path: string, target?: string) {
        if (lock.current) return;
        lock.current = true;
        setBusy(true);
        setActionError('');
        try {
            const { status, body } = await apiPost(path);
            if (status !== 200) throw new Error(body?.error?.message ?? 'Không đánh dấu được thông báo.');
            update(body?.data?.unreadCount);
            if (target) navigate(target);
            else setRevision((value) => value + 1);
        } catch (error) {
            setActionError((error as Error).message);
        } finally {
            lock.current = false;
            setBusy(false);
        }
    }
    function open(event: MouseEvent<HTMLAnchorElement>, item: Notification, target: string) {
        if (item.read || event.ctrlKey || event.metaKey || event.altKey || event.shiftKey || event.button !== 0) return;
        event.preventDefault();
        void mark(`/notifications/${encodeURIComponent(item.id)}/read`, target);
    }

    return <AppShell banking><div className="bank-page section-f">
        <DebtHeading title={tr("Thông báo")} subtitle={subtitle}>
            {meta && !empty && <button className="bank-button f-mark" type="button" disabled={read || busy}
                onClick={() => void mark('/notifications/read-all')}><BankIcon name={read ? 'fMarkDisabled' : 'fMark'} />{tr("Đánh dấu đã đọc tất cả")}</button>}
        </DebtHeading>
        {!result && <p className="bank-copy" role="status">{tr("Đang tải thông báo…")}</p>}
        {result?.error && <DebtError error={tr(result.error)} retry={() => setRevision((value) => value + 1)} />}
        {actionError && <DebtError error={actionError} />}
        {empty && <section className="bank-card bank-empty bank-stack f-empty">
            <IconBubble name="fEmpty" tone="neutral" size={72} />
            <h2>{tr("Chưa có thông báo nào")}</h2>
            <p className="bank-copy">{tr("Khi chi tiêu vượt ngân sách, có giao dịch bất thường hoặc sắp đến hạn thanh toán, bạn sẽ thấy ở đây.")}</p>
        </section>}
        {list && !empty && <>
            <nav className="bank-range f-filter" aria-label={tr("Lọc loại thông báo")}>
                <button type="button" aria-pressed={type === 'all'} onClick={() => filter('all')}>{tr("Tất cả · ")}{list.meta.countsByType.all}</button>
                {alertTypes.map(([key, label]) => <button key={key} type="button" aria-pressed={type === key} onClick={() => filter(key)}>{tr(label)}</button>)}
            </nav>
            <div className="f-grid f-notification-grid">
                <div className="f-groups" aria-busy={busy}>
                    {!list.data.some((group) => group.items.length) && <div className="bank-card bank-stack">
                        <h2>{tr("Không có thông báo thuộc loại này")}</h2>
                        <button className="bank-button" type="button" onClick={() => filter('all')}>{tr("Xem tất cả")}</button>
                    </div>}
                    {list.data.filter((group) => group.items.length).map((group) => <section key={group.group} className="f-group">
                        <h2>{tr(group.label)}</h2>
                        {group.items.map((item) => {
                            const target = item.target?.route;
                            const href = target && /^\/(?![/\\])/.test(target) ? target : undefined;
                            const content = <><IconBubble {...alertIcons[item.type]} size={40} />
                                <span className="f-notification-copy">
                                    <strong>{item.title}</strong><span>{item.body}</span>
                                    <time dateTime={item.createdAt}>{notificationTime(item.createdAt, group.group)}</time>
                                </span>
                                {!item.read && <span className="f-unread" role="img" aria-label={tr("Chưa đọc")} />}
                            </>;
                            return href ? <Link key={item.id} className="bank-card f-notification" to={href} onClick={(event) => open(event, item, href)}>
                                {content}<span className="f-tip" aria-hidden="true">{tr("Bấm để xem chi tiết")}</span>
                            </Link> : <button key={item.id} type="button" className="bank-card f-notification" disabled={item.read || busy}
                                onClick={() => void mark(`/notifications/${encodeURIComponent(item.id)}/read`)}>{content}</button>;
                        })}
                    </section>)}
                    {list.meta.totalPages > 1 && <div className="bank-between f-paging" aria-label={tr("Trang thông báo")}>
                        <button className="bank-button" type="button" disabled={page <= 1} onClick={() => filter(type, page - 1)}>{tr("Trang trước")}</button>
                        <span>Trang {page} / {list.meta.totalPages}</span>
                        <button className="bank-button" type="button" disabled={page >= list.meta.totalPages} onClick={() => filter(type, page + 1)}>Trang sau</button>
                    </div>}
                </div>
                <aside className="bank-stack">
                    <section className="bank-card bank-stack f-week">
                        <DebtTitle icon="calendar" small>{tr("Tuần này")}</DebtTitle>
                        <dl className="bank-details">
                            {alertTypes.filter(([key]) => key !== 'low_balance' || Boolean(list.meta.thisWeek[key]))
                                .map(([key]) => <div className="bank-between" key={key}><dt>{weeklyLabels[key]}</dt><dd>{list.meta.thisWeek[key] ?? 0}</dd></div>)}
                        </dl>
                    </section>
                    <nav className="bank-card f-shortcuts" aria-label={tr("Công cụ cảnh báo")}>
                        <Link className="bank-text-link" to="/alert-settings"><BankIcon name="fSettings" />{tr("Cài đặt cảnh báo")}<BankIcon name="fNext" /></Link>
                        <Link className="bank-text-link" to="/forecast"><BankIcon name="chart" />{tr("Dự báo chi tiêu tháng tới")}<BankIcon name="fNext" /></Link>
                    </nav>
                </aside>
            </div>
        </>}
    </div></AppShell>;
}

function notificationTime(value: string, group: string) {
    const date = new Date(value);
    if (group === 'today') {
        const minutes = Math.max(0, Math.floor((Date.now() - date.getTime()) / 60_000));
        return minutes < 1 ? 'Vừa xong' : minutes < 60 ? `${minutes} phút trước` : `${Math.floor(minutes / 60)} giờ trước`;
    }
    const day = `${String(date.getDate()).padStart(2, '0')}/${String(date.getMonth() + 1).padStart(2, '0')}`;
    const time = date.toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' });
    return `${day}, ${time}`;
}
