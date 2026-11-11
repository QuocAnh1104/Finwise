export const alertTypes = [
    ['budget', 'Ngân sách'], ['anomaly', 'Bất thường'], ['reminder', 'Nhắc nhở'], ['low_balance', 'Số dư thấp'],
] as const;
export type AlertType = typeof alertTypes[number][0];
export type Notification = {
    id: string; type: AlertType; severity: 'info' | 'warning' | 'critical';
    title: string; body: string; read: boolean; createdAt: string;
    target?: { type: string; id: string; route: string } | null;
};
export type NotificationList = {
    data: { group: string; label: string; items: Notification[] }[];
    meta: {
        page: number; totalPages: number; totalAll: number; unreadCount: number;
        countsByType: Record<AlertType | 'all', number>; thisWeek: Partial<Record<AlertType, number>>;
    };
};
export const alertIcons: Record<AlertType, { name: string; tone: string }> = {
    budget: { name: 'alertBudget', tone: 'amber' }, anomaly: { name: 'alertAnomaly', tone: 'red' },
    reminder: { name: 'alertReminder', tone: 'blue' }, low_balance: { name: 'eWallet', tone: 'blue' },
};

export type AlertSettings = {
    budget: { enabled: boolean; thresholdPercent: number; categories: { categoryId: string; name: string; monthlyLimit: number }[] };
    anomaly: { enabled: boolean; amountThreshold: number; newMerchant: boolean; unusualTime: boolean };
    reminder: { enabled: boolean; daysBefore: number; debtIds: string[] };
    lowBalance: { enabled: boolean; threshold: number; accountIds: string[] };
    channels: { inApp: boolean; email: boolean };
};
export type AlertConfig = {
    settings: AlertSettings; isDefault: boolean;
    availableDebts: { id: string; name: string; monthlyPayment?: number | null; paymentDay?: number | null }[];
};
export const budgetThresholds = [80, 90, 100];
export const validAlertAmount = (value: number) => Number.isSafeInteger(value) && value >= 0;
export const validDaysBefore = (value: number) => Number.isInteger(value) && value >= 1 && value <= 30;

type MonthAmount = { month: string; amount: number };
export type Forecast = {
    month: string;
    summary: { expectedSpending: number; changePercentVsCurrent: number | null; expectedIncome: number; potentialSavings: number };
    chart: { actual: MonthAmount[]; forecast: MonthAmount[] };
    byCategory: {
        category: { id: string; name: string }; average3m: number; forecast: number; changePercent: number | null;
        trend: string; flag: string | null;
    }[];
    aiInsight?: { text: string; suggestedAction?: { label: string; route: string } | null } | null;
    disclaimer: string;
};
