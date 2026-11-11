import { useText } from '../accountState';
import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { apiDownload, apiPatch } from '../api';
import { dateLabel, money, signedMoney } from '../banking';
import type { AccountList } from '../banking';
import { AppShell } from '../components/AppShell';
import { BankIcon, IconBubble } from '../components/bankingUi';
import { dateWindow, downloadFile, entryIcon, isoDay, useSectionData } from '../sectionC';
import type { Category, CategorySummary, Entry, EntryGroup, Recurring } from '../sectionC';
import './sectionC.css';

const tabs = [['all', 'Tất cả'], ['categories', 'Theo danh mục'], ['recurring', 'Định kỳ']] as const;
const types = [['all', 'Tất cả'], ['income', 'Thu nhập'], ['expense', 'Chi tiêu']] as const;
type Tab = typeof tabs[number][0];
type Entries = { data: EntryGroup[]; meta: { page: number; pageSize: number; totalPages: number; total: number } };
type Kind = 'expense' | 'income';
const kinds: Kind[] = ['expense', 'income'];
type CategoryBreakdown = { data: { type: Kind; total: number; dateFrom: string | null; dateTo: string | null; categories: CategorySummary[] } };
type Filters = { q: string; accountId: string; categoryId: string; dateFrom: string; dateTo: string; amountMin: string; amountMax: string; type: string };
const defaults: Filters = { q: '', accountId: '', categoryId: '', dateFrom: '', dateTo: '', amountMin: '', amountMax: '', type: 'all' };

function queryOf(filters: Filters) {
    return new URLSearchParams(Object.entries(filters).filter(([key, value]) => value && !(key === 'type' && value === 'all')));
}

/** Hiển thị % với 1 chữ số thập phân theo kiểu Việt Nam (41,7). */
const formatPercent = (value: number) => value.toLocaleString('vi-VN', { minimumFractionDigits: 1, maximumFractionDigits: 1 });

export default function TransactionsPage() {
    const [params] = useSearchParams();
    const { transactionId } = useParams();
    const navigate = useNavigate();
    return <Transactions key={`${transactionId ?? ''}:${params}`} transactionId={transactionId} closeTarget={() => navigate({
        pathname: '/transactions', search: params.toString(),
    }, { replace: true })} initial={{
        ...defaults, accountId: params.get('accountId') ?? '', q: params.get('q') ?? '',
        categoryId: params.get('categoryId') ?? '', dateFrom: params.get('dateFrom') ?? '',
        dateTo: params.get('dateTo') ?? '', type: params.get('type') ?? 'all',
    }} />;
}

