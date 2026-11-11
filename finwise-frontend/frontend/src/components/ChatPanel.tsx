import { useAccount, useText } from '../accountState';
import { accountDisplayIdentity } from '../account';
import { useEffect, useRef, useState } from 'react';
import type { FormEvent, ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { money } from '../banking';
import { useChat } from '../chatState';
import { quickPrompts } from '../chatTypes';
import type { ChatMessage, ChatRating, ChatSummary } from '../chatTypes';
import { BankIcon, IconBubble } from './bankingUi';
import { ChatVoiceButton } from './ChatVoiceButton';
import './chat.css';

const hint = 'Finwise AI có thể mắc lỗi. Hãy kiểm tra lại các con số quan trọng trước khi quyết định.';

function bold(line: string): ReactNode {
    return line.split(/(\*\*[^*]+\*\*)/g).map((part, i) => part.startsWith('**') && part.endsWith('**') && part.length > 4
        ? <strong key={i}>{part.slice(2, -2)}</strong> : part);
}

function AnswerText({ text }: { text: string }) {
    const lines = text.split(/\r?\n/);
    const blocks: ReactNode[] = [];
    for (let i = 0; i < lines.length;) {
        const line = lines[i];
        if (!line.trim()) { i++; continue; }
        if (line.includes('|') && /^\s*\|?\s*:?-{3,}/.test(lines[i + 1] ?? '')) {
            const cells = (value: string) => value.trim().replace(/^\||\|$/g, '').split('|').map((cell) => cell.trim());
            const headings = cells(line);
            const rows: string[][] = [];
            const key = i;
            i += 2;
            while (i < lines.length && lines[i].includes('|')) rows.push(cells(lines[i++]));
            blocks.push(<div className="d-table-wrap" key={key}><table><thead><tr>{headings.map((cell, index) => <th key={index}>{bold(cell)}</th>)}</tr></thead>
                <tbody>{rows.map((row, index) => <tr key={index}>{row.map((cell, column) => <td key={column}>{bold(cell)}</td>)}</tr>)}</tbody></table></div>);
        } else if (/^\s*(?:[-*]|\d+[.)])\s+/.test(line)) {
            const ordered = /^\s*\d+[.)]\s+/.test(line);
            const pattern = ordered ? /^\s*\d+[.)]\s+/ : /^\s*[-*]\s+/;
            const items: ReactNode[] = [];
            const key = i;
            while (i < lines.length && pattern.test(lines[i])) {
                items.push(<li key={i}>{bold(lines[i].replace(pattern, ''))}</li>);
                i++;
            }
            blocks.push(ordered ? <ol key={key}>{items}</ol> : <ul key={key}>{items}</ul>);
        } else {
            blocks.push(<p key={i}>{bold(line)}</p>);
            i++;
        }
    }
    return <div className="d-answer-text">{blocks}</div>;
}

function Summary({ value }: { value: ChatSummary }) {
    const tr = useText();
    const colors = ['#2e5fd0', '#14877f', '#d58a0c'];
    const max = Math.max(...value.categories.map((row) => row.amount), 1);
    return <>
        <div className="d-spending-total bank-between">
            <span><small>{tr("Tổng chi tiêu")}</small><strong className="bank-mono">{money(value.total)}</strong></span>
            {value.changePercent != null && <span className={`bank-badge d-change ${value.changePercent > 0 ? 'd-change-up' : 'bank-badge--ok'}`}>
                {value.changePercent > 0 && <BankIcon name="dUpTrend" />}
                {value.changePercent > 0 ? '+' : ''}{Math.round(value.changePercent)}{tr("% so với kỳ trước")}</span>}
        </div>
        <div className="d-summary-categories">
            <strong>Top {value.categories.length}{tr(" danh mục")}</strong>
            {value.categories.map((row, i) => <div className="d-category-line" key={row.name}>
                <span><i style={{ background: colors[i % colors.length] }} />{tr(row.name)}</span>
                <span className="d-meter"><i style={{ width: `${row.amount / max * 100}%`, background: colors[i % colors.length] }} /></span>
                <span className="bank-mono">{money(row.amount)}</span><span>{Math.round(row.percent)}%</span>
            </div>)}
        </div>
        {value.tip && <p className="d-summary-tip"><BankIcon name="dIdea" />{tr(value.tip)}</p>}
    </>;
}

