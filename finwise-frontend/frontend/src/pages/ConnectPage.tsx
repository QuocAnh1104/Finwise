import { useText } from '../accountState';
import { useEffect, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { apiPost, USE_MOCK } from '../api';
import { accountLabel, accountType, money, readBankData } from '../banking';
import type { AccountList, BankAccount, BankConnection } from '../banking';
import { AppShell } from '../components/AppShell';
import { BankDialog, BankIcon, IconBubble } from '../components/bankingUi';
import { loadPlaid } from '../plaid';
import type { PlaidMetadata } from '../plaid';

const banks = [
    { id: 'vcb', name: 'Vietcombank', abbr: 'VI' },
    { id: 'tcb', name: 'Techcombank', abbr: 'TE' },
    { id: 'mb', name: 'MB Bank', abbr: 'MB' },
    { id: 'bidv', name: 'BIDV', abbr: 'BI' },
    { id: 'vpb', name: 'VPBank', abbr: 'VP' },
];

type Stage = 'intro' | 'opening' | 'modal' | 'syncing' | 'done' | 'error';
type Sync = BankConnection & {
    importedTransactions?: number;
    initialSyncDays?: number;
    syncProgress?: { percent: number };
};

const steps = [
    ['Chọn ngân hàng', 'Tìm và chọn ngân hàng bạn đang dùng.'],
    ['Đăng nhập an toàn', 'Nhập thông tin ngay trên cửa sổ của Plaid.'],
    ['Chọn tài khoản', 'Chọn tài khoản muốn Finwise theo dõi.'],
];

function Stepper({ stage }: { stage: Stage }) {
    const tr = useText();
    const current = stage === 'intro' ? 0 : stage === 'done' ? 2 : 1;
    return <div className="bank-stepper" aria-label={tr("Tiến trình kết nối")}>
        {[tr("Giới thiệu"), tr("Chọn ngân hàng"), tr("Hoàn tất")].map((label, i) => {
            const error = stage === 'error' && i === current;
            const done = i < current;
            const tone = error ? 'error' : done ? 'done' : i === current ? 'active' : '';
            return <span key={label} className="bank-inline" aria-current={i === current ? 'step' : undefined}>
                {i > 0 && <span className={`bank-stepper-line ${i <= current && !error ? 'bank-stepper-line--complete' : ''}`} />}
                <span className={`bank-stepper-number bank-stepper-number--${tone}`}>
                    {error ? <BankIcon name="stepError" /> : done ? <BankIcon name="stepCheck" /> : i + 1}
                </span>
                {tr(label)}
            </span>;
        })}
    </div>;
}

export default function ConnectPage() {
    const [params] = useSearchParams();
    const reconnectId = params.get('connectionId');
    return <ConnectFlow key={reconnectId} reconnectId={reconnectId} />;
}

function ConnectFlow({ reconnectId }: { reconnectId: string | null }) {
    const tr = useText();
    const [stage, setStage] = useState<Stage>('intro');
    const [bankName, setBankName] = useState('');
    const [syncId, setSyncId] = useState<string | null>(null);
    const [accounts, setAccounts] = useState<BankAccount[]>([]);
    const [progress, setProgress] = useState(0);
    const [result, setResult] = useState<Sync | null>(null);
    const [error, setError] = useState('');
    const plaid = useRef<{ open: () => void; destroy: () => void } | null>(null);
    const active = useRef(false);

    useEffect(() => {
        active.current = true;
        return () => { active.current = false; plaid.current?.destroy(); };
    }, []);

    function fail(message: string) {
        if (!active.current) return;
        setError(message || 'Không thể kết nối lúc này. Vui lòng thử lại.');
        setStage('error');
    }

    async function exchange(publicToken: string, metadata: PlaidMetadata) {
        if (!active.current) return;
        setStage('syncing');
        setProgress(0);
        setBankName(metadata.institution?.name ?? '');
        try {
            if (reconnectId) {
                const sync = await apiPost('/sync', { connectionId: reconnectId });
                if (sync.status !== 202) throw new Error(sync.body?.error?.message);
                if (active.current) setSyncId(reconnectId);
                return;
            }
            if (!metadata.institution || !publicToken) throw new Error('Plaid chưa trả về thông tin tài khoản.');
            const response = await apiPost('/plaid/exchange-token', {
                publicToken,
                institution: { id: metadata.institution.institution_id, name: metadata.institution.name },
                accounts: metadata.accounts,
            });
            if (response.status !== 201 || !response.body?.data?.connection?.id) throw new Error(response.body?.error?.message);
            if (!active.current) return;
            setAccounts(response.body.data.accounts ?? []);
            setSyncId(response.body.data.connection.id);
        } catch (e) {
            fail((e as Error).message);
        }
    }

    async function start(newConnection = false) {
        setError('');
        setStage('opening');
        try {
            if (syncId && !newConnection) {
                const sync = await apiPost('/sync', { connectionId: syncId });
                if (sync.status !== 202) throw new Error(sync.body?.error?.message);
                if (active.current) { setProgress(0); setStage('syncing'); }
                return;
            }
            const endpoint = reconnectId ? `/bank-connections/${encodeURIComponent(reconnectId)}/link-token` : '/plaid/link-token';
            const response = await apiPost(endpoint);
            if (response.status !== 200 || !response.body?.data?.linkToken) throw new Error(response.body?.error?.message);
            if (!active.current) return;
            if (USE_MOCK) {
                if (reconnectId) {
                    const connection = await readBankData<BankConnection>(`/bank-connections/${encodeURIComponent(reconnectId)}`);
                    if (active.current) await exchange('public-mock', { institution: { institution_id: reconnectId, name: connection.institutionName }, accounts: [] });
                } else {
                    setStage('modal');
                }
                return;
            }
            const sdk = await loadPlaid();
            if (!active.current) return;
            plaid.current?.destroy();
            plaid.current = sdk.create({
                token: response.body.data.linkToken,
                onSuccess: (token, metadata) => { void exchange(token, metadata); },
                onExit: () => fail('Phiên kết nối đã kết thúc. Vui lòng thử lại.'),
            });
            setStage('modal');
            plaid.current.open();
        } catch (e) {
            fail((e as Error).message);
        }
    }

    useEffect(() => {
        if (!syncId || stage !== 'syncing') return;
        let alive = true;
        let timer: number;
        const handleFailure = (message: string) => {
            if (alive) {
                setError(message);
                setStage('error');
            }
        };
        async function poll() {
            try {
                const data = await readBankData<Sync>(`/bank-connections/${encodeURIComponent(syncId!)}`);
                if (!alive) return;
                setProgress(data.syncProgress?.percent ?? 0);
                const complete = data.syncStatus === 'completed' || (reconnectId && data.status === 'healthy' && data.syncStatus === 'synced');
                if (complete) {
                    window.clearTimeout(timeout);
                    const list = await readBankData<AccountList>('/accounts').catch(() => null);
                    if (!alive) return;
                    if (list) setAccounts((current) => {
                        const updated = list.accounts.filter((account) => data.accountIds.includes(account.id));
                        return updated.length ? updated : current;
                    });
                    setResult(data);
                    setStage('done');
                } else if (data.syncStatus === 'error') {
                    handleFailure('Không đồng bộ được tài khoản. Vui lòng thử lại.');
                } else {
                    timer = window.setTimeout(poll, 3000);
                }
            } catch (e) {
                handleFailure((e as Error).message);
            }
        }
        timer = window.setTimeout(poll, 3000);
        const timeout = window.setTimeout(() => handleFailure('Đồng bộ đang mất nhiều thời gian. Vui lòng thử lại.'), 120_000);
        return () => { alive = false; window.clearTimeout(timer); window.clearTimeout(timeout); };
    }, [syncId, stage, reconnectId]);

    const showIntro = ['intro', 'opening', 'modal'].includes(stage);
    const startLabel = reconnectId ? 'Kết nối lại' : 'Bắt đầu kết nối';
    return <AppShell banking>
        <div className="bank-page">
            <header className="bank-heading">
                <h1>{reconnectId ? tr("Kết nối lại ngân hàng") : tr("Kết nối ngân hàng mới")}</h1>
                {stage !== 'intro' && <p>{tr("Liên kết tài khoản để Finwise tự động đồng bộ giao dịch")}</p>}
            </header>
            <Stepper stage={stage} />
            {showIntro && <div className="bank-two-columns bank-connect-grid">
                <section className="bank-card bank-stack">
                    <IconBubble name="introBank" size={56} />
                    <div>
                        <h2 style={{ fontSize: 24, lineHeight: '32px' }}>{tr("Kết nối tài khoản ngân hàng của bạn")}</h2>
                        <p className="bank-copy">{tr("Bạn sẽ chọn ngân hàng và đăng nhập trong cửa sổ bảo mật của Plaid. Finwise chỉ nhận quyền xem số dư và lịch sử giao dịch.")}</p>
                    </div>
                    <div className="bank-stack" style={{ gap: 14 }}>
                        {[
                            tr("Chỉ đọc dữ liệu, không thể chuyển tiền hay thay đổi tài khoản"),
                            tr("Mật khẩu ngân hàng không được lưu trên hệ thống của Finwise"),
                            tr("Có thể ngắt kết nối bất cứ lúc nào trong phần Tài khoản"),
                        ].map((label) => <div key={label} className="bank-connect-note"><IconBubble name="check" tone="green" size={20} />{tr(label)}</div>)}
                    </div>
                    <div className="bank-actions">
                        <button className="bank-button bank-button--primary" disabled={stage !== 'intro'} onClick={() => void start()}>
                            {stage === 'opening' ? tr("Đang mở Plaid…") : tr(startLabel)}<BankIcon name="whiteArrow" />
                        </button>
                        {stage === 'modal' && <span className="bank-inline bank-badge bank-badge--ok"><BankIcon name="lock" />{tr("Dữ liệu được mã hóa")}</span>}
                    </div>
                </section>
                <section className="bank-card bank-stack bank-connect-steps">
                    <strong className="bank-inline"><IconBubble name="info" size={28} />{tr("Quy trình 3 bước")}</strong>
                    {steps.map(([title, copy], i) => <div className="bank-connect-note" key={title}
                        style={i ? { borderTop: '1px solid var(--border-default)', paddingTop: 14 } : undefined}>
                        <span className="bank-stepper-number" style={{ width: 24, height: 24 }}>{i + 1}</span>
                        <div><strong>{tr(title)}</strong><p className="bank-copy">{tr(copy)}</p></div>
                    </div>)}
                </section>
            </div>}
            {stage === 'syncing' && <section className="bank-card bank-stack bank-connect-result bank-connect-success" role="status">
                <h2>{tr("Đang đồng bộ ")}{bankName || tr("tài khoản")}…</h2>
                <p className="bank-copy">{tr("Finwise đang đồng bộ số dư và giao dịch. Việc này có thể mất vài phút.")}</p>
                <progress aria-label={tr("Tiến độ đồng bộ")} max={100} value={progress || undefined} />
            </section>}
            {stage === 'done' && <section className="bank-card bank-stack bank-connect-result bank-connect-success">
                <IconBubble name="success" tone="green" size={64} />
                <h2>{reconnectId ? tr("Kết nối lại thành công!") : tr("Kết nối thành công!")}</h2>
                <p className="bank-copy">
                    {accounts.length === 1 ? tr("Tài khoản {0}", undefined, accountLabel(accounts[0])) : tr("{0} tài khoản {1}", undefined, accounts.length || '', result?.institutionName ?? bankName)}
                    {reconnectId ? tr(" đã được kết nối lại.") : tr(" đã được thêm.")}
                    {result?.importedTransactions != null && tr(" Đã nhập {0} giao dịch trong {1} ngày gần nhất.", undefined, result.importedTransactions.toLocaleString('vi-VN'), result.initialSyncDays ?? 90)}
                </p>
                {accounts.map((account) => <Link className="bank-between bank-account-link bank-account-summary" key={account.id} to={`/accounts/${encodeURIComponent(account.id)}`}>
                    <span className="bank-inline"><IconBubble name="successBank" tone="white" size={40} />
                        <span><strong>{account.institutionName}</strong><span className="bank-muted" style={{ display: 'block' }}>{accountType(account)}{account.mask && ` · ****${account.mask}`}</span></span>
                    </span>
                    <span className="bank-mono">{money(account.currentBalance)}</span>
                </Link>)}
                <div className="bank-actions">
                    <Link className="bank-button bank-button--primary" to="/accounts">{tr("Về trang tài khoản")}</Link>
                    {reconnectId
                        ? <Link className="bank-button" to="/accounts/connect">{tr("Kết nối thêm ngân hàng")}</Link>
                        : <button className="bank-button" onClick={() => { setSyncId(null); setAccounts([]); void start(true); }}>{tr("Kết nối thêm ngân hàng")}</button>}
                </div>
            </section>}
            {stage === 'error' && <section className="bank-card bank-stack bank-connect-result">
                <div className="bank-inline bank-connect-error-banner" role="alert"><BankIcon name="connectError" />{tr(error)}</div>
                <strong>{tr("Một số nguyên nhân thường gặp")}</strong>
                <ul className="bank-connect-causes">
                    <li>{tr("Đăng nhập sai hoặc phiên đăng nhập ngân hàng đã hết hạn")}</li>
                    <li>{tr("Ngân hàng đang bảo trì hệ thống")}</li>
                    <li>{tr("Kết nối mạng không ổn định")}</li>
                </ul>
                <div className="bank-actions">
                    <button className="bank-button bank-button--primary" onClick={() => void start()}><BankIcon name="retry" />{tr("Thử lại")}</button>
                    <Link className="bank-text-link" to="/accounts">{tr("Quay lại danh sách tài khoản")}</Link>
                </div>
            </section>}
        </div>
        {USE_MOCK && stage === 'modal' && <BankPicker
            onClose={() => fail('Bạn đã đóng phiên kết nối. Vui lòng thử lại.')}
            onPick={(bank) => void exchange('public-mock', {
                institution: { institution_id: bank.id, name: bank.name },
                accounts: [{ id: `plaid_${bank.id}`, name: 'Tài khoản thanh toán', mask: '4821', type: 'depository', subtype: 'checking' }],
            })} />}
    </AppShell>;
}

function BankPicker({ onClose, onPick }: { onClose: () => void; onPick: (bank: typeof banks[number]) => void }) {
    const tr = useText();
    const [search, setSearch] = useState('');
    const matches = banks.filter((bank) => bank.name.toLowerCase().includes(search.trim().toLowerCase()));
    return <BankDialog label={tr("Chọn ngân hàng của bạn")} onClose={onClose} className="bank-plaid-modal">
        <div className="bank-between"><strong>Plaid</strong><button className="bank-icon-button" aria-label={tr("Đóng")} onClick={onClose}><BankIcon name="close" /></button></div>
        <h2>{tr("Chọn ngân hàng của bạn")}</h2>
        <label className="bank-search"><BankIcon name="search" /><input type="search" aria-label={tr("Tìm ngân hàng")} placeholder={tr("Tìm ngân hàng")} value={search}
            onChange={(event) => setSearch(event.target.value)} autoFocus /></label>
        <div className="bank-picker">
            {matches.map((bank) => <button key={bank.id} className="bank-between" onClick={() => onPick(bank)}>
                <span className="bank-inline"><span className={`bank-stepper-number ${bank.id === 'vcb' ? 'bank-stepper-number--done' : ''}`} style={{ width: 32, height: 32, fontSize: 12 }}>{bank.abbr}</span>{bank.name}</span>
                <BankIcon name="modalChevron" />
            </button>)}
            {!matches.length && <p className="bank-muted">{tr("Không tìm thấy ngân hàng phù hợp.")}</p>}
        </div>
        <p className="bank-muted">{tr("Thông tin đăng nhập được gửi trực tiếp đến Plaid. Finwise không nhìn thấy mật khẩu ngân hàng của bạn.")}</p>
    </BankDialog>;
}