function Transactions({ initial, transactionId, closeTarget }: { initial: Filters; transactionId?: string; closeTarget: () => void }) {
    const tr = useText();
    const [tab, setTab] = useState<Tab>('all');
    const [filters, setFilters] = useState(initial);
    const [allTime, setAllTime] = useState(false);
    const [page, setPage] = useState(1);
    const [revision, setRevision] = useState(0);
    const [expanded, setExpanded] = useState<string | null>(null);
    const [collapsed, setCollapsed] = useState(false);
    const [detail, setDetail] = useState<{ id: string; editCategory?: boolean } | null>(transactionId ? { id: transactionId } : null);
    const [exporting, setExporting] = useState(false);
    const [exportError, setExportError] = useState('');
    const accounts = useSectionData<{ data: AccountList }>('/accounts?includeDisconnected=true')?.data?.data.accounts ?? [];
    const categories = useSectionData<{ data: Category[] }>('/categories')?.data?.data ?? [];
    const query = queryOf(filters);
    // Tab "Theo danh mục": không chọn ngày → mặc định tháng này, trừ khi người dùng chọn "Mọi thời gian".
    const noDates = !filters.dateFrom && !filters.dateTo;
    const month = dateWindow('month');
    const summaryQuery = new URLSearchParams(query);
    if (noDates && allTime) summaryQuery.set('period', 'all');
    // Danh sách con + xuất CSV của tab này dùng đúng quy tắc TX-04: đã ghi sổ, bỏ chuyển khoản, chỉ tài khoản chi tiêu.
    // "Tất cả" → hai nhóm Chi tiêu + Thu nhập, mỗi nhóm có % riêng (tổng 100,0% trên tổng của chính nhóm đó).
    const categoryFilters = new URLSearchParams(query);
    categoryFilters.set('scope', 'spending');
    if (noDates && !allTime) {
        categoryFilters.set('dateFrom', month.from);
        categoryFilters.set('dateTo', month.to);
    }
    const invalid = Boolean(filters.dateFrom && filters.dateTo && filters.dateFrom > filters.dateTo)
        || Boolean(filters.amountMax && Number(filters.amountMin) > Number(filters.amountMax));
    const showsKind = (kind: Kind) => tab === 'categories' && !invalid && (filters.type === 'all' || filters.type === kind);
    const summaryPath = (kind: Kind) => {
        const params = new URLSearchParams(summaryQuery);
        params.set('type', kind);
        return `/transactions/summary-by-category?${params}`;
    };
    const list = useSectionData<Entries>(tab === 'all' && !invalid ? `/transactions?${query}&page=${page}&pageSize=10` : null, revision);
    const expenseSummary = useSectionData<CategoryBreakdown>(showsKind('expense') ? summaryPath('expense') : null, revision);
    const incomeSummary = useSectionData<CategoryBreakdown>(showsKind('income') ? summaryPath('income') : null, revision);
    const recurring = useSectionData<{ data: Recurring[] }>(tab === 'recurring' ? '/transactions/recurring' : null, revision);
    const groups = kinds.filter(showsKind).map((kind) => ({ kind, result: kind === 'expense' ? expenseSummary : incomeSummary }));
    const bothEmpty = filters.type === 'all' && expenseSummary?.data?.data.categories.length === 0 && incomeSummary?.data?.data.categories.length === 0;
    const [monthYear, monthNo] = month.from.split('-');
    const dateButton = filters.dateFrom || filters.dateTo
        ? `${filters.dateFrom ? dateLabel(filters.dateFrom).slice(0, 5) : '…'} – ${filters.dateTo ? dateLabel(filters.dateTo) : '…'}`
        : tab === 'categories' && !allTime ? `${tr("Tháng ")}${monthNo}/${monthYear}` : tr("Mọi thời gian");
    const periodLabel = filters.dateFrom || filters.dateTo ? dateButton
        : allTime ? tr("mọi thời gian") : `${tr("tháng ")}${monthNo}/${monthYear}`;
    // Danh mục đang mở: khóa "loại:id" vì cùng một danh mục có thể xuất hiện ở cả hai nhóm.
    const firstGroup = groups.map(({ kind, result }) => ({ kind, row: result?.data?.data.categories[0] })).find((group) => group.row);
    const openKey = collapsed ? null : expanded ?? (firstGroup?.row ? `${firstGroup.kind}:${firstGroup.row.category.id}` : null);
    const [openKind, openCategory] = openKey ? openKey.split(':') as [Kind, string] : [null, null];
    const categoryQuery = new URLSearchParams(categoryFilters);
    if (openKind) categoryQuery.set('type', openKind);
    if (openCategory && openCategory !== 'uncategorized') categoryQuery.set('categoryId', openCategory);
    const categoryRows = useSectionData<Entries>(tab === 'categories' && openCategory && openCategory !== 'uncategorized'
        ? `/transactions?${categoryQuery}&pageSize=3` : null, revision);

    function update(key: keyof Filters, value: string) {
        setFilters((current) => ({ ...current, [key]: value }));
        setPage(1);
        setExpanded(null);
        setCollapsed(false);
    }
    function setRange(dateFrom: string, dateTo: string, everything = false) {
        setFilters((current) => ({ ...current, dateFrom, dateTo }));
        setAllTime(everything);
        setPage(1);
        setExpanded(null);
        setCollapsed(false);
    }
    function clear() {
        setFilters(defaults);
        setAllTime(false);
        setPage(1);
        setExpanded(null);
        setCollapsed(false);
    }
    function retry() { setRevision((n) => n + 1); }
    async function exportCsv() {
        setExportError('');
        setExporting(true);
        try {
            const blob = await apiDownload(`/transactions/export?${tab === 'recurring' ? '' : tab === 'categories' ? categoryFilters : query}`);
            downloadFile(blob, `finwise-transactions-${isoDay(new Date())}.csv`);
        } catch (error) {
            setExportError((error as Error).message);
        } finally { setExporting(false); }
    }

    return <AppShell banking>
        <div className="bank-page section-c">
            <header className="bank-between c-page-head">
                <h1>{tr("Giao dịch")}</h1>
                <button className="bank-button" disabled={exporting || invalid} onClick={() => void exportCsv()}><BankIcon name="cDownload" />{exporting ? tr("Đang xuất…") : tr("Xuất CSV")}</button>
            </header>
            <nav className="c-tabs" aria-label={tr("Chế độ xem giao dịch")}>
                {tabs.map(([key, label]) => <button key={key} aria-pressed={tab === key} onClick={() => setTab(key)}>{tr(label)}</button>)}
            </nav>
            {exportError && <p role="alert" className="bank-error">{tr(exportError)}</p>}
            {tab !== 'recurring' && <div className="bank-card c-filters">
                <div className="c-filter-row">
                    <label className="bank-search c-search"><BankIcon name="search" /><input type="search" aria-label={tr("Tìm giao dịch")} placeholder={tr("Tìm theo merchant, mô tả hoặc số tiền")}
                        value={filters.q} onChange={(event) => update('q', event.target.value)} /></label>
                    <label className="c-select">
                        <select aria-label={tr("Ngân hàng")} value={filters.accountId} onChange={(event) => update('accountId', event.target.value)}>
                            <option value="">{tr("Tất cả ngân hàng")}</option>
                            {accounts.map((account) => <option key={account.id} value={account.id}>{account.institutionName}{account.mask ? ` ****${account.mask}` : ''}</option>)}
                        </select><BankIcon name="cDown" />
                    </label>
                    <label className="c-select">
                        <select aria-label={tr("Danh mục")} value={filters.categoryId} onChange={(event) => update('categoryId', event.target.value)}>
                            <option value="">{tr("Mọi danh mục")}</option>
                            {categories.map((category) => <option key={category.id} value={category.id}>{tr(category.name)}</option>)}
                        </select><BankIcon name="cDown" />
                    </label>
                    <details className="c-filter-popover">
                        <summary className="bank-button"><BankIcon name="cCalendar" />{dateButton}<BankIcon name="cDown" /></summary>
                        <div className="bank-card c-popover-panel">
                            <label>{tr("Từ ngày ")}<input type="date" value={filters.dateFrom} onChange={(event) => update('dateFrom', event.target.value)} /></label>
                            <label>{tr("Đến ngày ")}<input type="date" value={filters.dateTo} onChange={(event) => update('dateTo', event.target.value)} /></label>
                            {tab === 'categories' ? <>
                                <button className="bank-text-link" aria-pressed={noDates && !allTime} onClick={() => setRange('', '')}>{tr("Tháng này")}</button>
                                <button className="bank-text-link" aria-pressed={noDates && allTime} onClick={() => setRange('', '', true)}>{tr("Mọi thời gian")}</button>
                            </> : <button className="bank-text-link" onClick={() => setRange('', '')}>{tr("Bỏ giới hạn ngày")}</button>}
                        </div>
                    </details>
                </div>
                <div className="c-filter-row">
                    <span className="bank-muted">{tr("Khoản tiền")}</span>
                    <label className="c-select"><select aria-label={tr("Số tiền tối thiểu")} value={filters.amountMin} onChange={(event) => update('amountMin', event.target.value)}>
                        <option value="">{tr("Từ 0 đ")}</option>{[50_000, 100_000, 500_000, 1_000_000, 5_000_000].map((amount) => <option key={amount} value={amount}>{tr("Từ ")}{money(amount)}</option>)}
                    </select><BankIcon name="cDown" /></label>
                    <BankIcon name="cArrow" />
                    <label className="c-select"><select aria-label={tr("Số tiền tối đa")} value={filters.amountMax} onChange={(event) => update('amountMax', event.target.value)}>
                        <option value="">{tr("Không giới hạn")}</option>{[100_000, 500_000, 1_000_000, 5_000_000, 50_000_000].map((amount) => <option key={amount} value={amount}>{tr("Đến ")}{money(amount)}</option>)}
                    </select><BankIcon name="cDown" /></label>
                    <div className="c-chips c-push">{types.map(([key, label]) => <button key={key} aria-pressed={filters.type === key} onClick={() => update('type', key)}>{tr(label)}</button>)}</div>
                </div>
            </div>}
            {invalid && tab !== 'recurring' && <p className="bank-error" role="alert">{tr("Giá trị bắt đầu phải nhỏ hơn hoặc bằng giá trị kết thúc.")}</p>}
            {tab === 'all' && !invalid && <FetchView result={list} retry={retry}>
                {(value) => value.data.length ? <section className="bank-card c-list">
                    {value.data.map((group) => <div key={group.date}>
                        <div className="bank-between c-day"><span>{dayHeading(group.date)}</span><span>{signedMoney(group.dayTotal)}</span></div>
                        {group.items.map((entry) => <TransactionRow key={entry.id} entry={entry} onOpen={() => setDetail({ id: entry.id })} />)}
                    </div>)}
                    <footer className="bank-between c-pagination">
                        <span>{tr("Hiển thị ")}{(value.meta.page - 1) * value.meta.pageSize + 1}–{Math.min(value.meta.total, value.meta.page * value.meta.pageSize)} trong {value.meta.total}{tr(" giao dịch")}</span>
                        <div className="c-chips">
                            <button disabled={page <= 1} onClick={() => setPage(page - 1)}>{tr("Trước")}</button>
                            {Array.from(new Set([1, ...[page - 1, page, page + 1].filter((n) => n > 1 && n < value.meta.totalPages), value.meta.totalPages])).map((n) =>
                                <button key={n} aria-label={`Trang ${n}`} aria-pressed={page === n} onClick={() => setPage(n)}>{n}</button>)}
                            <button disabled={page >= value.meta.totalPages} onClick={() => setPage(page + 1)}>Sau <BankIcon name="cNext" /></button>
                        </div>
                    </footer>
                </section> : <EmptyTransactions clear={clear} />}
            </FetchView>}
            {tab === 'categories' && !invalid && !bothEmpty && filters.type === 'all' && expenseSummary?.data && incomeSummary?.data && (() => {
                const income = incomeSummary.data.data.total;
                const expense = Math.abs(expenseSummary.data.data.total);
                return <p className="c-info c-category-totals" role="status">
                    <span>{tr("Thu nhập ")}{periodLabel}: <strong className="bank-mono">{money(income)}</strong></span>
                    <span>{tr("Chi tiêu")}: <strong className="bank-mono">{money(expense)}</strong></span>
                    <span>{tr("Còn lại")}: <strong className="bank-mono">{signedMoney(income - expense)}</strong></span>
                </p>;
            })()}
            {tab === 'categories' && !invalid && !bothEmpty && groups.map(({ kind, result }) => <FetchView key={kind} result={result} retry={retry}>
                {({ data }) => !data.categories.length && groups.length === 1 ? <EmptyTransactions clear={clear} /> : <section className="bank-card c-list" aria-label={kind === 'expense' ? tr("Chi tiêu theo danh mục") : tr("Thu nhập theo danh mục")}>
                    <header className="bank-between c-category-head">
                        <h2>{kind === 'expense' ? tr("Chi tiêu") : tr("Thu nhập")}</h2>
                        <span><span className="bank-muted">{tr("Tổng ")}{periodLabel}{tr(" (100%)")}: </span><strong className="bank-mono">{money(Math.abs(data.total))}</strong></span>
                    </header>
                    {!data.categories.length && <p className="c-category-hint bank-muted">{kind === 'expense' ? tr("Không có khoản chi nào phù hợp.") : tr("Không có khoản thu nào phù hợp.")}</p>}
                    {data.categories.map((row) => { const key = `${kind}:${row.category.id}`; const open = openKey === key && row.category.id !== 'uncategorized'; return <div key={key} className="c-category-group">
                        <button className="c-category-row" disabled={row.category.id === 'uncategorized'} aria-expanded={open} onClick={() => {
                            setCollapsed(openKey === key); setExpanded(key);
                        }}>
                            <IconBubble name={entryIcon({ merchantName: '', category: row.category })} tone={openKey === key ? 'white' : 'neutral'} size={40} />
                            <span><strong>{tr(row.category.name)}</strong><small>{row.transactionCount}{tr(" giao dịch")}</small></span>
                            <span className="c-meter"><span style={{ width: `${row.amount / Math.max(...data.categories.map((item) => item.amount), 1) * 100}%` }} /></span>
                            <span>{formatPercent(row.percent)}%</span><span className="bank-mono">{money(row.amount)}</span>
                            <BankIcon name={openKey === key ? 'cCategoryDown' : 'cCategoryRight'} />
                        </button>
                        {open && <div>
                            <p className="bank-inline bank-muted c-category-hint"><BankIcon name="cHint" />{tr("Nhấn vào danh mục của từng giao dịch để đổi sang danh mục khác.")}</p>
                            <FetchView result={categoryRows} retry={retry} compact>
                                {(value) => value.data.length ? value.data.flatMap((group) => group.items).map((entry) => <TransactionRow
                                    key={entry.id} entry={entry} onOpen={() => setDetail({ id: entry.id, editCategory: true })} showDate />) : <p className="c-category-hint bank-muted">{tr("Không có giao dịch phù hợp trong danh mục này.")}</p>}
                            </FetchView>
                        </div>}
                    </div>; })}
                </section>}
            </FetchView>)}
            {tab === 'categories' && !invalid && bothEmpty && <EmptyTransactions clear={clear} />}
            {tab === 'recurring' && <FetchView result={recurring} retry={retry}>
                {({ data }) => <>
                    <p className="c-info bank-inline"><BankIcon name="cInfo" />{tr("Finwise tự động phát hiện ")}{data.length}{tr(" khoản chi lặp lại từ lịch sử giao dịch của bạn.")}</p>
                    {data.length ? <div className="bank-card c-list c-table-scroll"><table className="c-table c-recurring">
                        <thead><tr>{[tr("Khoản chi"), tr("Tần suất"), tr("Số tiền trung bình"), tr("Lần gần nhất"), tr("Dự kiến lần tới"), tr("Nguồn")].map((label) => <th key={label}>{tr(label)}</th>)}</tr></thead>
                        <tbody>{data.map((item) => <tr key={item.id}>
                            <td><span className="bank-inline"><IconBubble name={entryIcon(item)} tone="neutral" size={36} />{item.merchantName}</span></td>
                            <td>{{ weekly: tr("Hàng tuần"), monthly: tr("Hàng tháng"), biweekly: tr("Hai tuần một lần"), yearly: tr("Hàng năm") }[item.frequency] ?? item.frequency}</td>
                            <td className="bank-mono">{money(item.averageAmount)}</td><td>{dateLabel(item.lastDate)}</td><td>{dateLabel(item.nextExpectedDate)}</td>
                            <td>{item.autoDetected && <span className="c-auto"><BankIcon name="cAuto" />{tr("Tự động phát hiện")}</span>}</td>
                        </tr>)}</tbody>
                    </table></div> : <p className="bank-muted">{tr("Chưa phát hiện khoản chi định kỳ.")}</p>}
                </>}
            </FetchView>}
        </div>
        {detail && <TransactionDrawer key={detail.id} id={detail.id} editCategory={detail.editCategory} categories={categories}
            onClose={transactionId ? closeTarget : () => setDetail(null)} onSaved={retry} />}
    </AppShell>;
}

