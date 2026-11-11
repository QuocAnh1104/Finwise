import { useText } from '../accountState';
import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { apiDelete, apiGet } from '../api';
import { accountType, dateLabel, money, readBankData, refreshBankAccount, signedMoney, transactionIcon } from '../banking';
import type { BankAccount, BankConnection, Transaction } from '../banking';
import { AppShell } from '../components/AppShell';
import { BankIcon, DisconnectDialog, IconBubble, StatusBadge } from '../components/bankingUi';

const ranges = ['7d', '30d', '90d'] as const;
type Range = typeof ranges[number];
type History = { points: { date: string; balance: number }[]; changePercent: number | null };
type Detail = { account: BankAccount; switchList: BankAccount[] };

export default function AccountDetailPage() {
    const { accountId } = useParams();
    return <AccountDetail key={accountId} id={accountId!} />;
}

function AccountDetail({ id }: { id: string }) {
    const tr = useText();
    const navigate = useNavigate();
    const path = `/accounts/${encodeURIComponent(id)}`;
    const transactionsPath = `/transactions?accountId=${encodeURIComponent(id)}`;
    const [detail, setDetail] = useState<Detail | null>(null);
    const [connection, setConnection] = useState<BankConnection | null>(null);
    const [range, setRange] = useState<Range>('30d');
    const [history, setHistory] = useState<{ range: Range; data: History } | null>(null);
    const [historyError, setHistoryError] = useState<{ range: Range; message: string } | null>(null);
    const [totals, setTotals] = useState<{ income: number; expense: number } | null>(null);
    const [attempt, setAttempt] = useState(0);
    const [open, setOpen] = useState(false);
    const [error, setError] = useState('');
    const [notice, setNotice] = useState('');
    const [confirm, setConfirm] = useState(false);
    const [dialogError, setDialogError] = useState('');
    const [busy, setBusy] = useState(false);

    useEffect(() => {
        let active = true;
        readBankData<Detail>(path).then((data) => { if (active) setDetail(data); })
            .catch((e: Error) => { if (active) setError(e.message); });
        readBankData<BankConnection[]>('/bank-connections')
            .then((items) => { if (active) setConnection(items.find((item) => item.accountIds.includes(id)) ?? null); })
            .catch(() => { if (active) setConnection(null); });
        const now = new Date();
        const month = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
        const lastDay = new Date(now.getFullYear(), now.getMonth() + 1, 0).getDate();
        apiGet(`/transactions?accountId=${encodeURIComponent(id)}&pageSize=1&dateFrom=${month}-01&dateTo=${month}-${lastDay}`)
            .then(({ status, body }) => { if (active && status === 200) setTotals(body?.meta?.totals ?? null); })
            .catch(() => { if (active) setTotals(null); });
        return () => { active = false; };
    }, [id, path, attempt]);

    useEffect(() => {
        let active = true;
        readBankData<History>(`${path}/balance-history?range=${range}`)
            .then((data) => { if (active) { setHistory({ range, data }); setHistoryError(null); } })
            .catch((e: Error) => { if (active) setHistoryError({ range, message: e.message }); });
        return () => { active = false; };
    }, [path, range, attempt]);

    useEffect(() => {
        if (!open) return;
        const close = () => setOpen(false);
        const keydown = (event: KeyboardEvent) => { if (event.key === 'Escape') close(); };
        document.addEventListener('click', close);
        document.addEventListener('keydown', keydown);
        return () => {
            document.removeEventListener('click', close);
            document.removeEventListener('keydown', keydown);
        };
    }, [open]);

    const account = detail?.account;
    const change = history?.range === range ? history.data.changePercent : null;
    async function refresh() {
        setBusy(true);
        setError('');
        setNotice('');
        try {
            await refreshBankAccount(id);
            setAttempt((n) => n + 1);
            setNotice('Đã làm mới số dư.');
        } catch (e) {
            setError((e as Error).message);
        } finally {
            setBusy(false);
        }
    }

    async function disconnect() {
        setBusy(true);
        setDialogError('');
        try {
            if (!connection) throw new Error('Không tìm thấy kết nối của tài khoản này.');
            const { status, body } = await apiDelete(`/bank-connections/${encodeURIComponent(connection.id)}`);
            if (status !== 204) throw new Error(body?.error?.message || 'Ngắt kết nối không thành công.');
            navigate('/accounts', { replace: true });
        } catch (e) {
            setDialogError((e as Error).message);
        } finally {
            setBusy(false);
        }
    }

    return <AppShell banking>
        <div className="bank-page bank-detail">
            <Link className="bank-text-link" style={{ justifySelf: 'start', padding: '8px 12px' }} to="/accounts"><BankIcon name="back" />{tr("Tài khoản")}</Link>
            {error && <div className="bank-inline" role="alert">
                <span className="bank-error">{tr(error)}</span>
                {!detail && <button className="bank-button" onClick={() => { setError(''); setAttempt((n) => n + 1); }}>{tr("Tải lại")}</button>}
            </div>}
            {!detail && !error && <p role="status">{tr("Đang tải chi tiết tài khoản…")}</p>}
            {notice && <p className="bank-copy" role="status">{tr(notice)}</p>}
            {detail && account && <>
                <header className="bank-between bank-detail-head">
                    <div className="bank-inline">
                        <IconBubble name="bank" size={56} />
                        <div>
                            <div className="bank-inline bank-detail-title">
                                <h1>{account.institutionName}</h1>
                                <button className="bank-icon-button" aria-label={tr("Chuyển tài khoản")} aria-expanded={open} onClick={(event) => {
                                    event.stopPropagation();
                                    setOpen(!open);
                                }}><BankIcon name={open ? 'switchUp' : 'switchDown'} /></button>
                                {open && <div className="bank-menu bank-switcher">
                                    <p className="bank-muted">{tr("Tài khoản đã liên kết (")}{detail.switchList.length})</p>
                                    {detail.switchList.map((item) => <Link to={`/accounts/${encodeURIComponent(item.id)}`} key={item.id}
                                        className={item.id === id ? 'bank-selected' : undefined} aria-current={item.id === id ? 'page' : undefined}>
                                        <IconBubble name="switchBank" size={36} />
                                        <div className="bank-switcher-account">
                                            <strong>{item.institutionName}</strong>
                                            <span className="bank-muted">{item.mask && `****${item.mask}`} <StatusBadge account={item} /></span>
                                        </div>
                                        <span className="bank-mono">{money(item.currentBalance)}</span>
                                    </Link>)}
                                    <hr className="bank-rule" />
                                    <Link to="/accounts/connect"><BankIcon name="switchPlus" />{tr("Thêm tài khoản")}</Link>
                                    <Link to="/accounts"><BankIcon name="switchArrow" />{tr("Xem tất cả tài khoản")}</Link>
                                </div>}
                            </div>
                            <div className="bank-actions">
                                <span className="bank-badge">{accountType(account)}</span>
                                {account.mask && <span className="bank-muted">****{account.mask}</span>}
                                <StatusBadge account={account} showAge />
                            </div>
                        </div>
                    </div>
                    <div className="bank-actions">
                        {account.syncStatus === 'login_required' && connection
                            ? <Link className="bank-button" to={`/accounts/connect?connectionId=${encodeURIComponent(connection.id)}`}><BankIcon name="refresh" />{tr("Kết nối lại")}</Link>
                            : <button className="bank-button" disabled={busy} onClick={() => void refresh()}><BankIcon name="refresh" />{busy && !confirm ? tr("Đang làm mới…") : tr("Làm mới")}</button>}
                        <Link to={transactionsPath} className="bank-button">{tr("Xem trong Giao dịch")}<BankIcon name="arrow" /></Link>
                        <button className="bank-button bank-button--quiet" disabled={busy || !connection} onClick={() => { setDialogError(''); setConfirm(true); }}><BankIcon name="trash" />{tr("Ngắt kết nối")}</button>
                    </div>
                </header>
                <div className="bank-two-columns">
                    <section className="bank-card bank-stack bank-detail-summary">
                        <h2 className="bank-inline"><IconBubble name="wallet" />{tr("Số dư hiện tại")}</h2>
                        <div className="bank-mono bank-amount">{money(account.currentBalance)}</div>
                        {change != null && <p className={`bank-inline bank-muted ${change >= 0 ? 'bank-income' : 'bank-error'}`}>
                            {change >= 0 && <BankIcon name="trend" />}
                            {change > 0 ? '+' : ''}{change.toLocaleString('vi-VN')}{tr("% so với ")}{parseInt(range)}{tr(" ngày trước")}</p>}
                        <hr className="bank-rule" />
                        <dl className="bank-details">
                            <div className="bank-between"><dt>{tr("Số dư khả dụng")}</dt><dd className="bank-mono">{money(account.availableBalance)}</dd></div>
                            <div className="bank-between"><dt>{tr("Thu tháng ")}{new Date().getMonth() + 1}</dt><dd className="bank-mono bank-income">{totals ? signedMoney(totals.income) : '—'}</dd></div>
                            <div className="bank-between"><dt>{tr("Chi tháng ")}{new Date().getMonth() + 1}</dt><dd className="bank-mono">{totals ? signedMoney(totals.expense) : '—'}</dd></div>
                            <div className="bank-between"><dt>{tr("Cập nhật lần cuối")}</dt><dd>{account.lastSyncedAt ? new Date(account.lastSyncedAt).toLocaleString('vi-VN', { dateStyle: 'short', timeStyle: 'short' }) : tr("Chưa đồng bộ")}</dd></div>
                        </dl>
                    </section>
                    <section className="bank-card bank-stack bank-chart">
                        <div className="bank-between bank-chart-head">
                            <div><h2 className="bank-inline"><IconBubble name="chart" />{tr("Biến động số dư")}</h2><p className="bank-muted" style={{ paddingLeft: 40 }}>{parseInt(range)}{tr(" ngày gần nhất · triệu đồng")}</p></div>
                            <div className="bank-range" aria-label={tr("Khoảng thời gian")}>
                                {ranges.map((item) => <button key={item} aria-pressed={item === range} onClick={() => { setHistoryError(null); setRange(item); }}>{parseInt(item)}{tr(" ngày")}</button>)}
                            </div>
                        </div>
                        {historyError?.range === range ? <div className="bank-inline" role="alert"><p className="bank-error">{tr(historyError.message)}</p><button className="bank-button" onClick={() => { setHistoryError(null); setAttempt((n) => n + 1); }}>{tr("Tải lại")}</button></div>
                            : history?.range === range ? <BalanceChart key={range} points={history.data.points} /> : <p role="status">{tr("Đang tải biểu đồ…")}</p>}
                    </section>
                </div>
                <AccountTransactions key={attempt} id={id} />
            </>}
        </div>
        {confirm && account && <DisconnectDialog account={account} count={connection?.accountIds.length ?? 1}
            busy={busy} error={tr(dialogError)} onClose={() => setConfirm(false)} onConfirm={() => void disconnect()} />}
    </AppShell>;
}

