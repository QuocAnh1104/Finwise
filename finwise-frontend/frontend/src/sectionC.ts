import { useEffect, useState } from 'react';
import { apiGet } from './api';

export type Category = { id: string; name: string };
export type Entry = {
    id: string;
    accountId: string;
    accountLabel: string;
    merchantName: string;
    description?: string;
    amount: number;
    date: string;
    datetime?: string;
    externalId?: string;
    note?: string | null;
    status: 'posted' | 'pending';
    category: Category | null;
    needsReview?: boolean;
};
export type EntryGroup = { date: string; dayTotal: number; items: Entry[] };
export type CategorySummary = { category: Category; amount: number; percent: number; transactionCount: number };
export type Recurring = {
    id: string; merchantName: string; category: Category; frequency: string;
    averageAmount: number; lastDate: string; nextExpectedDate: string; autoDetected: boolean;
};
export type Period = { type: string; from: string; to: string; label: string };
export type Trend = { label: string; from: string; amount: number; bySource?: { source: string; amount: number }[] };
export type Spending = {
    period: Period; total: number; previousTotal: number; changePercent: number | null; trend: Trend[];
    byCategory: (CategorySummary & { previousAmount: number; changePercent: number | null })[];
};
export type Income = {
    period: Period; total: number; trend: Trend[];
    bySource: { source: string; amount: number; percent: number }[];
};
export type Cashflow = { period: Period; months: { month: string; income: number; expense: number; net: number }[]; totalNet: number };

export const categoryColors = ['#2e5fd0', '#14877f', '#d58a0c', '#db6a4b', '#7e8f3a'];

export function isoDay(date: Date) {
    return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;
}

export function dateWindow(period: string, now = new Date()) {
    const year = now.getFullYear();
    const month = now.getMonth();
    const start = new Date(year, month, 1);
    let end = new Date(year, month + 1, 0);
    if (period === 'week') {
        start.setDate(now.getDate() - (now.getDay() + 6) % 7);
        end = new Date(start);
        end.setDate(start.getDate() + 6);
    } else if (period === 'quarter') {
        start.setMonth(month - month % 3);
        end = new Date(year, start.getMonth() + 3, 0);
    } else if (period === 'year') {
        start.setMonth(0);
        end = new Date(year, 11, 31);
    }
    return { from: isoDay(start), to: isoDay(end) };
}

export function useSectionData<T>(path: string | null, revision = 0, load = apiGet, keepPrevious = false) {
    const [result, setResult] = useState<{ path: string; revision: number; data?: T; error?: string; code?: string }>();
    useEffect(() => {
        if (!path) return;
        let active = true;
        const timeout = window.setTimeout(() => {
            load(path).then(({ status, body }) => {
                if (!active) return;
                if (status === 200 && body?.data != null) setResult({ path, revision, data: body });
                else setResult({ path, revision, error: body?.error?.message || 'Không tải được dữ liệu.', code: body?.error?.code });
            }).catch((error: Error) => {
                if (active) setResult({ path, revision, error: error.message || 'Không kết nối được máy chủ.' });
            });
        }, path.includes('q=') ? 220 : 0);
        return () => { active = false; window.clearTimeout(timeout); };
    }, [path, revision, load]);
    return result?.path === path && (result.revision === revision || keepPrevious) ? result : undefined;
}

export function downloadFile(blob: Blob, fileName: string) {
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = fileName;
    link.click();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export function entryIcon(entry: Pick<Entry, 'merchantName' | 'category'>) {
    if (/spotify/i.test(entry.merchantName)) return 'cMusic';
    if (/netflix/i.test(entry.merchantName)) return 'cRepeat';
    if (/coffee/i.test(entry.merchantName)) return 'coffee';
    if (/laptop/i.test(entry.merchantName)) return 'debtNav';
    const icons: Record<string, string> = { cat_food: 'food', cat_move: 'ride', cat_shop: 'shopping', cat_home: 'home', cat_income: 'income', cat_ent: 'cMusic' };
    return icons[entry.category?.id ?? ''] ?? 'cOther';
}
