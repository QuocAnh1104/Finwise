import { useState } from 'react';
import type { ReactNode } from 'react';
import { Donut } from './Donut';
import { C, DEMO_DONUT, inputStyle, passwordLevel } from './authStyles';

const LEVEL_LABEL = ['', 'Yếu', 'Trung bình', 'Mạnh'];
const LEVEL_COLOR = ['', C.expense, C.warning, C.income];

function Svg({
    size = 18,
    color = 'currentColor',
    strokeWidth = 2,
    children,
}: {
    size?: number;
    color?: string;
    strokeWidth?: number;
    children: ReactNode;
}) {
    return (
        <svg
            width={size}
            height={size}
            viewBox="0 0 24 24"
            fill="none"
            stroke={color}
            strokeWidth={strokeWidth}
            strokeLinecap="round"
            strokeLinejoin="round"
            style={{ flexShrink: 0 }}
        >
            {children}
        </svg>
    );
}

export const EyeIcon = () => (
    <Svg>
        <path d="M1 12s4-7 11-7 11 7 11 7-4 7-11 7S1 12 1 12z" />
        <circle cx="12" cy="12" r="3" />
    </Svg>
);

export const EyeOffIcon = () => (
    <Svg>
        <path d="M17.94 17.94A10.07 10.07 0 0 1 12 19c-7 0-11-7-11-7a18.5 18.5 0 0 1 5.06-5.94M9.9 4.24A9.12 9.12 0 0 1 12 4c7 0 11 7 11 7a18.5 18.5 0 0 1-2.16 3.19M1 1l22 22" />
        <path d="M14.12 14.12a3 3 0 1 1-4.24-4.24" />
    </Svg>
);

export const CheckIcon = () => (
    <Svg size={12} color="#ffffff" strokeWidth={3}>
        <path d="M20 6L9 17l-5-5" />
    </Svg>
);

export const XCircleIcon = ({ size = 20 }: { size?: number }) => (
    <Svg size={size} color={C.expense}>
        <circle cx="12" cy="12" r="10" />
        <path d="M15 9l-6 6M9 9l6 6" />
    </Svg>
);

export const CheckCircleIcon = ({ size = 20 }: { size?: number }) => (
    <Svg size={size} color={C.income}>
        <circle cx="12" cy="12" r="10" />
        <path d="M8 12l3 3 5-6" />
    </Svg>
);

export const LockIcon = () => (
    <Svg size={26} color={C.brand}>
        <rect x="3" y="11" width="18" height="11" rx="2" />
        <path d="M7 11V7a5 5 0 0 1 10 0v4" />
    </Svg>
);

export const MailIcon = () => (
    <Svg size={26} color={C.brand}>
        <rect x="2" y="4" width="20" height="16" rx="2" />
        <path d="M22 6l-10 7L2 6" />
    </Svg>
);

export const KeyIcon = () => (
    <Svg size={26} color={C.brand}>
        <circle cx="7.5" cy="15.5" r="5.5" />
        <path d="M21 2l-9.6 9.6M15.5 7.5l3 3L22 7l-3-3" />
    </Svg>
);

export const ArrowLeftIcon = () => (
    <Svg size={16} color={C.brand}>
        <path d="M19 12H5M12 19l-7-7 7-7" />
    </Svg>
);

export function Logo({ onBrand = false }: { onBrand?: boolean }) {
    return (
        <div
            style={{
                display: 'flex',
                alignItems: 'center',
                gap: 10,
                fontSize: 14,
                color: onBrand ? '#ffffff' : C.text,
            }}
        >
            <div
                style={{
                    width: 32,
                    height: 32,
                    borderRadius: 8,
                    background: onBrand ? '#ffffff' : C.brand,
                    color: onBrand ? C.brand : '#ffffff',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    fontWeight: 700,
                }}
            >
                F
            </div>
            <span style={{ fontWeight: 600 }}>Finwise</span>
        </div>
    );
}

export function Field({
    label,
    error,
    children,
}: {
    label: string;
    error?: string;
    children: ReactNode;
}) {
    return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 6, width: '100%' }}>
            <label style={{ fontSize: 13, fontWeight: 500, color: C.text }}>{label}</label>
            {children}
            {error && <p style={{ fontSize: 12, color: C.expense, margin: 0 }}>{error}</p>}
        </div>
    );
}

