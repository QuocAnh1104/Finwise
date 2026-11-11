import { useText } from '../accountState';
import { useState } from 'react';
import type { ReactNode } from 'react';
import { BankIcon, IconBubble } from './bankingUi';
import { apiDownload } from '../api';
import { downloadFile } from '../sectionC';
import { adminUserStatuses, formatAdminNumber, logLevels, ragStatuses } from '../admin';
import type { AdminPageData } from '../admin';
import './admin.css';

export function AdminHeading({ title, description, children }: { title: string; description?: string; children?: ReactNode }) {
    const tr = useText();
    return <header className="bank-heading bank-between h-heading">
        <div><h1>{title}</h1>{description && <p>{tr(description)}</p>}</div>
        {children && <div className="bank-actions">{children}</div>}
    </header>;
}
export function AdminTitle({ icon, children, small }: { icon: string; children: ReactNode; small?: boolean }) {
    return <h2 className={`bank-inline h-title${small ? ' h-title-small' : ''}`}>
        <IconBubble name={icon} size={small ? 28 : 32} />{children}
    </h2>;
}
export function AdminError({ error, retry }: { error: string; retry?: () => void }) {
    const tr = useText();
    return <div className="bank-actions h-error" role="alert"><span className="bank-error">{tr(error)}</span>
        {retry && <button type="button" className="bank-button" onClick={retry}>{tr("Tải lại")}</button>}
    </div>;
}
export function AdminLoad({ result, label, retry }: { result?: { error?: string }; label: string; retry?: () => void }) {
    const tr = useText();
    if (result?.error) return <AdminError error={tr(result.error)} retry={retry} />;
    return !result ? <p className="bank-copy h-load" role="status">{tr(label)}</p> : null;
}
export function AdminBadge({ value }: { value: string }) {
    const tr = useText();
    const labels: Record<string, string> = { ...adminUserStatuses, ...ragStatuses, ...logLevels };
    const tone = { active: 'ok', indexed: 'ok', processing: 'warning', warning: 'warning', locked: 'error', failed: 'error', error: 'error', info: 'info' }[value];
    return <span className={`bank-badge${tone ? ` bank-badge--${tone}` : ''}`}>{tr(labels[value] ?? value)}</span>;
}
export function AdminSelect({ name, value, change, children, icon, disabled }: {
    name: string; value: string; change: (value: string) => void; children: ReactNode; icon?: string; disabled?: boolean;
}) {
    return <span className="h-select">
        {icon && <BankIcon name={icon} />}
        <select aria-label={name} value={value} disabled={disabled} onChange={(event) => change(event.target.value)}>{children}</select>
        <BankIcon name="cDown" />
    </span>;
}
export function AdminPager({ meta, change, noun, numbered = true, visible }: {
    meta?: AdminPageData<unknown>['meta']; change: (page: number) => void; noun: string; numbered?: boolean; visible?: number;
}) {
    const tr = useText();
    if (!meta) return null;
    const { page, pageSize, total, totalPages } = meta;
    const pages = [...new Set([1, 2, 3, page - 1, page, page + 1, totalPages])].filter((n) => n >= 1 && n <= totalPages).sort((a, b) => a - b);
    const range = total ? `${formatAdminNumber((page - 1) * pageSize + 1)}–${formatAdminNumber(Math.min(total, page * pageSize))}` : '0';
    return <footer className="bank-between h-pager">
        <span>{tr("Hiển thị ")}{visible === undefined ? range : formatAdminNumber(visible)} {visible === undefined ? tr('trong', 'of') : '/'} {formatAdminNumber(total)} {tr(noun)}</span>
        <nav className="bank-actions" aria-label={tr("Phân trang")}>
            <button type="button" className="bank-button" disabled={page <= 1} onClick={() => change(page - 1)}>{tr("Trước")}</button>
            {numbered && pages.map((n, index) => <span key={n} className="h-page-number">
                {n - (pages[index - 1] ?? n) > 1 && <span className="h-ellipsis" aria-hidden="true">…</span>}
                <button type="button" className="bank-button" aria-label={tr('Trang {0}', 'Page {0}', n)} aria-current={n === page ? 'page' : undefined}
                    onClick={() => change(n)}>{n}</button>
            </span>)}
            <button type="button" className="bank-button" disabled={page >= totalPages} onClick={() => change(page + 1)}>{tr('Sau', 'Next')}</button>
        </nav>
    </footer>;
}
export function AdminExport({ path, fileName, children, disabled }: { path: string; fileName: string; children: string; disabled?: boolean }) {
    const tr = useText();
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState('');
    async function download() {
        setError(''); setBusy(true);
        try { downloadFile(await apiDownload(path), fileName); }
        catch (e) { setError((e as Error).message); }
        finally { setBusy(false); }
    }
    return <div className="h-export"><button type="button" className="bank-button" disabled={busy || disabled} onClick={() => void download()}>
        <BankIcon name="cDownload" />{busy ? tr("Đang xuất…") : children}</button>
        {error && <AdminError error={tr(error)} />}
    </div>;
}
