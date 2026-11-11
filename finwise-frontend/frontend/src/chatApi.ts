import { apiDelete, apiGet, apiPatch, apiPost, apiStream } from './api';
import type { ChatEvent, ChatGroup, ChatInput, ChatLaunch, ChatRating, ChatThread } from './chatTypes';

async function chatData<T>(response: Promise<{ status: number; body: { data?: T; error?: { message?: string } } }>, status = 200) {
    const result = await response;
    if (result.status !== status || !result.body?.data) throw new Error(result.body?.error?.message || 'Trợ lý đang bận, vui lòng thử lại.');
    return result.body.data;
}
const path = (id: string) => `/chat/conversations/${encodeURIComponent(id)}`;

export async function listChats(query: string, page = 1) {
    const params = new URLSearchParams({ page: String(page) });
    if (query.trim()) params.set('q', query.trim());
    const result = await apiGet(`/chat/conversations?${params}`);
    if (result.status !== 200) throw new Error(result.body?.error?.message || 'Không tải được lịch sử.');
    return { groups: result.body.data as ChatGroup[], pages: Number(result.body.meta?.totalPages) || 1 };
}

export const loadChat = (id: string) => chatData<ChatThread>(apiGet(path(id)));
export const createChat = (launch?: ChatLaunch) =>
    chatData<ChatThread>(apiPost('/chat/conversations', { context: launch?.context ?? { type: 'none' }, initialMessage: null }), 201);
export const renameChat = (id: string, title: string) => chatData(apiPatch(path(id), { title }));
export async function removeChat(id: string) {
    const response = await apiDelete(path(id));
    if (response.status !== 204) throw new Error(response.body?.error?.message || 'Không xóa được hội thoại.');
}
export const rateChat = (id: string, rating: ChatRating) =>
    chatData(apiPost(`/chat/messages/${encodeURIComponent(id)}/feedback`, { rating, comment: null }));

export async function transcribeChat(blob: Blob, signal: AbortSignal) {
    const form = new FormData();
    const extension = blob.type.includes('ogg') ? 'ogg' : 'webm';
    form.append('audio', blob, `recording.${extension}`);
    form.append('language', document.documentElement.lang === 'en' ? 'en' : 'vi');
    return chatData<{ text: string }>(apiPost('/chat/voice/transcribe', form, signal));
}

export async function streamChat(id: string, input: ChatInput, onEvent: (event: ChatEvent) => void, signal: AbortSignal) {
    const response = await apiStream(`${path(id)}/messages`, input, signal);
    if (!response.body) throw new Error('Không đọc được câu trả lời.');
    const reader = response.body.getReader();
    const decoder = new TextDecoder();
    let buffer = '';
    let eventName = '';
    let lines: string[] = [];
    let complete = false;

    function consume(line: string) {
        if (line === '') {
            if (lines.length && eventName) {
                const event = { type: eventName, data: JSON.parse(lines.join('\n')) } as ChatEvent;
                if (event.type === 'error') throw new Error(event.data.message || 'Trợ lý đang bận, hãy thử lại.');
                if (event.type === 'message.completed') complete = true;
                onEvent(event);
            }
            eventName = '';
            lines = [];
            return;
        }
        const index = line.indexOf(':');
        const field = index < 0 ? line : line.slice(0, index);
        const value = index < 0 ? '' : line.slice(index + 1).replace(/^ /, '');
        if (field === 'event') eventName = value;
        if (field === 'data') lines.push(value);
    }

    try {
        while (!complete) {
            const { value, done } = await reader.read();
            buffer += decoder.decode(value, { stream: !done });
            let match = /[\r\n]/.exec(buffer);
            while (match) {
                const offset = match.index;
                if (!done && buffer[offset] === '\r' && offset === buffer.length - 1) break;
                consume(buffer.slice(0, offset));
                buffer = buffer.slice(offset + (buffer.slice(offset, offset + 2) === '\r\n' ? 2 : 1));
                match = /[\r\n]/.exec(buffer);
            }
            if (done) break;
        }
        if (!complete) throw new Error('Câu trả lời bị gián đoạn. Bạn có thể gửi lại.');
    } finally {
        void reader.cancel().catch(() => {});
        reader.releaseLock();
    }
}
