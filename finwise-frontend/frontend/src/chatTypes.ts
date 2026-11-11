export type ChatContext =
    | { type: 'transaction'; transactionId: string }
    | { type: 'spending'; month?: string }
    | { type: 'dashboard' | 'debt_strategy' | 'none' };

export type ChatLaunch = { prompt?: string; context?: ChatContext };
export type ChatRating = 'up' | 'down' | null;
export type ChatSource = { id: string; type: 'data' | 'rag'; title: string; label?: string; category?: string };
export type ChatSummary = {
    label: string; total: number; changePercent?: number | null;
    categories: { name: string; amount: number; percent: number }[];
    tip?: string;
};
export type ChatMessage = {
    id: string; role: 'user' | 'assistant'; content: string; inputMode?: 'text' | 'voice';
    createdAt: string; sources?: ChatSource[]; feedback?: ChatRating; summary?: ChatSummary;
};
export type ChatConversation = { id: string; title: string; lastMessageAt?: string; messageCount?: number };
export type ChatThread = ChatConversation & { messages: ChatMessage[]; context?: ChatContext; suggestions?: string[] };
export type ChatGroup = { group: string; label: string; items: ChatConversation[] };
export type ChatInput = { content: string; inputMode: 'text' | 'voice'; clientMessageId: string };
export type ChatEvent =
    | { type: 'message.created'; data: { userMessageId: string; assistantMessageId: string } }
    | { type: 'status'; data: { phase: string } }
    | { type: 'token'; data: { delta: string } }
    | { type: 'sources'; data: { sources: ChatSource[] } }
    | { type: 'message.completed'; data: { message: ChatMessage; conversationTitle: string } }
    | { type: 'error'; data: { message: string } };

export const quickPrompts = [
    { label: 'Phân tích chi tiêu', text: 'Phân tích chi tiêu tháng này cho tôi', icon: 'dSpending' },
    { label: 'Đề xuất tiết kiệm', text: 'Gợi ý cách tiết kiệm dựa trên chi tiêu của tôi', icon: 'dSaving' },
    { label: 'Chiến lược trả nợ', text: 'Đề xuất chiến lược trả nợ cho tôi', icon: 'dDebt' },
    { label: 'Hỏi kiến thức tài chính', text: 'Lãi kép là gì?', icon: 'dKnowledge' },
];
