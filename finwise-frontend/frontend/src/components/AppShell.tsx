import type { CSSProperties, ReactNode } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { C } from './authStyles';
import { BankIcon } from './bankingUi';
import { FloatingChat } from './ChatPanel';
import { useAlertBadge } from '../alertBadge';
import { useAccount, useText } from '../accountState';
import { accountDisplayIdentity } from '../account';

export const BELL =
    'M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9M13.7 21a2 2 0 0 1-3.4 0';

export function Ico({ d, size = 20, color = 'currentColor' }: { d: string; size?: number; color?: string }) {
    return (
        <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke={color} strokeWidth={2} strokeLinecap="round" strokeLinejoin="round" style={{ flexShrink: 0 }}>
            <path d={d} />
        </svg>
    );
}

const NAV = [
    { label: 'Tổng quan', en: 'Overview', to: '/dashboard', icon: 'M3 3h7v9H3zM14 3h7v5h-7zM14 12h7v9h-7zM3 16h7v5H3z' },
    { label: 'Tài khoản', en: 'Accounts', to: '/accounts', icon: 'M3 10l9-6 9 6M5 10v8M9 10v8M15 10v8M19 10v8M3 20h18' },
    { label: 'Giao dịch', en: 'Transactions', to: '/transactions', icon: 'M7 16V4m0 0L3 8m4-4l4 4M17 8v12m0 0l4-4m-4 4l-4-4' },
    { label: 'Phân tích', en: 'Analytics', to: '/analytics', icon: 'M4 20V10M10 20V4M16 20v-7M22 20H2' },
    { label: 'Trợ lý AI', en: 'AI assistant', to: '/chat', icon: 'M12 3l2 5 5 2-5 2-2 5-2-5-5-2 5-2z' },
    { label: 'Quản lý nợ', en: 'Debts', to: '/debts', icon: 'M2 7h20v12H2zM2 11h20' },
    { label: 'Cảnh báo', en: 'Alerts', to: '/alerts', icon: BELL },
];

const BOTTOM_NAV = [
    { label: 'Hồ sơ', en: 'Profile', to: '/profile', icon: 'M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2M12 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8z' },
    { label: 'Cài đặt', en: 'Settings', to: '/settings', icon: 'M1 14h6M9 8h6M17 16h6' },
];

export function AppShell({
    children,
    userName = 'Minh Anh',
    initials = 'MA',
    banking = false,
    flush = false,
}: {
    children: ReactNode;
    userName?: string;
    initials?: string;
    banking?: boolean;
    flush?: boolean;
}) {
    const { count } = useAlertBadge();
    const { user, preferences } = useAccount();
    const alertCount = preferences.notifyInApp ? count : 0;
    const identity = accountDisplayIdentity(user);
    return (
        <div className={flush ? 'bank-shell d-shell' : banking ? 'bank-shell' : undefined} style={{ display: 'flex', minHeight: '100vh', background: C.pageBg }}>
            <Sidebar alertCount={alertCount} banking={banking} />
            <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column' }}>
                <TopBar alertCount={alertCount} userName={identity.name || userName}
                    initials={identity.initials || initials} avatar={user?.avatarUrl} banking={banking} />
                <main style={{ padding: flush ? 0 : 32, boxSizing: 'border-box' }}>{children}</main>
                {!flush && <FloatingChat />}
            </div>
        </div>
    );
}

const bankNavIcons: Record<string, string> = {
    '/dashboard': 'dashboard', '/accounts': 'bankNav', '/transactions': 'transactionsNav', '/analytics': 'analyticsNav',
    '/chat': 'aiNav', '/debts': 'debtNav', '/alerts': 'alertsNav', '/profile': 'userNav', '/settings': 'settingsNav',
};

