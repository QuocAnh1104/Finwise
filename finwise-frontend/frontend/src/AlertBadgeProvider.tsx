import { useCallback, useEffect, useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { apiGet } from './api';
import { AlertBadgeContext } from './alertBadge';

export function AlertBadgeProvider({ children }: { children: ReactNode }) {
    const [count, setCount] = useState(0);
    const revision = useRef(0);
    const refresh = useCallback(() => {
        const current = ++revision.current;
        void apiGet('/notifications/unread-count').then(({ status, body }) => {
            const unread = body?.data?.unreadCount;
            if (revision.current === current && status === 200 && Number.isSafeInteger(unread) && unread >= 0) setCount(unread);
        }).catch(() => { /* Giữ số đã tải thành công gần nhất. */ });
    }, []);
    const update = useCallback((unread: number) => {
        if (Number.isSafeInteger(unread) && unread >= 0) setCount(unread);
        refresh();
    }, [refresh]);

    useEffect(() => {
        const visibleRefresh = () => { if (document.visibilityState === 'visible') refresh(); };
        const invalidate = () => { revision.current++; };
        visibleRefresh();
        const timer = window.setInterval(visibleRefresh, 60_000);
        document.addEventListener('visibilitychange', visibleRefresh);
        return () => {
            invalidate();
            window.clearInterval(timer);
            document.removeEventListener('visibilitychange', visibleRefresh);
        };
    }, [refresh]);

    return <AlertBadgeContext.Provider value={{ count, update, refresh }}>{children}</AlertBadgeContext.Provider>;
}
