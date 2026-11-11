import { useEffect, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { apiPost } from '../api';
import { AuthCardLayout, Banner, CardHeader, CheckCircleIcon, MailIcon } from '../components/authUi';
import { s } from '../components/authStyles';

export default function VerifyEmailPage() {
    const [params] = useSearchParams();
    const token = params.get('token') ?? '';
    return <Verification key={token} token={token} />;
}

function Verification({ token }: { token: string }) {
    const request = useRef<ReturnType<typeof apiPost> | null>(null);
    const [result, setResult] = useState<'pending' | 'verified' | 'invalid' | 'unavailable'>(token ? 'pending' : 'invalid');

    useEffect(() => {
        if (!token) return;
        let active = true;
        request.current ??= apiPost('/auth/verify-email', { token });
        request.current.then(({ status, body }) => {
            if (!active) return;
            setResult(status === 200 && body?.data?.verified ? 'verified' : status === 400 ? 'invalid' : 'unavailable');
        }).catch(() => {
            if (active) setResult('unavailable');
        });
        return () => { active = false; };
    }, [token]);

    return <AuthCardLayout>
        <CardHeader icon={result === 'verified' ? <CheckCircleIcon size={26} /> : <MailIcon />} title="Xác thực email" subtitle="Xác nhận địa chỉ email của tài khoản Finwise" />
        {result === 'pending' && <p role="status">Đang xác thực email…</p>}
        {result === 'verified' && <Banner tone="success">Email đã được xác thực. Bạn có thể đăng nhập.</Banner>}
        {result === 'invalid' && <Banner tone="error">Liên kết không hợp lệ hoặc đã hết hạn. Hãy đăng nhập để yêu cầu liên kết mới.</Banner>}
        {result === 'unavailable' && <Banner tone="error">Chưa xác thực được email. Vui lòng tải lại trang để thử lại.</Banner>}
        <Link to="/login" replace style={s.link}>Về trang đăng nhập</Link>
    </AuthCardLayout>;
}