function Sidebar({ alertCount, banking }: { alertCount: number; banking: boolean }) {
    const { pathname } = useLocation();
    const tr = useText();

    function item(n: { label: string; en: string; to: string; icon: string }, badge?: number) {
        const active = pathname === n.to || pathname.startsWith(`${n.to}/`)
            || (n.to === '/alerts' && ['/alert-settings', '/forecast'].includes(pathname));
        return (
            <Link
                key={n.to}
                aria-current={active ? 'page' : undefined}
                aria-label={tr(n.label, n.en)}
                to={n.to}
                style={{
                    display: 'flex',
                    alignItems: 'center',
                    gap: 12,
                    height: 40,
                    padding: '0 12px',
                    borderRadius: 6,
                    textDecoration: 'none',
                    background: active ? C.brandSubtle : 'transparent',
                    color: active ? 'var(--brand-text)' : C.textSecondary,
                    fontSize: 14,
                    fontWeight: active ? 600 : 500,
                }}
            >
                {banking ? <BankIcon name={active ? activeNavIcons[n.to] ?? bankNavIcons[n.to] : bankNavIcons[n.to]} /> : <Ico d={n.icon} color={active ? C.brand : C.textSecondary} />}
                <span className="shell-nav-label" style={{ flex: 1 }}>{tr(n.label, n.en)}</span>
                {badge ? (
                    <span style={{ background: 'var(--danger-solid)', color: 'var(--on-solid)', fontSize: 12, fontWeight: 500, minWidth: 18, height: 18, padding: '0 6px', borderRadius: 999, display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                        {badge}
                    </span>
                ) : null}
            </Link>
        );
    }

    return (
        <aside
            style={{
                width: 240,
                flexShrink: 0,
                background: 'var(--bg-surface)',
                borderRight: `1px solid ${C.borderDefault}`,
                padding: 16,
                display: 'flex',
                flexDirection: 'column',
                gap: 4,
                boxSizing: 'border-box',
                position: 'sticky',
                top: 0,
                height: '100vh',
            }}
        >
            <div style={{ display: 'flex', alignItems: 'center', gap: 10, height: 40, padding: '0 8px', marginBottom: 12 }}>
                <div style={{ width: 28, height: 28, borderRadius: 8, background: C.brand, display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                    <svg width="16" height="16" viewBox="0 0 24 24" fill="#ffffff">
                        <rect x="4" y="12" width="4" height="8" rx="1" />
                        <rect x="10" y="8" width="4" height="12" rx="1" />
                        <rect x="16" y="4" width="4" height="16" rx="1" />
                    </svg>
                </div>
                <span className="shell-brand-label" style={{ fontSize: 15, fontWeight: 600, color: C.text }}>Finwise</span>
            </div>

            {NAV.map((n) => item(n, n.to === '/alerts' ? alertCount : undefined))}
            <div style={{ flex: 1 }} />
            <div style={{ height: 1, background: C.borderDefault, margin: '4px 0' }} />
            {BOTTOM_NAV.map((n) => item(n))}
        </aside>
    );
}

const activeNavIcons: Record<string, string> = {
    '/transactions': 'cNavTx', '/analytics': 'cNavAnalytics', '/chat': 'dNav', '/debts': 'eNav',
    '/alerts': 'fNav', '/profile': 'gProfileNav', '/settings': 'gSettingsNav',
};

function TopBar({ alertCount, userName, initials, avatar, banking }: { alertCount: number; userName: string; initials: string; avatar?: string | null; banking: boolean }) {
    const navigate = useNavigate();
    const { user, preferences, savePreferences, loadingPreferences, savingPreferences } = useAccount();
    const tr = useText();
    const iconBtn: CSSProperties = {
        width: 36,
        height: 36,
        borderRadius: 6,
        border: 'none',
        background: 'transparent',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        position: 'relative',
        cursor: 'pointer',
        color: C.textSecondary,
    };
    return (
        <header
            style={{
                height: 64,
                background: 'var(--bg-surface)',
                borderBottom: `1px solid ${C.borderDefault}`,
                display: 'flex',
                alignItems: 'center',
                gap: 16,
                padding: '0 32px',
                boxSizing: 'border-box',
            }}
        >
            {banking ? <form className="bank-search shell-search" style={{ width: 380 }} onSubmit={(event) => {
                event.preventDefault();
                const query = String(new FormData(event.currentTarget).get('q') ?? '').trim();
                navigate(query ? `/transactions?q=${encodeURIComponent(query)}` : '/transactions');
            }}>
                <BankIcon name="search" />
                <input type="search" name="q" aria-label={tr('Tìm giao dịch toàn hệ thống', 'Search all transactions')} placeholder={tr('Tìm giao dịch, merchant…', 'Search transactions, merchants…')} />
            </form> : <div className="shell-search" style={{ display: 'flex', alignItems: 'center', gap: 8, height: 40, width: 380, padding: '0 12px', background: C.disabledBg, borderRadius: 6, boxSizing: 'border-box', color: 'var(--text-muted)', fontSize: 14 }}>
                <Ico d="M11 19a8 8 0 1 0 0-16 8 8 0 0 0 0 16zM21 21l-4.3-4.3" size={18} color="var(--text-muted)" />
                <span>{tr("Tìm giao dịch, merchant…")}</span>
            </div>}
            <div style={{ flex: 1 }} />
            <button type="button" style={iconBtn} aria-label={tr('Chủ đề', 'Theme')} aria-pressed={preferences.theme === 'dark'} disabled={loadingPreferences || savingPreferences}
                onClick={() => void savePreferences({ theme: preferences.theme === 'dark' ? 'light' : 'dark' }).catch(() => {})}>
                {banking ? <BankIcon name="sun" /> : <Ico d="M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10zM12 1v2M12 21v2M4.2 4.2l1.4 1.4M18.4 18.4l1.4 1.4M1 12h2M21 12h2M4.2 19.8l1.4-1.4M18.4 5.6l1.4-1.4" />}
            </button>
            <button type="button" style={iconBtn} aria-label={alertCount ? tr(`Thông báo · ${alertCount} chưa đọc`, `Notifications · ${alertCount} unread`) : tr('Thông báo', 'Notifications')} onClick={() => navigate('/alerts')}>
                {banking ? <BankIcon name="bell" /> : <Ico d={BELL} />}
                {alertCount > 0 && (
                    <span style={{ position: 'absolute', top: 2, right: 2, minWidth: 16, height: 16, padding: '0 4px', borderRadius: 999, background: 'var(--danger-solid)', color: 'var(--on-solid)', fontSize: 12, fontWeight: 500, display: 'flex', alignItems: 'center', justifyContent: 'center', boxSizing: 'border-box' }}>
                        {alertCount}
                    </span>
                )}
            </button>
            <div style={{ width: 1, height: 24, background: C.borderDefault }} />
            <details className="shell-user-menu" onBlur={(event) => {
                if (!event.currentTarget.contains(event.relatedTarget)) event.currentTarget.open = false;
            }} onKeyDown={(event) => {
                if (event.key !== 'Escape') return;
                event.currentTarget.open = false;
                event.currentTarget.querySelector('summary')?.focus();
            }}>
                <summary aria-label={tr('Menu tài khoản', 'Account menu')}>
                    <span className="shell-avatar">{avatar ? <img src={avatar} alt="" /> : initials}</span>
                    <span className="shell-user-label">{userName}</span>
                    {banking ? <BankIcon name="chevronDown" /> : <Ico d="M6 9l6 6 6-6" size={16} color={C.textSecondary} />}
                </summary>
                <nav className="bank-menu">
                    {user?.role === 'admin' && <Link to="/admin" onClick={(event) => event.currentTarget.closest('details')?.removeAttribute('open')}>
                        <BankIcon name="dashboard" />{tr('Quản trị hệ thống', 'System administration')}
                    </Link>}
                    {BOTTOM_NAV.map((item) => <Link key={item.to} to={item.to} onClick={(event) => event.currentTarget.closest('details')?.removeAttribute('open')}>
                        <BankIcon name={bankNavIcons[item.to]} />{tr(item.label, item.en)}
                    </Link>)}
                </nav>
            </details>
        </header>
    );
}
