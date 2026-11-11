import { useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { accountDisplayIdentity, avatarLimit, avatarTypes, validPhone } from '../account';
import type { ProfilePatch, UserProfile } from '../account';
import { useAccount, useText } from '../accountState';
import { apiPatch, apiPut } from '../api';
import { dateLabel } from '../banking';
import { AccountError, AccountField, AccountTitle } from '../components/AccountUi';
import { AppShell } from '../components/AppShell';
import { BankIcon } from '../components/bankingUi';
import { DebtHeading } from '../components/DebtUi';
import { isoDay } from '../sectionC';

type Draft = { fullName: string; phone: string; dateOfBirth: string; gender: string; address: string };
function profileDraft(user: UserProfile): Draft {
    return { fullName: user.fullName, phone: (user.phone ?? '').replace(/^(\d{4})(\d{3})(\d{3})$/, '$1 $2 $3'),
        dateOfBirth: user.dateOfBirth ?? '', gender: user.gender ?? '', address: user.address ?? '' };
}

export default function ProfilePage() {
    const { user, profileError, loading, reload } = useAccount();
    const tr = useText();
    return <AppShell banking><div className="bank-page section-g">
        <DebtHeading title={tr('Hồ sơ cá nhân', 'Personal profile')} subtitle={tr('Quản lý thông tin tài khoản của bạn', 'Manage your account details')} />
        {loading && !user && <p className="bank-copy" role="status">{tr('Đang tải hồ sơ…', 'Loading your profile…')}</p>}
        {profileError && <AccountError error={profileError} retry={reload} />}
        {user && <ProfileForm key={user.id} user={user} />}
    </div></AppShell>;
}

function ProfileForm({ user }: { user: UserProfile }) {
    const { updateUser } = useAccount();
    const tr = useText();
    const [draft, setDraft] = useState(() => profileDraft(user));
    const [busy, setBusy] = useState<'profile' | 'avatar' | null>(null);
    const [notice, setNotice] = useState('');
    const [error, setError] = useState('');
    const upload = useRef<HTMLInputElement>(null);
    const lock = useRef(false);
    const joined = user.createdAt ? `${user.createdAt.slice(5, 7)}/${user.createdAt.slice(0, 4)}` : '';

    function change(key: keyof Draft, value: string) {
        setDraft((current) => ({ ...current, [key]: value }));
        setError(''); setNotice('');
    }
    async function save(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        if (lock.current) return;
        setError(''); setNotice('');
        const phone = draft.phone.trim().replace(/[ .()-]/g, '');
        if (!draft.fullName.trim()) return setError(tr('Nhập họ và tên.', 'Enter your full name.'));
        if (phone && !validPhone(phone)) return setError(tr('Số điện thoại không hợp lệ.', 'Enter a valid phone number.'));
        if (draft.dateOfBirth > isoDay(new Date())) return setError(tr('Ngày sinh không được ở tương lai.', 'Date of birth cannot be in the future.'));
        const values = { ...draft, fullName: draft.fullName.trim(), phone: phone || null, dateOfBirth: draft.dateOfBirth || null,
            gender: draft.gender || null, address: draft.address.trim() || null };
        const patch = Object.fromEntries(Object.entries(values).filter(([key, value]) => value !== (user[key as keyof Draft] ?? null))) as ProfilePatch;
        if (!Object.keys(patch).length) return setNotice(tr('Chưa có thay đổi cần lưu.', 'There are no changes to save.'));
        lock.current = true; setBusy('profile');
        try {
            const { status, body } = await apiPatch('/me', patch);
            if (status !== 200 || !body?.data?.user) throw new Error(body?.error?.message ?? tr('Không lưu được hồ sơ.', 'Could not save your profile.'));
            const saved: UserProfile = body.data.user;
            updateUser(saved);
            setDraft(profileDraft(saved));
            setNotice(tr('Đã lưu thay đổi.', 'Changes saved.'));
        } catch (e) { setError((e as Error).message); }
        finally { lock.current = false; setBusy(null); }
    }
    async function changeAvatar(file: File | undefined) {
        if (!file || lock.current) return;
        setError(''); setNotice('');
        if (!avatarTypes.includes(file.type)) return setError(tr('Chọn ảnh JPG hoặc PNG.', 'Choose a JPG or PNG image.'));
        if (file.size > avatarLimit) return setError(tr('Ảnh không được vượt quá 2 MB.', 'Image must be 2 MB or smaller.'));
        lock.current = true; setBusy('avatar');
        try {
            const form = new FormData();
            form.append('file', file);
            const { status, body } = await apiPut('/me/avatar', form);
            if (status !== 200 || !body?.data?.avatarUrl) throw new Error(body?.error?.message ?? tr('Không tải được ảnh.', 'Could not upload the image.'));
            updateUser({ ...user, avatarUrl: body.data.avatarUrl });
            setNotice(tr('Đã đổi ảnh đại diện.', 'Profile picture updated.'));
        } catch (e) { setError((e as Error).message); }
        finally { lock.current = false; setBusy(null); }
    }

    return <div className="g-grid g-profile-grid">
        <div className="bank-stack g-main-stack">
            <section className="bank-card bank-between g-profile-summary">
                <div className="bank-inline">
                    <span className="shell-avatar g-avatar">{user.avatarUrl ? <img src={user.avatarUrl} alt="" /> : accountDisplayIdentity(user).initials}</span>
                    <div><h2>{user.fullName}</h2><p className="bank-copy">{user.email}{joined ? ` · ${tr('tham gia', 'joined')} ${joined}` : ''}</p></div>
                </div>
                <input ref={upload} type="file" accept={avatarTypes.join(',')} aria-label={tr('Tệp ảnh đại diện', 'Profile picture file')} hidden
                    onChange={(event) => { const file = event.target.files?.[0]; event.target.value = ''; void changeAvatar(file); }} />
                <button type="button" className="bank-button" disabled={Boolean(busy)} onClick={() => upload.current?.click()}>
                    <BankIcon name="gUpload" />{busy === 'avatar' ? tr('Đang tải ảnh…', 'Uploading…') : tr('Đổi ảnh', 'Change photo')}
                </button>
            </section>
            <form className="bank-card g-profile-form" onSubmit={(event) => void save(event)} noValidate>
                <AccountTitle icon="gUser">{tr('Thông tin cá nhân', 'Personal information')}</AccountTitle>
                <div className="g-form-grid">
                    <AccountField label={tr('Họ và tên', 'Full name')}>
                        <input autoComplete="name" value={draft.fullName} onChange={(e) => change('fullName', e.target.value)} disabled={Boolean(busy)} />
                    </AccountField>
                    <AccountField label="Email" hint={tr('Email đã xác thực, liên hệ hỗ trợ để thay đổi', 'Contact support to change your verified email')}>
                        <input type="email" aria-label="Email" value={user.email} readOnly />
                    </AccountField>
                    <AccountField label={tr('Số điện thoại', 'Phone number')}>
                        <input type="tel" autoComplete="tel" value={draft.phone} onChange={(e) => change('phone', e.target.value)} disabled={Boolean(busy)} />
                    </AccountField>
                    <AccountField label={tr('Ngày sinh', 'Date of birth')}>
                        <span className="g-input-icon g-date"><input type="date" aria-label={tr('Ngày sinh', 'Date of birth')} autoComplete="bday" value={draft.dateOfBirth} max={isoDay(new Date())}
                            onChange={(e) => change('dateOfBirth', e.target.value)} disabled={Boolean(busy)} />
                            <span className="g-date-value" aria-hidden="true">{draft.dateOfBirth ? dateLabel(draft.dateOfBirth) : 'dd/mm/yyyy'}</span>
                            <BankIcon name="gDate" /></span>
                    </AccountField>
                    <AccountField label={tr('Giới tính', 'Gender')}>
                        <span className="g-input-icon"><select aria-label={tr('Giới tính', 'Gender')} value={draft.gender} onChange={(e) => change('gender', e.target.value)} disabled={Boolean(busy)}>
                            <option value="">{tr('Chưa chọn', 'Not specified')}</option><option value="female">{tr('Nữ', 'Female')}</option>
                            <option value="male">{tr('Nam', 'Male')}</option><option value="other">{tr('Khác', 'Other')}</option>
                        </select><BankIcon name="eSelect" /></span>
                    </AccountField>
                    <AccountField label={tr('Đơn vị tiền tệ mặc định', 'Default currency')}>
                        <input value={user.currency === 'VND' ? 'VND (đ)' : user.currency} readOnly />
                    </AccountField>
                    <AccountField label={tr('Địa chỉ', 'Address')} wide>
                        <input autoComplete="street-address" value={draft.address} onChange={(e) => change('address', e.target.value)} disabled={Boolean(busy)} />
                    </AccountField>
                </div>
                {error && <AccountError error={tr(error)} />}
                {notice && <p className="g-notice" role="status">{tr(notice)}</p>}
                <footer className="bank-actions bank-actions--end g-form-actions">
                    <button type="button" className="bank-text-link g-text-button" disabled={Boolean(busy)} onClick={() => { setDraft(profileDraft(user)); setError(''); setNotice(''); }}>{tr('Hủy', 'Cancel')}</button>
                    <button type="submit" className="bank-button bank-button--primary" disabled={Boolean(busy)}>
                        {busy === 'profile' ? tr('Đang lưu…', 'Saving…') : tr('Lưu thay đổi', 'Save changes')}
                    </button>
                </footer>
            </form>
        </div>
        <aside className="bank-stack">
            <nav className="bank-card g-link-card" aria-label={tr('Quản lý tài khoản', 'Manage account')}>
                <Link className="g-menu-link" to="/profile/security"><BankIcon name="gShield" /><span>{tr('Bảo mật tài khoản', 'Account security')}</span><BankIcon name="cCategoryRight" /></Link>
                <Link className="g-menu-link" to="/settings"><BankIcon name="sun" /><span>{tr('Cài đặt chung', 'General settings')}</span><BankIcon name="cCategoryRight" /></Link>
            </nav>
            <section className="bank-card bank-stack g-danger-card">
                <AccountTitle icon="gWarning" small tone="red">{tr('Vùng nguy hiểm', 'Danger zone')}</AccountTitle>
                <p className="bank-copy">{tr('Xóa tài khoản sẽ gỡ toàn bộ dữ liệu tài chính và lịch sử trò chuyện.', 'Deleting your account removes all financial data and chat history.')}</p>
                <Link className="bank-button g-danger-link" to="/profile/delete"><BankIcon name="trash" />{tr('Xóa tài khoản', 'Delete account')}</Link>
            </section>
        </aside>
    </div>;
}