export function PasswordInput({
    value,
    onChange,
    hasError = false,
    showEye = true,
}: {
    value: string;
    onChange: (v: string) => void;
    hasError?: boolean;
    showEye?: boolean;
}) {
    const [show, setShow] = useState(false);
    return (
        <div style={{ position: 'relative' }}>
            <input
                style={{ ...inputStyle(hasError), paddingRight: 40 }}
                type={show ? 'text' : 'password'}
                value={value}
                onChange={(e) => onChange(e.target.value)}
            />
            {showEye && (
                <button
                    type="button"
                    onClick={() => setShow((v) => !v)}
                    aria-label={show ? 'Ẩn mật khẩu' : 'Hiện mật khẩu'}
                    style={{
                        position: 'absolute',
                        right: 12,
                        top: '50%',
                        transform: 'translateY(-50%)',
                        background: 'none',
                        border: 'none',
                        cursor: 'pointer',
                        padding: 0,
                        width: 18,
                        height: 18,
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'center',
                        color: C.text,
                    }}
                >
                    {show ? <EyeOffIcon /> : <EyeIcon />}
                </button>
            )}
        </div>
    );
}

export function StrengthBar({ password }: { password: string }) {
    const level = passwordLevel(password);
    if (level === 0) return null;
    const color = LEVEL_COLOR[level];
    return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
            <div style={{ display: 'flex', gap: 4 }}>
                {[1, 2, 3].map((seg) => (
                    <div
                        key={seg}
                        style={{
                            flex: 1,
                            height: 4,
                            borderRadius: 2,
                            background: seg <= level ? color : C.borderDefault,
                        }}
                    />
                ))}
            </div>
            <p style={{ fontSize: 12, lineHeight: '18px', margin: 0, color }}>
                Độ mạnh: {LEVEL_LABEL[level]}
            </p>
        </div>
    );
}

export function Checkbox({
    checked,
    onChange,
    children,
    label,
}: {
    checked: boolean;
    onChange: (v: boolean) => void;
    children: ReactNode;
    label?: string;
}) {
    return (
        <button
            type="button"
            role="checkbox"
            aria-checked={checked}
            aria-label={label}
            onClick={() => onChange(!checked)}
            style={{
                display: 'flex',
                alignItems: 'center',
                gap: 8,
                background: 'none',
                border: 'none',
                padding: 0,
                cursor: 'pointer',
                fontFamily: 'inherit',
                fontSize: 14,
                lineHeight: '22px',
                color: C.text,
                textAlign: 'left',
            }}
        >
            <span
                style={{
                    width: 18,
                    height: 18,
                    borderRadius: 4,
                    flexShrink: 0,
                    boxSizing: 'border-box',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    background: checked ? C.brand : '#ffffff',
                    border: checked ? 'none' : `1.5px solid ${C.border}`,
                }}
            >
                {checked && <CheckIcon />}
            </span>
            <span>{children}</span>
        </button>
    );
}

export function Banner({ tone, children }: { tone: 'error' | 'success'; children: ReactNode }) {
    const isError = tone === 'error';
    return (
        <div
            style={{
                display: 'flex',
                gap: 12,
                alignItems: 'flex-start',
                background: isError ? C.expenseSubtle : C.incomeSubtle,
                borderRadius: 8,
                padding: '12px 16px',
                fontSize: 13,
                lineHeight: '20px',
                color: C.text,
            }}
        >
            {isError ? <XCircleIcon /> : <CheckCircleIcon />}
            <span>{children}</span>
        </div>
    );
}

