import { useText } from '../accountState';
import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { apiPost, apiPut, USE_MOCK } from '../api';
import { money } from '../banking';
import { debtPath, vn } from '../debts';
import type { ActiveStrategy, DebtList, Strategy, StrategyComparison, StrategyKey } from '../debts';
import { useSectionData } from '../sectionC';
import { AppShell } from '../components/AppShell';
import { BankIcon, IconBubble } from '../components/bankingUi';
import { AmountInput, DebtError, DebtHeading, DebtTable, DebtTitle } from '../components/DebtUi';
import { Field } from './DebtFormPage';

export default function DebtStrategyPage() {
    const tr = useText();
    const list = useSectionData<{ data: DebtList }>('/debts');
    const data = list?.data?.data;
    return <AppShell banking><div className="bank-page section-e">
        <DebtHeading back={{ to: '/debts', label: tr("Quản lý nợ") }} title={tr("Chiến lược trả nợ")}
            subtitle={tr("So sánh hai phương pháp trả nợ theo thời gian và tổng tiền lãi · số liệu ước tính")} />
        {!list && <p role="status">{tr("Đang tải khoản nợ…")}</p>}
        {list?.error && <DebtError error={tr(list.error)} />}
        {data && <Strategies list={data} />}
    </div></AppShell>;
}