function AssistantMessage({ message, pending, mini }: { message: ChatMessage; pending: boolean; mini: boolean }) {
    const tr = useText();
    const { phase, rate } = useChat();
    const [feedbackBusy, setFeedbackBusy] = useState(false);
    const [feedbackError, setFeedbackError] = useState('');
    async function vote(value: ChatRating) {
        setFeedbackError('');
        setFeedbackBusy(true);
        try { await rate(message.id, message.feedback === value ? null : value); }
        catch (e) { setFeedbackError((e as Error).message); }
        finally { setFeedbackBusy(false); }
    }
    const sources = message.sources ?? [];
    return <div className="d-assistant-row">
        <IconBubble name={mini ? 'dMiniHeader' : 'dAvatar'} size={32} tone="teal" />
        <article className={`d-answer${pending && !message.content ? ' d-answer-pending' : ''}`}>
            {pending && !message.content ? <div className="d-pending" role="status"><span className="d-dots"><i /><i /><i /></span>{tr(phase)}</div> : <>
                <AnswerText text={message.content} />
                {message.summary && (mini
                    ? <p className="d-mini-total">{tr("Tổng chi tiêu ")}{tr(message.summary.label)}: <strong>{money(message.summary.total)}</strong>.</p>
                    : <Summary value={message.summary} />)}
                {pending && <small className="bank-muted" role="status">{tr(phase)}</small>}
                {(sources.length > 0 || (!mini && !pending)) && <footer className="d-answer-footer">
                    {sources.length > 0 && <span className="d-citations"><BankIcon name={mini ? 'dMiniSource' : 'dSource'} />
                        <span>{tr("Nguồn: ")}{sources.map((source) => source.title + (source.label ? ` (${source.label})` : '')).join(' · ')}</span>
                    </span>}
                    {!mini && !pending && <span className="d-feedback">
                        <button type="button" className="bank-button" aria-label={tr("Thích câu trả lời")} aria-pressed={message.feedback === 'up'} disabled={feedbackBusy} onClick={() => void vote('up')}><BankIcon name="dLike" /></button>
                        <button type="button" className="bank-button" aria-label={tr("Không thích câu trả lời")} aria-pressed={message.feedback === 'down'} disabled={feedbackBusy} onClick={() => void vote('down')}><BankIcon name="dDislike" /></button>
                    </span>}
                </footer>}
                {feedbackError && <p className="bank-error" role="alert">{tr(feedbackError)}</p>}
            </>}
        </article>
    </div>;
}

export function ChatMessages({ mini = false }: { mini?: boolean }) {
    const tr = useText();
    const { user } = useAccount();
    const name = accountDisplayIdentity(user).name || 'Minh Anh';
    const { thread, loading, sending, error, failed, retry, phase, draft, select } = useChat();
    const feed = useRef<HTMLDivElement>(null);
    const messages = thread?.messages ?? [];
    const busy = loading || sending;
    const hasMessages = messages.length > 0;

    useEffect(() => {
        const element = feed.current;
        if (element) element.scrollTop = element.scrollHeight;
    }, [thread, phase, mini]);

    return <div ref={feed} className="d-feed">
        {loading && <p className="bank-muted d-message-width" role="status">{tr("Đang tải hội thoại…")}</p>}
        {!hasMessages && !busy && !error && <div className="d-welcome">
            <IconBubble name={mini ? 'dMiniHeader' : 'dWelcome'} size={mini ? 36 : 64} tone="teal" />
            <h1>{mini ? tr("Bạn cần hỗ trợ gì?") : tr('Chào {0}, hôm nay bạn cần hỗ trợ gì?', 'Hi {0}, how can I help you today?', user?.role === 'admin' ? tr(name) : name)}</h1>
            <p>{tr("Mình có thể phân tích chi tiêu, gợi ý tiết kiệm, tư vấn trả nợ và giải thích các khái niệm tài chính.")}</p>
        </div>}
        {hasMessages && <div className="d-message-width d-message-list" role="log" aria-live={sending ? 'off' : 'polite'} aria-label={tr("Tin nhắn")}>
            {messages.map((message, index) => {
                const pending = sending && index === messages.length - 1;
                if (message.role === 'user') return <div key={message.id} className="d-user-message">{message.content}</div>;
                if (!message.content && !pending) return null;
                return <AssistantMessage key={message.id} message={message} pending={pending} mini={mini} />;
            })}
        </div>}
        {sending && !hasMessages && <p className="bank-muted d-message-width" role="status">{tr(phase)}</p>}
        {error && <div className="d-message-width d-error" role="alert"><span>{tr(error)}</span>
            {failed && <button className="bank-button" disabled={sending} onClick={() => void retry()}>{tr("Gửi lại")}</button>}
            {!failed && thread?.id && <button className="bank-button" onClick={() => void select(thread.id)}>{tr("Tải lại")}</button>}
        </div>}
        {mini && !sending && !draft && <ChatPrompts mini />}
    </div>;
}

