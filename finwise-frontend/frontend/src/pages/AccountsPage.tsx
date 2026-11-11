import { useText } from '../accountState';
import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { apiDelete } from '../api';
import { accountLabel, accountType, money, readBankData, refreshBankAccount, syncAge } from '../banking';
import type { AccountList, BankAccount, BankConnection } from '../banking';
import { AppShell } from '../components/AppShell';
import { BankIcon, DisconnectDialog, IconBubble, StatusBadge } from '../components/bankingUi';

const colors = ['#2e5fd0', '#14877f', '#d58a0c', '#db6a4b', '#7e8f3a'];
const accountPath = (id: string) => `/accounts/${encodeURIComponent(id)}`;

async function loadAccounts() {
    const [list, connections, balance] = await Promise.all([
        readBankData<AccountList>('/accounts'),
        readBankData<BankConnection[]>('/bank-connections'),
        readBankData<{ balance?: { changePercent: number } }>('/dashboard').catch(() => null),
    ]);
    return { ...list, connections, change: balance?.balance?.changePercent };
}

export default function AccountsPage() {
    const tr = useText();
    const [data, setData] = useState<Awaited<ReturnType<typeof loadAccounts>> | null>(null);
    const [loadAttempt, setLoadAttempt] = useState(0);
    const [error, setError] = useState('');
    const [notice, setNotice] = useState('');
    const [menuFor, setMenuFor] = useState<string | null>(null);
    const [pending, setPending] = useState<BankAccount | null>(null);
    const [busy, setBusy] = useState(false);
    const [dialogError, setDialogError] = useState('');

    useEffect(() => {
        let active = true;
        loadAccounts().then((result) => { if (active) setData(result); })
            .catch((e: Error) => { if (active) setError(e.message); });
        return () => { active = false; };
    }, [loadAttempt]);

    useEffect(() => {
        if (!menuFor) return;
        const close = () => setMenuFor(null);
        const onKey = (event: KeyboardEvent) => { if (event.key === 'Escape') close(); };
        document.addEventListener('click', close);
        document.addEventListener('keydown', onKey);
        return () => {
            document.removeEventListener('click', close);
            document.removeEventListener('keydown', onKey);
        };
    }, [menuFor]);

    const accounts = data?.accounts ?? [];
    const connectionFor = (account: BankAccount) => data?.connections.find((connection) =>
        connection.id === account.connectionId || connection.accountIds.includes(account.id));
    const lastSync = accounts.map((account) => account.lastSyncedAt).filter(Boolean)
        .sort((a, b) => Date.parse(b!) - Date.parse(a!))[0];

    async function refresh(account: BankAccount) {
        setMenuFor(null);
        setBusy(true);
        setError('');
        setNotice('');
        try {
            await refreshBankAccount(account.id);
            setData(await loadAccounts());
            setNotice(`Đã làm mới số dư ${accountLabel(account)}.`);
        } catch (e) {
            setError((e as Error).message);
        } finally {
            setBusy(false);
        }
    }

    async function disconnect() {
        if (!pending || busy) return;
        const connection = connectionFor(pending);
        if (!connection) {
            setDialogError('Không tìm thấy kết nối của tài khoản này.');
            return;
        }
        setBusy(true);
        setDialogError('');
        setError('');
        setNotice('');
        try {
            const result = await apiDelete(`/bank-connections/${encodeURIComponent(connection.id)}`);
            if (result.status !== 204) throw new Error(result.body?.error?.message || 'Ngắt kết nối không thành công. Vui lòng thử lại.');
            setPending(null);
            try {
                setData(await loadAccounts());
                setNotice(`Đã ngắt kết nối ${connection.institutionName}.`);
            } catch {
                setData(null);
                setError('Đã ngắt kết nối. Vui lòng tải lại danh sách tài khoản.');
            }
        } catch (e) {
            setDialogError((e as Error).message);
        } finally {
            setBusy(false);
        }
    }

    return <AppShell banking>
        <div className="bank-page">
            <header className="bank-heading bank-between">
                <div>
                    <h1>{tr("Tài khoản ngân hàng")}</h1>
                    {data && <p>{accounts.length
                        ? tr("{0} tài khoản đã kết nối{1}", undefined, accounts.length, lastSync ? tr(" · Cập nhật {0}", undefined, syncAge(lastSync, tr)) : '')
                        : tr("Chưa có tài khoản nào được kết nối")}</p>}
                </div>
                <Link className="bank-button bank-button--primary" to="/accounts/connect"><BankIcon name="connectPlus" />{tr("Kết nối mới")}</Link>
            </header>
            {error && <div className="bank-inline" role="alert">
                <span className="bank-error">{tr(error)}</span>
                {!data && <button className="bank-button" onClick={() => { setError(''); setLoadAttempt((n) => n + 1); }}>{tr("Tải lại")}</button>}
            </div>}
            {notice && <p className="bank-copy" role="status">{tr(notice)}</p>}
            {!data && !error && <p role="status">{tr("Đang tải tài khoản…")}</p>}
            {data && !accounts.length && <div className="bank-card bank-stack bank-empty">
                <IconBubble name="emptyBank" tone="neutral" size={72} />
                <h2>{tr("Chưa có tài khoản nào được kết nối")}</h2>
                <p className="bank-copy">{tr("Kết nối tài khoản ngân hàng để Finwise tự động đồng bộ số dư và giao dịch. Chúng tôi chỉ đọc dữ liệu, không thể chuyển tiền.")}</p>
                <Link className="bank-button bank-button--primary" to="/accounts/connect">{tr("Kết nối ngân hàng đầu tiên")}</Link>
            </div>}
            {data && accounts.length > 0 && <div className="bank-two-columns">
                <section className="bank-card bank-stack">
                    <strong className="bank-inline"><IconBubble name="wallet" size={28} />{tr("Tổng số dư")}</strong>
                    <div>
                        <div className="bank-mono bank-amount">{money(data.totalBalance)}</div>
                        {data.change != null && <p className={`bank-inline bank-muted ${data.change >= 0 ? 'bank-income' : 'bank-error'}`}>
                            {data.change >= 0 && <BankIcon name="trend" />}
                            {data.change > 0 ? '+' : ''}{data.change.toLocaleString('vi-VN')}{tr("% so với tháng trước")}</p>}
                    </div>
                    <hr className="bank-rule" />
                    <p className="bank-muted">{tr("Phân bổ theo tài khoản")}</p>
                    <div className="bank-allocation" aria-hidden="true">
                        {accounts.map((account, i) => <span key={account.id} style={{
                            width: `${Math.max(0, Math.min(100, account.sharePercent ?? 0))}%`,
                            background: colors[i % colors.length],
                        }} />)}
                    </div>
                    {accounts.map((account, i) => <div key={account.id} className="bank-between bank-copy">
                        <span className="bank-inline"><span className="bank-allocation-dot" style={{ background: colors[i % colors.length] }} />
                            <Link className="bank-account-link" to={accountPath(account.id)}>{accountLabel(account)}</Link>
                        </span>
                        <strong>{Math.round(account.sharePercent ?? 0)}%</strong>
                    </div>)}
                </section>
                <div className="bank-stack" style={{ gap: 24 }}>
                    {data.alerts.map((alert) => <div key={alert.connectionId} className="bank-banner">
                        <BankIcon name="bankWarning" />
                        <span>{alert.message.replace(/\.$/, '')}{tr(" để tiếp tục đồng bộ giao dịch.")}</span>
                        <Link className="bank-text-link" to={`/accounts/connect?connectionId=${encodeURIComponent(alert.connectionId)}`}>{tr("Kết nối lại")}</Link>
                    </div>)}
                    <div className="bank-account-grid">
                        {accounts.map((account) => {
                            const open = menuFor === account.id;
                            return <article key={account.id} className="bank-card bank-account-tile">
                                <div className="bank-between">
                                    <Link className="bank-inline bank-account-link bank-account-tile-link" to={accountPath(account.id)}>
                                        <IconBubble name="bankCard" size={40} />
                                        <div><h2>{account.institutionName}</h2><span className="bank-muted">{accountType(account)}{account.mask && ` · ****${account.mask}`}</span></div>
                                    </Link>
                                    <button className="bank-icon-button" type="button" aria-label={tr("Tùy chọn {0}", undefined, accountLabel(account))} aria-expanded={open}
                                        onClick={(event) => { event.stopPropagation(); setMenuFor(open ? null : account.id); }}>
                                        <BankIcon name="dots" />
                                    </button>
                                </div>
                                <div>
                                    <div className="bank-muted">{tr("Số dư khả dụng")}</div>
                                    <span className="bank-amount bank-mono">{money(account.availableBalance ?? account.currentBalance)}</span>
                                </div>
                                <StatusBadge account={account} showAge />
                                {open && <div className="bank-menu">
                                    <Link to={`/transactions?accountId=${encodeURIComponent(account.id)}`}><BankIcon name="menuTransactions" />{tr("Xem giao dịch")}</Link>
                                    <button disabled={busy} onClick={() => void refresh(account)}><BankIcon name="menuRefresh" />{tr("Làm mới số dư")}</button>
                                    <button className="bank-menu-danger" disabled={busy || !connectionFor(account)} onClick={() => { setDialogError(''); setPending(account); }}>
                                        <BankIcon name="menuTrash" />{tr("Ngắt kết nối")}</button>
                                </div>}
                            </article>;
                        })}
                        <Link className="bank-add-tile" to="/accounts/connect">
                            <IconBubble name="addBank" tone="neutral" size={40} />
                            <strong>{tr("Kết nối thêm ngân hàng")}</strong>
                            <span className="bank-muted">{tr("Đồng bộ qua Plaid, chỉ đọc dữ liệu")}</span>
                        </Link>
                    </div>
                </div>
            </div>}
        </div>
        {pending && <DisconnectDialog account={pending} count={connectionFor(pending)?.accountIds.length ?? 1} busy={busy}
            error={tr(dialogError)} onClose={() => setPending(null)} onConfirm={() => void disconnect()} />}
    </AppShell>;
}
