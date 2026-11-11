import { useEffect, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { strongPassword } from '../account';
import type { MfaMethod, MfaSetup, Security, Session } from '../account';
import { useText } from '../accountState';
import { apiDelete, apiPost, USE_MOCK } from '../api';
import { AccountError, AccountField, AccountPassword, AccountStrength, AccountSwitch, AccountTitle } from '../components/AccountUi';
import { AppShell } from '../components/AppShell';
import { BankDialog, BankIcon, IconBubble } from '../components/bankingUi';
import { DebtHeading } from '../components/DebtUi';
import { downloadFile, isoDay, useSectionData } from '../sectionC';

export default function SecurityPage() {
    const tr = useText();
    const [revision, setRevision] = useState(0);
    const [sessionRevision, setSessionRevision] = useState(0);
    const security = useSectionData<{ data: Security }>('/me/security', revision);
    return <AppShell banking><div className="bank-page section-g">
        <DebtHeading title={tr('Bảo mật tài khoản', 'Account security')} subtitle={tr('Mật khẩu, xác thực 2 lớp và các phiên đăng nhập', 'Password, two-factor authentication, and sign-in sessions')}
            back={{ to: '/profile', label: tr('Hồ sơ', 'Profile') }} />
        <div className="g-grid g-security-grid">
            <PasswordCard onChanged={() => setSessionRevision((value) => value + 1)} />
            {security?.data ? <MfaCard initial={security.data.data} /> : <section className="bank-card bank-stack g-security-card">
                <AccountTitle icon="gShieldTitle" small>{tr('Xác thực 2 lớp', 'Two-factor authentication')}</AccountTitle>
                {security?.error ? <AccountError error={tr(security.error)} retry={() => setRevision((value) => value + 1)} />
                    : <p role="status" className="bank-copy">{tr('Đang tải bảo mật…', 'Loading security settings…')}</p>}
            </section>}
        </div>
        <SessionsCard revision={sessionRevision} />
    </div></AppShell>;
}

function PasswordCard({ onChanged }: { onChanged: () => void }) {
    const tr = useText();
    const [currentPassword, setCurrent] = useState('');
    const [newPassword, setNew] = useState('');
    const [confirmPassword, setConfirm] = useState('');
    const [notice, setNotice] = useState('');
    const [error, setError] = useState('');
    const [busy, setBusy] = useState(false);
    const lock = useRef(false);
    const mismatch = Boolean(confirmPassword && confirmPassword !== newPassword);

    async function save(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        if (lock.current) return;
        setError(''); setNotice('');
        if (!strongPassword(newPassword)) return setError(tr('Mật khẩu mới chưa đủ mạnh.', 'Choose a stronger password.'));
        if (confirmPassword !== newPassword) return setError(tr('Mật khẩu xác nhận chưa khớp.', 'The passwords do not match.'));
        lock.current = true; setBusy(true);
        try {
            const { status, body } = await apiPost('/me/password', { currentPassword, newPassword, confirmPassword });
            if (status !== 200) throw new Error(body?.error?.message ?? tr('Không đổi được mật khẩu.', 'Could not change the password.'));
            setNotice(tr('Đã đổi mật khẩu và kết thúc các phiên đăng nhập khác.', 'Password changed and other sessions signed out.'));
            setCurrent(''); setNew(''); setConfirm('');
            onChanged();
        } catch (e) { setError((e as Error).message); }
        finally { lock.current = false; setBusy(false); }
    }

    return <form className="bank-card bank-stack g-security-card" onSubmit={(event) => void save(event)} noValidate>
        <AccountTitle icon="gKey" small>{tr('Đổi mật khẩu', 'Change password')}</AccountTitle>
        <AccountPassword label={tr('Mật khẩu hiện tại', 'Current password')} value={currentPassword} onChange={setCurrent} disabled={busy} />
        <div className="bank-stack g-password-strength">
            <AccountPassword label={tr('Mật khẩu mới', 'New password')} value={newPassword} onChange={setNew} next disabled={busy} />
            <AccountStrength value={newPassword} />
        </div>
        <AccountPassword label={tr('Xác nhận mật khẩu mới', 'Confirm new password')} value={confirmPassword} onChange={setConfirm} next disabled={busy} />
        <p className="bank-muted">{tr('Tối thiểu 8 ký tự, gồm chữ hoa, số và ký tự đặc biệt.', 'Use at least 8 characters, including an uppercase letter, a number, and a special character.')}</p>
        {mismatch && <p className="bank-error">{tr('Mật khẩu xác nhận chưa khớp.', 'The passwords do not match.')}</p>}
        {error && <AccountError error={tr(error)} />}
        {notice && <p className="g-notice" role="status">{tr(notice)}</p>}
        <button type="submit" className="bank-button bank-button--primary g-start" disabled={busy || !currentPassword || !newPassword || !confirmPassword}>
            {busy ? tr('Đang đổi…', 'Changing…') : tr('Đổi mật khẩu', 'Change password')}
        </button>
    </form>;
}

function MfaCard({ initial }: { initial: Security }) {
    const tr = useText();
    const [security, setSecurity] = useState(initial);
    const [method, setMethod] = useState<MfaMethod>(initial.method ?? 'email');
    const [editing, setEditing] = useState(false);
    const [setup, setSetup] = useState<MfaSetup | null>(null);
    const [code, setCode] = useState('');
    const [codes, setCodes] = useState<string[]>([]);
    const [cooldown, setCooldown] = useState(0);
    const [disableAction, setDisableAction] = useState<'disable' | 'change' | null>(null);
    const [password, setPassword] = useState('');
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState('');
    const [notice, setNotice] = useState('');
    const lock = useRef(false);
    const enabled = security.twoFactorEnabled;
    const changingMethod = disableAction === 'change';

    useEffect(() => {
        if (!cooldown) return;
        const id = window.setTimeout(() => setCooldown((value) => value - 1), 1000);
        return () => window.clearTimeout(id);
    }, [cooldown]);

    async function execute(path: string, payload: object, accept: (data: unknown) => void) {
        if (lock.current) return;
        lock.current = true; setBusy(true); setError(''); setNotice('');
        try {
            const { status, body } = await apiPost(path, payload);
            if (status !== 200 || !body?.data) throw new Error(body?.error?.message ?? tr('Không cập nhật được xác thực 2 lớp.', 'Could not update two-factor authentication.'));
            accept(body.data);
        } catch (e) { setError((e as Error).message); }
        finally { lock.current = false; setBusy(false); }
    }
    function start() {
        return execute('/me/2fa/enable', { method }, (data) => {
            const next = data as MfaSetup;
            setSetup(next); setCode(''); setCooldown(next.resendAfterSeconds ?? 0);
        });
    }
    function confirm(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        if (!setup || code.length !== 6) return;
        void execute('/me/2fa/confirm', { code }, (data) => {
            const result = data as { method: MfaMethod; backupCodes: string[] };
            const codes = result.backupCodes ?? [];
            setSecurity({ ...security, twoFactorEnabled: true, method: result.method, backupCodesRemaining: codes.length });
            setMethod(result.method); setCodes(codes); setCode(''); setSetup(null); setEditing(false);
            setNotice(tr('Đã bật xác thực 2 lớp.', 'Two-factor authentication is on.'));
        });
    }
    function disable(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        if (!password) return;
        void execute('/me/2fa/disable', { password }, () => {
            setSecurity({ ...security, twoFactorEnabled: false, method: null, backupCodesRemaining: 0 });
            closeDisableDialog();
            setCodes([]); setSetup(null); setEditing(changingMethod);
            if (changingMethod) {
                setMethod(security.method === 'email' ? 'totp' : 'email');
                setNotice(tr('Hãy xác nhận mã của phương thức mới để bật lại xác thực 2 lớp.',
                    'Verify the code for the new method to turn two-factor authentication back on.'));
            } else {
                setNotice(tr('Đã tắt xác thực 2 lớp.', 'Two-factor authentication is off.'));
            }
        });
    }
    function openDisableDialog(action: 'disable' | 'change') {
        setError(''); setPassword(''); setDisableAction(action);
    }
    function closeDisableDialog() {
        setDisableAction(null); setPassword(''); setError('');
    }
    function toggle(next: boolean) {
        setError(''); setNotice('');
        if (enabled) openDisableDialog('disable');
        else {
            setEditing(next);
            if (!next) { setSetup(null); setCode(''); }
        }
    }
    const title = tr('Xác thực 2 lớp', 'Two-factor authentication');
    const changeTitle = tr('Đổi phương thức', 'Change method');
    const disableTitle = changingMethod ? changeTitle : tr('Tắt xác thực 2 lớp', 'Turn off two-factor authentication');

    return <section className="bank-card bank-stack g-security-card">
        <div className="bank-between g-mfa-heading">
            <div><AccountTitle icon="gShieldTitle" small>{title}
                <span className={`bank-badge${enabled ? ' bank-badge--ok' : ''}`}>{enabled ? tr('Đang bật', 'On') : tr('Đang tắt', 'Off')}</span></AccountTitle>
                <p className="bank-copy">{tr('Yêu cầu mã xác thực mỗi lần đăng nhập', 'Require a verification code at sign-in')}</p></div>
            <AccountSwitch label={title} checked={enabled || editing} change={toggle} disabled={busy} />
        </div>
        <hr className="bank-rule" />
        {(enabled || editing) && <fieldset className="f-thresholds g-mfa-method" disabled={enabled || busy}>
            <legend>{tr('Phương thức', 'Method')}</legend>
            <div className="bank-actions">{(['email', 'totp'] as const).map((option) => <label className="f-choice" key={option}>
                <input type="radio" name="mfa-method" value={option} checked={method === option}
                    onChange={() => { setMethod(option); setSetup(null); setCode(''); setError(''); }} />
                {option === 'email' ? 'Email' : tr('Ứng dụng xác thực', 'Authenticator app')}
            </label>)}</div>
        </fieldset>}
        {enabled && <button type="button" className="bank-text-link g-text-button g-start"
            onClick={() => openDisableDialog('change')} disabled={busy}>{changeTitle}</button>}
        {!enabled && !editing && <p className="bank-copy">{tr('Bật công tắc để thiết lập Email hoặc Ứng dụng xác thực.', 'Turn on the switch to set up email or an authenticator app.')}</p>}
        {editing && !setup && <button type="button" className="bank-button bank-button--primary g-start" onClick={() => void start()} disabled={busy}>
            {tr('Bắt đầu thiết lập', 'Start setup')}
        </button>}
        {setup && <form className="bank-stack g-mfa-setup" onSubmit={confirm} noValidate>
            {setup.method === 'totp' ? <div className="g-qr-panel">
                {setup.qrCodeDataUrl && <img className="g-qr" src={setup.qrCodeDataUrl} alt={tr('Mã QR thiết lập xác thực 2 lớp', 'Two-factor authentication setup QR code')} />}
                <div><strong>{tr('Quét mã bằng ứng dụng xác thực', 'Scan with your authenticator app')}</strong>
                    <p className="bank-copy">{tr('Dùng Google Authenticator hoặc Authy, sau đó nhập mã 6 số để hoàn tất.', 'Use Google Authenticator or Authy, then enter the six-digit code.')}</p>
                    {setup.secret && <small className="bank-mono g-secret">{setup.secret}</small>}</div>
            </div> : <p className="bank-copy">{USE_MOCK ? tr('Dùng mã demo 123456 để xác nhận.', 'Use demo code 123456 to confirm.')
                : tr('Nhập mã 6 số đã gửi đến email của bạn.', 'Enter the six-digit code sent to your email.')}</p>}
            {USE_MOCK && setup.method === 'totp' && <p className="bank-muted">{tr('Bạn cũng có thể dùng mã demo 123456.', 'You can also use demo code 123456.')}</p>}
            <AccountField label={tr('Mã xác thực 6 số', 'Six-digit verification code')}>
                <input inputMode="numeric" autoComplete="one-time-code" value={code} maxLength={6} disabled={busy} onChange={(e) => setCode(e.target.value.replace(/\D/g, '').slice(0, 6))} />
            </AccountField>
            <div className="bank-actions">
                <button type="submit" className="bank-button bank-button--primary" disabled={busy || code.length !== 6}>{tr('Xác nhận', 'Verify')}</button>
                {setup.method === 'email' && <button type="button" className="bank-button" onClick={() => void start()} disabled={busy || cooldown > 0}>
                    {cooldown > 0 ? tr(`Gửi lại sau ${cooldown}s`, `Resend in ${cooldown}s`) : tr('Gửi lại mã', 'Resend code')}
                </button>}
                {setup.method === 'totp' && <button type="button" className="bank-button" onClick={() => void start()} disabled={busy}>{tr('Tạo mã QR mới', 'Create new QR code')}</button>}
            </div>
        </form>}
        {enabled && <section className="bank-stack g-backup">
            <div className="bank-between"><strong>{tr('Mã dự phòng', 'Backup codes')}</strong>
                {codes.length > 0 && <button type="button" className="bank-text-link g-text-button"
                    onClick={() => downloadFile(new Blob([codes.join('\n')], { type: 'text/plain' }), 'finwise-backup-codes.txt')}>
                    <BankIcon name="gDownloadSmall" />{tr('Tải xuống', 'Download')}
                </button>}
            </div>
            {codes.length ? <ul className="bank-mono">{codes.map((value) => <li key={value}>{value}</li>)}</ul>
                : <p className="bank-copy">{tr(`Còn ${security.backupCodesRemaining} mã. Mã chỉ hiện ngay sau khi thiết lập.`, `${security.backupCodesRemaining} codes left. Codes are only shown just after setup.`)}</p>}
        </section>}
        {error && !disableAction && <AccountError error={tr(error)} />}
        {notice && <p className="g-notice" role="status">{tr(notice)}</p>}
        {disableAction && <BankDialog label={disableTitle} busy={busy} onClose={closeDisableDialog}>
            <form className="bank-stack" onSubmit={disable}>
                <h2>{disableTitle}</h2>
                <p>{tr('Nhập mật khẩu hiện tại để xác nhận.', 'Enter your current password to confirm.')}</p>
                {changingMethod && <p>{tr('Xác thực 2 lớp sẽ tạm tắt cho đến khi bạn xác nhận mã của phương thức mới.',
                    'Two-factor authentication will be off until you verify the code for the new method.')}</p>}
                <AccountPassword label={tr('Mật khẩu hiện tại', 'Current password')} value={password}
                    onChange={(value) => { setPassword(value); setError(''); }} disabled={busy} />
                {error && <AccountError error={tr(error)} />}
                <div className="bank-actions bank-actions--end">
                    <button type="button" className="bank-button" disabled={busy} onClick={closeDisableDialog}>{tr('Hủy', 'Cancel')}</button>
                    <button type="submit" className="bank-button bank-button--danger" disabled={!password || busy}>
                        {changingMethod ? tr('Tiếp tục thiết lập', 'Continue setup') : disableTitle}
                    </button>
                </div>
            </form>
        </BankDialog>}
    </section>;
}

function SessionsCard({ revision }: { revision: number }) {
    const tr = useText();
    const [refresh, setRefresh] = useState(0);
    const [error, setError] = useState('');
    const [notice, setNotice] = useState('');
    const [busy, setBusy] = useState(false);
    const lock = useRef(false);
    const result = useSectionData<{ data: Session[] }>('/me/sessions', revision + refresh);
    const sessions = result?.data?.data;
    const other = sessions?.some((item) => !item.current);
    async function revoke(id?: string) {
        if (lock.current) return;
        lock.current = true; setBusy(true); setError(''); setNotice('');
        try {
            const response = await apiDelete(id ? `/me/sessions/${encodeURIComponent(id)}` : '/me/sessions');
            if (response.status !== (id ? 204 : 200)) throw new Error(response.body?.error?.message ?? tr('Không đăng xuất được phiên này.', 'Could not sign out the session.'));
            setNotice(id ? tr('Đã đăng xuất thiết bị.', 'Device signed out.') : tr('Đã đăng xuất tất cả thiết bị khác.', 'Signed out all other devices.'));
            setRefresh((value) => value + 1);
        } catch (e) { setError((e as Error).message); }
        finally { lock.current = false; setBusy(false); }
    }
    return <section className="bank-card g-session-card">
        <header className="bank-between">
            <div><AccountTitle icon="gMonitorTitle">{tr('Phiên đăng nhập đang hoạt động', 'Active sign-in sessions')}</AccountTitle>
                <p className="bank-copy">{tr('Đăng xuất những thiết bị bạn không nhận ra', 'Sign out devices you do not recognize')}</p></div>
            <button type="button" className="bank-button" disabled={!other || busy} onClick={() => void revoke()}>
                <BankIcon name="gLogout" />{tr('Đăng xuất tất cả thiết bị khác', 'Sign out all other devices')}
            </button>
        </header>
        {sessions?.length ? <div className="g-table-scroll"><table>
            <thead><tr>{[tr('Thiết bị', 'Device'), tr('Trình duyệt', 'Browser'), tr('Địa chỉ IP', 'IP address'),
                tr('Đăng nhập lúc', 'Last active'), tr('Trạng thái', 'Status'), ''].map((label, i) => <th key={i} scope="col">{tr(label)}</th>)}</tr></thead>
            <tbody>{sessions.map((item) => <tr key={item.id}>
                <td><span className="bank-inline"><IconBubble name={/iphone|android|mobile|phone/i.test(item.device) ? 'gPhone' : 'gDesktop'} tone="neutral" size={36} />{item.device}</span></td>
                <td>{item.browser}</td><td>{item.ip.replace(/^(\d+\.\d+)\.\d+\.\d+$/, '$1.xx.xx')}</td>
                <td>{sessionTime(item.lastActiveAt, tr('Hôm nay', 'Today'))}</td>
                <td><span className={`bank-badge${item.current ? ' bank-badge--ok' : ''}`}>
                    {item.current ? tr('Phiên hiện tại', 'Current session') : tr('Thiết bị khác', 'Other device')}</span></td>
                <td>{item.current ? '—' : <button type="button" className="bank-text-link g-text-button" disabled={busy}
                    aria-label={tr(`Đăng xuất ${item.device}`, `Sign out ${item.device}`)} onClick={() => void revoke(item.id)}>{tr('Đăng xuất', 'Sign out')}</button>}</td>
            </tr>)}</tbody>
        </table></div> : sessions && <p className="g-session-message bank-copy">{tr('Chưa có phiên đăng nhập.', 'No active sign-in sessions.')}</p>}
        {!result && <p className="g-session-message bank-copy" role="status">{tr('Đang tải phiên đăng nhập…', 'Loading sessions…')}</p>}
        {(error || result?.error) && <div className="g-session-message"><AccountError error={error || result?.error || ''} retry={result?.error ? () => setRefresh((value) => value + 1) : undefined} /></div>}
        {notice && <p className="g-session-message g-notice" role="status">{tr(notice)}</p>}
    </section>;
}

function sessionTime(value: string, today: string) {
    const date = new Date(value);
    const pad = (n: number) => String(n).padStart(2, '0');
    const day = isoDay(date) === isoDay(new Date()) ? today : `${pad(date.getDate())}/${pad(date.getMonth() + 1)}`;
    return `${day}, ${pad(date.getHours())}:${pad(date.getMinutes())}`;
}
