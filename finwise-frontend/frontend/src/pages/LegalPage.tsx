import { Link, useParams } from 'react-router-dom';
import { USE_MOCK } from '../api';
import { Logo } from '../components/authUi';

export default function LegalPage() {
    const { document } = useParams();
    const privacy = document === 'privacy';
    return <main className="bank-page" style={{ maxWidth: 840, margin: 'auto', padding: 32 }}>
        <Logo />
        <h1>{privacy ? 'Chính sách bảo mật' : 'Điều khoản sử dụng'}</h1>
        <section className="bank-card bank-stack">
            <h2>Thông tin bản đồ án</h2>
            <p>Bộ tài liệu yêu cầu hiện tại chưa cung cấp nội dung pháp lý chính thức của Finwise.</p>
            {USE_MOCK && <p>Ứng dụng đang chạy chế độ demo. Dữ liệu ngân hàng, giao dịch và phản hồi AI được mô phỏng. Hồ sơ và các thay đổi trong demo được lưu trong trình duyệt đang sử dụng.</p>}
            {USE_MOCK && privacy && <p>Khi sử dụng micro, trình duyệt sẽ yêu cầu quyền truy cập và thực hiện nhận dạng giọng nói thông qua dịch vụ mà trình duyệt hỗ trợ. Nội dung nhận dạng được điền vào ô nhập để bạn kiểm tra trước khi gửi.</p>}
            <p>{privacy
                ? 'Chính sách bảo mật chính thức cần được cung cấp trước khi sử dụng với dữ liệu cá nhân thực tế.'
                : 'Điều khoản sử dụng chính thức cần được cung cấp trước khi phát hành dịch vụ.'}</p>
        </section>
        <Link className="bank-text-link" to="/">Về trang giới thiệu</Link>
    </main>;
}
