import { mockBankGet, mockBankProfile } from './bankMock';
import type { ChatContext, ChatEvent, ChatGroup, ChatInput, ChatMessage, ChatRating, ChatThread } from './chatTypes';
import type { Entry, Spending } from './sectionC';

type Stored = ChatThread & { createdAt: string; requests: Record<string, [string, string]> };
const seedSummary = {
    label: 'tháng 11', total: 8_500_000, changePercent: 15,
    categories: [
        { name: 'Ăn uống', amount: 3_200_000, percent: 38 },
        { name: 'Di chuyển', amount: 1_800_000, percent: 21 },
        { name: 'Mua sắm', amount: 1_500_000, percent: 18 },
    ],
    tip: 'Chi tiêu ăn uống tăng đáng kể. Bạn có thể tiết kiệm khoảng 800.000 đ mỗi tháng nếu ăn tại nhà 3 ngày mỗi tuần.',
};
const spendingSources = [
    { id: 'demo-transactions', type: 'data' as const, title: 'Giao dịch từ 3 tài khoản đã kết nối' },
    { id: 'demo-guide', type: 'rag' as const, title: 'Tài liệu “Quản lý tài chính cá nhân”' },
];
const getTime = (offset: number, hour: number, minute: number) => {
    const date = new Date();
    date.setDate(date.getDate() - offset);
    date.setHours(hour, minute, 0, 0);
    return date.toISOString();
};

function seed(): Stored[] {
    return [
        ['Phân tích chi tiêu tháng 11', 'Phân tích chi tiêu tháng 11 cho tôi', 0, 9, 12],
        ['Tư vấn tiết kiệm hàng tháng', 'Tôi có thể tiết kiệm như thế nào?', 1, 20, 41],
        ['Chiến lược trả nợ laptop', 'Làm sao để theo dõi khoản trả góp laptop?', 3, 10, 0],
        ['Lãi kép là gì?', 'Lãi kép là gì?', 5, 10, 0],
    ].map(([title, question, days, hour, minute], i) => {
        const createdAt = getTime(Number(days), Number(hour), Number(minute));
        return { id: `demo-chat-${i}`, title: String(title), createdAt, lastMessageAt: createdAt, requests: {}, messages: [
            { id: `demo-user-${i}`, role: 'user', content: String(question), createdAt },
            { id: `demo-assistant-${i}`, role: 'assistant', createdAt, content: [
                'Dựa trên giao dịch tháng 11 của bạn:',
                'Hãy bắt đầu bằng việc rà soát những khoản chi lặp lại và đặt mục tiêu tiết kiệm theo tháng.',
                'Ghi lại ngày đến hạn, số tiền phải trả và lãi suất của từng khoản để ưu tiên thanh toán.',
                '**Lãi kép** là phần lãi được cộng vào vốn để tiếp tục sinh lãi trong kỳ sau.',
            ][i], ...(i === 0 ? { summary: seedSummary, sources: spendingSources } : { sources: [spendingSources[1]] }) },
        ] };
    });
}

const cache = new Map<string, Stored[]>();
function chatState() {
    const profile = mockBankProfile();
    const key = `finwise.chat.v1${profile}`;
    let threads = cache.get(key);
    if (!threads) {
        try { threads = JSON.parse(localStorage.getItem(key) ?? 'null') ?? undefined; } catch { /* Dùng dữ liệu trong bộ nhớ. */ }
        threads ??= profile ? [] : seed();
        cache.set(key, threads);
    }
    const items = threads;
    return { items, save: () => {
        try { localStorage.setItem(key, JSON.stringify(items)); } catch { /* Dùng dữ liệu trong bộ nhớ. */ }
    } };
}

const ok = (data: unknown, status = 200, meta?: unknown) => ({ status, body: { data, meta } });
const fail = (status: number, message: string) => ({ status, body: { error: { message } } });
function groupDate(value: string) {
    const day = new Date(value);
    const today = new Date();
    today.setHours(0, 0, 0, 0);
    day.setHours(0, 0, 0, 0);
    const difference = Math.round((today.getTime() - day.getTime()) / 86_400_000);
    return difference <= 0 ? 'today' : difference === 1 ? 'yesterday' : difference <= 7 ? 'last7days' : 'older';
}

