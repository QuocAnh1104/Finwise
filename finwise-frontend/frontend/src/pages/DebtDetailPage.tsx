import { useText } from '../accountState';
import { useRef, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { apiDelete, apiPost } from '../api';
import { dateLabel, money } from '../banking';
import { daysLeft, debtPath, debtSubmissionKey, debtType, isoDate, vn } from '../debts';
import type { Debt, DebtDetail } from '../debts';
import { useSectionData } from '../sectionC';
import { AppShell } from '../components/AppShell';
import { BankDialog, BankIcon } from '../components/bankingUi';
import { AmountInput, DebtError, DebtFields, DebtHeading, DebtProgress, DebtTable, DebtTitle } from '../components/DebtUi';
import { Field } from './DebtFormPage';

export default function DebtDetailPage() {
    const { debtId } = useParams();
    return <Detail key={debtId} id={debtId!} />;
}

function Detail({ id }: { id: string }) {
    const tr = useText();
    const path = debtPath(id);
    const [revision, setRevision] = useState(0);
    const [dialog, setDialog] = useState<'delete' | 'payment' | null>(null);
    const [showAll, setShowAll] = useState(false);
    const [notice, setNotice] = useState('');
    const result = useSectionData<{ data: DebtDetail }>(path, revision);
    const data = result?.data?.data;
    const debt = data?.debt;
    const progress = data?.progress;
    const due = debt?.nextDueDate;
    const left = due ? daysLeft(due) : 0;
    return <AppShell banking><div className="bank-page section-e">
        <DebtHeading back={{ to: '/debts', label: tr("Quản lý nợ") }} title={debt?.name ?? tr("Chi tiết khoản nợ")}
            subtitle={debt ? [debt.lender, tr("{0}%/năm", undefined, vn(debt.interestRate)), debt.termMonths ? tr("{0} tháng", undefined, debt.termMonths) : '',
                debt.startDate ? tr("bắt đầu {0}", undefined, dateLabel(debt.startDate)) : ''].filter(Boolean).join(' · ') : undefined}>
            {debt && <>
                <span className="bank-badge">{debt.remaining ? debtType(debt.type) : tr("Đã trả xong")}</span>
                <Link className="bank-button" to={`${path}/edit`}><BankIcon name="eEdit" />{tr("Sửa")}</Link>
                <button className="bank-button bank-button--danger" onClick={() => setDialog('delete')}><BankIcon name="eTrash" />{tr("Xóa")}</button>
            </>}
        </DebtHeading>
        {!result && <p role="status">{tr("Đang tải khoản nợ…")}</p>}
        {result?.error && <DebtError error={tr(result.error)} retry={() => setRevision((n) => n + 1)} />}
        {notice && <p className="bank-copy" role="status">{tr(notice)}</p>}
        {debt && progress && data && <div className="e-grid e-detail-grid">
            <div className="bank-stack e-main-stack">
                <section className="bank-card bank-stack e-balance">
                    <DebtTitle icon="eWallet">{tr("Còn lại")}</DebtTitle>
                    <div className="bank-between e-balance-amount"><strong className="bank-mono e-amount">{money(progress.remaining)}</strong>
                        <span><small>{tr("Dự kiến trả xong")}</small><strong className="bank-mono">{progress.expectedPayoffDate ? dateLabel(progress.expectedPayoffDate) : '—'}</strong></span>
                    </div>
                    <DebtProgress value={progress.paidPercent} />
                    <div className="bank-between e-caption"><strong>{tr("Đã trả ")}{money(debt.paidAmount)} · {vn(progress.paidPercent)}%</strong>
                        <span>{progress.remainingTerms != null ? tr("Còn {0} kỳ thanh toán", undefined, progress.remainingTerms) : tr("Chưa có lịch trả")}</span></div>
                </section>
                <section className="bank-card bank-stack e-chart-card">
                    <div className="bank-between e-chart-header">
                        <div><DebtTitle icon="analytics">{tr("Dư nợ theo thời gian")}</DebtTitle><p className="e-caption">{tr("Thực tế so với kế hoạch trả đều · đơn vị: triệu đồng")}</p></div>
                        <div className="e-legend"><span><i />{tr("Thực tế")}</span><span><i className="e-dashed" />{tr("Kế hoạch")}</span></div>
                    </div>
                    <BalanceChart points={data.balanceChart} />
                </section>
                <section className="bank-card e-table-card">
                    <header className="bank-between"><DebtTitle icon="receipt">{tr("Lịch sử thanh toán")}</DebtTitle>
                        {debt.remaining > 0 && <button className="bank-text-link e-link-button" onClick={() => setDialog('payment')}><BankIcon name="ePayPlus" />{tr("Ghi nhận thanh toán")}</button>}
                    </header>
                    {data.payments.length ? <>
                        <DebtTable headings={[tr("Ngày"), tr("Số tiền"), tr("Gốc"), tr("Lãi"), tr("Dư nợ")]} rows={data.payments.slice(0, showAll ? undefined : 3).map((row) => ({
                            id: row.id, cells: [dateLabel(row.date), ...[row.amount, row.principalPart, row.interestPart, row.balanceAfter].map((amount) => <span className="bank-mono">{money(amount)}</span>)],
                        }))} />
                        {data.payments.length > 3 && <footer><button className="bank-text-link e-link-button" aria-expanded={showAll} onClick={() => setShowAll(!showAll)}>
                            {showAll ? tr("Thu gọn") : tr("Xem tất cả {0} lần thanh toán", undefined, data.payments.length)}<BankIcon name="ePaymentNext" />
                        </button></footer>}
                    </> : <p className="bank-copy e-table-empty">{tr("Chưa có lần thanh toán nào.")}</p>}
                </section>
            </div>
            <div className="bank-stack e-aside">
                <section className="bank-card bank-stack e-preview">
                    <DebtTitle icon="eDetailInfo" small>{tr("Thông tin khoản nợ")}</DebtTitle>
                    <DebtFields rows={[
                        [tr("Ngân hàng"), debt.lender], [tr("Loại nợ"), debtType(debt.type)], [tr("Gốc ban đầu"), money(debt.principal)],
                        [tr("Lãi suất"), tr("{0}%/năm", undefined, vn(debt.interestRate))], [tr("Kỳ hạn"), debt.termMonths ? tr("{0} tháng", undefined, debt.termMonths) : '—'],
                        [tr("Ngày bắt đầu"), debt.startDate ? dateLabel(debt.startDate) : '—'], [tr("Trả hàng kỳ"), money(debt.monthlyPayment)],
                        [tr("Ngày thanh toán"), debt.paymentDay ? tr("{0} hàng tháng", undefined, debt.paymentDay) : '—'], ...(debt.note ? [[tr("Ghi chú"), debt.note] as [string, string]] : []),
                    ]} />
                    {due && <div className="e-due-note"><small>{tr("Kỳ tiếp theo · ")}{left < 0 ? tr("quá hạn {0} ngày", undefined, -left) : left ? tr("còn {0} ngày", undefined, left) : tr("hôm nay")}</small>
                        <strong>{money(debt.monthlyPayment)}{tr(" vào ")}{dateLabel(due)}</strong></div>}
                </section>
                <section className="bank-card bank-stack e-preview">
                    <DebtTitle icon="eCalc" small>{tr("Công cụ")}</DebtTitle>
                    <Link className="bank-button" to={`${path}/calculate`}><BankIcon name="eCalcButton" />{tr("Tính lãi suất")}</Link>
                    <Link className="bank-button bank-button--primary" to="/debts/strategies"><BankIcon name="eAiWhite" />{tr("Nhờ AI tư vấn chiến lược")}</Link>
                </section>
            </div>
        </div>}
        {debt && dialog && <DebtAction debt={debt} action={dialog} close={() => setDialog(null)} onPayment={() => {
            setDialog(null); setNotice('Đã ghi nhận thanh toán.'); setRevision((n) => n + 1);
        }} />}
    </div></AppShell>;
}

function BalanceChart({ points }: { points: DebtDetail['balanceChart'] }) {
    const tr = useText();
    if (!points.length) return <p className="bank-copy">{tr("Chưa có dữ liệu dư nợ.")}</p>;
    const largest = Math.max(1, ...points.flatMap((item) => [item.actual ?? 0, item.planned]));
    const unit = 10 ** Math.floor(Math.log10(largest / 3));
    const max = Math.ceil(largest / (unit * 3)) * unit * 3;
    const x = (i: number) => 4 + i * 680 / Math.max(1, points.length - 1);
    const y = (value: number) => 190 - value / max * 184;
    const actual = points.flatMap((item, i) => item.actual == null ? [] : [{ x: x(i), y: y(item.actual), value: item.actual, month: item.month }]);
    const last = actual.at(-1);
    const labels = Array.from(new Set(Array.from({ length: Math.min(5, points.length) }, (_, i) =>
        Math.round(i * (points.length - 1) / Math.max(1, Math.min(5, points.length) - 1)))));
    return <div className="e-line-chart">
        <div className="e-chart-axis">{[1, 2 / 3, 1 / 3, 0].map((value) => <span key={value}>{vn(value * max / 1_000_000)}</span>)}</div>
        <div><svg viewBox="0 0 700 192" preserveAspectRatio="none" role="img" aria-label={tr("Dư nợ thực tế và kế hoạch")}>
            {[1, 2 / 3, 1 / 3, 0].map((value) => <line key={value} x1="4" x2="698" y1={y(value * max)} y2={y(value * max)} stroke="var(--border-default)" />)}
            <polyline points={points.map((item, i) => `${x(i)},${y(item.planned)}`).join(' ')} fill="none" stroke="var(--border-strong)" strokeWidth="2" strokeDasharray="7 5" vectorEffect="non-scaling-stroke" />
            <polyline points={actual.map((item) => `${item.x},${item.y}`).join(' ')} fill="none" stroke="var(--brand-text)" strokeWidth="3" vectorEffect="non-scaling-stroke" />
            {last && <g><circle cx={last.x} cy={last.y} r="4" fill="var(--brand-text)"><title>{money(last.value)}</title></circle>
                <text x={last.x < 570 ? last.x + 12 : last.x - 12} y={Math.max(14, last.y - 13)} textAnchor={last.x < 570 ? 'start' : 'end'} fill="var(--brand-text)" fontSize="12">{vn(last.value / 1_000_000)}{tr(" triệu")}</text></g>}
        </svg><div className="e-chart-labels">{labels.map((i) => <span key={i}>T{Number(points[i].month.slice(5))}/{points[i].month.slice(2, 4)}</span>)}</div></div>
    </div>;
}

function DebtAction({ debt, action, close, onPayment }: { debt: Debt; action: 'payment' | 'delete'; close: () => void; onPayment: () => void }) {
    const tr = useText();
    const navigate = useNavigate();
    const [amount, setAmount] = useState(debt.monthlyPayment?.toString() ?? '');
    const [date, setDate] = useState(() => isoDate(new Date()));
    const [note, setNote] = useState('');
    const [busy, setBusy] = useState(false);
    const lock = useRef(false);
    const submission = useRef<{ body: string; key: string } | null>(null);
    const [error, setError] = useState('');
    const remove = action === 'delete';
    const title = remove ? `Xóa khoản nợ “${debt.name}”?` : 'Ghi nhận thanh toán';
    return <BankDialog className={remove ? 'e-delete-dialog' : ''} label={title} busy={busy} onClose={close}>
        <form className="bank-stack" onSubmit={async (event) => {
            event.preventDefault();
            if (lock.current) return;
            if (!remove && (!Number.isSafeInteger(Number(amount)) || Number(amount) <= 0 || !date || date > isoDate(new Date()))) {
                setError('Nhập số tiền lớn hơn 0 và ngày thanh toán hợp lệ.'); return;
            }
            lock.current = true; setBusy(true); setError('');
            try {
                const payload = { amount: Number(amount), date, note: note.trim() || null };
                submission.current = debtSubmissionKey(submission.current, payload);
                const result = remove ? await apiDelete(debtPath(debt.id))
                    : await apiPost(`${debtPath(debt.id)}/payments`, payload, undefined, submission.current.key);
                if (result.status !== (remove ? 204 : 201)) throw new Error(result.body?.error?.message || 'Không thực hiện được thao tác.');
                if (remove) navigate('/debts', { replace: true }); else onPayment();
            } catch (e) { setError((e as Error).message); }
            finally { setBusy(false); lock.current = false; }
        }}>
            <div className="bank-between"><h2>{title}</h2><button className="bank-icon-button" type="button" disabled={busy} aria-label={tr("Đóng")} onClick={close}><BankIcon name="eClose" /></button></div>
            {remove ? <p>{tr("Toàn bộ lịch sử thanh toán của khoản nợ này sẽ bị xóa vĩnh viễn và không thể khôi phục.")}</p> : <>
                <Field label={tr("Số tiền thanh toán (VND)")}><AmountInput value={amount} onChange={setAmount} disabled={busy} /></Field>
                <Field label={tr("Ngày thanh toán")}><input type="date" value={date} max={isoDate(new Date())} disabled={busy} onChange={(event) => setDate(event.target.value)} /></Field>
                <Field label={tr("Ghi chú")}><input value={note} maxLength={500} disabled={busy} onChange={(event) => setNote(event.target.value)} /></Field>
            </>}
            {error && <DebtError error={tr(error)} />}
            <footer className="bank-actions bank-actions--end">
                <button type="button" className="bank-button" disabled={busy} onClick={close}>{tr("Hủy")}</button>
                <button type="submit" className={`bank-button ${remove ? 'bank-button--danger' : 'bank-button--primary'}`} disabled={busy}>
                    {busy ? tr("Đang xử lý…") : remove ? tr("Xóa khoản nợ") : tr("Lưu thanh toán")}
                </button>
            </footer>
        </form>
    </BankDialog>;
}