function Strategies({ list }: { list: DebtList }) {
    const tr = useText();
    const [extra, setExtra] = useState('1000000');
    const [result, setResult] = useState<{ amount: number; data?: StrategyComparison; error?: string }>();
    const [applied, setApplied] = useState<ActiveStrategy | null>(null);
    const [applying, setApplying] = useState<StrategyKey | null>(null);
    const [applyError, setApplyError] = useState('');
    const lock = useRef(false);
    const extraMonthly = Number(extra);
    const valid = extra !== '' && Number.isSafeInteger(extraMonthly) && extraMonthly >= 0;
    const enough = list.debts.filter((item) => item.remaining > 0).length >= 2;
    const current = result?.amount === extraMonthly ? result : undefined;
    const data = current?.data;
    const best = data?.strategies.find((item) => item.recommended);
    const [revision, setRevision] = useState(0);

    useEffect(() => {
        if (!valid || !enough) return;
        let active = true;
        const timer = window.setTimeout(() => {
            apiPost('/debts/strategies/compare', { extraMonthly }).then((response) => {
                if (response.status !== 200) throw new Error(response.body?.error?.message || 'Không so sánh được chiến lược.');
                if (active) setResult({ amount: extraMonthly, data: response.body.data });
            }).catch((e: Error) => { if (active) setResult({ amount: extraMonthly, error: e.message }); });
        }, 250);
        return () => { active = false; window.clearTimeout(timer); };
    }, [extraMonthly, valid, enough, revision]);

    async function apply(strategy: StrategyKey) {
        if (!data || !valid || lock.current) return;
        lock.current = true; setApplying(strategy); setApplyError('');
        try {
            const response = await apiPut('/debts/strategies/active', { strategy, extraMonthly });
            if (response.status !== 200 || !response.body?.data) throw new Error(response.body?.error?.message || 'Không áp dụng được chiến lược.');
            setApplied(response.body.data);
        } catch (e) { setApplyError((e as Error).message); }
        finally { setApplying(null); lock.current = false; }
    }

    return <>
        <section className="bank-card e-strategy-overview">
            <div><DebtTitle icon="eDebt">{tr("Tổng dư nợ")}</DebtTitle><strong className="bank-mono bank-amount">{money(list.summary.remaining)}</strong>
                <p className="e-caption">{list.debts.filter((item) => item.remaining > 0).length}{tr(" khoản nợ · lãi bình quân ")}{vn(list.summary.averageInterestRate)}{tr("%/năm")}</p></div>
            <div><span>{tr("Tổng trả tối thiểu")}</span><strong className="bank-mono bank-amount">{money(list.summary.monthlyMinimum)}</strong><p className="e-caption">{tr("Mỗi tháng, theo mức trả hiện tại")}</p></div>
            <div><Field label={tr("Có thể trả thêm mỗi tháng (VND)")}><AmountInput value={extra} onChange={setExtra} disabled={Boolean(applying)} /></Field>
                <p className="e-caption">{tr("Thay đổi số tiền để cập nhật so sánh.")}</p></div>
        </section>
        {!enough ? <section className="bank-card bank-stack"><h2>{tr("Cần ít nhất hai khoản nợ còn dư")}</h2><p className="bank-copy">{tr("Thêm khoản nợ để so sánh thứ tự thanh toán.")}</p>
            <Link className="bank-text-link e-back" to="/debts/new">{tr("Thêm khoản nợ")}</Link></section>
            : !valid ? <DebtError error={tr("Nhập số tiền trả thêm hợp lệ.")} />
                : current?.error ? <DebtError error={tr(current.error)} retry={() => setRevision((n) => n + 1)} />
                    : !data ? <p className="bank-copy" role="status">{tr("Đang so sánh chiến lược…")}</p> : null}
        {applyError && <DebtError error={applyError} />}
        {data && valid && <>
            {!best ? <p className="e-note">{tr("Chưa có lịch tất toán ở mức này. Hãy tăng số tiền trả thêm hoặc cập nhật mức trả định kỳ.")}</p>
                : !data.baseline && <p className="e-note">{tr("Mức trả định kỳ chưa cho lịch tất toán, nên chưa thể ước tính số tiền tiết kiệm so với mức hiện tại.")}</p>}
            <div className="e-grid e-strategy-grid">
                {data.strategies.map((item) => <StrategyCard key={item.key} item={item} list={list} apply={apply} busy={applying} applied={applied} extra={extraMonthly} />)}
            </div>
            <section className="bank-card e-table-card e-strategy-table">
                <header><DebtTitle icon="analytics">{tr("So sánh chi tiết")}</DebtTitle></header>
                <DebtTable headings={[tr("Tiêu chí"), tr("Giữ nguyên (không trả thêm)"), ...data.strategies.map((item) => item.label)]}
                    rows={[
                        { id: 'months', cells: [tr("Thời gian hết nợ"), strategyMonths(data.baseline?.months), ...data.strategies.map((item) => strategyMonths(item.months))] },
                        { id: 'interest', cells: [tr("Tổng lãi còn phải trả"), strategyMoney(data.baseline?.totalInterest), ...data.strategies.map((item) => strategyMoney(item.totalInterest))] },
                        { id: 'saved', cells: [tr("Tiết kiệm so với hiện tại"), data.baseline ? money(0) : '—', ...data.strategies.map((item) => strategyMoney(item.interestSaved))] },
                        { id: 'first', cells: [tr("Khoản nợ được xóa đầu tiên"), '—', ...data.strategies.map((item) => item.firstPaidOff || '—')] },
                        { id: 'goal', cells: [tr("Phù hợp nhất khi"), tr("Không có thêm tiền"), ...data.strategies.map((item) => item.key === 'snowball' ? tr("Cần động lực nhanh") : tr("Muốn giảm lãi tối đa"))] },
                    ]} />
            </section>
            {best && <section className="e-ai e-strategy-ai">
                <IconBubble name="eStrategyAi" tone="white" size={44} />
                <div><strong>{USE_MOCK ? tr("Kết quả so sánh") : tr("Trợ lý AI khuyến nghị")} {tr(best.label)}</strong>
                    <p>{data.aiAdvice?.text ?? tr("{0} có tổng lãi thấp nhất trong hai phương án đã tính.", undefined, best.label)}</p></div>
                <div className="bank-actions">
                    <Link className="bank-text-link" to="/chat" state={{ context: { type: 'debt_strategy' }, prompt: tr("So sánh Snowball và Avalanche nếu tôi có thể trả thêm {0} mỗi tháng.", undefined, money(extraMonthly)) }}>{tr("Hỏi thêm AI")}</Link>
                    <button className="bank-button bank-button--primary" disabled={Boolean(applying)} onClick={() => void apply(best.key)}>
                        {applying === best.key ? tr("Đang áp dụng…") : tr("Áp dụng chiến lược này")}<BankIcon name="eAiArrow" />
                    </button>
                </div>
            </section>}
        </>}
        {applied && <section className="bank-card bank-stack e-applied">
            <DebtTitle icon="eAvalanche">{tr("Đã áp dụng ")}{applied.strategy === 'avalanche' ? 'Avalanche' : 'Snowball'}</DebtTitle>
            <p role="status" className="bank-copy">{tr("Lộ trình dự kiến với mức trả thêm ")}{money(applied.extraMonthly)}{tr(" mỗi tháng.")}</p>
            <ul>{applied.roadmap.map((item) => <li key={item.debtId}><Link className="bank-text-link" to={debtPath(item.debtId)}>{item.name}</Link> · {item.payoffMonth}</li>)}</ul>
            <Link className="bank-text-link e-back" to="/dashboard">{tr("Xem trên Tổng quan")}<BankIcon name="eNext" /></Link>
        </section>}
    </>;
}

