import { useEffect, useRef, useState } from 'react';
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { useAccount, useText } from '../accountState';
import { accountDisplayIdentity } from '../account';
import { adminLogDescription, logEvents } from '../admin';
import type { AdminLog, AdminPageData } from '../admin';
import { apiPost, USE_MOCK } from '../api';
import { BankIcon } from '../components/bankingUi';
import { AdminError, AdminLoad } from '../components/AdminUi';
import { useSectionData } from '../sectionC';

const items = [
    { to: '/admin', label: 'Thống kê hệ thống', icon: 'dashboard' },
    { to: '/admin/users', label: 'Người dùng', icon: 'hNavUsers', active: 'hNavUsersActive' },
    { to: '/admin/rag', label: 'Nội dung RAG', icon: 'hNavRag', active: 'hNavRagActive' },
    { to: '/admin/logs', label: 'Nhật ký hoạt động', icon: 'hNavLogs', active: 'hNavLogsActive' },
];

export default function AdminLayout() {
    const tr = useText();
    const { user, loading, profileError, reload, preferences, loadingPreferences, savingPreferences, savePreferences } = useAccount();
    const { pathname } = useLocation();
    const navigate = useNavigate();
    const [error, setError] = useState('');
    const [loggingOut, setLoggingOut] = useState(false);
    if (loading && !user) return <main className="h-access" role="status">{tr("Đang xác minh quyền quản trị…")}</main>;
    if (user?.role !== 'admin') return <main className="h-access bank-stack">
        <h1>{tr("Khu vực quản trị")}</h1>
        {profileError && !USE_MOCK ? <AdminError error={profileError} retry={reload} /> : <p>{tr("Đăng nhập bằng tài khoản quản trị để tiếp tục.")}</p>}
        <div className="bank-actions"><Link className="bank-button bank-button--primary" to="/login">{tr("Đăng nhập")}</Link>
            <Link className="bank-button" to="/dashboard">{tr("Về ứng dụng")}</Link></div>
    </main>;
    const identity = accountDisplayIdentity(user);
    async function logout() {
        setError(''); setLoggingOut(true);
        try {
            const { status, body } = await apiPost('/auth/logout');
            if (status !== 204) throw new Error(body?.error?.message ?? 'Không đăng xuất được.');
            window.location.replace('/login');
        } catch (e) { setError((e as Error).message); setLoggingOut(false); }
    }
    return <div className="h-shell">
        <aside className="h-sidebar">
            <div className="h-brand"><span className="h-logomark" aria-hidden="true"><i /><i /><i /></span>
                <strong>Finwise</strong><span className="bank-badge">Admin</span></div>
            <nav aria-label={tr("Quản trị hệ thống")}>{items.map((item) => <NavLink key={item.to} end={item.to === '/admin'} to={item.to}
                aria-label={tr(item.label)} className={({ isActive }) => isActive || (item.to === '/admin/rag' && pathname === '/admin/chatbot-config') ? 'h-nav-active' : undefined}>
                {({ isActive }) => <><BankIcon name={isActive || (item.to === '/admin/rag' && pathname === '/admin/chatbot-config') ? item.active ?? item.icon : item.icon} /><span>{tr(item.label)}</span></>}
            </NavLink>)}</nav>
            <Link className="h-app-link" to="/dashboard" aria-label={tr("Về ứng dụng")}><BankIcon name="hBack" /><span>{tr("Về ứng dụng")}</span></Link>
        </aside>
        <div className="h-content">
            <header className="h-topbar">
                <form className="bank-search h-global-search" onSubmit={(event) => {
                    event.preventDefault();
                    const query = String(new FormData(event.currentTarget).get('q') ?? '').trim();
                    const to = pathname.startsWith('/admin/rag') || pathname === '/admin/chatbot-config' ? '/admin/rag' : '/admin/users';
                    navigate(query ? `${to}?q=${encodeURIComponent(query)}` : to);
                }}><BankIcon name="search" /><input type="search" name="q" aria-label={tr("Tìm người dùng, tài liệu")} placeholder={tr("Tìm người dùng, tài liệu…")} /></form>
                <div className="h-top-actions">
                    <button type="button" className="bank-icon-button" aria-label={tr("Chủ đề")} aria-pressed={preferences.theme === 'dark'}
                        disabled={loadingPreferences || savingPreferences} onClick={() => {
                            setError('');
                            void savePreferences({ theme: preferences.theme === 'dark' ? 'light' : 'dark' }).catch((e: Error) => setError(e.message));
                        }}><BankIcon name="sun" /></button>
                    <AdminNotifications />
                    <i className="h-top-rule" aria-hidden="true" />
                    <details className="shell-user-menu" onBlur={(event) => { if (!event.currentTarget.contains(event.relatedTarget)) event.currentTarget.open = false; }}
                        onKeyDown={(event) => { if (event.key === 'Escape') { event.currentTarget.open = false; event.currentTarget.querySelector('summary')?.focus(); } }}>
                        <summary aria-label={tr("Menu quản trị viên")}><span className="shell-avatar">
                            {user.avatarUrl ? <img src={user.avatarUrl} alt="" /> : identity.initials}
                        </span><span className="h-admin-name">{tr(identity.name)}</span><BankIcon name="chevronDown" /></summary>
                        <div className="bank-menu">
                            <Link to="/dashboard"><BankIcon name="hBack" />{tr("Về ứng dụng")}</Link>
                            <button type="button" disabled={loggingOut} onClick={() => void logout()}><BankIcon name="gLogout" />{tr("Đăng xuất")}</button>
                        </div>
                    </details>
                </div>
            </header>
            <main className="bank-page section-h">{error && <AdminError error={tr(error)} />}<Outlet /></main>
        </div>
    </div>;
}

