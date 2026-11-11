import type { CSSProperties } from 'react';

export const C = {
    brand: '#2149b3',
    brandSubtle: 'var(--brand-subtle, #eaf0fc)',
    text: 'var(--text-primary, #181714)',
    textSecondary: 'var(--text-secondary, #55534a)',
    border: 'var(--border-strong, #cfccc2)',
    borderDefault: 'var(--border-default, #e4e2db)',
    expense: 'var(--expense-fg)',
    expenseSubtle: 'var(--danger-surface)',
    warning: 'var(--warning-fg)',
    warningSubtle: 'var(--warning-surface)',
    income: 'var(--income-fg)',
    incomeSubtle: 'var(--income-surface)',
    aiSubtle: 'var(--teal-surface)',
    disabledBg: 'var(--disabled-bg, #efeee9)',
    disabledFg: 'var(--disabled-fg, #a3a096)',
    pageBg: 'var(--shell-bg, #f6f6f3)',
};

// Độ mạnh theo Figma: 1 = Yếu, 2 = Trung bình, 3 = Mạnh
export function passwordLevel(pw: string): 0 | 1 | 2 | 3 {
    if (!pw) return 0;
    const score =
        (pw.length >= 8 ? 1 : 0) +
        (/[A-Z]/.test(pw) ? 1 : 0) +
        (/\d/.test(pw) ? 1 : 0) +
        (/[^A-Za-z0-9]/.test(pw) ? 1 : 0);
    if (score <= 1) return 1;
    if (score === 2) return 2;
    return 3;
}

export function inputStyle(hasError: boolean): CSSProperties {
    return {
        height: 40,
        padding: '0 12px',
        fontSize: 14,
        fontFamily: 'inherit',
        background: '#ffffff',
        border: hasError ? `1.5px solid ${C.expense}` : `1px solid ${C.border}`,
        borderRadius: 6,
        outline: 'none',
        width: '100%',
        boxSizing: 'border-box',
        color: C.text,
    };
}

export function buttonStyle(enabled: boolean): CSSProperties {
    return {
        height: 40,
        width: '100%',
        border: 'none',
        borderRadius: 6,
        fontFamily: 'inherit',
        fontSize: 14,
        fontWeight: 600,
        cursor: enabled ? 'pointer' : 'not-allowed',
        background: enabled ? C.brand : C.disabledBg,
        color: enabled ? '#ffffff' : C.disabledFg,
    };
}

// Dữ liệu mẫu theo Figma, thứ tự bắt đầu từ 12 giờ, chiều kim đồng hồ
export const DEMO_DONUT = [
    { color: '#2e5fd0', pct: 38 },
    { color: '#14877f', pct: 21 },
    { color: '#d58a0c', pct: 18 },
    { color: '#db6a4b', pct: 9 },
    { color: '#7e8f3a', pct: 14 },
];

export const s: Record<string, CSSProperties> = {
    form: { width: 400, display: 'flex', flexDirection: 'column', gap: 24 },
    header: { display: 'flex', flexDirection: 'column', gap: 6 },
    title: { fontSize: 28, fontWeight: 700, letterSpacing: -0.28, margin: 0, lineHeight: '36px', color: C.text },
    subtitle: { fontSize: 14, color: C.textSecondary, margin: 0, lineHeight: '22px' },
    footer: { fontSize: 13, color: C.textSecondary, textAlign: 'center', margin: 0 },
    link: { color: C.brand, fontWeight: 500, textDecoration: 'none' },
    linkSmall: { fontSize: 13, color: C.brand, fontWeight: 500, textDecoration: 'none' },
    backLink: {
        display: 'flex',
        alignItems: 'center',
        gap: 8,
        color: C.brand,
        fontSize: 14,
        fontWeight: 600,
        textDecoration: 'none',
    },
    optionRow: { display: 'flex', alignItems: 'center', justifyContent: 'space-between' },
};