const strategyMonths = (months: number | null | undefined) => months == null ? 'Chưa có lịch tất toán' : `${months} tháng`;
const strategyMoney = (amount: number | null | undefined) => amount == null ? '—' : money(amount);

function StrategyCard({ item, list, apply, busy, applied, extra }: {
    item: Strategy; list: DebtList; apply: (key: StrategyKey) => Promise<void>; busy: StrategyKey | null; applied: ActiveStrategy | null; extra: number;
}) {
    const tr = useText();
    const snow = item.key === 'snowball';
    const selected = applied?.strategy === item.key && applied.extraMonthly === extra;
    const description = snow ? 'Dồn tiền trả thêm vào khoản có dư nợ thấp nhất để sớm xóa từng khoản nợ.' : 'Dồn tiền trả thêm vào khoản có lãi suất cao nhất để giảm tổng tiền lãi.';
    return <article className={`bank-card bank-stack e-strategy-card${item.recommended ? ' e-strategy-recommended' : ''}`}>
        <div className="bank-between">
            <div className="bank-inline"><IconBubble name={snow ? 'eSnow' : 'eAvalanche'} tone={snow ? 'neutral' : 'blue'} size={40} />
                <div><h2>{tr(item.label)}</h2><p className="e-caption">{tr(item.description)}</p></div></div>
            {item.recommended && <span className="bank-badge bank-badge--ok">{USE_MOCK ? tr("Đề xuất") : tr("AI đề xuất")}</span>}
        </div>
        <p className="bank-copy">{tr(description)}</p>
        <div className="e-priority"><small>{tr("Thứ tự ưu tiên")}</small>
            <ol>{item.order.map((id, index) => {
                const debt = list.debts.find((row) => row.id === id);
                return <li className="bank-between" key={id}><span className="bank-inline"><i>{index + 1}</i>{debt?.name ?? tr("Khoản nợ")}</span>
                    <span>{debt ? snow ? money(debt.remaining) : tr("{0}%/năm", undefined, vn(debt.interestRate)) : '—'}</span></li>;
            })}</ol>
        </div>
        <div className="e-strategy-metrics">
            <span><small>{tr("Hết nợ sau")}</small><strong className="bank-mono">{strategyMonths(item.months)}</strong></span>
            <span><small>{tr("Tổng lãi")}</small><strong className="bank-mono">{strategyMoney(item.totalInterest)}</strong></span>
            <span><small>{tr("Tiết kiệm")}</small><strong className="bank-mono bank-income">{strategyMoney(item.interestSaved)}</strong></span>
        </div>
        <p className="e-caption">{snow ? tr("Phù hợp nếu bạn muốn thấy kết quả sớm từ từng khoản nợ nhỏ.") : tr("Phù hợp nếu bạn muốn ưu tiên giảm tiền lãi phải trả.")}</p>
        <button className={`bank-button ${item.recommended ? 'bank-button--primary' : ''}`} disabled={Boolean(busy) || selected || item.months == null} onClick={() => void apply(item.key)}>
            {busy === item.key ? tr("Đang áp dụng…") : selected ? tr("Đang áp dụng") : tr("Chọn {0}", undefined, item.label)}
        </button>
    </article>;
}