function BalanceChart({ points }: { points: History['points'] }) {
    const tr = useText();
    const [hover, setHover] = useState<number | null>(null);
    if (!points.length) return <p className="bank-copy">{tr("Chưa có lịch sử số dư trong khoảng này.")}</p>;
    const width = 640;
    const height = 200;
    const balances = points.map((point) => point.balance);
    const low = Math.min(...balances);
    const high = Math.max(...balances);
    const padding = (high - low || Math.max(Math.abs(high), 1_000_000) / 4) * 0.18;
    const min = low - padding;
    const max = high + padding;
    const step = width / Math.max(points.length - 1, 1);
    const coords = points.map((point, i) => [points.length === 1 ? width / 2 : i * step, height * (1 - (point.balance - min) / (max - min))]);
    const line = coords.map(([x, y]) => `${x},${y}`).join(' ');
    const selected = Math.min(hover ?? points.length - 1, points.length - 1);
    const [x, y] = coords[selected];
    const ticks = Array.from({ length: 5 }, (_, i) => Math.round((max - (max - min) * i / 4) / 1_000_000));
    const labels = Array.from(new Set(Array.from({ length: 6 }, (_, i) => Math.round((points.length - 1) * i / 5))));
    return <div className="bank-chart-area">
        <div className="bank-chart-axis bank-muted" aria-hidden="true">{ticks.map((tick, i) => <span key={i}>{tick}</span>)}</div>
        <div className="bank-chart-plot" onPointerMove={(event) => {
            const bounds = event.currentTarget.getBoundingClientRect();
            setHover(Math.max(0, Math.min(points.length - 1, Math.round((event.clientX - bounds.left) / bounds.width * (points.length - 1)))));
        }} onPointerLeave={() => setHover(null)}>
            <svg viewBox={`0 0 ${width} ${height}`} preserveAspectRatio="none" role="img"
                aria-label={tr("Biểu đồ số dư. Gần nhất: {0}", undefined, money(points.at(-1)?.balance))}>
                {ticks.map((_, i) => <line key={i} x1="0" x2={width} y1={height * i / 4} y2={height * i / 4} stroke="var(--border-default)" />)}
                {points.length > 1 && <>
                    <polygon points={`0,${height} ${line} ${width},${height}`} fill="var(--brand-subtle)" />
                    <polyline points={line} fill="none" stroke="var(--brand-text)" strokeWidth="2" vectorEffect="non-scaling-stroke" />
                </>}
            </svg>
            <span className="bank-chart-point" style={{ left: `${x / width * 100}%`, top: `${y / height * 100}%` }} />
            <span className={`bank-chart-tip${x < width / 3 ? ' bank-chart-tip--right' : ''}`} style={{ left: `${x / width * 100}%` }}>
                {dateLabel(points[selected].date)}<span className="bank-mono">{money(points[selected].balance)}</span>
            </span>
        </div>
        <div className="bank-chart-dates bank-muted" aria-hidden="true">{labels.map((index) => <span key={index}>{dateLabel(points[index].date).slice(0, 5)}</span>)}</div>
    </div>;
}

