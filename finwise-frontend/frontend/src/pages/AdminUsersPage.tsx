import { useText } from '../accountState';
import { useRef, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { adminDate, adminUserStatuses, formatAdminNumber as number } from '../admin';
import type { AdminPageData, AdminUser, AdminUserDetail, AdminUserStatus } from '../admin';
import { apiPatch } from '../api';
import { AdminBadge, AdminError, AdminExport, AdminHeading, AdminLoad, AdminPager } from '../components/AdminUi';
import { BankDialog, BankIcon } from '../components/bankingUi';
import { useSectionData } from '../sectionC';

type UserFilters = { q: string; status: string; registeredFrom: string; registeredTo: string };
const filtersOf = (params: URLSearchParams): UserFilters => ({
    q: params.get('q') ?? '', status: Object.hasOwn(adminUserStatuses, params.get('status') ?? '') ? params.get('status')! : 'all',
    registeredFrom: params.get('registeredFrom') ?? '', registeredTo: params.get('registeredTo') ?? '',
});
const filterQuery = (values: UserFilters) => new URLSearchParams(Object.entries(values).filter(([key, value]) => value && !(key === 'status' && value === 'all')));
const actionName = (next: AdminUserStatus) => next === 'active' ? 'Kích hoạt' : next === 'locked' ? 'Khóa' : 'Vô hiệu hóa';
const defaultStatus = (current: AdminUserStatus): AdminUserStatus => current === 'active' ? 'inactive' : 'active';
const selectable = (user: AdminUser) => user.role !== 'admin' && user.id !== 'admin_01';

export default function AdminUsersPage() {
    const tr = useText();
    const [params, setParams] = useSearchParams();
    const filters = filtersOf(params);
    const page = Math.max(1, Number(params.get('page')) || 1);
    const [revision, setRevision] = useState(0);
    const [selected, setSelected] = useState<string | null>(null);
    const [pending, setPending] = useState<AdminUser | null>(null);
    const [notice, setNotice] = useState('');
    const query = filterQuery(filters);
    const listQuery = new URLSearchParams(query);
    listQuery.set('page', String(page)); listQuery.set('pageSize', '20');
    const invalidDates = Boolean(filters.registeredFrom && filters.registeredTo && filters.registeredFrom > filters.registeredTo);
    const list = useSectionData<AdminPageData<AdminUser>>(invalidDates ? null : `/admin/users?${listQuery}`, revision);
    const total = useSectionData<AdminPageData<AdminUser>>('/admin/users?pageSize=1', revision)?.data?.meta?.total;
    const active = useSectionData<AdminPageData<AdminUser>>('/admin/users?status=active&pageSize=1', revision)?.data?.meta?.total;
    const retry = () => setRevision((n) => n + 1);

    function update(patch: Partial<UserFilters>, nextPage = 1) {
        const next = filterQuery({ ...filters, ...patch });
        if (nextPage > 1) next.set('page', String(nextPage));
        setParams(next, { replace: true });
        setNotice('');
    }
    return <>
        <AdminHeading title={tr("Quản lý người dùng")} description={total === undefined ? undefined
            : tr("{0} người dùng{1}", undefined, number(total), active === undefined ? '' : ` · ${number(active)} đang hoạt động`)}>
            <AdminExport path={`/admin/users/export?${query}`} fileName="finwise-nguoi-dung.csv" disabled={invalidDates}>{tr("Xuất danh sách")}</AdminExport>
        </AdminHeading>
        <div className="bank-actions h-users-filters">
            <label className="bank-search h-table-search"><BankIcon name="search" />
                <input type="search" aria-label={tr("Tìm theo tên hoặc email")} placeholder={tr("Tìm theo tên hoặc email")} value={filters.q}
                    onChange={(event) => update({ q: event.target.value })} /></label>
            <div className="bank-range h-chips" aria-label={tr("Trạng thái người dùng")}>
                {Object.entries({ all: tr("Tất cả"), ...adminUserStatuses }).map(([value, label]) => <button type="button" key={value} aria-pressed={filters.status === value}
                    onClick={() => update({ status: value })}>{tr(label)}</button>)}
            </div>
            <UserDates key={`${filters.registeredFrom}:${filters.registeredTo}`} filters={filters} update={update} />
        </div>
        {notice && <p className="bank-income" role="status">{tr(notice)}</p>}
        {invalidDates ? <AdminError error={tr("Ngày bắt đầu phải trước hoặc bằng ngày kết thúc.")} /> : <AdminLoad result={list} label={tr("Đang tải người dùng…")} retry={retry} />}
        {list?.data && <section className="bank-card h-table-card">
            <div className="h-table-scroll h-users-scroll" tabIndex={0} aria-label={tr("Bảng người dùng")} key={listQuery.toString()}>
                <table className="h-table h-users"><thead><tr>{[tr("Người dùng"), tr("Ngày đăng ký"), tr("Tài khoản NH"), tr("Trạng thái"), tr("Hành động")]
                    .map((label) => <th key={label} scope="col">{tr(label)}</th>)}</tr></thead>
                    <tbody>{list.data.data.map((item) => <tr key={item.id}>
                        <td><div className="bank-inline"><UserInitials name={item.fullName} /><div className="h-user-name">
                            <strong>{item.fullName}</strong><small>{item.email}</small></div></div></td>
                        <td>{item.createdAt.slice(5, 7)}/{item.createdAt.slice(0, 4)}</td>
                        <td>{number(item.bankAccountCount)}</td><td><AdminBadge value={item.status} /></td>
                        <td><div className="bank-actions h-row-actions">
                            <button type="button" className="bank-text-link h-text-button" onClick={() => setSelected(item.id)}
                                aria-label={tr("Xem chi tiết {0}", undefined, item.fullName)}>{tr("Xem chi tiết")}</button>
                            {selectable(item) && <button type="button" className="bank-button" onClick={() => setPending(item)}
                                aria-label={`${tr(actionName(defaultStatus(item.status)))} ${item.fullName}`}>{tr(actionName(defaultStatus(item.status)))}</button>}
                        </div></td>
                    </tr>)}</tbody>
                </table>
                {!list.data.data.length && <div className="bank-stack h-load"><p>{tr("Không tìm thấy người dùng phù hợp.")}</p>
                    {query.size > 0 && <button type="button" className="bank-button h-start" onClick={() => update({ q: '', status: 'all', registeredFrom: '', registeredTo: '' })}>{tr("Xóa bộ lọc")}</button>}</div>}
            </div>
            <AdminPager meta={list.data.meta} change={(next) => update({}, next)} noun={tr("người dùng")} />
        </section>}
        {selected && <UserDetail id={selected} revision={revision} retry={retry} close={() => setSelected(null)} change={setPending} />}
        {pending && <UserStatusDialog user={pending} close={() => setPending(null)} saved={(status) => {
            setNotice(tr("Đã {0} tài khoản {1}.", undefined, tr(actionName(status)).toLowerCase(), pending.fullName));
            setPending(null); retry();
        }} />}
    </>;
}

function UserDates({ filters, update }: { filters: UserFilters; update: (patch: Partial<UserFilters>) => void }) {
    const tr = useText();
    const [from, setFrom] = useState(filters.registeredFrom);
    const [to, setTo] = useState(filters.registeredTo);
    const details = useRef<HTMLDetailsElement>(null);
    const invalid = Boolean(from && to && from > to);
    return <details className="h-date-filter" ref={details}>
        <summary className="bank-button"><BankIcon name="cCalendar" />{tr("Ngày đăng ký")}{(filters.registeredFrom || filters.registeredTo) && <span className="h-filter-dot" aria-label={tr("Đang lọc")} />}<BankIcon name="cDown" /></summary>
        <form className="bank-card bank-stack h-date-popup" onSubmit={(event) => {
            event.preventDefault(); if (invalid) return;
            update({ registeredFrom: from, registeredTo: to });
            if (details.current) details.current.open = false;
        }}>
            <label className="h-field">{tr("Từ ngày")}<input type="date" value={from} max={to || undefined} onChange={(event) => setFrom(event.target.value)} /></label>
            <label className="h-field">{tr("Đến ngày")}<input type="date" value={to} min={from || undefined} onChange={(event) => setTo(event.target.value)} /></label>
            <div className="bank-actions bank-actions--end">
                <button type="button" className="bank-button" onClick={() => {
                    setFrom(''); setTo(''); update({ registeredFrom: '', registeredTo: '' });
                    if (details.current) details.current.open = false;
                }}>{tr("Xóa ngày")}</button>
                <button type="submit" className="bank-button bank-button--primary" disabled={invalid}>{tr("Áp dụng")}</button>
            </div>
        </form>
    </details>;
}

function UserInitials({ name, large }: { name: string; large?: boolean }) {
    const names = name.trim().split(/\s+/);
    const initials = `${names[0]?.[0] ?? ''}${names.length > 1 ? names.at(-1)?.[0] ?? '' : ''}`.toLocaleUpperCase();
    return <span className={`shell-avatar h-user-avatar${large ? ' h-user-avatar-large' : ''}`}>{initials}</span>;
}
function UserDetail({ id, revision, retry, close, change }: { id: string; revision: number; retry: () => void; close: () => void; change: (user: AdminUser) => void }) {
    const tr = useText();
    const result = useSectionData<{ data: AdminUserDetail }>(`/admin/users/${encodeURIComponent(id)}`, revision);
    const user = result?.data?.data;
    const activity = user?.lastActiveAt ? new Date(user.lastActiveAt) : null;
    return <BankDialog label={tr("Chi tiết người dùng")} onClose={close} className="h-user-dialog">
        <header className="bank-between">
            {user ? <div className="bank-inline"><UserInitials name={user.fullName} large />
                <div><h2>{user.fullName}</h2><div className="bank-actions"><AdminBadge value={user.status} />
                    <span className="bank-badge">{user.role === 'admin' ? tr("Quản trị viên") : tr("Người dùng")}</span></div></div></div> : <h2>{tr("Chi tiết người dùng")}</h2>}
            <button type="button" className="bank-text-link h-text-button" onClick={close}><BankIcon name="hClose" />{tr("Đóng")}</button>
        </header>
        <hr className="bank-rule" />
        <AdminLoad result={result} label={tr("Đang tải chi tiết…")} retry={retry} />
        {user && <dl className="h-user-details">
            <div><dt>Email</dt><dd>{user.email}</dd></div>
            <div><dt>{tr("Số điện thoại")}</dt><dd>{user.phone || '—'}</dd></div>
            <div><dt>{tr("Ngày đăng ký")}</dt><dd>{adminDate(user.createdAt)}</dd></div>
            <div><dt>{tr("Tài khoản ngân hàng kết nối")}</dt><dd>{user.bankConnections.length}{user.bankConnections.length > 0
                ? ` (${user.bankConnections.map((item) => item.institutionName).join(', ')})` : ''}</dd></div>
            <div><dt>{tr("Số hội thoại AI")}</dt><dd>{number(user.conversationCount)}</dd></div>
            <div><dt>{tr("Hoạt động gần nhất")}</dt><dd>{activity?.toLocaleString('vi-VN', { dateStyle: 'short', timeStyle: 'short' }) ?? '—'}</dd></div>
        </dl>}
        <hr className="bank-rule" />
        <footer className="bank-actions bank-actions--end">
            {user && selectable(user) && <button type="button" className="bank-button" onClick={() => change(user)}>{tr("{0} tài khoản", undefined, tr(actionName(defaultStatus(user.status))))}</button>}
            <button type="button" className="bank-button bank-button--primary" onClick={close}>{tr("Đóng")}</button>
        </footer>
    </BankDialog>;
}
function UserStatusDialog({ user, close, saved }: { user: AdminUser; close: () => void; saved: (status: AdminUserStatus) => void }) {
    const tr = useText();
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState('');
    const [reason, setReason] = useState('');
    const [next, setNext] = useState(() => defaultStatus(user.status));
    const action = tr(actionName(next));
    const label = tr("{0} tài khoản", undefined, action);
    const deactivating = next !== 'active';
    const needsReason = next === 'locked';
    async function submit() {
        if (busy || (needsReason && !reason.trim())) return;
        setBusy(true); setError('');
        try {
            const { status, body } = await apiPatch(`/admin/users/${encodeURIComponent(user.id)}/status`, {
                status: next, ...(reason.trim() ? { reason: reason.trim() } : {}),
            });
            if (status !== 200) throw new Error(body?.error?.message ?? 'Không cập nhật được trạng thái.');
            saved(next);
        } catch (e) { setError((e as Error).message); }
        finally { setBusy(false); }
    }
    return <BankDialog label={label} onClose={close} busy={busy}>
        <h2>{label}</h2><p>{user.fullName} · {user.email}</p>
        <label className="h-field">{tr('Trạng thái mới', 'New status')}
            <select value={next} disabled={busy} onChange={(event) => { setNext(event.target.value as AdminUserStatus); setError(''); }}>
                {(Object.keys(adminUserStatuses) as AdminUserStatus[]).filter((status) => status !== user.status)
                    .map((status) => <option key={status} value={status}>{tr(adminUserStatuses[status])}</option>)}
            </select>
        </label>
        {deactivating && <p>{tr("Các phiên đăng nhập của tài khoản này sẽ kết thúc.")}</p>}
        <label className="h-field">{needsReason ? tr('Lý do khóa (bắt buộc)', 'Reason for locking (required)') : tr("Lý do (tùy chọn)")}
            <input value={reason} maxLength={500} disabled={busy} required={needsReason} onChange={(event) => setReason(event.target.value)} />
        </label>
        {error && <AdminError error={tr(error)} />}
        <footer className="bank-actions bank-actions--end">
            <button type="button" className="bank-button" onClick={close} disabled={busy}>{tr("Hủy")}</button>
            <button type="button" className={`bank-button bank-button--${deactivating ? 'danger' : 'primary'}`} onClick={() => void submit()} disabled={busy || (needsReason && !reason.trim())}>{action}</button>
        </footer>
    </BankDialog>;
}
