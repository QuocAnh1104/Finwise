import { useState } from 'react';
import type { FormEvent } from 'react';
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router-dom';
import { apiPost, USE_MOCK } from '../api';
import {
    AuthSplitLayout,
    Banner,
    Checkbox,
    Field,
    PasswordInput,
} from '../components/authUi';
import { buttonStyle, inputStyle, s } from '../components/authStyles';

export default function LoginPage() {
    const navigate = useNavigate();
    const [params] = useSearchParams();
    const registration = useLocation().state as { email?: string; verificationRequired?: boolean; demoToken?: string } | null;

    const [email, setEmail] = useState(registration?.email ?? '');
    const [password, setPassword] = useState('');
    const [rememberMe, setRememberMe] = useState(true);
    const [submitting, setSubmitting] = useState(false);
    const [invalidCredentials, setInvalidCredentials] = useState(false);
    const [error, setError] = useState<string | null>(params.get('locked') === '1' ? 'Tài khoản đã bị khóa hoặc vô hiệu hóa.' : null);
    const [verificationEmail, setVerificationEmail] = useState(registration?.verificationRequired ? registration.email : undefined);
    const [demoToken, setDemoToken] = useState(registration?.demoToken);
    const [resending, setResending] = useState(false);
    const [success, setSuccess] = useState<string | null>(
        params.get('reset') === '1' ? 'Mật khẩu đã được đặt lại thành công. Hãy đăng nhập bằng mật khẩu mới.'
            : params.get('deleted') === '1' ? 'Tài khoản đã được xóa.'
            : registration?.verificationRequired ? 'Hãy kiểm tra email để xác thực tài khoản.' : null,
    );

    const canSubmit = email.trim() !== '' && password !== '' && !submitting && !resending;
    const showVerification = !!verificationEmail && email.trim().toLowerCase() === verificationEmail.toLowerCase();

    async function resendVerification() {
        if (!showVerification || resending || submitting) return;
        setResending(true);
        setError(null);
        setSuccess(null);
        try {
            const { status, body } = await apiPost('/auth/resend-verification', { email: verificationEmail });
            if (status === 202) {
                setDemoToken(body?.data?.demoToken);
                setSuccess('Nếu email này đang chờ xác thực, bạn sẽ nhận được liên kết mới.');
            } else {
                setError(status === 429 ? 'Bạn đã yêu cầu quá nhiều lần. Vui lòng thử lại sau.' : body?.error?.message ?? 'Không gửi lại được liên kết xác thực.');
            }
        } catch {
            setError('Không kết nối được máy chủ.');
        } finally {
            setResending(false);
        }
    }

    async function handleSubmit(ev: FormEvent<HTMLFormElement>) {
        ev.preventDefault();
        if (!canSubmit) return;
        setSubmitting(true);
        setError(null);
        setSuccess(null);
        setInvalidCredentials(false);
        try {
            const { status, body } = await apiPost('/auth/login', { email, password, rememberMe });

            if (status === 200) {
                const data = body?.data;
                if (data?.mfaRequired) {
                    navigate('/2fa', {
                        state: {
                            mfaToken: data.mfaToken,
                            method: data.method,
                            maskedEmail: data.maskedEmail,
                            resendAfterSeconds: data.resendAfterSeconds,
                        },
                    });
                    return;
                }
                navigate(data?.user?.role === 'admin' ? '/admin' : '/dashboard');
                return;
            }

            const code = body?.error?.code;
            if (status === 401 && code === 'AUTH_INVALID_CREDENTIALS') {
                setInvalidCredentials(true);
                setError('Email hoặc mật khẩu không đúng. Vui lòng thử lại.');
            } else if (status === 403 && code === 'EMAIL_NOT_VERIFIED') {
                if (!showVerification) setDemoToken(undefined);
                setVerificationEmail(email.trim());
                setError('Email chưa được xác thực. Vui lòng kiểm tra hộp thư của bạn.');
            } else if (status === 403 && code === 'ACCOUNT_LOCKED') {
                setError(body?.error?.message ?? 'Tài khoản đã bị khóa hoặc vô hiệu hóa.');
            } else if (status === 429) {
                setError('Bạn thử quá nhiều lần, vui lòng thử lại sau ít phút.');
            } else {
                setError(body?.error?.message ?? 'Có lỗi xảy ra, vui lòng thử lại.');
            }
        } catch {
            setError('Không kết nối được máy chủ.');
        } finally {
            setSubmitting(false);
        }
    }

    return (
        <AuthSplitLayout>
            <form style={s.form} onSubmit={handleSubmit} noValidate>
                <div style={s.header}>
                    <h1 style={s.title}>Đăng nhập</h1>
                    <p style={s.subtitle}>Chào mừng trở lại, tiếp tục quản lý tài chính của bạn</p>
                </div>

                {error && <Banner tone="error">{error}</Banner>}
                {success && <Banner tone="success">{success}</Banner>}
                {showVerification && <div className="bank-inline">
                    <button type="button" className="bank-button" disabled={resending || submitting} onClick={resendVerification}>
                        {resending ? 'Đang gửi…' : 'Gửi lại email xác thực'}
                    </button>
                    {USE_MOCK && demoToken && <Link style={s.linkSmall} to={`/verify-email?token=${encodeURIComponent(demoToken)}`}>Mở liên kết xác thực (demo)</Link>}
                </div>}

                <Field label="Email">
                    <input
                        style={inputStyle(invalidCredentials)}
                        type="email"
                        value={email}
                        onChange={(e) => setEmail(e.target.value)}
                    />
                </Field>

                <Field label="Mật khẩu">
                    <PasswordInput value={password} onChange={setPassword} />
                </Field>

                <div style={s.optionRow}>
                    <Checkbox checked={rememberMe} onChange={setRememberMe}>
                        Ghi nhớ đăng nhập
                    </Checkbox>
                    <Link to="/forgot-password" style={s.linkSmall}>
                        Quên mật khẩu?
                    </Link>
                </div>

                <button type="submit" disabled={!canSubmit} style={buttonStyle(canSubmit)}>
                    {submitting ? 'Đang xử lý...' : 'Đăng nhập'}
                </button>

                <p style={s.footer}>
                    Chưa có tài khoản?{' '}
                    <Link to="/register" style={s.link}>
                        Đăng ký
                    </Link>
                </p>
            </form>
        </AuthSplitLayout>
    );
}
