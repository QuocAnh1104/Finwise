import { useText } from '../accountState';
import { useEffect, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { adminDate, formatAdminNumber as number, ragFileTypes, ragSizeLimit } from '../admin';
import type { AdminPageData, RagCategory, RagDetail, RagDocument, RagStats } from '../admin';
import { apiDelete, apiPatch, apiPost } from '../api';
import { AdminBadge, AdminError, AdminHeading, AdminLoad, AdminPager, AdminTitle } from '../components/AdminUi';
import { BankDialog, BankIcon, IconBubble } from '../components/bankingUi';
import { useSectionData } from '../sectionC';

function fileIssue(file: File) {
    if (file.size > ragSizeLimit) return 'Tệp vượt quá 20 MB.';
    if (!ragFileTypes.includes(file.name.split('.').at(-1)?.toLowerCase() ?? '')) return 'Chọn tệp PDF, TXT, MD hoặc DOCX.';
    if (!file.size) return 'Tệp trống.';
    return '';
}
const fileSize = (bytes: number) => bytes >= 1024 ** 2 ? `${number(bytes / 1024 ** 2)} MB` : `${number(Math.max(1, Math.round(bytes / 1024)))} KB`;

export default function AdminRagPage() {
    const tr = useText();
    const [params, setParams] = useSearchParams();
    const [revision, setRevision] = useState(0);
    const [files, setFiles] = useState<File[]>([]);
    const [categoryDialog, setCategoryDialog] = useState(false);
    const [selected, setSelected] = useState<string | null>(null);
    const [deleting, setDeleting] = useState<RagDocument | null>(null);
    const [reindexAll, setReindexAll] = useState(false);
    const [busy, setBusy] = useState<string | null>(null);
    const [notice, setNotice] = useState('');
    const [error, setError] = useState('');
    const [dragging, setDragging] = useState(false);
    const fileInput = useRef<HTMLInputElement>(null);
    const lock = useRef(false);
    const status = params.get('status') === 'failed' ? 'failed' : 'all';
    const categoryId = params.get('categoryId') ?? '';
    const page = Math.max(1, Math.trunc(Number(params.get('page'))) || 1);
    const q = params.get('q') ?? '';
    const query = new URLSearchParams({ page: String(page), pageSize: '20' });
    if (status !== 'all') query.set('status', status);
    if (categoryId) query.set('categoryId', categoryId);
    if (q) query.set('q', q);
    const statsResult = useSectionData<{ data: RagStats }>('/admin/rag/stats', revision, undefined, true);
    const list = useSectionData<AdminPageData<RagDocument>>(`/admin/rag/documents?${query}`, revision, undefined, true);
    const categoryResult = useSectionData<{ data: RagCategory[] }>('/admin/rag/categories', revision, undefined, true);
    const stats = statsResult?.data?.data;
    const categories = categoryResult?.data?.data ?? [];
    const processing = Boolean(stats?.processingCount || list?.data?.data.some((item) => item.status === 'processing'));
    const refresh = () => setRevision((value) => value + 1);

    useEffect(() => {
        if (!processing) return;
        const timer = window.setInterval(() => setRevision((value) => value + 1), 5000);
        return () => window.clearInterval(timer);
    }, [processing]);

    function filter(key: string, value: string) {
        const next = new URLSearchParams(params);
        if (key !== 'page') next.delete('page');
        if (value && value !== 'all') next.set(key, value);
        else next.delete(key);
        setParams(next, { replace: true });
    }
    function choose(selected: File[]) {
        if (!selected.length) return;
        setError(''); setNotice('');
        const valid = selected.filter((file) => !fileIssue(file));
        const invalid = selected.filter((file) => fileIssue(file));
        if (invalid.length) setError(invalid.map((file) => `${file.name}: ${fileIssue(file)}`).join(' '));
        setFiles(valid);
    }
    async function run(key: string, action: () => Promise<{ status: number; body: { error?: { message?: string } } | null }>, expected: number, message: string) {
        if (lock.current) return;
        lock.current = true; setBusy(key); setError(''); setNotice('');
        try {
            const result = await action();
            if (result.status !== expected) throw new Error(result.body?.error?.message ?? 'Không thực hiện được thao tác.');
            setNotice(message); setDeleting(null); setReindexAll(false);
            if (key === 'delete' && list?.data?.data.length === 1 && page > 1) filter('page', String(page - 1));
            refresh();
        } catch (e) { setError((e as Error).message); }
        finally { lock.current = false; setBusy(null); }
    }
    return <>
        <AdminHeading title={tr("Nội dung RAG")} description={tr("Tài liệu kiến thức cho trợ lý AI trả lời có dẫn nguồn")}>
            <Link className="bank-text-link h-text-button" to="/admin/chatbot-config">{tr("Cấu hình chatbot")}</Link>
            <button type="button" className="bank-button" disabled={Boolean(busy) || !stats?.documentCount} onClick={() => { setError(''); setReindexAll(true); }}>
                <BankIcon name="refresh" />{tr("Index lại tất cả")}</button>
        </AdminHeading>
        {notice && <p className="bank-income" role="status">{tr(notice)}</p>}
        {error && !deleting && !reindexAll && <AdminError error={tr(error)} />}
        <AdminLoad result={statsResult} label={tr("Đang tải thống kê RAG…")} retry={refresh} />
        {stats && <RagMetrics stats={stats} />}
        <div className="h-grid h-rag-tools">
            <section className={`bank-card h-dropzone${dragging ? ' h-dragging' : ''}`} onDragOver={(event) => { event.preventDefault(); setDragging(true); }}
                onDragLeave={(event) => {
                    if (!(event.relatedTarget instanceof Node) || !event.currentTarget.contains(event.relatedTarget)) setDragging(false);
                }}
                onDrop={(event) => { event.preventDefault(); setDragging(false); choose(Array.from(event.dataTransfer.files)); }}>
                <IconBubble name="hUpload" size={48} />
                <h2>{tr("Kéo thả tài liệu vào đây")}</h2><p className="bank-copy">{tr("hoặc chọn tệp từ máy tính · PDF, TXT, MD, DOCX · tối đa 20 MB")}</p>
                <input ref={fileInput} type="file" accept={ragFileTypes.map((value) => `.${value}`).join(',')} multiple hidden aria-label={tr("Tệp tài liệu")}
                    onChange={(event) => { choose(Array.from(event.target.files ?? [])); event.target.value = ''; }} />
                <button type="button" className="bank-button" onClick={() => fileInput.current?.click()}>{tr("Chọn tệp")}</button>
            </section>
            <section className="bank-card h-rag-categories">
                <header className="bank-between"><AdminTitle icon="hCategory" small>{tr("Danh mục tài liệu")}</AdminTitle>
                    <button type="button" className="bank-text-link h-text-button" onClick={() => setCategoryDialog(true)}><BankIcon name="dPlus" />{tr("Thêm")}</button>
                </header>
                <AdminLoad result={categoryResult} label={tr("Đang tải danh mục…")} retry={refresh} />
                <ul>{categories.map((item) => <li key={item.id}><button type="button" className="bank-between" aria-pressed={categoryId === item.id}
                    onClick={() => filter('categoryId', categoryId === item.id ? '' : item.id)}>{item.name}
                    <span className="bank-badge">{number(item.documentCount)}{tr(" tài liệu")}</span></button></li>)}</ul>
            </section>
        </div>
        <section className="bank-card h-table-card">
            <header className="bank-between h-card-head"><AdminTitle icon="hDocs">{tr("Danh sách tài liệu")}</AdminTitle>
                <div className="bank-range h-chips" aria-label={tr("Trạng thái tài liệu")}>
                    <button type="button" aria-pressed={status === 'all'} onClick={() => filter('status', 'all')}>{tr("Tất cả")}</button>
                    <button type="button" aria-pressed={status === 'failed'} onClick={() => filter('status', 'failed')}>{tr("Lỗi")}</button>
                </div>
            </header>
            {(q || categoryId) && <div className="bank-actions h-rag-filters"><span>{tr("Đang lọc")}{q ? ` theo “${q}”` : ''}{categoryId ? ` · ${categories.find((item) => item.id === categoryId)?.name ?? tr("Danh mục")}` : ''}</span>
                <button type="button" className="bank-text-link h-text-button" onClick={() => setParams(status === 'failed' ? { status } : {}, { replace: true })}>{tr("Xóa tìm kiếm và danh mục")}</button></div>}
            <AdminLoad result={list} label={tr("Đang tải tài liệu…")} retry={refresh} />
            {list?.data && <>
                <div className="h-table-scroll h-rag-scroll" tabIndex={0} aria-label={tr("Bảng tài liệu")} key={query.toString()}>
                    <table className="h-table h-rag-table"><thead><tr>{[tr("Tên tệp"), tr("Loại"), tr("Kích thước"), tr("Ngày tải lên"), tr("Trạng thái"), 'Chunks', tr("Hành động")].map((label) => <th key={label} scope="col">{tr(label)}</th>)}</tr></thead>
                        <tbody>{list.data.data.map((doc) => <tr key={doc.id}>
                            <td><div className="bank-inline h-file"><IconBubble name={doc.status === 'failed' ? 'hFileError' : 'hFile'} size={32} tone={doc.status === 'failed' ? 'red' : 'neutral'} />
                                <div><strong>{doc.fileName}</strong>{doc.errorMessage && <small className="bank-error">{doc.errorMessage}</small>}</div></div></td>
                            <td>{doc.fileType.toUpperCase()}</td><td className="bank-mono">{fileSize(doc.sizeBytes)}</td><td>{adminDate(doc.uploadedAt)}</td>
                            <td><AdminBadge value={doc.status} /></td><td className="bank-mono">{doc.chunkCount > 0 && doc.status === 'indexed' ? number(doc.chunkCount) : '—'}</td>
                            <td><div className="bank-actions h-row-actions">
                                <button type="button" className="bank-text-link h-text-button" aria-label={`Xem ${doc.fileName}`} onClick={() => setSelected(doc.id)}>Xem</button>
                                <button type="button" className={`bank-button${doc.status === 'failed' ? ' bank-button--primary' : ''}`}
                                    aria-label={`Re-index ${doc.fileName}`} disabled={doc.status === 'processing' || Boolean(busy)}
                                    onClick={() => void run(doc.id, () => apiPost(`/admin/rag/documents/${encodeURIComponent(doc.id)}/reindex`), 202, 'Đã bắt đầu index lại tài liệu.')}>Re-index</button>
                                <button type="button" className="bank-text-link h-text-button h-negative" aria-label={tr("Xóa {0}", undefined, doc.fileName)}
                                    onClick={() => { setError(''); setDeleting(doc); }}>{tr("Xóa")}</button>
                            </div></td>
                        </tr>)}</tbody>
                    </table>
                    {!list.data.data.length && <p className="h-load">{tr("Không có tài liệu phù hợp.")}</p>}
                </div>
                <AdminPager meta={list.data.meta} change={(value) => filter('page', String(value))} noun={tr("tài liệu")} />
            </>}
        </section>
        {files.length > 0 && <UploadDialog files={files} categories={categories} selectedCategory={categoryId} close={() => setFiles([])}
            uploaded={(count) => { setNotice(tr("Đã nhận {0} tài liệu để xử lý.", undefined, count)); setParams({}, { replace: true }); refresh(); }} />}
        {categoryDialog && <CategoryDialog close={() => setCategoryDialog(false)} saved={() => { setCategoryDialog(false); refresh(); }} />}
        {selected && <DocumentDialog id={selected} categories={categories} revision={revision} retry={refresh} close={() => setSelected(null)} />}
        {deleting && <ConfirmRag title={tr("Xóa tài liệu")} message={tr("Tài liệu “{0}” sẽ bị xóa khỏi kho RAG.", undefined, deleting.fileName)} action={tr("Xóa tài liệu")} danger
            busy={Boolean(busy)} error={tr(error)} close={() => { setDeleting(null); setError(''); }}
            confirm={() => void run('delete', () => apiDelete(`/admin/rag/documents/${encodeURIComponent(deleting.id)}`), 204, tr("Đã xóa tài liệu."))} />}
        {reindexAll && <ConfirmRag title={tr("Index lại tất cả")} message={tr("Các tài liệu sẽ được đưa vào hàng đợi để index lại.")} action={tr("Bắt đầu index")}
            busy={Boolean(busy)} error={tr(error)} close={() => { setReindexAll(false); setError(''); }}
            confirm={() => void run('all', () => apiPost('/admin/rag/reindex-all'), 202, tr("Đã bắt đầu index lại tất cả tài liệu."))} />}
    </>;
}

function RagMetrics({ stats }: { stats: RagStats }) {
    const tr = useText();
    const indexed = Math.max(0, stats.documentCount - stats.processingCount - stats.failedCount);
    const rows = [
        ['Tổng tài liệu', number(stats.documentCount), `${number(indexed)} đã index · ${number(stats.processingCount)} đang xử lý · ${number(stats.failedCount)} lỗi`],
        ['Tổng chunks', number(stats.chunkCount), `Trung bình ${number(Math.round(stats.chunkCount / (stats.documentCount || 1)))} chunks/tài liệu`],
        ['Lần index gần nhất', stats.lastIndexedAt ? adminDate(stats.lastIndexedAt) : '—', stats.lastIndexedAt?.slice(11, 16) ?? ''],
        ['Độ phủ index', `${number(stats.coveragePercent)}%`, `${number(indexed)} / ${number(stats.documentCount)} tài liệu`],
    ];
    return <section className="bank-card h-rag-metrics" aria-label={tr("Thống kê nội dung RAG")}>
        {rows.map(([label, value, detail]) => <div key={label} className="h-metric"><span>{tr(label)}</span><strong className="bank-mono">{value}</strong><small>{detail}</small></div>)}
    </section>;
}

function UploadDialog({ files, categories, selectedCategory, close, uploaded }: {
    files: File[]; categories: RagCategory[]; selectedCategory: string; close: () => void; uploaded: (count: number) => void;
}) {
    const tr = useText();
    const [pending, setPending] = useState(files);
    const [categoryId, setCategoryId] = useState(selectedCategory || categories[0]?.id || '');
    const [title, setTitle] = useState('');
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState('');
    async function upload() {
        setBusy(true); setError('');
        const failed: File[] = [];
        const messages: string[] = [];
        for (const file of pending) {
            try {
                const form = new FormData();
                form.set('file', file); form.set('categoryId', categoryId);
                if (files.length === 1 && title.trim()) form.set('title', title.trim());
                const result = await apiPost('/admin/rag/documents', form);
                if (result.status !== 202) throw new Error(result.body?.error?.message ?? 'Không tải được tệp.');
            } catch (e) { failed.push(file); messages.push(`${file.name}: ${(e as Error).message}`); }
        }
        const count = pending.length - failed.length;
        if (count) uploaded(count);
        if (!failed.length) close();
        else { setPending(failed); setError(messages.join(' ')); }
        setBusy(false);
    }
    return <BankDialog label={tr("Tải tài liệu")} onClose={close} busy={busy}>
        <h2>{tr("Tải tài liệu")}</h2><ul className="h-upload-files">{pending.map((file, i) => <li key={i}>{file.name} · {fileSize(file.size)}</li>)}</ul>
        {files.length === 1 && <label className="h-field">{tr("Tiêu đề (tùy chọn)")}<input value={title} maxLength={200} disabled={busy} onChange={(event) => setTitle(event.target.value)} /></label>}
        <label className="h-field">{tr("Danh mục tài liệu")}<select aria-label={tr("Danh mục tài liệu")} value={categoryId} disabled={busy} onChange={(event) => setCategoryId(event.target.value)}>
            <option value="">{tr("Chọn danh mục")}</option>{categories.map((item) => <option value={item.id} key={item.id}>{item.name}</option>)}
        </select></label>
        {error && <AdminError error={tr(error)} />}
        <div className="bank-actions bank-actions--end">
            <button type="button" className="bank-button" disabled={busy} onClick={close}>{tr("Hủy")}</button>
            <button type="button" className="bank-button bank-button--primary" disabled={!categoryId || busy} onClick={() => void upload()}>{busy ? tr("Đang tải lên…") : tr("Tải lên")}</button>
        </div>
    </BankDialog>;
}
function CategoryDialog({ close, saved }: { close: () => void; saved: () => void }) {
    const tr = useText();
    const [name, setName] = useState('');
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState('');
    async function add() {
        setBusy(true); setError('');
        try {
            const result = await apiPost('/admin/rag/categories', { name: name.trim() });
            if (result.status !== 201) throw new Error(result.body?.error?.message ?? 'Không tạo được danh mục.');
            saved();
        } catch (e) { setError((e as Error).message); }
        finally { setBusy(false); }
    }
    return <BankDialog label={tr("Thêm danh mục")} onClose={close} busy={busy}>
        <form className="bank-stack" onSubmit={(event) => { event.preventDefault(); if (name.trim() && !busy) void add(); }}>
            <h2>{tr("Thêm danh mục")}</h2><label className="h-field">{tr("Tên danh mục")}<input value={name} maxLength={100} disabled={busy} onChange={(event) => setName(event.target.value)} /></label>
            {error && <AdminError error={tr(error)} />}
            <footer className="bank-actions bank-actions--end"><button type="button" className="bank-button" disabled={busy} onClick={close}>{tr("Hủy")}</button>
                <button type="submit" className="bank-button bank-button--primary" disabled={!name.trim() || busy}>{tr("Thêm danh mục")}</button></footer>
        </form>
    </BankDialog>;
}
function DocumentDialog({ id, categories, revision, retry, close }: { id: string; categories: RagCategory[]; revision: number; retry: () => void; close: () => void }) {
    const tr = useText();
    const [page, setPage] = useState(1);
    const [busy, setBusy] = useState(false);
    const result = useSectionData<{ data: RagDetail }>(`/admin/rag/documents/${encodeURIComponent(id)}?page=${page}&pageSize=20`, revision, undefined, true);
    return <BankDialog label={tr("Chi tiết tài liệu")} onClose={close} busy={busy} className="h-document-dialog">
        <header className="bank-between"><h2>{tr("Chi tiết tài liệu")}</h2><button type="button" className="bank-text-link h-text-button" disabled={busy} onClick={close}>{tr("Đóng")}</button></header>
        <AdminLoad result={result} label={tr("Đang tải tài liệu…")} retry={retry} />
        {result?.data && <DocumentContent detail={result.data.data} page={page} changePage={setPage} categories={categories}
            busy={busy} setBusy={setBusy} saved={retry} />}
    </BankDialog>;
}
function DocumentContent({ detail, page, changePage, categories, busy, setBusy, saved }: {
    detail: RagDetail; page: number; changePage: (page: number) => void; categories: RagCategory[]; busy: boolean;
    setBusy: (busy: boolean) => void; saved: () => void;
}) {
    const tr = useText();
    const { document: doc, chunks } = detail;
    const [draft, setDraft] = useState({ title: doc.title, categoryId: doc.category?.id ?? '' });
    const [error, setError] = useState('');
    const [notice, setNotice] = useState('');
    const pages = Math.ceil(doc.chunkCount / 20);
    const changed = draft.title.trim() !== doc.title || draft.categoryId !== (doc.category?.id ?? '');
    async function save() {
        setBusy(true); setError(''); setNotice('');
        try {
            const result = await apiPatch(`/admin/rag/documents/${encodeURIComponent(doc.id)}`, { title: draft.title.trim(), ...(draft.categoryId ? { categoryId: draft.categoryId } : {}) });
            if (result.status !== 200) throw new Error(result.body?.error?.message ?? 'Không cập nhật được tài liệu.');
            setNotice('Đã lưu thông tin tài liệu.'); saved();
        } catch (e) { setError((e as Error).message); }
        finally { setBusy(false); }
    }
    return <>
        <div className="bank-between"><span>{doc.fileName} · {fileSize(doc.sizeBytes)}</span><AdminBadge value={doc.status} /></div>
        <form className="bank-stack" onSubmit={(event) => { event.preventDefault(); if (changed && draft.title.trim() && !busy) void save(); }}>
            <label className="h-field">{tr("Tiêu đề")}<input value={draft.title} maxLength={200} disabled={busy} onChange={(event) => setDraft({ ...draft, title: event.target.value })} /></label>
            <label className="h-field">{tr("Danh mục tài liệu")}<select aria-label={tr("Danh mục tài liệu")} value={draft.categoryId} disabled={busy}
                onChange={(event) => setDraft({ ...draft, categoryId: event.target.value })}>
                {!doc.category && <option value="">{tr("Chọn danh mục")}</option>}{categories.map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}
            </select></label>
            {error && <AdminError error={tr(error)} />}
            {notice && <p className="bank-income" role="status">{tr(notice)}</p>}
            <button type="submit" className="bank-button bank-button--primary h-start" disabled={!changed || !draft.title.trim() || busy}>{tr("Lưu thông tin")}</button>
        </form>
        <hr className="bank-rule" />
        <h3>{tr("Đoạn nội dung (")}{number(doc.chunkCount)})</h3>
        {doc.errorMessage && <p className="bank-error">{doc.errorMessage}</p>}
        {!chunks.length && <p>{tr("Chưa có đoạn nội dung để hiển thị.")}</p>}
        <ol className="bank-stack h-chunks">{chunks.map((chunk) => <li key={chunk.index}><small>{tr("Đoạn ")}{chunk.index + 1} · {number(chunk.tokenCount)} tokens</small><p>{chunk.text}</p></li>)}</ol>
        {pages > 1 && <div className="bank-between">
            <button type="button" className="bank-button" disabled={page <= 1 || busy} onClick={() => changePage(page - 1)}>{tr("Trước")}</button>
            <span>Trang {page}/{pages}</span><button type="button" className="bank-button" disabled={page >= pages || busy} onClick={() => changePage(page + 1)}>Sau</button>
        </div>}
    </>;
}
function ConfirmRag({ title, message, action, danger, busy, error, close, confirm }: {
    title: string; message: string; action: string; danger?: boolean; busy: boolean; error: string; close: () => void; confirm: () => void;
}) {
    const tr = useText();
    return <BankDialog label={title} onClose={close} busy={busy}>
        <h2>{title}</h2><p>{message}</p>{error && <AdminError error={tr(error)} />}
        <footer className="bank-actions bank-actions--end">
            <button type="button" className="bank-button" onClick={close} disabled={busy}>{tr("Hủy")}</button>
            <button type="button" className={`bank-button bank-button--${danger ? 'danger' : 'primary'}`} onClick={confirm} disabled={busy}>{action}</button>
        </footer>
    </BankDialog>;
}
