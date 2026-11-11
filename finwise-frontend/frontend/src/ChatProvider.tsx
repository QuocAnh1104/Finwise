import { useEffect, useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { createChat, loadChat, rateChat, removeChat, renameChat, streamChat } from './chatApi';
import { ChatStateContext } from './chatState';
import type { ChatInput, ChatLaunch, ChatMessage, ChatRating, ChatThread } from './chatTypes';

export function ChatProvider({ children }: { children: ReactNode }) {
    const [thread, setThread] = useState<ChatThread | null>(null);
    const [draft, setText] = useState('');
    const [inputMode, setInputMode] = useState<ChatInput['inputMode']>('text');
    const [phase, setPhase] = useState('');
    const [error, setError] = useState('');
    const [failed, setFailed] = useState(false);
    const [loading, setLoading] = useState(false);
    const [sending, setSending] = useState(false);
    const [revision, setRevision] = useState(0);
    const [mini, setMini] = useState(false);
    const launch = useRef<ChatLaunch | undefined>(undefined);
    const lastInput = useRef<ChatInput | null>(null);
    const controller = useRef<AbortController | null>(null);
    const selection = useRef(0);
    const busy = useRef(false);

    useEffect(() => () => { controller.current?.abort(); selection.current++; }, []);
    function setDraft(value: string, mode: ChatInput['inputMode'] = 'text') {
        setText(value.slice(0, 2000));
        setInputMode(mode);
    }
    function start(context?: ChatLaunch) {
        if (busy.current) return;
        selection.current++;
        launch.current = context;
        lastInput.current = null;
        setLoading(false);
        setThread(null);
        setError('');
        setFailed(false);
        setPhase('');
        setDraft(context?.prompt ?? '');
    }
    async function select(id: string) {
        if (busy.current) return;
        const request = ++selection.current;
        setThread(null);
        setLoading(true);
        setError('');
        setFailed(false);
        setDraft('');
        launch.current = undefined;
        lastInput.current = null;
        try {
            const item = await loadChat(id);
            if (request === selection.current) setThread(item);
        } catch (e) {
            if (request === selection.current) setError((e as Error).message);
        } finally {
            if (request === selection.current) setLoading(false);
        }
    }
    async function submit(input: ChatInput, retrying = false) {
        if (busy.current || loading) return;
        busy.current = true;
        const abort = new AbortController();
        controller.current = abort;
        const deadline = AbortSignal.timeout(90_000);
        lastInput.current = input;
        setSending(true);
        setFailed(false);
        setError('');
        setDraft('');
        setPhase('Trợ lý đang phân tích dữ liệu của bạn…');

        const userKey = input.clientMessageId;
        let userId = userKey;
        let assistantId = `assistant-${userKey}`;
        const createdAt = new Date().toISOString();
        const user: ChatMessage = { id: userKey, role: 'user', content: input.content, inputMode: input.inputMode, createdAt };
        const pending: ChatMessage = { id: assistantId, role: 'assistant', content: '', createdAt };
        let current = thread;
        try {
            if (!current) {
                const created = await createChat(launch.current);
                if (abort.signal.aborted) return;
                current = { ...created, messages: created.messages ?? [] };
            }
            const messages = retrying ? current.messages.slice(0, -2) : current.messages;
            setThread({ ...current, messages: [...messages, user, pending] });
            setRevision((n) => n + 1);
            const id = current.id;
            const update = (transform: (messages: ChatMessage[]) => ChatMessage[], title?: string) =>
                setThread((value) => value?.id === id ? { ...value, title: title ?? value.title, messages: transform(value.messages) } : value);

            await streamChat(id, input, (event) => {
                if (event.type === 'message.created') {
                    const { userMessageId, assistantMessageId } = event.data;
                    const previousUserId = userId;
                    const previousAssistantId = assistantId;
                    userId = userMessageId;
                    assistantId = assistantMessageId;
                    update((items) => items.map((item) => item.id === previousUserId ? { ...item, id: userMessageId }
                        : item.id === previousAssistantId ? { ...item, id: assistantMessageId } : item));
                } else if (event.type === 'status') {
                    setPhase(event.data.phase === 'retrieving' ? 'Trợ lý đang phân tích dữ liệu của bạn…' : 'Trợ lý đang soạn câu trả lời…');
                } else if (event.type === 'token') {
                    const { delta } = event.data;
                    update((items) => items.map((item) => item.id === assistantId ? { ...item, content: item.content + delta } : item));
                } else if (event.type === 'sources') {
                    const { sources } = event.data;
                    update((items) => items.map((item) => item.id === assistantId ? { ...item, sources } : item));
                } else if (event.type === 'message.completed') {
                    const { message, conversationTitle } = event.data;
                    update((items) => items.map((item) => item.id === assistantId ? message : item), conversationTitle);
                    lastInput.current = null;
                    setRevision((n) => n + 1);
                }
            }, AbortSignal.any([abort.signal, deadline]));
        } catch (e) {
            if (!abort.signal.aborted) {
                setError(deadline.aborted ? 'Trợ lý phản hồi quá chậm. Bạn có thể gửi lại.' : (e as Error).message || 'Không gửi được câu hỏi.');
                setFailed(true);
                setDraft(input.content, input.inputMode);
            }
        } finally {
            busy.current = false;
            if (!abort.signal.aborted) { setSending(false); setPhase(''); }
        }
    }
    async function send() {
        if (!draft.trim()) return;
        const previous = lastInput.current;
        if (failed && previous?.content === draft.trim()) {
            await submit(previous, Boolean(thread));
            return;
        }
        // Khi chỉnh câu hỏi lỗi, thay cặp tin nhắn tạm bằng yêu cầu mới.
        await submit({ content: draft.trim(), inputMode, clientMessageId: crypto.randomUUID() }, failed && Boolean(thread));
    }
    async function retry() {
        if (lastInput.current) await submit(lastInput.current, Boolean(thread));
    }
    async function rate(id: string, value: ChatRating) {
        await rateChat(id, value);
        setThread((item) => item && ({ ...item, messages: item.messages.map((message) => message.id === id ? { ...message, feedback: value } : message) }));
    }
    async function rename(id: string, title: string) {
        await renameChat(id, title);
        setThread((item) => item?.id === id ? { ...item, title } : item);
        setRevision((n) => n + 1);
    }
    async function remove(id: string) {
        await removeChat(id);
        if (thread?.id === id) start();
        setRevision((n) => n + 1);
    }

    return <ChatStateContext.Provider value={{
        thread, draft, inputMode, phase, error, failed, loading, sending, revision, mini, setMini,
        setDraft, start, select, send, retry, rate, rename, remove,
    }}>{children}</ChatStateContext.Provider>;
}