export function mockChatRequest(path: string, method: string, payload?: unknown) {
    const url = new URL(path, 'https://finwise.mock');
    if (!url.pathname.startsWith('/chat/')) return;
    const { items, save } = chatState();
    const parts = url.pathname.split('/').map(decodeURIComponent);
    if (url.pathname === '/chat/voice/transcribe') return fail(503, 'Chuyển giọng nói thành văn bản cần kết nối backend.');
    if (parts[2] === 'messages' && parts[4] === 'feedback' && method === 'POST') {
        const message = items.flatMap((thread) => thread.messages).find((message) => message.id === parts[3] && message.role === 'assistant');
        if (!message) return fail(404, 'Không tìm thấy câu trả lời.');
        message.feedback = (payload as { rating: ChatRating }).rating;
        save();
        return ok({ messageId: message.id, rating: message.feedback });
    }
    if (parts[2] !== 'conversations') return;
    if (!parts[3] && method === 'GET') {
        const query = (url.searchParams.get('q') ?? '').toLocaleLowerCase('vi');
        const page = Math.max(1, Number(url.searchParams.get('page')) || 1);
        const pageSize = 30;
        const matches = items.filter((thread) => [thread.title, ...thread.messages.map((message) => message.content)].join(' ').toLocaleLowerCase('vi').includes(query))
            .sort((a, b) => (b.lastMessageAt ?? b.createdAt).localeCompare(a.lastMessageAt ?? a.createdAt));
        const pageItems = matches.slice((page - 1) * pageSize, page * pageSize);
        const groups: ChatGroup[] = [
            ['today', 'Hôm nay'], ['yesterday', 'Hôm qua'], ['last7days', '7 ngày trước'], ['older', 'Cũ hơn'],
        ].map(([group, label]) => ({ group, label, items: pageItems.filter((thread) => groupDate(thread.lastMessageAt ?? thread.createdAt) === group)
            .map(({ id, title, lastMessageAt, messages }) => ({ id, title, lastMessageAt, messageCount: messages.length })) }));
        return ok(groups, 200, { page, total: matches.length, totalPages: Math.ceil(matches.length / pageSize) });
    }
    if (!parts[3] && method === 'POST') {
        const thread: Stored = {
            id: crypto.randomUUID(), title: 'Cuộc trò chuyện mới', context: (payload as { context?: ChatContext })?.context,
            createdAt: new Date().toISOString(), messages: [], requests: {},
        };
        items.push(thread);
        save();
        return ok(thread, 201);
    }
    const thread = items.find((item) => item.id === parts[3]);
    if (!thread) return fail(404, 'Không tìm thấy hội thoại.');
    if (method === 'GET') return ok(thread);
    if (method === 'PATCH') {
        const title = (payload as { title: string }).title.trim();
        if (!title || title.length > 120) return fail(422, 'Tiêu đề phải dài từ 1 đến 120 ký tự.');
        thread.title = title;
        save();
        return ok({ id: thread.id, title });
    }
    if (method === 'DELETE') {
        items.splice(items.indexOf(thread), 1);
        save();
        return { status: 204, body: null };
    }
}