function AccountTransactions({ id }: { id: string }) {
    const tr = useText();
    const [query, setQuery] = useState('');
    const [filterOpen, setFilterOpen] = useState(false);
    const [type, setType] = useState('all');
    const [attempt, setAttempt] = useState(0);
    const [result, setResult] = useState<{ key: string; items: Transaction[]; error?: string } | null>(null);
    const params = new URLSearchParams({ type, pageSize: '5', accountId: id });
    if (query.trim()) params.set('q', query.trim());
    const request = `/transactions?${params}`;
    const key = `${request}#${attempt}`;
    const current = result?.key === key ? result : null;

    useEffect(() => {
        let active = true;
        const timeout = window.setTimeout(() => {
            apiGet(request).then(({ status, body }) => {
                if (status !== 200) throw new Error(body?.error?.message || 'Không tải được giao dịch.');
                if (active) setResult({ key, items: body.data.flatMap((group: { items: Transaction[] }) => group.items) });
            }).catch((e: Error) => { if (active) setResult({ key, items: [], error: e.message }); });
        }, 250);
        return () => { active = false; window.clearTimeout(timeout); };
    }, [key, request]);

    return <section className="bank-card bank-transactions">
        <div className="bank-between bank-transactions-head">
            <h2 className="bank-inline"><IconBubble name="receipt" />{tr("Giao dịch của tài khoản này")}</h2>
            <div className="bank-actions">
                <label className="bank-search"><BankIcon name="search" /><input type="search" aria-label={tr("Tìm giao dịch")} placeholder={tr("Tìm giao dịch")} value={query}
                    onChange={(event) => { setQuery(event.target.value); }} /></label>
                <button className="bank-button" aria-expanded={filterOpen} onClick={() => setFilterOpen(!filterOpen)}><BankIcon name="filter" />{tr("Bộ lọc")}{type !== 'all' ? ' (1)' : ''}</button>
            </div>
        </div>
        {filterOpen && <label className="bank-filter-panel">{tr("Loại giao dịch")}<select value={type} onChange={(event) => { setType(event.target.value); }}>
                <option value="all">{tr("Tất cả")}</option><option value="income">{tr("Thu nhập")}</option><option value="expense">{tr("Chi tiêu")}</option>
            </select>
        </label>}
        {!current && <div className="bank-transaction" role="status">{tr("Đang tải giao dịch…")}</div>}
        {current?.error && <div className="bank-inline bank-transaction" role="alert">
            <span className="bank-error">{tr(current.error)}</span><button className="bank-button" onClick={() => setAttempt((n) => n + 1)}>{tr("Tải lại")}</button>
        </div>}
        {current && !current.error && !current.items.length && <div className="bank-inline bank-transaction">
            <span>{tr("Không tìm thấy giao dịch phù hợp.")}</span>
            {(query || type !== 'all') && <button className="bank-button" onClick={() => { setQuery(''); setType('all'); }}>{tr("Xóa bộ lọc")}</button>}
        </div>}
        {current?.items.map((item) => <div className="bank-between bank-transaction" key={item.id}>
            <div className="bank-inline">
                <IconBubble name={transactionIcon(item)} tone="neutral" size={40} />
                <div><strong>{item.merchantName}</strong><div className="bank-muted">{item.category?.name ?? tr("Chưa phân loại")} · {dateLabel(item.date)}{item.status === 'pending' ? tr(" · Đang chờ") : ''}</div></div>
            </div>
            <span className={`bank-mono ${item.amount > 0 ? 'bank-income' : ''}`}>{signedMoney(item.amount)}</span>
        </div>)}
        <div className="bank-actions bank-transactions-footer">
            <Link className="bank-text-link" to={`/transactions?accountId=${encodeURIComponent(id)}`}>{tr("Xem tất cả giao dịch")}<BankIcon name="footerArrow" /></Link>
        </div>
    </section>;
}
