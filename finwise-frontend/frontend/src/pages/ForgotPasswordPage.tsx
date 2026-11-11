import { useState } from 'react';
import type { FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { apiPost, USE_MOCK } from '../api';
import {
    ArrowLeftIcon,
    AuthCardLayout,
    Banner,
    CardHeader,
    CheckCircleIcon,
    Field,
    MailIcon,
} from '../components/authUi';
import { C, buttonStyle, inputStyle, s } from '../components/authStyles';

export default function ForgotPasswordPage() {
    const [email, setEmail] = useState('');
    const [sentTo, setSentTo] = useState<string | null>(null);
    const [demoToken, setDemoToken] = useState<string | null>(null);
    const [submitting, setSubmitting] = useState(false);
    const [error, setError] = useState<string | null>(null);

    async function send(target: string) {
        setSubmitting(true);
        setError(null);
        try {
            const { status, body } = await apiPost('/auth/forgot-password', { email: target });
            if (status === 202) {
                setSentTo(target);
                setDemoToken(body?.data?.demoToken ?? null);
            } else if (status === 429) {
                setError('Bạn đã yêu cầu quá nhiều lần trong một giờ. Vui lòng thử lại sau.');
            } else {
                setError(body?.error?.message ?? 'Có lỗi xảy ra, vui lòng thử lại.');
            }
        } catch {
            setError('Không kết nối được máy chủ.');
        } finally {
            setSubmitting(false);
        }
    }

    function handleSubmit(ev: FormEvent<HTMLFormElement>) {
        ev.preventDefault();
        if (email && !submitting) send(email);
    }

    if (sentTo) {
        return (
            <AuthCardLayout>
                <CardHeader
                    tone="success"
                    icon={<CheckCircleIcon size={26} />}
                    title="Kiểm tra hộp thư của bạn"
                    subtitle={`Nếu ${sentTo} đã đăng ký, bạn sẽ nhận được liên kết có hiệu lực trong 30 phút.`}
                />
                {error && <Banner tone="error">{error}</Banner>}
                {USE_MOCK && demoToken && <Link style={s.link} to={`/reset-password?token=${encodeURIComponent(demoToken)}`}>Mở liên kết đặt lại mật khẩu (demo)</Link>}
                <button
                    type="button"
                    disabled={submitting}
                    onClick={() => send(sentTo)}
                    style={{ ...buttonStyle(true), background: '#ffffff', color: C.text, border: `1px solid ${C.border}` }}
                >
                    Gửi lại link
                </button>
                <Link to="/login" style={s.backLink}>
                    <ArrowLeftIcon />
                    Quay lại đăng nhập
                </Link>
            </AuthCardLayout>
        );
    }

    return (
        <AuthCardLayout>
            <CardHeader
                icon={<MailIcon />}
                title="Quên mật khẩu?"
                subtitle="Nhập email đã đăng ký, chúng tôi sẽ gửi link đặt lại mật khẩu"
            />
            <form onSubmit={handleSubmit} style={{ width: '100%', display: 'flex', flexDirection: 'column', gap: 20 }}>
                {error && <Banner tone="error">{error}</Banner>}
                <Field label="Email">
                    <input style={inputStyle(false)} type="email" value={email} onChange={(e) => setEmail(e.target.value)} />
                </Field>
                <button type="submit" disabled={!email || submitting} style={buttonStyle(!!email && !submitting)}>
                    {submitting ? 'Đang gửi...' : 'Gửi link đặt lại'}
                </button>
            </form>
            <Link to="/login" style={s.backLink}>
                <ArrowLeftIcon />
                Quay lại đăng nhập
            </Link>
        </AuthCardLayout>
    );
}