function reply(input: ChatInput, thread: Stored): Pick<ChatMessage, 'content' | 'summary' | 'sources'> {
    const context = thread.context;
    const english = document.documentElement.lang === 'en';
    const text = (vi: string, en: string) => english ? en : vi;
    if (context?.type === 'transaction') {
        const result = mockBankGet(`/transactions/${encodeURIComponent(context.transactionId)}`);
        const entry = (result?.body as { data?: Entry } | undefined)?.data;
        if (!entry) return { content: text('Mình chưa tìm thấy giao dịch này trong dữ liệu hiện có.', 'I could not find this transaction in the available data.') };
        const amount = Math.abs(entry.amount).toLocaleString('vi-VN');
        return { content: text(`Giao dịch **${entry.merchantName}** ngày ${entry.date} có giá trị **${amount} đ**. Danh mục hiện tại: ${entry.category?.name ?? 'Chưa phân loại'}.`,
            `The **${entry.merchantName}** transaction on ${entry.date} was **${amount} VND**. Current category: ${entry.category?.name ?? 'Uncategorized'}.`),
            sources: [{ id: entry.id, type: 'data', title: text('Chi tiết giao dịch', 'Transaction details'), label: entry.accountLabel }] };
    }
    if (/lãi kép|kiến thức|compound interest|financial concepts|50\/30\/20/i.test(input.content)) return {
        content: text('**Lãi kép** là phần lãi được cộng vào vốn để tiếp tục sinh lãi ở kỳ sau.\n\n- Vốn gốc là số tiền ban đầu.\n- Phần lãi đã tích lũy cũng tham gia tính lãi kỳ tiếp theo.',
            '**Compound interest** adds earned interest to your principal. The next period’s interest is calculated on both the original principal and the accumulated interest.'),
        sources: [spendingSources[1]],
    };
    if (context?.type === 'debt_strategy') return {
        content: text('**Snowball** dồn tiền trả thêm vào khoản có dư nợ nhỏ nhất để tất toán một khoản sớm. **Avalanche** ưu tiên khoản có lãi suất cao nhất để giảm tiền lãi.\n\nVới cả hai cách, hãy duy trì mức trả định kỳ cho các khoản còn lại. Màn Chiến lược trả nợ cho phép so sánh tổng lãi và thời gian dự kiến từ số tiền trả thêm bạn đã nhập.',
            '**Snowball** applies extra payments to the smallest balance. **Avalanche** prioritizes the highest interest rate. Continue making regular payments on the other debts and compare the estimates in Repayment Strategies.'),
    };
    if (/trả nợ|khoản nợ|trả góp|debt|repayment/i.test(input.content)) return {
        content: text('Mình chưa có đủ số dư, lãi suất và kỳ hạn để xếp thứ tự trả nợ cụ thể.\n\n- Liệt kê từng khoản nợ và ngày đến hạn.\n- So sánh lãi suất và khoản thanh toán tối thiểu.\n- Kiểm tra phí trả trước hạn trước khi tăng số tiền thanh toán.',
            'I need balances, rates and terms to suggest a repayment order.\n\n- List each debt and due date.\n- Compare rates and minimum payments.\n- Check any early repayment fees before increasing payments.'),
        sources: [spendingSources[1]],
    };
    if (context?.type === 'spending' || /chi tiêu|tiết kiệm|tháng này|ăn uống|chi bao nhiêu|spend|expenses|savings|this month|food/i.test(input.content)) {
        const result = mockBankGet('/analytics/spending?period=month');
        const data = (result?.body as { data?: Spending } | undefined)?.data;
        if (!data?.byCategory.length) return { content: text('Mình chưa có dữ liệu chi tiêu trong kỳ này. Bạn có thể kết nối ngân hàng để Finwise đồng bộ giao dịch.',
            'No spending data is available for this period. Connect a bank so Finwise can sync your transactions.') };
        const top = [...data.byCategory].sort((a, b) => b.amount - a.amount).slice(0, 3);
        const sources = [{ id: 'demo-spending', type: 'data' as const, title: text('Giao dịch chi tiêu trong kỳ', 'Expenses for this period'), label: data.period.label }];
        if (/ăn uống|food/i.test(input.content)) {
            const food = data.byCategory.find((item) => item.category.id === 'cat_food');
            return { content: food ? text(`Trong kỳ này, bạn đã chi **${food.amount.toLocaleString('vi-VN')} đ** cho ăn uống, chiếm khoảng ${Math.round(food.percent)}% tổng chi.`,
                `You spent **${food.amount.toLocaleString('vi-VN')} VND** on food this period, about ${Math.round(food.percent)}% of total spending.`)
                : text('Mình chưa tìm thấy giao dịch nào thuộc danh mục ăn uống trong kỳ này.', 'No food transactions were found for this period.'), sources };
        }
        return { content: text('Dựa trên giao dịch trong kỳ của bạn:', 'Based on your transactions for this period:'), sources,
            summary: { label: `${text('tháng', 'month')} ${Number(data.period.from.slice(5, 7))}`, total: data.total, changePercent: data.changePercent,
                categories: top.map(({ category, amount, percent }) => ({ name: category.name, amount, percent })),
                tip: text('Hãy rà soát các khoản trong danh mục chi nhiều nhất để tìm khoản có thể điều chỉnh.',
                    'Review the highest spending categories for expenses you can adjust.') } };
    }
    return { content: text('Mình có thể giúp bạn xem lại **chi tiêu**, **tiết kiệm**, **khoản nợ** hoặc giải thích khái niệm tài chính. Bạn muốn bắt đầu với nội dung nào?',
        'I can review **spending**, **savings** and **debts** or explain financial concepts. What would you like to start with?') };
}