export function ChatPrompts({ mini = false }: { mini?: boolean }) {
    const tr = useText();
    const { setDraft, sending } = useChat();
    const prompts = mini ? quickPrompts.slice(0, 2) : quickPrompts;
    return <div className="d-prompts" aria-label={tr("Gợi ý nhanh")}>
        {prompts.map((prompt, i) => <button type="button" key={prompt.label} onClick={() => setDraft(tr(prompt.text))} disabled={sending}>
            {!mini && <BankIcon name={prompt.icon} />}{mini && i === 0 ? tr("Phân tích chi tiết") : tr(prompt.label)}
        </button>)}
    </div>;
}

export function ChatComposer({ mini = false }: { mini?: boolean }) {
    const tr = useText();
    const { draft, setDraft, send, sending, loading, thread, inputMode } = useChat();
    const [voiceBusy, setVoiceBusy] = useState(false);
    function submit(event: FormEvent) { event.preventDefault(); if (!voiceBusy) void send(); }
    return <div className="d-composer">
        <div className="d-message-width">
            {!mini && !sending && <div className={thread?.messages.length ? undefined : 'd-quick-empty'}><ChatPrompts /></div>}
            <form onSubmit={submit} className="d-input">
                <textarea rows={1} aria-label={tr("Nhập câu hỏi")} value={draft} maxLength={2000} disabled={sending || loading}
                    readOnly={voiceBusy} onChange={(event) => setDraft(event.target.value, event.target.value ? inputMode : 'text')}
                    onKeyDown={(event) => {
                        if (event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing) {
                            event.preventDefault();
                            if (!voiceBusy) void send();
                        }
                    }}
                    placeholder={sending ? tr("Chờ trợ lý trả lời xong để gửi tiếp…") : mini ? tr("Nhập câu hỏi…") : tr("Hỏi về chi tiêu, khoản nợ hoặc kiến thức tài chính…")} />
                {!mini && <ChatVoiceButton disabled={sending || loading} onBusyChange={setVoiceBusy} />}
                <button type="submit" className="d-send" disabled={sending || loading || voiceBusy || !draft.trim()} aria-label={tr("Gửi câu hỏi")}>
                    <BankIcon name={mini ? 'dMiniSend' : 'dSend'} />
                </button>
            </form>
            <p className="d-disclaimer">{tr(hint)}</p>
        </div>
    </div>;
}

export function FloatingChat() {
    const tr = useText();
    const { mini, setMini } = useChat();
    const trigger = useRef<HTMLButtonElement>(null);
    const close = useRef<HTMLButtonElement>(null);
    useEffect(() => {
        if (mini) close.current?.focus({ preventScroll: true });
    }, [mini]);
    function dismiss() {
        setMini(false);
        window.requestAnimationFrame(() => trigger.current?.focus({ preventScroll: true }));
    }
    if (!mini) return <button type="button" ref={trigger} className="bank-chat d-launch" aria-label={tr("Mở trợ lý AI")} onClick={() => setMini(true)}><BankIcon name="chat" /></button>;
    return <section className="d-mini" aria-label={tr("Chat nổi Trợ lý Finwise")} onKeyDown={(event) => {
        if (event.key === 'Escape') { event.stopPropagation(); dismiss(); }
    }}>
        <header className="d-mini-head">
            <IconBubble name="dMiniHeader" size={32} tone="white" />
            <div><strong>{tr("Trợ lý Finwise")}</strong><small>{tr("Đang trực tuyến")}</small></div>
            <Link className="bank-icon-button" to="/chat" aria-label={tr("Mở rộng chat")} onClick={() => setMini(false)}><BankIcon name="dExpand" /></Link>
            <button type="button" ref={close} className="bank-icon-button" aria-label={tr("Đóng chat nổi")} onClick={dismiss}><BankIcon name="dClose" /></button>
        </header>
        <ChatMessages mini />
        <ChatComposer mini />
    </section>;
}
