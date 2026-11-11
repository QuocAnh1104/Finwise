import { useText } from '../accountState';
import { useEffect, useRef } from 'react';
import type { ReactNode } from 'react';
import { accountLabel, syncAge } from '../banking';
import type { BankAccount } from '../banking';
import './banking.css';

export function BankIcon({ name }: { name: string }) {
    return <img className="bank-icon" src={`${import.meta.env.BASE_URL}figma-banking/${name}.svg`} alt="" />;
}

export function IconBubble({ name, tone = 'blue', size = 32 }: { name: string; tone?: string; size?: number }) {
    return <span className={`bank-bubble bank-bubble--${tone}`} style={{ width: size, height: size }}><BankIcon name={name} /></span>;
}

export function StatusBadge({ account, showAge = false }: { account: BankAccount; showAge?: boolean }) {
    const tr = useText();
    const needsLogin = account.syncStatus === 'login_required';
    const synced = ['synced', 'completed'].includes(account.syncStatus);
    const label = needsLogin ? 'Cần kết nối lại' : synced ? 'Đã đồng bộ'
        : account.syncStatus === 'syncing' ? 'Đang đồng bộ'
        : account.syncStatus === 'disconnected' ? 'Đã ngắt kết nối' : 'Chưa đồng bộ';
    return <span className={`bank-badge ${needsLogin ? 'bank-badge--warning' : synced ? 'bank-badge--ok' : ''}`}>
        {tr(label)}{synced && showAge && account.lastSyncedAt ? ` ${syncAge(account.lastSyncedAt, tr)}` : ''}
    </span>;
}

export function BankDialog({ children, label, onClose, busy = false, className = '' }: {
    children: ReactNode;
    label: string;
    onClose: () => void;
    busy?: boolean;
    className?: string;
}) {
    const tr = useText();
    const dialog = useRef<HTMLDialogElement>(null);
    useEffect(() => {
        const element = dialog.current;
        element?.showModal();
        return () => element?.close();
    }, []);
    return <dialog
        ref={dialog}
        className={`bank-dialog ${className}`}
        aria-label={tr(label)}
        onCancel={(event) => { event.preventDefault(); if (!busy) onClose(); }}
        onClick={(event) => { if (event.target === event.currentTarget && !busy) onClose(); }}
    >
        <div className="bank-dialog-content">{children}</div>
    </dialog>;
}

export function DisconnectDialog({ account, count, busy, error, onClose, onConfirm }: {
    account: BankAccount;
    count: number;
    busy: boolean;
    error: string;
    onClose: () => void;
    onConfirm: () => void;
}) {
    const tr = useText();
    const label = `Ngắt kết nối ${accountLabel(account)}?`;
    return <BankDialog label={tr(label)} onClose={onClose} busy={busy}>
        <div className="bank-between">
            <h2>{tr(label)}</h2>
            <button type="button" className="bank-icon-button" aria-label={tr("Đóng")} onClick={onClose} disabled={busy}><BankIcon name="close" /></button>
        </div>
        <p>{count > 1 ? tr("Thao tác này sẽ ngắt kết nối cả {0} tài khoản của ngân hàng này. ", undefined, count) : ''}{tr("Dữ liệu giao dịch đã đồng bộ sẽ vẫn được giữ lại. Bạn có thể kết nối lại bất cứ lúc nào.")}</p>
        {error && <p className="bank-error" role="alert">{tr(error)}</p>}
        <div className="bank-actions bank-actions--end">
            <button type="button" className="bank-button" onClick={onClose} disabled={busy} autoFocus>{tr("Hủy")}</button>
            <button type="button" className="bank-button bank-button--danger" onClick={onConfirm} disabled={busy}>
                {busy ? tr("Đang ngắt kết nối…") : tr("Ngắt kết nối")}
            </button>
        </div>
    </BankDialog>;
}