function dayHeading(date: string) {
    const today = new Date();
    const yesterday = new Date(today);
    yesterday.setDate(yesterday.getDate() - 1);
    const prefix = date === isoDay(today) ? 'Hôm nay, ' : date === isoDay(yesterday) ? 'Hôm qua, ' : '';
    return prefix + dateLabel(date);
}

function TransactionRow({ entry, onOpen, showDate }: { entry: Entry; onOpen: () => void; showDate?: boolean }) {
    const tr = useText();
    const account = entry.accountLabel?.replace(/\s+\*+\d+$/, '');
    return <button className="c-transaction-row bank-between" onClick={onOpen}>
        <span className="bank-inline">
            <IconBubble name={entryIcon(entry)} tone="neutral" size={40} />
            <span className="c-entry-label"><strong>{entry.merchantName}</strong><small>
                {[tr(entry.category?.name ?? 'Chưa phân loại'), showDate ? dateLabel(entry.date) : account, entry.needsReview && tr("Cần xem lại")].filter(Boolean).join(' · ')}
            </small></span>
        </span>
        <span className={`bank-mono ${entry.amount > 0 ? 'bank-income' : ''}`}>{signedMoney(entry.amount)}</span>
    </button>;
}

function EmptyTransactions({ clear }: { clear: () => void }) {
    const tr = useText();
    return <section className="bank-card bank-stack c-empty">
        <IconBubble name="cEmpty" size={72} tone="neutral" />
        <h2>{tr("Không tìm thấy giao dịch phù hợp")}</h2>
        <p className="bank-copy">{tr("Hãy thử đổi từ khóa, mở rộng khoảng thời gian hoặc bỏ bớt bộ lọc.")}</p>
        <button className="bank-button bank-button--primary" onClick={clear}>{tr("Xóa bộ lọc")}</button>
    </section>;
}