export function AuthSplitLayout({ children }: { children: ReactNode }) {
    return (
        <div style={{ minHeight: '100vh', display: 'flex', background: '#ffffff' }}>
            <aside
                style={{
                    width: 640,
                    flexShrink: 0,
                    background: C.brand,
                    color: '#ffffff',
                    padding: 56,
                    display: 'flex',
                    flexDirection: 'column',
                    boxSizing: 'border-box',
                }}
            >
                <Logo onBrand />
                <div style={{ marginTop: 'auto' }}>
                    <h2 style={{ fontSize: 40, fontWeight: 700, lineHeight: '48px', margin: '0 0 16px', letterSpacing: -0.5 }}>
                        Quản lý tài chính thông minh với AI
                    </h2>
                    <p style={{ fontSize: 15, lineHeight: '22px', opacity: 0.85, margin: 0, maxWidth: 480 }}>
                        Theo dõi chi tiêu, kiểm soát nợ và hỏi trợ lý AI bằng tiếng Việt, ngay trên dữ liệu thật của bạn.
                    </p>
                </div>
                <div style={{ position: 'relative', width: 528, height: 310, marginTop: 40, marginBottom: 24 }}>
                    <div
                        style={{
                            position: 'absolute',
                            top: 14,
                            left: 0,
                            width: 338,
                            boxSizing: 'border-box',
                            background: '#ffffff',
                            color: C.text,
                            borderRadius: 12,
                            padding: '22px 24px',
                            boxShadow: '0 8px 24px rgba(0,0,0,0.12)',
                        }}
                    >
                        <p style={{ fontSize: 14, color: '#6b6a62', margin: 0 }}>Tổng số dư</p>
                        <p
                            style={{
                                fontSize: 36,
                                fontWeight: 700,
                                margin: '8px 0 12px',
                                fontFamily: 'ui-monospace, Consolas, monospace',
                                letterSpacing: -0.5,
                            }}
                        >
                            49.230.000 đ
                        </p>
                        <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
                            <span
                                style={{
                                    fontSize: 13,
                                    color: '#0f7a5a',
                                    background: '#e6f4ef',
                                    padding: '4px 10px',
                                    borderRadius: 6,
                                }}
                            >
                                +5,2%
                            </span>
                            <span style={{ fontSize: 14, color: '#6b6a62' }}>so với tháng trước</span>
                        </div>
                    </div>

                    <div
                        style={{
                            position: 'absolute',
                            top: 50,
                            left: 292,
                            width: 185,
                            boxSizing: 'border-box',
                            background: '#ffffff',
                            borderRadius: 12,
                            padding: '18px 16px',
                            boxShadow: '0 8px 24px rgba(0,0,0,0.15)',
                        }}
                    >
                        <p style={{ fontSize: 13, color: C.textSecondary, textAlign: 'center', margin: '0 0 12px' }}>
                            Chi tiêu tháng 11
                        </p>
                        <Donut size={112} label="8,5tr" data={DEMO_DONUT} />
                    </div>

                    <div
                        style={{
                            position: 'absolute',
                            top: 197,
                            left: 56,
                            width: 393,
                            boxSizing: 'border-box',
                            background: '#e4f1f0',
                            borderRadius: 12,
                            padding: '18px 20px',
                            boxShadow: '0 8px 24px rgba(0,0,0,0.15)',
                        }}
                    >
                        <div style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 14, color: '#0f7a5a', marginBottom: 10 }}>
                            <span style={{ fontSize: 16 }}>✦</span>
                            <span>Trợ lý AI</span>
                        </div>
                        <p style={{ fontSize: 15, lineHeight: '24px', color: C.text, margin: 0 }}>
                            Chi tiêu Ăn uống tháng này đã vượt ngân sách 7%. Bạn muốn xem chi tiết không?
                        </p>
                    </div>
                </div>
            </aside>

            <main
                style={{
                    flex: 1,
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    padding: 32,
                    boxSizing: 'border-box',
                }}
            >
                {children}
            </main>
        </div>
    );
}

export function AuthCardLayout({ children }: { children: ReactNode }) {
    return (
        <div
            style={{
                minHeight: '100vh',
                display: 'flex',
                flexDirection: 'column',
                alignItems: 'center',
                justifyContent: 'center',
                gap: 40,
                padding: 32,
                boxSizing: 'border-box',
                background: '#ffffff',
            }}
        >
            <Logo />
            <div
                style={{
                    width: 440,
                    maxWidth: '100%',
                    boxSizing: 'border-box',
                    background: '#ffffff',
                    border: `1px solid ${C.borderDefault}`,
                    borderRadius: 12,
                    padding: 36,
                    display: 'flex',
                    flexDirection: 'column',
                    alignItems: 'center',
                    gap: 20,
                }}
            >
                {children}
            </div>
        </div>
    );
}

export function CardHeader({
    icon,
    title,
    subtitle,
    tone = 'brand',
}: {
    icon: ReactNode;
    title: string;
    subtitle: ReactNode;
    tone?: 'brand' | 'success';
}) {
    return (
        <>
            <div
                style={{
                    width: 56,
                    height: 56,
                    borderRadius: 999,
                    background: tone === 'brand' ? C.brandSubtle : C.incomeSubtle,
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                }}
            >
                {icon}
            </div>
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8, alignItems: 'center', textAlign: 'center', width: '100%' }}>
                <h1 style={{ fontSize: 22, fontWeight: 600, lineHeight: '30px', margin: 0, color: C.text }}>{title}</h1>
                <p style={{ fontSize: 14, lineHeight: '22px', margin: 0, color: C.textSecondary }}>{subtitle}</p>
            </div>
        </>
    );
}
