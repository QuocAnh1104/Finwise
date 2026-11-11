import { useEffect, useRef, useState } from 'react';
import type { ClipboardEvent, FormEvent, KeyboardEvent } from 'react';
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom';
import { apiPost } from '../api';
import {
    ArrowLeftIcon,
    AuthCardLayout,
    CardHeader,
    LockIcon,
} from '../components/authUi';
import { C, buttonStyle, s } from '../components/authStyles';

type MfaState = { mfaToken: string; method?: 'totp' | 'email'; maskedEmail?: string; resendAfterSeconds?: number } | null;

export default function TwoFactorPage() {
    const navigate = useNavigate();
    const location = useLocation();
    const state = location.state as MfaState;

    const [digits, setDigits] = useState<string[]>(['', '', '', '', '', '']);
    const [activeIdx, setActiveIdx] = useState(0);
    const [submitting, setSubmitting] = useState(false);
    const [error, setError] = useState<string | null>(null);
    const [backup, setBackup] = useState(false);
    const [backupCode, setBackupCode] = useState('');
    const [resending, setResending] = useState(false);
    const [cooldown, setCooldown] = useState(state?.resendAfterSeconds ?? 60);
    const refs = useRef<(HTMLInputElement | null)[]>([]);

    useEffect(() => {
        if (cooldown <= 0) return;
        const id = window.setTimeout(() => setCooldown((c) => c - 1), 1000);
        return () => window.clearTimeout(id);
    }, [cooldown]);

    if (!state?.mfaToken) return <Navigate to="/login" replace />;
    const mfaToken = state.mfaToken;
    const complete = backup ? /^[A-Z0-9]{8}$/.test(backupCode.trim().toUpperCase().replace('-', '')) : digits.every((d) => d !== '');

    function handleChange(i: number, raw: string) {
        const ch = raw.replace(/\D/g, '').slice(-1);
        const next = [...digits];
        next[i] = ch;
        setDigits(next);
        setError(null);
        if (ch && i < 5) refs.current[i + 1]?.focus();
    }

    function handleKeyDown(i: number, e: KeyboardEvent<HTMLInputElement>) {
        if (e.key === 'Backspace' && digits[i] === '' && i > 0) refs.current[i - 1]?.focus();
    }

    function handlePaste(e: ClipboardEvent<HTMLDivElement>) {
        const text = e.clipboardData.getData('text').replace(/\D/g, '').slice(0, 6);
        if (!text) return;
        e.preventDefault();
        setDigits(Array.from({ length: 6 }, (_, k) => text[k] ?? ''));
        setError(null);
        refs.current[Math.min(text.length, 5)]?.focus();
    }

    async function handleSubmit(ev: FormEvent<HTMLFormElement>) {
        ev.preventDefault();
        if (!complete || submitting || resending) return;
        setSubmitting(true);
        setError(null);
        try {
            const { status, body } = await apiPost('/auth/2fa/verify', { mfaToken, code: backup ? backupCode.trim().toUpperCase().replace('-', '') : digits.join('') });
            if (status === 200) {
                navigate(body?.data?.user?.role === 'admin' ? '/admin' : '/dashboard');
                return;
            }
            const code = body?.error?.code;
            if (status === 422 && code === 'MFA_CODE_INVALID') {
                const attempts = body?.error?.details?.[0]?.remainingAttempts;
                setError(`Mã không đúng. Vui lòng thử lại.${typeof attempts === 'number' ? ` Còn ${attempts} lần thử.` : ''}`);
            } else if (status === 403 && code === 'ACCOUNT_LOCKED') {
                setError('Nhập sai quá nhiều lần, tài khoản tạm khóa 15 phút.');
            } else if (status === 400) {
                navigate('/login');
            } else {
                setError(body?.error?.message ?? 'Có lỗi xảy ra, vui lòng thử lại.');
            }
        } catch {
            setError('Không kết nối được máy chủ.');
        } finally {
            setSubmitting(false);
        }
    }

    async function handleResend() {
        if (resending || submitting || cooldown > 0) return;
        setResending(true);
        setError(null);
        try {
            const { status, body } = await apiPost('/auth/2fa/resend', { mfaToken });
            if (status === 200) {
                setCooldown(body?.data?.resendAfterSeconds ?? 60);
            } else if (status === 429) {
                setError('Vui lòng đợi trước khi gửi lại mã.');
            } else if (status === 400) {
                navigate('/login');
            } else {
                setError(body?.error?.message ?? 'Có lỗi xảy ra, vui lòng thử lại.');
            }
        } catch {
            setError('Không kết nối được máy chủ.');
        } finally {
            setResending(false);
        }
    }

    const mm = Math.floor(cooldown / 60);
    const ss = String(cooldown % 60).padStart(2, '0');

    return (
        <AuthCardLayout>
            <CardHeader
                icon={<LockIcon />}
                title="Xác thực 2 lớp"
                subtitle={backup ? 'Nhập một mã dự phòng chưa sử dụng.' : state.method === 'totp' ? 'Nhập mã 6 chữ số từ ứng dụng xác thực của bạn.' : `Mã gồm 6 chữ số đã được gửi đến ${state.maskedEmail ?? ''}`}
            />

            <form onSubmit={handleSubmit} style={{ width: '100%', display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 20 }}>
                {backup ? <label style={{ display: 'grid', gap: 8, width: '100%' }}>Mã dự phòng
                    <input aria-label="Mã dự phòng" value={backupCode} autoComplete="off" maxLength={9} disabled={submitting}
                        onChange={(event) => { setBackupCode(event.target.value.toUpperCase()); setError(null); }}
                        style={{ height: 40, padding: '0 12px', borderRadius: 6, border: `1px solid ${C.border}` }} />
                </label> : <div style={{ display: 'flex', gap: 10, justifyContent: 'center' }} onPaste={handlePaste}>
                    {digits.map((d, i) => (
                        <input
                            key={i}
                            ref={(el) => {
                                refs.current[i] = el;
                            }}
                            value={d}
                            aria-label={`Chữ số ${i + 1}`}
                            disabled={submitting}
                            inputMode="numeric"
                            autoComplete={i === 0 ? 'one-time-code' : 'off'}
                            onChange={(e) => handleChange(i, e.target.value)}
                            onKeyDown={(e) => handleKeyDown(i, e)}
                            onFocus={() => setActiveIdx(i)}
                            style={{
                                width: 52,
                                height: 60,
                                boxSizing: 'border-box',
                                textAlign: 'center',
                                fontFamily: 'ui-monospace, Consolas, monospace',
                                fontWeight: 700,
                                fontSize: 20,
                                color: C.text,
                                background: '#ffffff',
                                borderRadius: 8,
                                outline: 'none',
                                border: error
                                    ? `1.5px solid ${C.expense}`
                                    : activeIdx === i
                                        ? `2px solid ${C.brand}`
                                        : `1px solid ${C.border}`,
                            }}
                        />
                    ))}
                </div>}

                {error && <p style={{ fontSize: 13, color: C.expense, margin: 0, textAlign: 'center' }}>{error}</p>}

                {!backup && state.method !== 'totp' && (cooldown > 0 ? (
                    <div style={{ display: 'flex', gap: 6, fontSize: 13, color: C.textSecondary }}>
                        <span>Gửi lại mã sau</span>
                        <span style={{ fontFamily: 'ui-monospace, Consolas, monospace', fontWeight: 500, color: C.text }}>
                            {mm}:{ss}
                        </span>
                    </div>
                ) : (
                    <div style={{ display: 'flex', gap: 6, fontSize: 13, color: C.textSecondary }}>
                        <span>Không nhận được mã?</span>
                        <button
                            type="button"
                            onClick={handleResend}
                            disabled={resending || submitting}
                            style={{ background: 'none', border: 'none', padding: 0, cursor: 'pointer', fontFamily: 'inherit', fontSize: 13, fontWeight: 500, color: C.brand }}
                        >
                            Gửi lại mã
                        </button>
                    </div>
                ))}

                <button type="button" disabled={submitting || resending} style={{ ...s.link, border: 0, background: 'none', cursor: 'pointer' }}
                    onClick={() => { setBackup(!backup); setError(null); }}>{backup ? 'Dùng mã xác thực' : 'Dùng mã dự phòng'}</button>
                <button type="submit" disabled={!complete || submitting || resending} style={{ ...buttonStyle(complete && !submitting && !resending) }}>
                    {submitting ? 'Đang xác nhận...' : 'Xác nhận'}
                </button>
            </form>

            <Link to="/login" style={s.backLink}>
                <ArrowLeftIcon />
                Quay lại đăng nhập
            </Link>
        </AuthCardLayout>
    );
}