function FetchView<T>({ result, retry, compact, children }: {
    result?: { data?: T; error?: string }; retry: () => void; compact?: boolean; children: (value: T) => React.ReactNode;
}) {
    const tr = useText();
    if (result?.error) return <div className="bank-inline" role="alert"><span className="bank-error">{tr(result.error)}</span><button className="bank-button" onClick={retry}>{tr("Tải lại")}</button></div>;
    if (result?.data) return children(result.data);
    if (compact) return <p className="bank-muted c-category-hint" role="status">{tr("Đang tải giao dịch…")}</p>;
    return <div className="bank-card c-list" role="status" aria-label={tr("Đang tải giao dịch")}>
        {[160, 196, 232, 190, 227, 184, 221].map((width) => <div className="c-skeleton" key={width} aria-hidden="true">
            <span className="c-skeleton-icon" /><span className="c-skeleton-lines"><i style={{ width }} /><i /></span><span className="c-skeleton-money" />
        </div>)}
    </div>;
}

function TransactionDrawer({ id, editCategory, categories, onClose, onSaved }: { id: string; editCategory?: boolean; categories: Category[]; onClose: () => void; onSaved: () => void }) {
    const tr = useText();
    const dialog = useRef<HTMLDialogElement>(null);
    const [revision, setRevision] = useState(0);
    const result = useSectionData<{ data: Entry }>(`/transactions/${encodeURIComponent(id)}`, revision);
    useEffect(() => { const element = dialog.current; element?.showModal(); return () => element?.close(); }, []);
    return <dialog ref={dialog} className="c-drawer" aria-labelledby="c-drawer-title"
        onCancel={(event) => { event.preventDefault(); onClose(); }}
        onClick={(event) => { if (event.target === event.currentTarget) onClose(); }}>
        <div className="c-drawer-layout">
            <header className="bank-between"><h2 id="c-drawer-title">{tr("Chi tiết giao dịch")}</h2><button className="bank-icon-button" aria-label={tr("Đóng chi tiết")} onClick={onClose}><BankIcon name="cClose" /></button></header>
            {result?.data ? <DrawerFields entry={result.data.data} editInitially={editCategory} categories={categories} onSaved={onSaved} /> : <div className="c-drawer-body">
                <FetchView result={result} retry={() => setRevision((n) => n + 1)} compact>{() => null}</FetchView>
            </div>}
        </div>
    </dialog>;
}

