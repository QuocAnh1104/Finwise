import { useEffect, useRef, useState } from 'react';
import type { FormEvent, ReactNode } from 'react';
import { useSearchParams } from 'react-router-dom';
import { apiPost, apiPut } from '../api';
import { useAccount, useText } from '../accountState';
import { useAlertBadge } from '../alertBadge';
import { budgetThresholds, validAlertAmount, validDaysBefore } from '../alerts';
import type { AlertConfig, AlertSettings } from '../alerts';
import { accountLabel, money } from '../banking';
import type { AccountList } from '../banking';
import { AppShell } from '../components/AppShell';
import { BankIcon, IconBubble } from '../components/bankingUi';
import { AmountInput, DebtError, DebtHeading, DebtTitle } from '../components/DebtUi';
import { useSectionData } from '../sectionC';
import './sectionF.css';

type Draft = Omit<AlertSettings, 'budget' | 'anomaly' | 'reminder' | 'lowBalance'> & {
    budget: Omit<AlertSettings['budget'], 'categories'> & { categories: { categoryId: string; name: string; monthlyLimit: string }[] };
    anomaly: Omit<AlertSettings['anomaly'], 'amountThreshold'> & { amountThreshold: string };
    reminder: Omit<AlertSettings['reminder'], 'daysBefore'> & { daysBefore: string };
    lowBalance: Omit<AlertSettings['lowBalance'], 'threshold'> & { threshold: string };
};

function makeDraft(settings: AlertSettings): Draft {
    return {
        ...settings,
        budget: { ...settings.budget, categories: settings.budget.categories.map((item) => ({ ...item, monthlyLimit: String(item.monthlyLimit) })) },
        anomaly: { ...settings.anomaly, amountThreshold: String(settings.anomaly.amountThreshold) },
        reminder: { ...settings.reminder, daysBefore: String(settings.reminder.daysBefore) },
        lowBalance: { ...settings.lowBalance, threshold: String(settings.lowBalance.threshold) },
    };
}

export default function AlertSettingsPage() {
    const tr = useText();
    const [params] = useSearchParams();
    const [revision, setRevision] = useState(0);
    const result = useSectionData<{ data: AlertConfig }>('/alert-settings', revision);
    const accounts = useSectionData<{ data: AccountList }>('/accounts', revision);
    const { user } = useAccount();
    const email = user?.email;
    return <AppShell banking><div className="bank-page section-f">
        <DebtHeading title={tr("Cài đặt cảnh báo")} subtitle={tr("Chọn loại cảnh báo bạn muốn nhận và ngưỡng kích hoạt")} back={{ to: '/alerts', label: tr("Thông báo") }} />
        {!result && <p className="bank-copy" role="status">{tr("Đang tải cài đặt…")}</p>}
        {result?.error && <DebtError error={tr(result.error)} retry={() => setRevision((value) => value + 1)} />}
        {result?.data && <SettingsForm config={result.data.data} accounts={accounts?.data?.data.accounts} accountError={accounts?.error}
            email={email} focusBudget={params.get('focus') === 'budget'} focusCategory={params.get('category')} />}
    </div></AppShell>;
}

