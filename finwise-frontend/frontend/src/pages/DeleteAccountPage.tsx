import { useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { useAccount, useText } from '../accountState';
import { apiDelete } from '../api';
import type { AccountList } from '../banking';
import { AccountError, AccountField, AccountPassword, AccountTitle } from '../components/AccountUi';
import { AppShell } from '../components/AppShell';
import { BankIcon, IconBubble } from '../components/bankingUi';
import { useSectionData } from '../sectionC';

export default function DeleteAccountPage() {
    const { user, loading, profileError, reload } = useAccount();
    const tr = useText();
    const accounts = useSectionData<{ data: AccountList }>('/accounts')?.data?.data.accounts;
    const [email, setEmail] = useState('');
    const [password, setPassword] = useState('');
    const [confirm, setConfirm] = useState(false);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState('');
    const lock = useRef(false);
    const verified = email.trim().toLowerCase() === user?.email.toLowerCase();
    const ready = Boolean(user && verified && password && confirm && !busy);
    const banks = [...new Set(accounts?.map((item) => item.institutionName))].sort();
    const items = [
        tr('Toàn bộ dữ liệu tài chính: giao dịch, ngân sách, khoản nợ', 'All financial data, including transactions, budgets, and debts'),
        tr('Lịch sử trò chuyện với trợ lý AI', 'AI assistant chat history'),
        tr('Cài đặt cảnh báo và tùy chọn cá nhân', 'Alert settings and personal preferences'),
        accounts?.length ? tr(`Kết nối với ${accounts.length} tài khoản ngân hàng (${banks.join(', ')})`,
            `Connections to ${accounts.length} bank accounts (${banks.join(', ')})`) : tr('Các kết nối ngân hàng', 'Bank connections'),
    ];
    async function submit(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        if (!ready || !user || lock.current) return;
        lock.current = true; setBusy(true); setError('');
        try {
            const result = await apiDelete('/me', { email: user.email, password, confirm });
            if (result.status !== 204) throw new Error(result.body?.error?.message ?? tr('Không xóa được tài khoản.', 'Could not delete the account.'));
            window.location.replace('/login?deleted=1');
        } catch (e) {
            setError((e as Error).message);
            lock.current = false; setBusy(false);
        }
    }
    return <AppShell banking><div className="bank-page section-g">
        <Link to="/profile" className="bank-text-link e-back"><BankIcon name="eBack" />{tr('Hồ sơ', 'Profile')}</Link>
        <div className="g-delete">
            <header className="bank-heading">
                <h1>{tr('Xóa tài khoản', 'Delete account')}</h1>
                <p>{tr('Hãy đọc kỹ trước khi tiếp tục. Chúng tôi sẽ không thể khôi phục dữ liệu của bạn.', 'Read this carefully before continuing. Your data cannot be recovered.')}</p>
            </header>
            <p className="g-danger-banner"><BankIcon name="connectError" />
                {tr('Hành động này không thể hoàn tác. Tài khoản bị xóa sẽ mất vĩnh viễn.', 'This action is irreversible. Your account will be permanently deleted.')}
            </p>
            <section className="bank-card g-delete-card">
                <AccountTitle icon="gTrash" tone="red">{tr('Những gì sẽ bị xóa', 'What will be deleted')}</AccountTitle>
                <ul>{items.map((item) => <li key={item}><IconBubble name="gCross" tone="red" size={20} />{item}</li>)}</ul>
            </section>
            <form className="bank-stack g-delete-form" onSubmit={(event) => void submit(event)} noValidate>
                <section className="bank-card g-delete-card">
                    <AccountTitle icon="gLock">{tr('Xác nhận danh tính', 'Verify your identity')}</AccountTitle>
                    <AccountField label={tr('Nhập email của bạn để xác nhận', 'Enter your email to confirm')}>
                        <input type="email" autoComplete="username" placeholder={user?.email ? tr(`Nhập ${user.email}`, `Enter ${user.email}`) : 'Email'}
                            value={email} onChange={(event) => { setEmail(event.target.value); setError(''); }} disabled={busy} />
                    </AccountField>
                    <AccountPassword label={tr('Nhập mật khẩu', 'Enter your password')} placeholder={tr('Mật khẩu hiện tại', 'Current password')}
                        value={password} onChange={(value) => { setPassword(value); setError(''); }} disabled={busy} />
                    <label className="f-choice f-check">
                        <input type="checkbox" checked={confirm} onChange={(event) => setConfirm(event.target.checked)} disabled={busy} />
                        <span className="f-check-box" aria-hidden="true"><BankIcon name="fTick" /></span>
                        {tr('Tôi hiểu rằng hành động này không thể hoàn tác', 'I understand that this action cannot be undone')}
                    </label>
                    {loading && !user && <p role="status" className="bank-copy">{tr('Đang xác minh tài khoản…', 'Checking your account…')}</p>}
                    {profileError && <AccountError error={profileError} retry={reload} />}
                    {email && user && !verified && <p className="bank-muted">{tr('Email cần khớp với email trong hồ sơ.', 'Use the email address shown in your profile.')}</p>}
                    {error && <AccountError error={tr(error)} />}
                </section>
                <div className="bank-actions bank-actions--end">
                    <Link className="bank-button bank-button--primary" to="/profile">{tr('Hủy bỏ', 'Cancel')}</Link>
                    <button type="submit" className="bank-button bank-button--danger g-delete-confirm" disabled={!ready}>
                        {busy ? tr('Đang xóa…', 'Deleting…') : tr('Xóa tài khoản vĩnh viễn', 'Permanently delete account')}
                    </button>
                </div>
            </form>
        </div>
    </div></AppShell>;
}