function AdminNotifications() {
    const tr = useText();
    const details = useRef<HTMLDetailsElement>(null);
    const [open, setOpen] = useState(false);
    const [revision, setRevision] = useState(0);
    const result = useSectionData<AdminPageData<AdminLog>>(open ? '/admin/logs?level=error&page=1&pageSize=3' : null, revision);
    const logs = result?.data?.data;

    useEffect(() => {
        if (!open) return;
        function closeOutside(event: PointerEvent) {
            const element = details.current;
            if (element && event.target instanceof Node && !element.contains(event.target)) element.open = false;
        }
        document.addEventListener('pointerdown', closeOutside);
        return () => document.removeEventListener('pointerdown', closeOutside);
    }, [open]);

    return <details ref={details} className="h-notifications" onToggle={(event) => {
        const expanded = event.currentTarget.open;
        setOpen(expanded);
        if (expanded) setRevision((value) => value + 1);
    }} onBlur={(event) => {
        if (event.relatedTarget && !event.currentTarget.contains(event.relatedTarget)) event.currentTarget.open = false;
    }} onKeyDown={(event) => {
        if (event.key === 'Escape' && event.currentTarget.open) {
            event.currentTarget.open = false;
            event.currentTarget.querySelector('summary')?.focus();
        }
    }}>
        <summary className="bank-icon-button" aria-label={tr("Thông báo hệ thống")} title={tr("Thông báo hệ thống")}><BankIcon name="bell" /></summary>
        <section className="bank-card bank-stack h-notification-panel" aria-labelledby="h-notification-heading">
            <h2 id="h-notification-heading">{tr("Thông báo hệ thống")}</h2>
            <AdminLoad result={result} label={tr("Đang tải lỗi gần đây…")} retry={() => setRevision((value) => value + 1)} />
            {logs?.length === 0 && <p className="bank-copy">{tr("Chưa có lỗi hệ thống.")}</p>}
            {Boolean(logs?.length) && <ul>
                {logs?.map((log) => <li key={log.id}>
                    <div className="bank-between"><strong>{logEvents[log.event] ?? log.event}</strong>
                        <time className="bank-muted" dateTime={log.timestamp}>{new Date(log.timestamp).toLocaleString('vi-VN', { dateStyle: 'short', timeStyle: 'short' })}</time></div>
                    <p className="bank-copy">{adminLogDescription(log)}</p>
                </li>)}
            </ul>}
            <Link className="bank-text-link h-start" to="/admin/logs?level=error" onClick={() => {
                if (details.current) details.current.open = false;
            }}>{tr("Xem nhật ký lỗi")}</Link>
        </section>
    </details>;
}