function SettingsForm({ config, accounts, accountError, email, focusBudget, focusCategory }: {
    config: AlertConfig; accounts?: AccountList['accounts']; accountError?: string;
    email?: string; focusBudget: boolean; focusCategory: string | null;
}) {
    const tr = useText();
    const [draft, setDraft] = useState(() => makeDraft(config.settings));
    const [debts, setDebts] = useState(config.availableDebts);
    const [busy, setBusy] = useState<'save' | 'reset' | null>(null);
    const [notice, setNotice] = useState('');
    const [error, setError] = useState('');
    const { applyChannels } = useAccount();
    const { refresh: refreshAlerts } = useAlertBadge();
    const budgetHeading = useRef<HTMLElement>(null);
    const lock = useRef(false);

    useEffect(() => {
        if (!focusBudget) return;
        const input = focusCategory ? document.getElementById(`f-budget-${focusCategory}`) : null;
        (input ?? budgetHeading.current)?.focus();
    }, [focusBudget, focusCategory]);

    function patch<K extends keyof Draft>(key: K, value: Partial<Draft[K]>) {
        setDraft((current) => ({ ...current, [key]: { ...current[key], ...value } }));
        setNotice('');
        setError('');
    }
    function changeLimit(categoryId: string, monthlyLimit: string) {
        patch('budget', { categories: draft.budget.categories.map((item) => item.categoryId === categoryId ? { ...item, monthlyLimit } : item) });
    }
    async function save(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        if (lock.current) return;
        const amounts = [...draft.budget.categories.map((item) => item.monthlyLimit), draft.anomaly.amountThreshold, draft.lowBalance.threshold];
        if (amounts.some((value) => value === '' || !validAlertAmount(Number(value)))) {
            setError('Nhập số tiền hợp lệ cho các ngưỡng cảnh báo và ngân sách.');
            return;
        }
        const daysBefore = Number(draft.reminder.daysBefore);
        if (!validDaysBefore(daysBefore)) {
            setError('Số ngày nhắc trước phải là số nguyên từ 1 đến 30.');
            return;
        }
        const settings: AlertSettings = {
            ...draft,
            budget: { ...draft.budget, categories: draft.budget.categories.map((item) => ({ ...item, monthlyLimit: Number(item.monthlyLimit) })) },
            anomaly: { ...draft.anomaly, amountThreshold: Number(draft.anomaly.amountThreshold) },
            reminder: { ...draft.reminder, daysBefore },
            lowBalance: { ...draft.lowBalance, threshold: Number(draft.lowBalance.threshold) },
        };
        await persist('save', settings);
    }
    async function persist(operation: 'save' | 'reset', settings?: AlertSettings) {
        if (lock.current) return;
        lock.current = true;
        setBusy(operation); setNotice(''); setError('');
        try {
            const { status, body } = operation === 'reset' ? await apiPost('/alert-settings/reset') : await apiPut('/alert-settings', settings);
            if (status !== 200 || !body?.data?.settings) throw new Error(body?.error?.message ?? 'Không cập nhật được cài đặt cảnh báo.');
            setDraft(makeDraft(body.data.settings));
            applyChannels(body.data.settings.channels);
            refreshAlerts();
            if (operation === 'reset') setDebts(body.data.availableDebts);
            setNotice(operation === 'reset' ? 'Đã khôi phục cài đặt mặc định.' : 'Đã lưu cài đặt cảnh báo.');
        } catch (error) {
            setError((error as Error).message);
        } finally {
            lock.current = false;
            setBusy(null);
        }
    }

    const preview = draft.budget.categories.find((item) => item.categoryId === focusCategory) ?? draft.budget.categories[0];
    const previewLimit = Number(preview?.monthlyLimit || 0);
    const previewThreshold = draft.budget.thresholdPercent;
    return <form className="f-grid f-settings-grid" onSubmit={(event) => void save(event)} noValidate>
        <fieldset className="f-settings-fields" disabled={Boolean(busy)} aria-label={tr("Ngưỡng cảnh báo")}>
            <section ref={budgetHeading} tabIndex={-1} className="bank-card f-config-card">
                <ConfigHeading icon="fTarget" title={tr("Cảnh báo ngân sách")} description={tr("Báo khi chi tiêu của một danh mục sắp hoặc đã vượt ngân sách")}
                    enabled={draft.budget.enabled} onToggle={(enabled) => patch('budget', { enabled })} />
                <hr className="bank-rule" />
                <strong className="f-field-title">{tr("Ngân sách theo danh mục (VND/tháng)")}</strong>
                <div className="f-budget-grid">{draft.budget.categories.map((item) => <label key={item.categoryId} className="f-field" htmlFor={`f-budget-${item.categoryId}`}>
                    {item.name}<AmountInput id={`f-budget-${item.categoryId}`} value={item.monthlyLimit} onChange={(value) => changeLimit(item.categoryId, value)} />
                </label>)}</div>
                <fieldset className="f-thresholds">
                    <legend>{tr("Báo khi đạt ngưỡng")}</legend>
                    <div className="bank-actions">{budgetThresholds.map((threshold) => <label key={threshold} className="f-choice">
                        <input type="radio" name="threshold" value={threshold} checked={draft.budget.thresholdPercent === threshold}
                            onChange={() => patch('budget', { thresholdPercent: threshold })} />{threshold}{tr("% ngân sách")}</label>)}</div>
                </fieldset>
            </section>
            <section className="bank-card f-config-card">
                <ConfigHeading icon="fAnomalyTitle" title={tr("Giao dịch bất thường")} description={tr("Phát hiện giao dịch khác thói quen chi tiêu của bạn")}
                    enabled={draft.anomaly.enabled} onToggle={(enabled) => patch('anomaly', { enabled })} />
                <hr className="bank-rule" />
                <label className="f-field">{tr("Cảnh báo khi giao dịch lớn hơn (VND)")}<AmountInput value={draft.anomaly.amountThreshold} onChange={(amountThreshold) => patch('anomaly', { amountThreshold })} />
                </label>
                <Toggle label={tr("Merchant lần đầu xuất hiện")} description={tr("Báo khi bạn chi tại nơi chưa từng giao dịch")}
                    checked={draft.anomaly.newMerchant} change={(newMerchant) => patch('anomaly', { newMerchant })} />
                <Toggle label={tr("Thời gian bất thường")} description={tr("Báo khi giao dịch phát sinh ngoài khung giờ quen thuộc")}
                    checked={draft.anomaly.unusualTime} change={(unusualTime) => patch('anomaly', { unusualTime })} />
            </section>
            <section className="bank-card f-config-card">
                <ConfigHeading icon="fReminderTitle" title={tr("Nhắc thanh toán")} description={tr("Nhắc trước hạn trả nợ và các khoản phải trả định kỳ")}
                    enabled={draft.reminder.enabled} onToggle={(enabled) => patch('reminder', { enabled })} />
                <hr className="bank-rule" />
                <label className="f-field f-days">{tr("Nhắc trước (ngày)")}<input type="number" min={1} max={30} value={draft.reminder.daysBefore} onChange={(event) => patch('reminder', { daysBefore: event.target.value })} />
                </label>
                <div className="bank-stack f-choice-group"><strong className="f-field-title">{tr("Khoản cần nhắc")}</strong>
                    {debts.length ? debts.map((item) => <Check key={item.id} checked={draft.reminder.debtIds.includes(item.id)}
                        change={(checked) => patch('reminder', { debtIds: selectId(draft.reminder.debtIds, item.id, checked) })}>
                        {item.name}{item.monthlyPayment ? ` · ${money(item.monthlyPayment)}` : ''}{item.paymentDay ? tr(" · ngày {0} hàng tháng", undefined, item.paymentDay) : ''}
                    </Check>) : <p className="bank-copy">{tr("Chưa có khoản nợ cần nhắc.")}</p>}
                </div>
            </section>
            <section className="bank-card f-config-card">
                <ConfigHeading icon="cardBell" title={tr("Cảnh báo số dư thấp")} description={tr("Báo khi số dư tài khoản xuống dưới ngưỡng đã đặt")}
                    enabled={draft.lowBalance.enabled} onToggle={(enabled) => patch('lowBalance', { enabled })} />
                <hr className="bank-rule" />
                <label className="f-field">{tr("Ngưỡng số dư thấp (VND)")}<AmountInput value={draft.lowBalance.threshold} onChange={(threshold) => patch('lowBalance', { threshold })} />
                </label>
                <div className="bank-stack f-choice-group">
                    <strong className="f-field-title">{tr("Tài khoản theo dõi")}</strong>
                    <p className="bank-copy">{tr("Để trống để theo dõi tất cả tài khoản.")}</p>
                    {accounts?.map((item) => <Check key={item.id} checked={draft.lowBalance.accountIds.includes(item.id)}
                        change={(checked) => patch('lowBalance', { accountIds: selectId(draft.lowBalance.accountIds, item.id, checked) })}>
                        {accountLabel(item)}
                    </Check>)}
                    {accounts?.length === 0 && <p className="bank-muted">{tr("Chưa có tài khoản kết nối.")}</p>}
                    {accountError && <p className="bank-error">{accountError}</p>}
                </div>
            </section>
        </fieldset>
        <aside className="bank-stack f-settings-aside">
            <fieldset className="bank-card bank-stack f-channel" disabled={Boolean(busy)} aria-label={tr("Nhận cảnh báo qua")}>
                <DebtTitle icon="cardBell" small>{tr("Nhận cảnh báo qua")}</DebtTitle>
                <Check checked={draft.channels.inApp} change={(inApp) => patch('channels', { inApp })}>{tr("Thông báo trong ứng dụng")}</Check>
                <Check checked={draft.channels.email} change={(enabled) => patch('channels', { email: enabled })}>Email{email ? ` · ${email}` : ''}</Check>
            </fieldset>
            <section className="bank-card bank-stack f-preview">
                <DebtTitle icon="eEye" small>{tr("Xem trước thông báo")}</DebtTitle>
                {draft.budget.enabled && preview && previewLimit > 0 ? <div className="f-preview-row">
                    <IconBubble name="alertBudget" tone="amber" size={40} />
                    <span className="f-notification-copy"><strong>{previewThreshold === 100 ? tr("Đã chạm") : tr("Sắp chạm")}{tr(" ngân sách ")}{preview.name}</strong>
                        <span>{tr("Bạn đã chi ")}{money(Math.round(previewLimit * previewThreshold / 100))} / {money(previewLimit)} ({previewThreshold}%)</span><small>{tr("Ví dụ")}</small>
                    </span>
                </div> : <p className="bank-copy">{tr("Bật cảnh báo ngân sách và nhập hạn mức để xem ví dụ.")}</p>}
                <hr className="bank-rule" />
            </section>
            <div className="bank-stack f-save-actions">
                <button type="submit" className="bank-button bank-button--primary" disabled={Boolean(busy)}>{busy === 'save' ? tr("Đang lưu…") : tr("Lưu cài đặt")}</button>
                <button type="button" className="bank-text-link f-reset" disabled={Boolean(busy)} onClick={() => void persist('reset')}>{busy === 'reset' ? tr("Đang khôi phục…") : tr("Khôi phục mặc định")}</button>
                {notice && <p className="f-save-notice" role="status">{tr(notice)}</p>}
                {error && <DebtError error={tr(error)} />}
            </div>
        </aside>
    </form>;
}

