import { useText } from '../accountState';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { apiGet, apiPost } from '../api';
import { dateLabel, money } from '../banking';
import { debtPath, debtType, vn } from '../debts';
import type { ActiveStrategy, Debt, DebtList, FinanceHealth } from '../debts';
import { useSectionData } from '../sectionC';
import { AppShell } from '../components/AppShell';
import { BankIcon, IconBubble } from '../components/bankingUi';
import { DebtError, DebtFields, DebtHeading, DebtProgress, DebtTitle } from '../components/DebtUi';

export default function DebtsPage() {
    const tr = useText();
    const [revision, setRevision] = useState(0);
    const [syncing, setSyncing] = useState(false);
    const [notice, setNotice] = useState('');
    const [error, setError] = useState('');
    const result = useSectionData<{ data: DebtList }>('/debts', revision);
    const health = useSectionData<{ data: FinanceHealth }>('/finance/health', revision)?.data?.data;
    const active = useSectionData<{ data: ActiveStrategy | false }>('/debts/strategies/active', revision, getActive)?.data?.data;
    const data = result?.data?.data;
    const next = data?.upcoming[0];

    async function sync() {
        setError(''); setNotice(''); setSyncing(true);
        try {
            const response = await apiPost('/debts/sync-liabilities');
            if (response.status !== 200) throw new Error(response.body?.error?.message || 'Không đồng bộ được khoản nợ.');
            const { created, updated } = response.body.data;
            setNotice(created || updated ? `Đã thêm ${created} và cập nhật ${updated} khoản nợ.` : 'Không có khoản nợ mới từ các kết nối hỗ trợ đồng bộ.');
            setRevision((n) => n + 1);
        } catch (e) { setError((e as Error).message); }
        finally { setSyncing(false); }
    }

    return <AppShell banking>
        <div className="bank-page section-e">
            <DebtHeading title={tr("Quản lý nợ")} subtitle={data?.debts.length ? tr("{0} khoản nợ đang theo dõi · cập nhật hôm nay", undefined, data.debts.length) : tr("Theo dõi tiến độ trả nợ và nhận tư vấn từ trợ lý AI")}>
                <Link className="bank-button bank-button--primary" to="/debts/new"><BankIcon name="ePlus" />{tr("Thêm nợ mới")}</Link>
            </DebtHeading>
            {error && <DebtError error={tr(error)} />}
            {notice && <p role="status" className="bank-copy">{tr(notice)}</p>}
            {!result && <p role="status" className="bank-copy">{tr("Đang tải khoản nợ…")}</p>}
            {result?.error && <DebtError error={tr(result.error)} retry={() => setRevision((n) => n + 1)} />}
            {data && !data.debts.length && <section className="bank-card bank-stack bank-empty e-empty">
                <IconBubble name="eEmpty" tone="neutral" size={72} />
                <h2>{tr("Bạn chưa có khoản nợ nào")}</h2>
                <p className="bank-copy">{tr("Thêm khoản nợ để theo dõi tiến độ, nhận nhắc hạn thanh toán và tư vấn chiến lược trả nợ hiệu quả.")}</p>
                <Link className="bank-button bank-button--primary" to="/debts/new">{tr("Thêm khoản nợ đầu tiên")}</Link>
            </section>}
            {data && data.debts.length > 0 && <>
                <section className="bank-card e-overview">
                    <div className="bank-stack">
                        <DebtTitle icon="eDebt">{tr("Còn phải trả")}</DebtTitle>
                        <strong className="bank-mono e-amount">{money(data.summary.remaining)}</strong>
                        <DebtProgress value={data.summary.paidPercent} />
                        <div className="bank-between e-caption"><strong>{tr("Đã trả ")}{money(data.summary.paidAmount)} · {vn(data.summary.paidPercent)}%</strong><span>{tr("Gốc ban đầu ")}{money(data.summary.totalPrincipal)}</span></div>
                    </div>
                    <div><DebtFields rows={[
                        [tr("Lãi suất bình quân"), tr("{0}%/năm", undefined, vn(data.summary.averageInterestRate))],
                        [tr("Kỳ thanh toán sắp tới"), next ? dateLabel(next.dueDate) : '—'],
                        [tr("Số tiền kỳ tới"), money(next?.amount)], [tr("Số khoản nợ"), data.debts.length],
                    ]} /></div>
                </section>
                <div className="e-grid e-list-grid">
                    <div className="bank-stack">{data.debts.map((item) => <DebtCard key={item.id} debt={item} />)}</div>
                    <div className="bank-stack e-aside">
                        <section className="bank-card e-upcoming">
                            <header><DebtTitle icon="eClock" small>{tr("Sắp đến hạn")}</DebtTitle></header>
                            {data.upcoming.length ? data.upcoming.map((item) => <Link className="bank-account-link e-due-row" key={item.debtId} to={debtPath(item.debtId)}>
                                <span className="e-date-block"><strong className="bank-mono">{item.dueDate.slice(-2)}</strong><small>T{Number(item.dueDate.slice(5, 7))}</small></span>
                                <span><strong>{item.name}</strong><small>{data.debts.find((debt) => debt.id === item.debtId)?.type === 'credit_card' ? tr("Tối thiểu ") : ''}{money(item.amount)}</small></span>
                            </Link>) : <p className="bank-copy e-no-due">{tr("Chưa có kỳ thanh toán trong 30 ngày tới.")}</p>}
                        </section>
                        <section className="e-ai bank-stack">
                            <span className="bank-inline"><IconBubble name="eAi" tone="white" size={28} />{tr("Trợ lý AI")}</span>
                            <p>{tr("So sánh thứ tự trả nợ và mức trả thêm hàng tháng để xem khoản lãi có thể tiết kiệm.")}</p>
                            <Link className="bank-button bank-button--primary" to="/debts/strategies">{tr("Nhờ AI đề xuất chiến lược")}<BankIcon name="eAiArrow" /></Link>
                        </section>
                        {active && <section className="bank-card bank-stack">
                            <DebtTitle icon="eAvalanche" small>{tr("Chiến lược đang áp dụng")}</DebtTitle>
                            <strong>{active.strategy === 'avalanche' ? 'Avalanche' : 'Snowball'}{tr(" · trả thêm ")}{money(active.extraMonthly)}{tr("/tháng")}</strong>
                            <DebtFields rows={active.roadmap.map((item) => [item.name, item.payoffMonth])} />
                        </section>}
                    </div>
                </div>
            </>}
            {data && <details className="e-debt-tools">
                <summary>{tr("Dữ liệu và đồng bộ")}</summary>
                {health && <DebtFields rows={[
                    [tr("Tài sản ròng"), money(health.netWorth.value)],
                    [tr("Tỷ lệ nợ trên thu nhập"), health.dti ? `${vn(health.dti.ratio)}%` : tr("Chưa đủ dữ liệu thu nhập")],
                ]} />}
                <button className="bank-button" disabled={syncing} onClick={() => void sync()}><BankIcon name="refresh" />{syncing ? tr("Đang đồng bộ…") : tr("Đồng bộ khoản nợ từ ngân hàng")}</button>
            </details>}
        </div>
    </AppShell>;
}

