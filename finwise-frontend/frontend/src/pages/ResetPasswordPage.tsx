import { useState } from 'react';
import type { FormEvent } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { apiPost } from '../api';
import { strongPassword } from '../account';
import {
    ArrowLeftIcon,
    AuthCardLayout,
    Banner,
    CardHeader,
    Field,
    KeyIcon,
    PasswordInput,
    StrengthBar,
} from '../components/authUi';
import { buttonStyle, s } from '../components/authStyles';

const INVALID_TOKEN_TEXT = 'Link đặt lại mật khẩu không hợp lệ hoặc đã hết hạn.';

export default function ResetPasswordPage() {
    const navigate = useNavigate();
    const [params] = useSearchParams();
    const token = params.get('token') ?? '';

    const [newPassword, setNewPassword] = useState('');
    const [confirm, setConfirm] = useState('');
    const [submitting, setSubmitting] = useState(false);
    const [error, setError] = useState<string | null>(() => (token ? null : INVALID_TOKEN_TEXT));

    const confirmMatches = confirm !== '' && confirm === newPassword;
    const confirmError = confirm && confirm !== newPassword ? 'Mật khẩu xác nhận chưa khớp' : undefined;
    const canSubmit = !!token && strongPassword(newPassword) && confirmMatches && !submitting;

    async function handleSubmit(ev: FormEvent<HTMLFormElement>) {
        ev.preventDefault();
        if (!canSubmit) return;
        setSubmitting(true);
        setError(null);
        try {
            const { status, body } = await apiPost('/auth/reset-password', {
                token,
                newPassword,
                confirmPassword: confirm,
            });
            if (status === 200) {
                navigate('/login?reset=1');
                return;
            }
            if (status === 400) {
                setError(INVALID_TOKEN_TEXT);
                return;
            }
            setError(body?.error?.details?.[0]?.message ?? body?.error?.message ?? 'Có lỗi xảy ra, vui lòng thử lại.');
        } catch {
            setError('Không kết nối được máy chủ.');
        } finally {
            setSubmitting(false);
        }
    }

    return (
        <AuthCardLayout>
            <CardHeader
                icon={<KeyIcon />}
                title="Đặt mật khẩu mới"
                subtitle="Tạo mật khẩu mạnh để bảo vệ tài khoản của bạn"
            />
            <form onSubmit={handleSubmit} style={{ width: '100%', display: 'flex', flexDirection: 'column', gap: 20 }}>
                {error && <Banner tone="error">{error}</Banner>}
                <Field label="Mật khẩu mới">
                    <PasswordInput value={newPassword} onChange={setNewPassword} />
                    <StrengthBar password={newPassword} />
                    <span style={s.subtitle}>Tối thiểu 8 ký tự, gồm chữ hoa, số và ký tự đặc biệt.</span>
                </Field>
                <Field label="Xác nhận mật khẩu mới" error={confirmError}>
                    <PasswordInput value={confirm} onChange={setConfirm} hasError={!!confirmError} />
                </Field>
                <button type="submit" disabled={!canSubmit} style={buttonStyle(canSubmit)}>
                    {submitting ? 'Đang xử lý...' : 'Đặt lại mật khẩu'}
                </button>
            </form>
            <Link to="/login" style={s.backLink}>
                <ArrowLeftIcon />
                Quay lại đăng nhập
            </Link>
        </AuthCardLayout>
    );
}