const selectId = (ids: string[], id: string, checked: boolean) => checked ? [...ids, id] : ids.filter((value) => value !== id);

function ConfigHeading({ icon, title, description, enabled, onToggle }: {
    icon: string; title: string; description: string; enabled: boolean; onToggle: (value: boolean) => void;
}) {
    const tr = useText();
    return <div className="bank-between f-config-heading">
        <div><DebtTitle icon={icon}>{title}</DebtTitle><p className="bank-copy">{tr(description)}</p></div>
        <input className="f-switch" aria-label={title} type="checkbox" role="switch" checked={enabled} onChange={(event) => onToggle(event.target.checked)} />
    </div>;
}

function Toggle({ label, description, checked, change }: { label: string; description: string; checked: boolean; change: (value: boolean) => void }) {
    const tr = useText();
    return <label className="bank-between f-config-heading"><span><strong className="f-field-title">{tr(label)}</strong><small className="bank-copy">{tr(description)}</small></span>
        <input className="f-switch" aria-label={tr(label)} type="checkbox" role="switch" checked={checked} onChange={(event) => change(event.target.checked)} />
    </label>;
}

function Check({ checked, change, children }: { checked: boolean; change: (value: boolean) => void; children: ReactNode }) {
    return <label className="f-choice f-check">
        <input type="checkbox" checked={checked} onChange={(event) => change(event.target.checked)} />
        <span className="f-check-box" aria-hidden="true"><BankIcon name="fTick" /></span>
        <span>{children}</span>
    </label>;
}
