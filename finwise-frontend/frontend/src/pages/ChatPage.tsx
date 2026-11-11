import { useText } from '../accountState';
import { useEffect, useRef, useState } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { listChats } from '../chatApi';
import { useChat } from '../chatState';
import type { ChatHistoryData } from '../chatState';
import type { ChatConversation, ChatLaunch } from '../chatTypes';
import { AppShell } from '../components/AppShell';
import { BankDialog, BankIcon, IconBubble } from '../components/bankingUi';
import { ChatComposer, ChatMessages } from '../components/ChatPanel';

export default function ChatPage() {
    const tr = useText();
    const location = useLocation();
    const applied = useRef<string | null>(null);
    const { start, sending, setMini } = useChat();
    const [showHistory, setShowHistory] = useState(false);
    useEffect(() => {
        if (applied.current === location.key || sending) return;
        applied.current = location.key;
        const launch = location.state as ChatLaunch | null;
        if (launch?.prompt || launch?.context) start(launch);
    }, [location.key, location.state, sending, start]);

    return <AppShell banking flush>
        <div className={`d-chat-layout${showHistory ? ' d-history-visible' : ''}`}>
            <ChatHistory onSelected={() => setShowHistory(false)} />
            <section className="d-chat-main" aria-label={tr("Trợ lý Finwise")}>
                <header className="d-chat-header">
                    <button type="button" className="bank-button d-history-toggle" aria-expanded={showHistory} onClick={() => setShowHistory(!showHistory)}>{tr("Hội thoại")}</button>
                    <IconBubble name="dHeader" size={36} tone="teal" />
                    <div><strong>{tr("Trợ lý Finwise")}</strong><small>{tr("Trả lời dựa trên dữ liệu của bạn và tài liệu tài chính cá nhân")}</small></div>
                    <span className="d-source-badge bank-badge"><BankIcon name="dSourceBadge" />{tr("Có nguồn trích dẫn")}</span>
                    <Link className="bank-icon-button d-minimize" to="/dashboard" aria-label={tr("Thu nhỏ thành chat nổi")} onClick={() => setMini(true)}><BankIcon name="chevron" /></Link>
                </header>
                <ChatMessages />
                <ChatComposer />
            </section>
        </div>
    </AppShell>;
}

