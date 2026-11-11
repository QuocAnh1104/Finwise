import { useText } from '../accountState';
import { useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { apiDownload, apiPost, USE_MOCK } from '../api';
import { dateLabel, money } from '../banking';
import { debtPath, monthlyInterest, vn } from '../debts';
import type { CalcInput, Calculation, Debt, DebtDetail, Schedule } from '../debts';
import { downloadFile, useSectionData } from '../sectionC';
import { AppShell } from '../components/AppShell';
import { BankIcon } from '../components/bankingUi';
import { AmountInput, DebtError, DebtFields, DebtHeading, DebtTable, DebtTitle } from '../components/DebtUi';
import { Field } from './DebtFormPage';

export default function DebtCalculatorPage() {
    const tr = useText();
    const { debtId } = useParams();
    const [revision, setRevision] = useState(0);
    const path = debtPath(debtId!);
    const result = useSectionData<{ data: DebtDetail }>(path, revision);
    const debt = result?.data?.data.debt;
    return <AppShell banking><div className="bank-page section-e">
        <DebtHeading back={{ to: path, label: tr("Chi tiết khoản nợ") }} title={tr("Tính lãi suất và thời gian trả nợ")}
            subtitle={debt ? tr("{0} · {1} · thử các mức trả khác nhau để thấy khoản tiết kiệm", undefined, debt.name, debt.lender) : undefined} />
        {!result && <p role="status">{tr("Đang tải thông số khoản nợ…")}</p>}
        {result?.error && <DebtError error={tr(result.error)} retry={() => setRevision((n) => n + 1)} />}
        {debt && <Calculator key={debt.id} debt={debt} />}
    </div></AppShell>;
}

const initialInput = (debt: Debt): CalcInput => ({
    currentBalance: debt.remaining, interestRate: debt.interestRate,
    monthlyPayment: debt.monthlyPayment || Math.max(500_000, Math.ceil(debt.remaining / 12), monthlyInterest(debt.remaining, debt.interestRate) + 1),
    includeSchedule: true,
});
async function calculate(id: string, input: CalcInput) {
    const response = await apiPost(`${debtPath(id)}/calculate`, input);
    if (response.status !== 200) throw new Error(response.body?.error?.message || 'Không tính được lịch trả nợ.');
    return response.body.data as Calculation;
}
function Calculator({ debt }: { debt: Debt }) {
    const tr = useText();
    const [initial] = useState(() => initialInput(debt));
    const [balance, setBalance] = useState(initial.currentBalance.toString());
    const [rate, setRate] = useState(initial.interestRate.toString());
    const [payment, setPayment] = useState(initial.monthlyPayment);
    const [data, setData] = useState<{ input: CalcInput; output: Calculation } | null>(null);
    const [calculating, setCalculating] = useState(true);
    const [error, setError] = useState('');
    const [showAll, setShowAll] = useState(false);
    const [exporting, setExporting] = useState(false);
    const [exportError, setExportError] = useState('');
    const operation = useRef(0);

    useEffect(() => {
        let active = true;
        const current = ++operation.current;
        calculate(debt.id, initial).then((output) => {
            if (active && operation.current === current) setData({ input: initial, output });
        }).catch((e: Error) => {
            if (active && operation.current === current) setError(e.message);
        }).finally(() => {
            if (active && operation.current === current) setCalculating(false);
        });
        return () => { active = false; };
    }, [debt.id, initial]);

    async function submit() {
        setError(''); setExportError('');
        const input = { currentBalance: Number(balance), interestRate: Number(rate), monthlyPayment: payment, includeSchedule: true };
        if (!balance || !rate || !Number.isSafeInteger(input.currentBalance) || !Number.isFinite(input.interestRate)
            || input.interestRate < 0 || input.interestRate > 100 || (input.currentBalance > 0 && input.monthlyPayment <= monthlyInterest(input.currentBalance, input.interestRate))) {
            setError('Nhập dư nợ hợp lệ, lãi suất từ 0–100% và mức trả cao hơn lãi tháng đầu.');
            return;
        }
        const current = ++operation.current;
        setCalculating(true);
        try {
            const output = await calculate(debt.id, input);
            if (operation.current === current) { setData({ input, output }); setShowAll(false); }
        } catch (e) { if (operation.current === current) setError((e as Error).message); }
        finally { if (operation.current === current) setCalculating(false); }
    }
    async function exportSchedule() {
        if (!data) return;
        setExporting(true); setExportError('');
        try {
            const custom = data.input.currentBalance !== debt.remaining || data.input.interestRate !== debt.interestRate;
            const file = USE_MOCK || custom
                ? scheduleCsv(data.output.schedule ?? [])
                : await apiDownload(`${debtPath(debt.id)}/schedule/export?monthlyPayment=${data.input.monthlyPayment}`);
            downloadFile(file, 'lich-tra-no-finwise.csv');
        } catch (e) { setExportError((e as Error).message); }
        finally { setExporting(false); }
    }
    const output = data?.output;
    const schedule = output?.schedule ?? [];
    const min = Math.min(500_000, initial.monthlyPayment);
    const max = Math.max(5_000_000, Math.ceil((Number(balance) || 0) / 5_000_000) * 1_000_000, initial.monthlyPayment + 500_000, payment);
    return <div className="e-grid e-calc-grid">
        <form className="bank-card e-preview bank-stack e-calc-form" onSubmit={(event) => { event.preventDefault(); void submit(); }} noValidate>
            <DebtTitle icon="eCalc" small>{tr("Thông số tính toán")}</DebtTitle>
            <Field label={tr("Số dư nợ hiện tại (VND)")}><AmountInput value={balance} onChange={setBalance} /></Field>
            <Field label={tr("Lãi suất (%/năm)")}><input type="number" min="0" max="100" step="any" value={rate} onChange={(event) => setRate(event.target.value)} /></Field>
            <label className="e-field e-range">
                <span className="bank-between">{tr("Số tiền trả hàng tháng ")}<strong className="bank-mono">{money(payment)}</strong></span>
                <input aria-label={tr("Số tiền trả hàng tháng")} type="range" min={min} max={max} step={50_000} value={payment} onChange={(event) => setPayment(Number(event.target.value))} />
                <span className="bank-between e-caption"><span>{money(min)}</span><span>{money(max)}</span></span>
            </label>
            <button type="submit" className="bank-button bank-button--primary" disabled={calculating}><BankIcon name="eCalculate" />{calculating ? tr("Đang tính…") : tr("Tính toán")}</button>
            {error && <DebtError error={tr(error)} />}
            <p className="e-note bank-inline"><BankIcon name="eFormInfo" />{tr("Kết quả là ước tính theo lãi suất cố định, chưa gồm phí trả nợ trước hạn.")}</p>
        </form>
        <div className="bank-stack e-main-stack">
            {!output && calculating && <p role="status">{tr("Đang tính lịch trả nợ…")}</p>}
            {output && <>
                <div className="e-results">
                    <section className="bank-card e-result e-result-primary"><DebtTitle icon="eResultClock" small>{tr("Thời gian trả hết")}</DebtTitle>
                        <strong className="bank-mono">{output.result.months}{tr(" tháng")}</strong>
                        <small>{output.result.payoffDate ? tr("Xong vào {0}", undefined, dateLabel(output.result.payoffDate)) : tr("Đã tất toán")}</small></section>
                    <section className="bank-card e-result"><DebtTitle icon="eResultCash" small>{tr("Tổng tiền lãi")}</DebtTitle><strong className="bank-mono">{money(output.result.totalInterest)}</strong></section>
                    <section className="bank-card e-result"><DebtTitle icon="eResultWallet" small>{tr("Tổng phải trả")}</DebtTitle><strong className="bank-mono">{money(output.result.totalPayment)}</strong></section>
                </div>
                <section className="bank-card bank-stack e-chart-card">
                    <div className="bank-between e-chart-header"><div><DebtTitle icon="eBreakdown">{tr("Cơ cấu mỗi kỳ trả: gốc và lãi")}</DebtTitle>
                        <p className="e-caption">{tr("Càng về sau, phần gốc lớn dần và phần lãi càng nhỏ")}</p></div>
                        <div className="e-legend"><span><i />{tr("Gốc")}</span><span><i className="e-interest" />{tr("Lãi")}</span></div>
                    </div>
                    <Breakdown items={output.breakdownChart} />
                </section>
                <section className="bank-card bank-stack e-chart-card">
                    <DebtTitle icon="analytics">{tr("So sánh 3 mức trả hàng tháng")}</DebtTitle>
                    <div className="e-comparisons">
                        {output.comparison.map((item) => <article key={item.extraMonthly} className={`e-comparison ${item.extraMonthly ? 'e-comparison-extra' : ''}`}>
                            <div className="bank-between"><strong>{item.extraMonthly ? `+${money(item.extraMonthly)}` : tr("Hiện tại")}</strong>
                                {item.recommended && <span className="bank-badge">{tr("Khuyên dùng")}</span>}</div>
                            <strong className="bank-mono">{money(item.monthlyPayment)}{tr("/tháng")}</strong>
                            <DebtFields rows={[[ tr("Trả hết sau"), tr("{0} tháng", undefined, item.months) ], [ tr("Tổng lãi"), money(item.totalInterest) ]]} />
                            <small>{item.extraMonthly ? tr("Tiết kiệm {0} tiền lãi · xong sớm {1} tháng", undefined, money(output.result.totalInterest - item.totalInterest), output.result.months - item.months) : tr("Mức bạn đang tính")}</small>
                        </article>)}
                    </div>
                </section>
                <section className="bank-card e-table-card">
                    <header className="bank-between"><DebtTitle icon="receipt">{tr("Lịch trả nợ chi tiết (mức hiện tại)")}</DebtTitle>
                        <button className="bank-text-link e-link-button" disabled={exporting || !schedule.length} onClick={() => void exportSchedule()}>{exporting ? tr("Đang tải…") : tr("Tải bảng")}</button></header>
                    {exportError && <DebtError error={tr(exportError)} />}
                    {schedule.length ? <DebtTable headings={[tr("Kỳ"), tr("Ngày"), tr("Trả"), tr("Gốc"), tr("Lãi"), tr("Dư nợ")]} rows={schedule.slice(0, showAll ? undefined : 5).map((row) => ({
                        id: String(row.no), cells: [row.no, dateLabel(row.date), ...[row.payment, row.principal, row.interest, row.balance].map((amount) => <span className="bank-mono">{money(amount)}</span>)],
                    }))} /> : <p className="bank-copy e-table-empty">{tr("Không có kỳ thanh toán.")}</p>}
                    {schedule.length > 5 && <footer><button className="bank-text-link e-link-button" aria-expanded={showAll} onClick={() => setShowAll(!showAll)}>
                        {showAll ? tr("Thu gọn") : tr("Xem đủ {0} kỳ", undefined, schedule.length)}<BankIcon name="eDown" /></button></footer>}
                </section>
            </>}
            <Link className="bank-text-link e-compare-link" to="/debts/strategies">{tr("So sánh chiến lược trả nợ ")}<BankIcon name="eNext" /></Link>
        </div>
    </div>;
}

function scheduleCsv(schedule: Schedule[]) {
    return new Blob(['\uFEFFKỳ,Ngày,Tiền trả,Gốc,Lãi,Dư nợ\r\n',
        schedule.map((row) => [row.no, row.date, row.payment, row.principal, row.interest, row.balance].join(',')).join('\r\n')],
    { type: 'text/csv;charset=utf-8' });
}

function Breakdown({ items }: { items: Calculation['breakdownChart'] }) {
    const tr = useText();
    if (!items.length) return <p className="bank-copy">{tr("Chưa có kỳ thanh toán.")}</p>;
    const max = Math.max(1, ...items.map((item) => item.principal + item.interest));
    const x = (index: number) => 4 + index * 678 / Math.max(1, items.length - 1);
    const y = (amount: number) => 180 - amount / max * 174;
    const coordinates = (getAmount: (item: typeof items[number]) => number) =>
        items.length === 1 ? `4,${y(getAmount(items[0]))} 682,${y(getAmount(items[0]))}`
            : items.map((item, i) => `${x(i)},${y(getAmount(item))}`).join(' ');
    const labels = Array.from(new Set(Array.from({ length: Math.min(5, items.length) }, (_, i) =>
        Math.round(i * (items.length - 1) / Math.max(1, Math.min(5, items.length) - 1)))));
    return <div className="e-line-chart">
        <div className="e-chart-axis">{[max, max / 2, 0].map((amount) => <span key={amount}>{vn(amount / 1_000_000)}</span>)}</div>
        <div><svg viewBox="0 0 700 182" preserveAspectRatio="none" role="img" aria-label={tr("Biểu đồ tiền gốc và lãi theo kỳ")}>
            {[0, max / 2, max].map((amount) => <line key={amount} x1="4" x2="698" y1={y(amount)} y2={y(amount)} stroke="var(--border-default)" />)}
            <polygon points={`4,180 ${coordinates((item) => item.principal + item.interest)} 682,180`} fill="#db6a4b" />
            <polygon points={`4,180 ${coordinates((item) => item.principal)} 682,180`} fill="var(--brand-text)" />
        </svg><div className="e-chart-labels">{labels.map((index) => <span key={index} title={tr("Gốc {0} · Lãi {1}", undefined, money(items[index].principal), money(items[index].interest))}>{tr("Kỳ ")}{items[index].month}</span>)}</div></div>
    </div>;
}
