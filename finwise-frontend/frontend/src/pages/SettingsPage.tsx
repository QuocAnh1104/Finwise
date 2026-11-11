import { useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import type { Preferences } from '../account';
import { useAccount, useText } from '../accountState';
import { apiDownload, apiPost } from '../api';
import { dateLabel } from '../banking';
import { AccountError, AccountSwitch, AccountTitle } from '../components/AccountUi';
import { AppShell } from '../components/AppShell';
import { BankIcon } from '../components/bankingUi';
import { DebtHeading } from '../components/DebtUi';
import { dateWindow, downloadFile, isoDay } from '../sectionC';
import { ReportDialog } from './AnalyticsPage';
import { LegalLink } from '../components/LegalLink';

export default function SettingsPage() {
    const tr = useText();
    const { user, preferences, savePreferences, preferencesError, loadingPreferences, savingPreferences, reload } = useAccount();
    const [operation, setOperation] = useState<'csv' | 'logout' | null>(null);
    const [report, setReport] = useState(false);
    const [error, setError] = useState('');
    const lock = useRef(false);
    const preferenceBusy = loadingPreferences || savingPreferences || Boolean(preferencesError);
    const legalLabels = { terms: tr('Điều khoản sử dụng', 'Terms of use'), privacy: tr('Chính sách bảo mật', 'Privacy policy') };
    const version = import.meta.env.VITE_APP_VERSION || tr('1.0.0 (bản đồ án)', '1.0.0 (project build)');
    const updated = import.meta.env.VITE_APP_UPDATED_AT || '2026-11-09';

    async function change(patch: Partial<Preferences>) {
        setError('');
        try { await savePreferences(patch); } catch (e) { setError((e as Error).message); }
    }
    async function run(action: 'csv' | 'logout') {
        if (lock.current) return;
        lock.current = true; setError(''); setOperation(action);
        try {
            if (action === 'csv') {
                downloadFile(await apiDownload('/transactions/export'), `finwise-giao-dich-${isoDay(new Date())}.csv`);
            } else {
                const result = await apiPost('/auth/logout');
                if (result.status !== 204) throw new Error(result.body?.error?.message ?? tr('Không đăng xuất được.', 'Could not sign out.'));
                window.location.replace('/login');
            }
        } catch (e) { setError((e as Error).message); }
        finally { lock.current = false; setOperation(null); }
    }

    return <AppShell banking><div className="bank-page section-g">
        <DebtHeading title={tr('Cài đặt', 'Settings')} subtitle={tr('Giao diện, thông báo và dữ liệu ứng dụng', 'Appearance, notifications, and app data')}>
            {savingPreferences && <span className="bank-muted" role="status">{tr('Đang lưu cài đặt…', 'Saving settings…')}</span>}
        </DebtHeading>
        {preferencesError && <AccountError error={preferencesError} retry={reload} />}
        {error && <AccountError error={tr(error)} />}
        <div className="g-grid g-settings-grid">
            <div className="bank-stack g-main-stack">
                <section className="bank-card g-settings-card">
                    <AccountTitle icon="gSun">{tr('Giao diện', 'Appearance')}</AccountTitle>
                    <SettingRow label={tr('Chế độ tối', 'Dark mode')} description={tr('Giảm độ chói khi dùng buổi tối', 'Reduce glare at night')}>
                        <AccountSwitch label={tr('Chế độ tối', 'Dark mode')} checked={preferences.theme === 'dark'} disabled={preferenceBusy}
                            change={(enabled) => void change({ theme: enabled ? 'dark' : 'light' })} />
                    </SettingRow>
                    <SettingRow label={tr('Ngôn ngữ', 'Language')} description={tr('Ngôn ngữ hiển thị của ứng dụng', 'Display language')}>
                        <div className="bank-range g-language" aria-label={tr('Ngôn ngữ', 'Language')}>
                            {(['vi', 'en'] as const).map((language) => <button type="button" key={language} lang={language}
                                aria-pressed={preferences.language === language} disabled={preferenceBusy} onClick={() => void change({ language })}>
                                {language === 'vi' ? tr("Tiếng Việt") : 'English'}
                            </button>)}
                        </div>
                    </SettingRow>
                </section>
                <section className="bank-card g-settings-card">
                    <AccountTitle icon="gBell">{tr('Thông báo', 'Notifications')}</AccountTitle>
                    <SettingRow label={tr('Thông báo trong ứng dụng', 'In-app notifications')} description={tr('Hiện chuông và số thông báo chưa đọc', 'Show the unread count by the notification bell')}>
                        <AccountSwitch label={tr('Thông báo trong ứng dụng', 'In-app notifications')} checked={preferences.notifyInApp} disabled={preferenceBusy}
                            change={(notifyInApp) => void change({ notifyInApp })} />
                    </SettingRow>
                    <SettingRow label={tr('Thông báo qua email', 'Email notifications')}
                        description={tr(`Gửi cảnh báo quan trọng${user?.email ? ` tới ${user.email}` : ''}`, `Send important alerts${user?.email ? ` to ${user.email}` : ''}`)}>
                        <AccountSwitch label={tr('Thông báo qua email', 'Email notifications')} checked={preferences.notifyEmail} disabled={preferenceBusy}
                            change={(notifyEmail) => void change({ notifyEmail })} />
                    </SettingRow>
                    <p className="bank-muted g-settings-note"><BankIcon name="gNote" /><span>{tr('Chọn loại cảnh báo chi tiết tại', 'Choose specific alerts in')}{' '}
                        <Link to="/alert-settings">{tr('Cài đặt cảnh báo', 'Alert settings')}</Link>.</span></p>
                </section>
                <section className="bank-card g-settings-card">
                    <AccountTitle icon="gDatabase">{tr('Dữ liệu', 'Data')}</AccountTitle>
                    <SettingRow label={tr('Xuất dữ liệu', 'Export data')} description={tr('Tải toàn bộ giao dịch của bạn dạng CSV', 'Download all your transactions as CSV')}>
                        <button type="button" className="bank-button" disabled={Boolean(operation)} onClick={() => void run('csv')}><BankIcon name="cDownload" />
                            {operation === 'csv' ? tr('Đang xuất…', 'Exporting…') : tr('Xuất CSV', 'Export CSV')}
                        </button>
                    </SettingRow>
                    <SettingRow label={tr('Tần suất đồng bộ ngân hàng', 'Bank sync frequency')} description={tr('Cập nhật số dư và giao dịch từ ngân hàng đã kết nối', 'Update balances and transactions from connected banks')}>
                        <span className="g-input-icon g-sync"><select aria-label={tr('Tần suất đồng bộ ngân hàng', 'Bank sync frequency')} value={preferences.syncFrequency}
                            disabled={preferenceBusy} onChange={(event) => void change({ syncFrequency: event.target.value as Preferences['syncFrequency'] })}>
                            <option value="6h">{tr('Mỗi 6 giờ', 'Every 6 hours')}</option><option value="12h">{tr('Mỗi 12 giờ', 'Every 12 hours')}</option>
                        </select><BankIcon name="cDown" /></span>
                    </SettingRow>
                    <button type="button" className="bank-text-link g-text-button g-start" onClick={() => setReport(true)}>{tr('Xuất báo cáo PDF/Excel', 'Export PDF/Excel report')}</button>
                </section>
            </div>
            <aside className="bank-stack g-main-stack">
                <section className="bank-card bank-stack g-about-card">
                    <AccountTitle icon="info" small>{tr('Về ứng dụng', 'About the app')}</AccountTitle>
                    <dl className="bank-details">
                        <div className="bank-between"><dt>{tr('Phiên bản', 'Version')}</dt><dd className="bank-mono">{version}</dd></div>
                        <div className="bank-between"><dt>{tr('Cập nhật gần nhất', 'Last updated')}</dt><dd>{dateLabel(updated)}</dd></div>
                    </dl>
                    <hr className="bank-rule" />
                    {(['terms', 'privacy'] as const).map((key) => {
                        const content = <><BankIcon name={key === 'terms' ? 'gTerms' : 'gShield'} /><span>{legalLabels[key]}</span><BankIcon name="cCategoryRight" /></>;
                        return <LegalLink key={key} document={key} className="g-menu-link">{content}</LegalLink>;
                    })}
                </section>
                <button type="button" className="bank-button" disabled={Boolean(operation)} onClick={() => void run('logout')}>
                    <BankIcon name="gLogout" />{operation === 'logout' ? tr('Đang đăng xuất…', 'Signing out…') : tr('Đăng xuất', 'Sign out')}
                </button>
            </aside>
        </div>
        {report && <ReportDialog bounds={dateWindow('month')} accountId="" onClose={() => setReport(false)} />}
    </div></AppShell>;
}

function SettingRow({ label, description, children }: { label: string; description: string; children: ReactNode }) {
    const tr = useText();
    return <div className="bank-between g-setting-row">
        <div><strong>{tr(label)}</strong><p className="bank-copy">{tr(description)}</p></div>{children}
    </div>;
}
