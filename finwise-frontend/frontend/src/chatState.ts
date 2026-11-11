import { createContext, useContext } from 'react';
import type { ChatGroup, ChatInput, ChatLaunch, ChatRating, ChatThread } from './chatTypes';

export type ChatState = {
    thread: ChatThread | null;
    draft: string;
    inputMode: ChatInput['inputMode'];
    phase: string;
    error: string;
    failed: boolean;
    loading: boolean;
    sending: boolean;
    revision: number;
    mini: boolean;
    setMini: (open: boolean) => void;
    setDraft: (value: string, inputMode?: ChatInput['inputMode']) => void;
    start: (launch?: ChatLaunch) => void;
    select: (id: string) => Promise<void>;
    send: () => Promise<void>;
    retry: () => Promise<void>;
    rate: (id: string, value: ChatRating) => Promise<void>;
    rename: (id: string, title: string) => Promise<void>;
    remove: (id: string) => Promise<void>;
};
export type ChatHistoryData = { groups: ChatGroup[]; pages: number };

export const ChatStateContext = createContext<ChatState | null>(null);
export function useChat() {
    const context = useContext(ChatStateContext);
    if (!context) throw new Error('ChatProvider is required.');
    return context;
}