function ChatHistory({ onSelected }: { onSelected: () => void }) {
    const tr = useText();
    const { thread, start, select, sending, revision, rename, remove } = useChat();
    const [query, setQuery] = useState('');
    const [page, setPage] = useState(1);
    const [reload, setReload] = useState(0);
    const [result, setResult] = useState<{ key: string; data?: ChatHistoryData; error?: string }>();
    const [menu, setMenu] = useState<string | null>(null);
    const [action, setAction] = useState<{ kind: 'rename' | 'delete'; item: ChatConversation } | null>(null);
    const key = JSON.stringify([query, page, revision, reload]);
    const data = result?.key === key ? result : undefined;

    useEffect(() => {
        let active = true;
        const timer = window.setTimeout(() => {
            listChats(query, page).then((data) => {
                if (active) setResult({ key, data });
            }).catch((e: Error) => {
                if (active) setResult({ key, error: e.message });
            });
        }, query ? 220 : 0);
        return () => { active = false; window.clearTimeout(timer); };
    }, [key, query, page]);

    useEffect(() => {
        if (!menu) return;
        const close = () => setMenu(null);
        const escape = (event: KeyboardEvent) => { if (event.key === 'Escape') close(); };
        document.addEventListener('click', close);
        document.addEventListener('keydown', escape);
        return () => { document.removeEventListener('click', close); document.removeEventListener('keydown', escape); };
    }, [menu]);

    const groups = data?.data?.groups.filter((group) => group.items.length > 0) ?? [];
    const selectedIsListed = groups.some((group) => group.items.some((item) => item.id === thread?.id));
    const transient = !query && page === 1 && sending && thread && !selectedIsListed;
    return <aside className="d-history" aria-label={tr("Lịch sử hội thoại")}>
        <div className="d-history-heading bank-between"><h2>{tr("Hội thoại")}</h2>
            <button className="bank-button" disabled={sending} onClick={() => { start(); setMenu(null); setQuery(''); setPage(1); onSelected(); }}>
                <BankIcon name="dPlus" />{tr("Mới")}</button>
        </div>
        <label className="bank-search"><BankIcon name="search" />
            <input type="search" aria-label={tr("Tìm trong lịch sử")} placeholder={tr("Tìm trong lịch sử")} value={query}
                onChange={(event) => { setQuery(event.target.value); setPage(1); setMenu(null); }} />
        </label>
        <div className="d-history-scroll">
            {transient && <p className="d-history-row d-history-current"><span>{thread.messages.find((item) => item.role === 'user')?.content || thread.title}</span></p>}
            {data?.error && <div className="d-history-error"><p role="alert" className="bank-error">{tr(data.error)}</p><button className="bank-button" onClick={() => setReload((n) => n + 1)}>{tr("Tải lại")}</button></div>}
            {!data && !transient && <p className="bank-muted" role="status">{tr("Đang tải lịch sử…")}</p>}
            {data?.data && !groups.length && !transient && <p className="bank-muted">{query ? tr("Không tìm thấy hội thoại.") : tr("Chưa có hội thoại.")}</p>}
            {groups.map((group) => <section className="d-history-group" key={group.group}>
                <h3>{tr(group.label)}</h3>
                {group.items.map((item) => <div className={`d-history-item${thread?.id === item.id ? ' d-history-current' : ''}`} key={item.id}>
                    <button type="button" className="d-history-row" title={item.title} disabled={sending} aria-current={thread?.id === item.id ? 'true' : undefined}
                        onClick={() => { void select(item.id); onSelected(); }}>
                        <span>{item.title}</span><time dateTime={item.lastMessageAt}>{historyTime(item.lastMessageAt, group.group)}</time>
                    </button>
                    <button type="button" className="bank-icon-button d-history-more" aria-label={tr("Tùy chọn {0}", undefined, item.title)} aria-expanded={menu === item.id}
                        disabled={sending} onClick={(event) => { event.stopPropagation(); setMenu(menu === item.id ? null : item.id); }}><BankIcon name="dots" /></button>
                    {menu === item.id && <div className="bank-menu d-history-menu">
                        <button type="button" onClick={() => setAction({ kind: 'rename', item })}>{tr("Đổi tên")}</button>
                        <button type="button" className="bank-menu-danger" onClick={() => setAction({ kind: 'delete', item })}>{tr("Xóa hội thoại")}</button>
                    </div>}
                </div>)}
            </section>)}
        </div>
        {data?.data && data.data.pages > 1 && <div className="d-history-pagination bank-between">
            <button className="bank-button" disabled={page <= 1} onClick={() => setPage(page - 1)}>{tr("Trước")}</button>
            <span className="bank-muted">{page}/{data.data.pages}</span>
            <button className="bank-button" disabled={page >= data.data.pages} onClick={() => setPage(page + 1)}>Sau</button>
        </div>}
        {action && <HistoryDialog key={action.item.id} action={action} onClose={() => setAction(null)} onConfirm={async (title) => {
            if (action.kind === 'rename') await rename(action.item.id, title);
            else { await remove(action.item.id); setPage(1); }
        }} />}
    </aside>;
}

function historyTime(value: string | undefined, group: string) {
    if (!value) return '';
    const date = new Date(value);
    return group === 'today' || group === 'yesterday'
        ? date.toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit', timeZone: 'Asia/Ho_Chi_Minh' })
        : date.toLocaleDateString('vi-VN', { day: '2-digit', month: '2-digit', timeZone: 'Asia/Ho_Chi_Minh' });
}

function HistoryDialog({ action, onClose, onConfirm }: {
    action: { kind: 'rename' | 'delete'; item: ChatConversation };
    onClose: () => void;
    onConfirm: (title: string) => Promise<void>;
}) {
    const tr = useText();
    const [title, setTitle] = useState(action.item.title);
    const [error, setError] = useState('');
    const [busy, setBusy] = useState(false);
    const isRename = action.kind === 'rename';
    const heading = isRename ? 'Đổi tên hội thoại' : 'Xóa hội thoại';
    return <BankDialog label={heading} busy={busy} onClose={onClose}>
        <form className="bank-stack" onSubmit={async (event) => {
            event.preventDefault();
            if (busy || (isRename && !title.trim())) return;
            setBusy(true);
            setError('');
            try { await onConfirm(title.trim()); onClose(); }
            catch (e) { setError((e as Error).message); setBusy(false); }
        }}>
            <h2>{heading}</h2>
            {isRename ? <label className="d-title-input">{tr("Tên hội thoại")}<input autoFocus maxLength={120} value={title} onChange={(event) => setTitle(event.target.value)} /></label>
                : <p>{tr("Xóa hội thoại “")}{action.item.title}{tr("” và các tin nhắn trong đó?")}</p>}
            {error && <p className="bank-error" role="alert">{tr(error)}</p>}
            <div className="bank-actions bank-actions--end">
                <button type="button" className="bank-button" disabled={busy} onClick={onClose}>{tr("Hủy")}</button>
                <button type="submit" className={`bank-button ${isRename ? 'bank-button--primary' : 'bank-button--danger'}`}
                    disabled={busy || (isRename && !title.trim())}>{isRename ? tr("Lưu tên") : tr("Xóa hội thoại")}</button>
            </div>
        </form>
    </BankDialog>;
}