async function getActive(path: string) {
    const result = await apiGet(path);
    if (result.status === 200 && result.body?.data === null) return { ...result, body: { data: false } };
    return result;
}

function DebtCard({ debt }: { debt: Debt }) {
    const tr = useText();
    const card = debt.type === 'credit_card';
    const icon = card ? 'eCredit' : debt.type === 'car_loan' ? 'eCar' : 'eLoan';
    const path = debtPath(debt.id);
    return <article className="bank-card bank-stack e-debt-card">
        <div className="bank-between">
            <div className="bank-inline"><IconBubble name={icon} tone="neutral" size={44} />
                <div><Link className="bank-account-link" to={path}><strong>{debt.name}</strong></Link>
                    <p className="e-caption">{[debt.lender, tr("{0}%/năm", undefined, vn(debt.interestRate)), card ? tr("xoay vòng") : debt.termMonths ? tr("{0} tháng", undefined, debt.termMonths) : ''].filter(Boolean).join(' · ')}</p>
                </div>
            </div>
            <span className={`bank-badge ${!debt.remaining ? 'bank-badge--ok' : card ? 'bank-badge--warning' : ''}`}>{!debt.remaining ? tr("Đã trả xong") : debtType(debt.type)}</span>
        </div>
        <div className="bank-inline e-debt-values">
            {!card && debt.principal != null && <span><small>{tr("Gốc ban đầu")}</small><strong className="bank-mono">{money(debt.principal)}</strong></span>}
            <span><small>{card ? tr("Dư nợ") : tr("Còn lại")}</small><strong className="bank-mono">{money(debt.remaining)}</strong></span>
        </div>
        {!card && <div className="e-debt-progress"><DebtProgress value={debt.paidPercent} /><div className="bank-between e-caption">
            <span>{tr("Đã trả ")}{vn(debt.paidPercent)}%</span>{debt.remainingTerms != null && <span>{tr("Còn ")}{debt.remainingTerms}{tr(" kỳ")}</span>}
        </div></div>}
        <footer className="bank-between e-debt-card-foot">
            <span className="bank-inline e-caption"><BankIcon name="eCalendar" />{debt.nextDueDate
                ? card ? tr("Hạn thanh toán: {0}", undefined, dateLabel(debt.nextDueDate)) : tr("Kỳ tiếp theo: {0} vào {1}", undefined, money(debt.monthlyPayment), dateLabel(debt.nextDueDate))
                : debt.remaining ? tr("Chưa đặt kỳ thanh toán") : tr("Đã tất toán")}</span>
            <span className="bank-actions">
                {debt.remaining > 0 && <Link className="bank-text-link" to={`${path}/calculate`}><BankIcon name="eCalcLink" />{tr("Tính lãi")}</Link>}
                <Link className="bank-button" to={path}>{tr("Chi tiết")}<BankIcon name="eNext" /></Link>
            </span>
        </footer>
    </article>;
}