export function mockChatStream(path: string, input: ChatInput, signal: AbortSignal) {
    const id = decodeURIComponent(path.split('/')[3]);
    const { items, save } = chatState();
    const selected = items.find((item) => item.id === id);
    if (!selected) throw new Error('Không tìm thấy hội thoại.');
    const thread = selected;
    if (!input.content.trim() || input.content.length > 2000) throw new Error('Câu hỏi phải dài từ 1 đến 2.000 ký tự.');
    const recorded = thread.requests[input.clientMessageId];
    const userId = recorded?.[0] ?? crypto.randomUUID();
    const answer = thread.messages.find((message) => message.id === recorded?.[1]) ?? {
        ...reply(input, thread), id: crypto.randomUUID(), role: 'assistant' as const, createdAt: new Date().toISOString(), feedback: null,
    };
    const chunks = answer.content.match(/.{1,28}(?:\s|$)|.{1,28}/gs) ?? [];
    const encoder = new TextEncoder();
    const events: ChatEvent[] = [
        { type: 'message.created', data: { userMessageId: userId, assistantMessageId: answer.id } },
        { type: 'status', data: { phase: 'retrieving' } },
        { type: 'status', data: { phase: 'generating' } },
        ...chunks.map((delta): ChatEvent => ({ type: 'token', data: { delta } })),
        { type: 'sources', data: { sources: answer.sources ?? [] } },
        { type: 'message.completed', data: { message: answer, conversationTitle: thread.messages.length ? thread.title : input.content.slice(0, 58) } },
    ];
    let timer: number;
    let cleanup = () => {};
    return new Response(new ReadableStream<Uint8Array>({
        start(controller) {
            const abort = () => { cleanup(); controller.error(new DOMException('Aborted', 'AbortError')); };
            cleanup = () => { window.clearTimeout(timer); signal.removeEventListener('abort', abort); };
            if (signal.aborted) { abort(); return; }
            signal.addEventListener('abort', abort, { once: true });
            let i = 0;
            function emit() {
                const event = events[i++];
                if (event.type === 'message.completed' && !recorded) {
                    thread.messages.push({ id: userId, role: 'user', content: input.content, inputMode: input.inputMode, createdAt: answer.createdAt }, answer);
                    thread.lastMessageAt = answer.createdAt;
                    thread.title = event.data.conversationTitle;
                    thread.requests[input.clientMessageId] = [userId, answer.id];
                    save();
                }
                controller.enqueue(encoder.encode(`event: ${event.type}\ndata: ${JSON.stringify(event.data)}\n\n`));
                if (i === events.length) { cleanup(); controller.close(); }
                else timer = window.setTimeout(emit, i === 2 ? 1050 : 80);
            }
            emit();
        },
        cancel() { cleanup(); },
    }), { headers: { 'Content-Type': 'text/event-stream' } });
}