function DrawerFields({ entry, editInitially, categories, onSaved }: { entry: Entry; editInitially?: boolean; categories: Category[]; onSaved: () => void }) {
    const tr = useText();
    const [item, setItem] = useState(entry);
    const [note, setNote] = useState(entry.note ?? '');
    const [category, setCategory] = useState(entry.category?.id ?? '');
    const [editCategory, setEditCategory] = useState(editInitially ?? false);
    const [applyToMerchant, setApplyToMerchant] = useState(false);
    const [busy, setBusy] = useState(false);
    const [status, setStatus] = useState<{ error?: string; success?: string }>({});
    async function save(patch: { categoryId?: string; note?: string; applyToMerchant?: boolean }) {
        setBusy(true);
        setStatus({});
        try {
            const response = await apiPatch(`/transactions/${encodeURIComponent(item.id)}`, patch);
            if (response.status !== 200) throw new Error(response.body?.error?.message || 'Không lưu được giao dịch.');
            setItem(response.body.data.transaction);
            if (patch.categoryId) setEditCategory(false);
            setStatus({ success: patch.categoryId ? 'Đã đổi danh mục.' : 'Đã lưu ghi chú.' });
            onSaved();
        } catch (error) {
            setStatus({ error: (error as Error).message });
        } finally { setBusy(false); }
    }
    const timestamp = item.datetime ? new Date(item.datetime) : null;
    return <>
        <div className="c-drawer-body">
            <div className="bank-stack">
                <span className="bank-muted">{item.amount < 0 ? tr("Chi tiêu") : tr("Thu nhập")}</span>
                <strong className={`bank-mono c-drawer-amount ${item.amount < 0 ? 'bank-error' : 'bank-income'}`}>{signedMoney(item.amount)}</strong>
            </div>
            <h2>{item.merchantName}</h2>
            <div className="bank-inline">
                <span className="bank-badge">{tr(item.category?.name ?? 'Chưa phân loại')}</span>
                <button className="bank-text-link c-link-button" aria-expanded={editCategory} onClick={() => setEditCategory(!editCategory)}>{tr("Đổi danh mục ")}<BankIcon name="cDrawerDown" /></button>
            </div>
            {editCategory && <div className="bank-stack">
                <label className="c-select"><select value={category} aria-label={tr("Danh mục mới")} onChange={(event) => setCategory(event.target.value)}>
                    <option value="">{tr("Chọn danh mục")}</option>{categories.map((cat) => <option key={cat.id} value={cat.id}>{tr(cat.name)}</option>)}
                </select><BankIcon name="cDown" /></label>
                <label className="bank-inline"><input type="checkbox" checked={applyToMerchant} onChange={(event) => setApplyToMerchant(event.target.checked)} />{tr("Áp dụng cho giao dịch cùng merchant")}</label>
                <button className="bank-button" disabled={busy || !category || category === item.category?.id}
                    onClick={() => void save({ categoryId: category, applyToMerchant })}>{tr("Lưu danh mục")}</button>
            </div>}
            <dl className="c-drawer-details">
                <div><dt>{tr("Ngày giờ")}</dt><dd>{dateLabel(item.date)}{timestamp && !Number.isNaN(timestamp.getTime()) && `, ${timestamp.toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit', timeZone: 'Asia/Ho_Chi_Minh' })}`}</dd></div>
                <div><dt>{tr("Tài khoản")}</dt><dd>{item.accountLabel}</dd></div>
                <div><dt>{tr("Trạng thái")}</dt><dd><span className={`bank-badge c-auto ${item.status === 'posted' ? 'bank-badge--ok' : 'bank-badge--warning'}`}>
                    {item.status === 'posted' && <BankIcon name="cPosted" />}{item.status === 'posted' ? tr("Đã ghi nhận") : tr("Đang chờ")}
                </span></dd></div>
                <div><dt>{tr("Mã giao dịch")}</dt><dd className="bank-mono">{item.externalId ?? item.id}</dd></div>
            </dl>
            <label className="c-note">{tr("Ghi chú")}<textarea placeholder={tr("Thêm ghi chú cho giao dịch này…")} maxLength={500} value={note} onChange={(event) => setNote(event.target.value)} /></label>
            {status.error && <p className="bank-error" role="alert">{tr(status.error)}</p>}
            {status.success && <p className="bank-income" role="status">{tr(status.success)}</p>}
        </div>
        <footer className="c-drawer-footer">
            <Link className="bank-button bank-button--primary" to="/chat" state={{ prompt: tr("Phân tích giao dịch {0} ngày {1} với số tiền {2}.", undefined, item.merchantName, dateLabel(item.date), money(item.amount)), context: { type: 'transaction', transactionId: item.id } }}>
                <BankIcon name="cWhiteAi" />{tr("Hỏi AI về giao dịch này")}</Link>
            <button className="bank-button" disabled={busy || note === (item.note ?? '')} onClick={() => void save({ note })}>{tr("Lưu ghi chú")}</button>
        </footer>
    </>;
}
