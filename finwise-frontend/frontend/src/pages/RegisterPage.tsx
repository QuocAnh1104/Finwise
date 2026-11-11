import { useState } from 'react';
import type { FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { apiPost } from '../api';
import { strongPassword } from '../account';
import { LegalLink } from '../components/LegalLink';
import {
    AuthSplitLayout,
    Banner,
    Checkbox,
    Field,
    PasswordInput,
    StrengthBar,
} from '../components/authUi';
import { buttonStyle, inputStyle, s } from '../components/authStyles';

const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

export default function RegisterPage() {
    const navigate = useNavigate();
    const [fullName, setFullName] = useState('');
    const [email, setEmail] = useState('');
    const [password, setPassword] = useState('');
    const [confirm, setConfirm] = useState('');
    const [acceptTerms, setAcceptTerms] = useState(false);
    const [submitting, setSubmitting] = useState(false);
    const [serverErrors, setServerErrors] = useState<{ email?: string; confirm?: string }>({});
    const [serverError, setServerError] = useState<string | null>(null);

    const emailError = email && !EMAIL_RE.test(email) ? 'Email chưa đúng định dạng' : undefined;
    const confirmError = confirm && confirm !== password ? 'Mật khẩu xác nhận chưa khớp' : undefined;
    const confirmMatches = confirm !== '' && confirm === password;

    const canSubmit =
        fullName.trim() !== '' &&
        email !== '' &&
        strongPassword(password) &&
        confirm !== '' &&
        acceptTerms &&
        !emailError &&
        !confirmError &&
        !submitting;

    async function handleSubmit(ev: FormEvent<HTMLFormElement>) {
        ev.preventDefault();
        if (!canSubmit) return;
        setSubmitting(true);
        setServerError(null);
        setServerErrors({});
        try {
            const { status, body } = await apiPost('/auth/register', {
                fullName: fullName.trim(),
                email,
                password,
                confirmPassword: confirm,
                acceptTerms,
            });

            if (status === 201) {
                navigate('/login', { replace: true, state: {
                    email: body?.data?.email ?? email,
                    verificationRequired: body?.data?.emailVerificationRequired,
                    demoToken: body?.data?.demoToken,
                } });
                return;
            }
            if (status === 409) {
                setServerErrors({ email: 'Email này đã được đăng ký' });
                return;
            }
            if (status === 422 && Array.isArray(body?.error?.details)) {
                const mapped: { email?: string; confirm?: string } = {};
                let generic: string | null = null;
                for (const d of body.error.details) {
                    if (d.field === 'email') mapped.email = d.message;
                    else if (d.field === 'confirmPassword') mapped.confirm = d.message;
                    else generic = d.message;
                }
                setServerErrors(mapped);
                setServerError(generic);
                return;
            }
            setServerError(body?.error?.message ?? 'Có lỗi xảy ra, vui lòng thử lại.');
        } catch {
            setServerError('Không kết nối được máy chủ.');
        } finally {
            setSubmitting(false);
        }
    }

    const shownEmailError = emailError ?? serverErrors.email;
    const shownConfirmError = confirmError ?? serverErrors.confirm;

    return (
        <AuthSplitLayout>
            <form style={s.form} onSubmit={handleSubmit} noValidate>
                <div style={s.header}>
                    <h1 style={s.title}>Tạo tài khoản</h1>
                    <p style={s.subtitle}>Bắt đầu theo dõi tài chính của bạn trong vài phút</p>
                </div>

                <Field label="Họ và tên">
                    <input style={inputStyle(false)} value={fullName} onChange={(e) => setFullName(e.target.value)} />
                </Field>

                <Field label="Email" error={shownEmailError}>
                    <input
                        style={inputStyle(!!shownEmailError)}
                        type="email"
                        value={email}
                        onChange={(e) => setEmail(e.target.value)}
                    />
                </Field>

                <Field label="Mật khẩu">
                    <PasswordInput value={password} onChange={setPassword} />
                    <StrengthBar password={password} />
                    <span style={s.subtitle}>Tối thiểu 8 ký tự, gồm chữ hoa, số và ký tự đặc biệt.</span>
                </Field>

                <Field label="Xác nhận mật khẩu" error={shownConfirmError}>
                    <PasswordInput
                        value={confirm}
                        onChange={setConfirm}
                        hasError={!!shownConfirmError}
                        showEye={confirmMatches}
                    />
                </Field>

                <div style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', columnGap: 4, fontSize: 14, lineHeight: '22px' }}>
                    <Checkbox checked={acceptTerms} onChange={setAcceptTerms} label="Tôi đồng ý với Điều khoản sử dụng và Chính sách bảo mật">
                        Tôi đồng ý với
                    </Checkbox>
                    <span><LegalLink document="terms" style={s.linkSmall}>Điều khoản sử dụng</LegalLink>{' và '}
                        <LegalLink document="privacy" style={s.linkSmall}>Chính sách bảo mật</LegalLink>
                    </span>
                </div>

                {serverError && <Banner tone="error">{serverError}</Banner>}

                <button type="submit" disabled={!canSubmit} style={buttonStyle(canSubmit)}>
                    {submitting ? 'Đang xử lý...' : 'Đăng ký'}
                </button>

                <p style={s.footer}>
                    Đã có tài khoản?{' '}
                    <Link to="/login" style={s.link}>
                        Đăng nhập
                    </Link>
                </p>
            </form>
        </AuthSplitLayout>
    );
}
