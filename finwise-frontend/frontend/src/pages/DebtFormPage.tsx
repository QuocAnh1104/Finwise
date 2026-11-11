import { useText } from '../accountState';
import { useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { apiPatch, apiPost } from '../api';
import { dateLabel, money } from '../banking';
import { debtPath, debtSubmissionKey, debtTypes, isoDate, monthDate, monthlyInterest, payoff, vn } from '../debts';
import type { Debt, DebtDetail, DebtInput, DebtType } from '../debts';
import { useSectionData } from '../sectionC';
import { AppShell } from '../components/AppShell';
import { BankIcon } from '../components/bankingUi';
import { AmountInput, DebtError, DebtFields, DebtHeading, DebtProgress, DebtTitle } from '../components/DebtUi';

export default function DebtFormPage() {
    const tr = useText();
    const { debtId } = useParams();
    const [revision, setRevision] = useState(0);
    const result = useSectionData<{ data: DebtDetail }>(debtId ? debtPath(debtId) : null, revision);
    const debt = result?.data?.data.debt;
    return <AppShell banking><div className="bank-page section-e">
        <DebtHeading back={{ to: debtId ? debtPath(debtId) : '/debts', label: debtId ? tr("Chi tiết khoản nợ") : tr("Quản lý nợ"), icon: 'eFormBack' }}
            title={debtId ? tr("Sửa khoản nợ") : tr("Thêm khoản nợ")} subtitle={tr("Nhập thông tin để theo dõi tiến độ và tính lãi tự động")} />
        {debtId && !result && <p role="status">{tr("Đang tải khoản nợ…")}</p>}
        {result?.error && <DebtError error={tr(result.error)} retry={() => setRevision((n) => n + 1)} />}
        {(!debtId || debt) && <DebtForm key={debtId ?? 'new'} debt={debt} />}
    </div></AppShell>;
}

const draftOf = (debt?: Debt) => ({
    name: debt?.name ?? '', type: debt?.type ?? 'personal_loan', lender: debt?.lender ?? '',
    principal: debt?.principal?.toString() ?? '', paidAmount: debt?.paidAmount?.toString() ?? '0',
    interestRate: debt?.interestRate?.toString() ?? '', startDate: debt?.startDate ?? '', termMonths: debt?.termMonths?.toString() ?? '',
    monthlyPayment: debt?.monthlyPayment?.toString() ?? '', paymentDay: debt?.paymentDay?.toString() ?? '', note: debt?.note ?? '',
});
type Draft = ReturnType<typeof draftOf>;
function DebtForm({ debt }: { debt?: Debt }) {
    const tr = useText();
    const navigate = useNavigate();
    const [draft, setDraft] = useState(() => draftOf(debt));
    const [touched, setTouched] = useState<Partial<Record<keyof Draft, boolean>>>({});
    const [submitted, setSubmitted] = useState(false);
    const [busy, setBusy] = useState(false);
    const lock = useRef(false);
    const submission = useRef<{ body: string; key: string } | null>(null);
    const [error, setError] = useState('');
    const plaid = debt?.source === 'plaid';
    const principal = Number(draft.principal);
    const paid = Number(draft.paidAmount);
    const interestRate = Number(draft.interestRate);
    const remaining = Math.max(0, principal - paid);
    const percentage = principal ? Math.min(100, paid / principal * 100) : 0;
    const errors: Partial<Record<keyof Draft, string>> = {
        name: !draft.name.trim() ? 'Vui lòng nhập tên khoản nợ.' : undefined,
        lender: !draft.lender.trim() ? 'Vui lòng nhập nguồn cho vay.' : undefined,
        principal: !principal || !Number.isSafeInteger(principal) ? 'Nhập số tiền vay gốc lớn hơn 0.' : undefined,
        paidAmount: !draft.paidAmount ? 'Vui lòng nhập số tiền đã trả.' : paid > principal ? 'Số tiền đã trả không được vượt quá tiền vay gốc.' : undefined,
        interestRate: !draft.interestRate ? 'Vui lòng nhập lãi suất.' : interestRate < 0 || interestRate > 100 ? 'Lãi suất phải từ 0 đến 100%.' : undefined,
        termMonths: draft.termMonths && (!Number.isInteger(Number(draft.termMonths)) || Number(draft.termMonths) < 1 || Number(draft.termMonths) > 1200) ? 'Kỳ hạn phải từ 1 đến 1.200 tháng.' : undefined,
        startDate: draft.startDate && draft.startDate > isoDate(new Date()) ? 'Ngày bắt đầu không được sau hôm nay.' : undefined,
    };
    const visible = (field: keyof Draft) => (submitted || touched[field]) && !plaid ? errors[field] : undefined;
    function change<K extends keyof Draft>(key: K, value: Draft[K]) { setDraft((current) => ({ ...current, [key]: value })); }
    function touch(field: keyof Draft) { setTouched((current) => ({ ...current, [field]: true })); }
    let end = '';
    if (!errors.interestRate && remaining && Number(draft.monthlyPayment) > monthlyInterest(remaining, interestRate)) {
        try {
            const first = monthDate(isoDate(new Date()), 0, Number(draft.paymentDay) || undefined);
            const next = first < isoDate(new Date()) ? monthDate(first, 1, Number(draft.paymentDay) || undefined) : first;
            end = payoff(remaining, interestRate, Number(draft.monthlyPayment), next, Number(draft.paymentDay) || undefined).payoffDate ?? '';
        } catch { /* Chưa đủ thông tin để ước tính. */ }
    }
    async function save(event: FormEvent) {
        event.preventDefault();
        setSubmitted(true);
        if (lock.current || (!plaid && Object.values(errors).some(Boolean))) return;
        lock.current = true;
        setBusy(true); setError('');
        const optionalNumber = (value: string) => value ? Number(value) : null;
        const data: DebtInput = {
            name: draft.name.trim(), type: draft.type, lender: draft.lender.trim(), principal, paidAmount: paid, interestRate,
            startDate: draft.startDate || null, termMonths: optionalNumber(draft.termMonths), monthlyPayment: optionalNumber(draft.monthlyPayment),
            paymentDay: optionalNumber(draft.paymentDay), note: draft.note.trim() || null,
        };
        try {
            submission.current = debtSubmissionKey(submission.current, data);
            const response = debt ? await apiPatch(debtPath(debt.id), plaid ? { note: data.note, paymentDay: data.paymentDay } : data)
                : await apiPost('/debts', data, undefined, submission.current.key);
            if (response.status !== (debt ? 200 : 201)) throw new Error(response.body?.error?.message || 'Không lưu được khoản nợ.');
            navigate(debt ? debtPath(debt.id) : '/debts', { replace: true });
        } catch (e) { setError((e as Error).message); }
        finally { setBusy(false); lock.current = false; }
    }

    return <div className="e-grid e-detail-grid">
        <form className="bank-card e-form" onSubmit={(event) => void save(event)} noValidate>
            <DebtTitle icon="eFormInfo">{tr("Thông tin cơ bản")}</DebtTitle>
            {plaid && <p className="e-note">{tr("Khoản nợ đồng bộ từ ngân hàng chỉ cho phép sửa ngày thanh toán và ghi chú.")}</p>}
            <div className="e-form-grid">
                <Field label={tr("Tên khoản nợ *")} error={visible('name')}><input value={draft.name} disabled={plaid || busy} maxLength={120} placeholder={tr("Ví dụ: Vay mua laptop")}
                    onChange={(event) => change('name', event.target.value)} onBlur={() => touch('name')} /></Field>
                <Field label={tr("Loại nợ *")}><select value={draft.type} disabled={plaid || busy} onChange={(event) => change('type', event.target.value as DebtType)}>
                    {Object.entries(debtTypes).map(([key, label]) => <option key={key} value={key}>{tr(label)}</option>)}
                </select></Field>
                <Field label={tr("Ngân hàng / nguồn cho vay *")} wide error={visible('lender')}><input value={draft.lender} disabled={plaid || busy} maxLength={120} placeholder={tr("Ví dụ: Techcombank")}
                    onChange={(event) => change('lender', event.target.value)} onBlur={() => touch('lender')} /></Field>
            </div>
            <h3>{tr("Số tiền và lãi suất")}</h3>
            <div className="e-form-grid">
                <Field label={tr("Tổng số tiền vay gốc (VND) *")} error={visible('principal')}><AmountInput value={draft.principal} disabled={plaid || busy}
                    placeholder="30.000.000" onChange={(value) => change('principal', value)} /></Field>
                <Field label={tr("Số tiền đã trả (VND) *")} error={visible('paidAmount')}><AmountInput value={draft.paidAmount} disabled={plaid || busy}
                    onChange={(value) => change('paidAmount', value)} /></Field>
                <Field label={tr("Lãi suất (%/năm) *")} wide error={visible('interestRate')}><input type="number" min="0" max="100" step="any" value={draft.interestRate}
                    disabled={plaid || busy} placeholder={tr("Ví dụ: 12")} onChange={(event) => change('interestRate', event.target.value)} onBlur={() => touch('interestRate')} /></Field>
            </div>
            <h3>{tr("Kỳ hạn và thanh toán")}</h3>
            <div className="e-form-grid">
                <Field label={tr("Ngày bắt đầu vay")} error={visible('startDate')}><input type="date" value={draft.startDate} disabled={plaid || busy} max={isoDate(new Date())} onChange={(event) => change('startDate', event.target.value)} /></Field>
                <Field label={tr("Kỳ hạn (tháng)")} error={visible('termMonths')}><input type="number" min="1" max="1200" value={draft.termMonths} disabled={plaid || busy}
                    placeholder="24" onChange={(event) => change('termMonths', event.target.value)} /></Field>
                <Field label={tr("Số tiền trả hàng kỳ (VND)")}><AmountInput value={draft.monthlyPayment} placeholder="1.500.000" disabled={plaid || busy} onChange={(value) => change('monthlyPayment', value)} /></Field>
                <Field label={tr("Ngày thanh toán hàng kỳ")}><select aria-label={tr("Ngày thanh toán hàng kỳ")} value={draft.paymentDay} disabled={busy} onChange={(event) => change('paymentDay', event.target.value)}>
                    <option value="">{tr("Chọn ngày trong tháng")}</option>{Array.from({ length: 31 }, (_, i) => <option value={i + 1} key={i}>{i + 1}{tr(" hàng tháng")}</option>)}
                </select></Field>
            </div>
            <Field label={tr("Ghi chú")}><textarea value={draft.note} maxLength={500} disabled={busy} placeholder={tr("Ví dụ: vay để mua laptop làm việc.")}
                onChange={(event) => change('note', event.target.value)} /></Field>
            {error && <DebtError error={tr(error)} />}
            <footer className="bank-actions bank-actions--end e-form-footer">
                <Link className="bank-text-link" to={debt ? debtPath(debt.id) : '/debts'}>{tr("Hủy")}</Link>
                <button className="bank-button bank-button--primary" type="submit" disabled={busy}>{busy ? tr("Đang lưu…") : tr("Lưu khoản nợ")}</button>
            </footer>
        </form>
        <section className="bank-card bank-stack e-preview">
            <div className="bank-between"><DebtTitle icon="eEye" small>{tr("Xem trước")}</DebtTitle><span className="bank-badge">{tr("Tự cập nhật")}</span></div>
            <div className="e-preview-amount"><small>{tr("Còn lại")}</small><strong className="bank-mono bank-amount">{money(remaining)}</strong></div>
            <DebtProgress value={percentage} />
            <DebtFields rows={[
                [tr("Đã trả"), `${money(paid)} · ${vn(percentage)}%`],
                [tr("Lãi mỗi tháng (ước tính)"), errors.interestRate ? '—' : money(monthlyInterest(remaining, interestRate))],
                [tr("Dự kiến trả xong"), end ? dateLabel(end) : !remaining ? '—' : errors.interestRate ? tr("Chờ nhập lãi suất") : tr("Chờ mức trả phù hợp")],
            ]} />
            <p className="e-note bank-inline"><BankIcon name="eFormInfo" />{tr("Chỉ 6 trường có dấu * là bắt buộc. Các trường còn lại giúp tính lịch trả chính xác hơn.")}</p>
        </section>
    </div>;
}

export function Field({ label, error, wide, children }: { label: string; error?: string; wide?: boolean; children: React.ReactNode }) {
    const tr = useText();
    return <label className={`e-field${wide ? ' e-field-wide' : ''}${error ? ' e-field-invalid' : ''}`}>
        <span>{tr(label)}</span>{children}{error && <small className="bank-error" role="alert">{tr(error)}</small>}
    </label>;
}
