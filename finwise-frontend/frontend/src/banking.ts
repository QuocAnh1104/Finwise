import { apiGet, apiPost } from './api';

export type BankAccount = {
    id: string;
    connectionId?: string;
    institutionName: string;
    name?: string;
    mask?: string | null;
    type?: string;
    subtype?: string | null;
    currentBalance: number | null;
    availableBalance?: number | null;
    sharePercent?: number;
    syncStatus: string;
    lastSyncedAt?: string | null;
};

export type BankConnection = {
    id: string;
    institutionName: string;
    status: string;
    syncStatus: string;
    lastSyncedAt: string | null;
    accountIds: string[];
};

export type AccountList = {
    accounts: BankAccount[];
    totalBalance: number;
    alerts: { connectionId: string; message: string; type: string }[];
};

export type Transaction = {
    id: string;
    merchantName: string;
    amount: number;
    date: string;
    status?: string;
    category?: { name: string } | null;
};

export const money = (amount: number | null | undefined) =>
    amount == null ? '—' : `${amount.toLocaleString('vi-VN')} đ`;

export const signedMoney = (amount: number) => `${amount > 0 ? '+' : ''}${money(amount)}`;

export const accountLabel = (account: BankAccount) =>
    [account.institutionName, account.mask && `****${account.mask}`].filter(Boolean).join(' ');

export function accountType(account: BankAccount) {
    if (account.subtype === 'checking') return 'Thanh toán';
    if (account.subtype === 'savings') return 'Tiết kiệm';
    if (account.type === 'credit') return 'Tín dụng';
    return account.name || 'Tài khoản ngân hàng';
}

export function dateLabel(date: string) {
    return date.split('-').reverse().join('/');
}

export function syncAge(iso: string, tr: (vi: string, en: string) => string = (vi) => vi) {
    const minutes = Math.max(0, Math.floor((Date.now() - Date.parse(iso)) / 60000));
    if (minutes < 1) return tr('vừa xong', 'just now');
    if (minutes < 60) return tr(`${minutes} phút trước`, `${minutes} minutes ago`);
    if (minutes < 1440) return tr(`${Math.floor(minutes / 60)} giờ trước`, `${Math.floor(minutes / 60)} hours ago`);
    return tr(`${Math.floor(minutes / 1440)} ngày trước`, `${Math.floor(minutes / 1440)} days ago`);
}

export async function readBankData<T>(path: string): Promise<T> {
    const { status, body } = await apiGet(path);
    if (status !== 200 || body?.data == null) {
        throw new Error(body?.error?.message || 'Không tải được dữ liệu. Vui lòng thử lại.');
    }
    return body.data;
}

export async function refreshBankAccount(id: string) {
    const result = await apiPost(`/accounts/${encodeURIComponent(id)}/refresh`);
    if (result.status !== 200) {
        throw new Error(result.body?.error?.message || 'Không thể làm mới số dư. Vui lòng thử lại.');
    }
}
const transactionIcons: Record<string, string> = {
    'Ăn uống': 'food', 'Di chuyển': 'ride', 'Nhà ở': 'home', 'Thu nhập': 'income', 'Mua sắm': 'shopping',
};

export function transactionIcon(transaction: Pick<Transaction, 'merchantName' | 'category'>) {
    return transaction.merchantName.toLowerCase().includes('coffee')
        ? 'coffee' : transactionIcons[transaction.category?.name ?? ''] ?? 'receipt';
}
