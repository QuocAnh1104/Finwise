import type { CSSProperties, ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { Logo } from '../components/authUi';
import { C, DEMO_DONUT } from '../components/authStyles';
import { Donut } from '../components/Donut';
import { LegalLink } from '../components/LegalLink';

const BG = C.pageBg;
const CHART = ['#2e5fd0', '#14877f', '#d58a0c', '#db6a4b', '#7e8f3a'];
const CATS = [
    { name: 'Ăn uống', pct: 38, amount: '3.200.000 đ' },
    { name: 'Di chuyển', pct: 21, amount: '1.800.000 đ' },
    { name: 'Mua sắm', pct: 18, amount: '1.500.000 đ' },
    { name: 'Giải trí', pct: 9, amount: '800.000 đ' },
    { name: 'Khác', pct: 14, amount: '1.200.000 đ' },
];

const btn: CSSProperties = {
    height: 40,
    padding: '0 16px',
    display: 'inline-flex',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 8,
    borderRadius: 6,
    fontSize: 14,
    fontWeight: 600,
    fontFamily: 'inherit',
    textDecoration: 'none',
    boxSizing: 'border-box',
    whiteSpace: 'nowrap',
};
const solidBtn: CSSProperties = { ...btn, background: C.brand, color: '#ffffff', border: 'none' };
const outlineBtn: CSSProperties = { ...btn, background: '#ffffff', color: C.text, border: `1px solid ${C.border}` };
const navLink: CSSProperties = { ...btn, background: 'none', color: C.brand, border: 'none' };
const mockCard: CSSProperties = {
    background: '#ffffff',
    border: `0.5px solid ${C.borderDefault}`,
    borderRadius: 6,
    padding: 10,
    boxSizing: 'border-box',
};
const footerLink: CSSProperties = { fontSize: 13, color: C.textSecondary };
const sectionTitle: CSSProperties = { fontSize: 40, fontWeight: 700, lineHeight: '48px', letterSpacing: -1.5, margin: 0 };

const ICON_BANK = 'M3 10l9-6 9 6M5 10v8M9 10v8M15 10v8M19 10v8M3 20h18';
const ICON_CHART = 'M4 20V10M10 20V4M16 20v-7M22 20H2';
const ICON_CHAT = 'M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z';
const ICON_BELL = 'M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9M13.7 21a2 2 0 0 1-3.4 0';
const ICON_ARROW = 'M5 12h14M12 5l7 7-7 7';

function Ico({ d, size = 20, color = C.brand }: { d: string; size?: number; color?: string }) {
    return (
        <svg
            width={size}
            height={size}
            viewBox="0 0 24 24"
            fill="none"
            stroke={color}
            strokeWidth={2}
            strokeLinecap="round"
            strokeLinejoin="round"
            style={{ flexShrink: 0 }}
        >
            <path d={d} />
        </svg>
    );
}

export default function LandingPage() {
    return (
        <div style={{ minHeight: '100vh', background: BG, color: C.text }}>
            <Navbar />
            <Hero />
            <Features />
            <HowItWorks />
            <div id="security" />
            <Footer />
        </div>
    );
}

function Navbar() {
    return (
        <nav
            style={{
                height: 72,
                background: '#ffffff',
                borderBottom: `1px solid ${C.borderDefault}`,
                display: 'flex',
                alignItems: 'center',
                gap: 12,
                padding: '0 80px',
                boxSizing: 'border-box',
            }}
        >
            <Logo />
            <div style={{ flex: 1 }} />
            <a href="#features" style={navLink}>Tính năng</a>
            <a href="#how" style={navLink}>Cách hoạt động</a>
            <a href="#security" style={navLink}>Bảo mật</a>
            <Link to="/login" style={outlineBtn}>Đăng nhập</Link>
            <Link to="/register" style={solidBtn}>Đăng ký miễn phí</Link>
        </nav>
    );
}

function Hero() {
    return (
        <section style={{ display: 'flex', gap: 56, alignItems: 'center', padding: '72px 80px 88px', boxSizing: 'border-box' }}>
            <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 24 }}>
                <h1 style={{ fontSize: 52, fontWeight: 700, lineHeight: '60px', letterSpacing: -1.04, margin: 0 }}>
                    Quản lý tài chính thông minh với AI
                </h1>
                <p style={{ fontSize: 14, lineHeight: '22px', color: C.textSecondary, margin: 0 }}>
                    Kết nối tài khoản ngân hàng, xem rõ tiền đi đâu, kiểm soát nợ và hỏi AI bất cứ lúc nào. Mọi câu trả lời dựa trên dữ liệu của chính bạn.
                </p>
                <div style={{ display: 'flex', gap: 12 }}>
                    <Link to="/register" style={solidBtn}>
                        Đăng ký miễn phí <Ico d={ICON_ARROW} size={18} color="#ffffff" />
                    </Link>
                    <Link to="/login" style={outlineBtn}>Đăng nhập</Link>
                </div>
            </div>
            <DashboardMockup />
        </section>
    );
}

function DashboardMockup() {
    return (
        <div
            style={{
                width: 600,
                height: 430,
                flexShrink: 0,
                background: BG,
                border: `1px solid ${C.borderDefault}`,
                borderRadius: 12,
                overflow: 'hidden',
                display: 'flex',
            }}
        >
            <div
                style={{
                    width: 120,
                    background: '#ffffff',
                    borderRight: `1px solid ${C.borderDefault}`,
                    padding: 8,
                    display: 'flex',
                    flexDirection: 'column',
                    gap: 4,
                    fontSize: 8,
                    boxSizing: 'border-box',
                }}
            >
                <div style={{ fontWeight: 600, marginBottom: 8 }}>Finwise</div>
                {['Tổng quan', 'Tài khoản', 'Giao dịch', 'Phân tích', 'Trợ lý AI', 'Quản lý nợ', 'Cảnh báo'].map((n, i) => (
                    <div
                        key={n}
                        style={{
                            padding: '4px 6px',
                            borderRadius: 3,
                            color: i === 0 ? C.brand : C.textSecondary,
                            background: i === 0 ? C.brandSubtle : 'transparent',
                        }}
                    >
                        {n}
                    </div>
                ))}
            </div>

            <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column' }}>
                <div
                    style={{
                        height: 32,
                        background: '#ffffff',
                        borderBottom: `1px solid ${C.borderDefault}`,
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'flex-end',
                        padding: '0 16px',
                        fontSize: 8,
                        color: C.textSecondary,
                    }}
                >
                    Minh Anh
                </div>
                <div style={{ padding: 16, display: 'flex', flexDirection: 'column', gap: 12 }}>
                    <div style={{ fontSize: 14, fontWeight: 700 }}>Chào buổi sáng, Minh Anh</div>
                    <div style={{ display: 'flex', gap: 10 }}>
                        <div style={{ ...mockCard, width: 200 }}>
                            <div style={{ fontSize: 8, color: C.textSecondary }}>Tổng số dư</div>
                            <div style={{ fontFamily: 'ui-monospace, Consolas, monospace', fontSize: 18, fontWeight: 700, margin: '6px 0' }}>
                                49.230.000 đ
                            </div>
                            <div style={{ fontSize: 7, color: C.income }}>+5,2% so với tháng trước</div>
                        </div>
                        <div style={{ ...mockCard, width: 150 }}>
                            <div style={{ fontSize: 8, color: C.textSecondary, marginBottom: 6 }}>Chi tiêu tháng 11</div>
                            <Donut size={64} label="8,5tr" data={DEMO_DONUT} />
                        </div>
                        <div style={{ ...mockCard, flex: 1 }}>
                            <div style={{ fontSize: 8, color: C.textSecondary, marginBottom: 6 }}>Cảnh báo gần đây</div>
                            <div style={{ fontSize: 7, padding: '4px 6px', background: C.warningSubtle, borderRadius: 4, marginBottom: 4 }}>
                                Vượt ngân sách Ăn uống
                            </div>
                            <div style={{ fontSize: 7, padding: '4px 6px', background: C.brandSubtle, borderRadius: 4 }}>
                                Vay laptop đến hạn 15/11
                            </div>
                        </div>
                    </div>
                    <div style={{ ...mockCard, height: 180 }}>
                        <div style={{ fontSize: 8, color: C.textSecondary }}>Thu nhập và chi tiêu 6 tháng</div>
                        <div style={{ display: 'flex', alignItems: 'flex-end', gap: 14, height: 130, marginTop: 10 }}>
                            {[
                                [68, 29],
                                [60, 32],
                                [60, 30],
                                [70, 36],
                                [60, 30],
                                [60, 34],
                            ].map(([a, b], i) => (
                                <div key={i} style={{ display: 'flex', gap: 3, alignItems: 'flex-end', flex: 1 }}>
                                    <div style={{ width: 12, height: a, background: CHART[0], borderRadius: '2px 2px 0 0' }} />
                                    <div style={{ width: 12, height: b, background: CHART[1], borderRadius: '2px 2px 0 0' }} />
                                </div>
                            ))}
                        </div>
                    </div>
                </div>
            </div>
        </div>
    );
}

function Features() {
    return (
        <section
            id="features"
            style={{ background: '#ffffff', padding: '72px 80px', display: 'flex', flexDirection: 'column', gap: 32, boxSizing: 'border-box' }}
        >
            <h2 style={sectionTitle}>Một nơi để hiểu và điều khiển tiền của bạn</h2>
            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 20 }}>
                <FeatureCard bg={C.brandSubtle} icon={ICON_BANK} title="Kết nối ngân hàng" text="Liên kết an toàn qua Plaid, số dư và giao dịch tự cập nhật, không cần nhập tay.">
                    <Panel>
                        <BankRow name="Vietcombank" mask="****1234" badge="Đã đồng bộ" tone="income" />
                        <BankRow name="Techcombank" mask="****5678" badge="Đã đồng bộ" tone="income" />
                        <BankRow name="MB Bank" mask="****9012" badge="Cần kết nối lại" tone="warning" />
                    </Panel>
                </FeatureCard>

                <FeatureCard bg="#f0f2e7" icon={ICON_CHART} title="Phân tích chi tiêu" text="Biểu đồ theo danh mục và xu hướng giúp bạn thấy rõ thói quen chi tiêu.">
                    <Panel row>
                        <Donut size={128} label="8,5tr" data={DEMO_DONUT} />
                        <div style={{ flex: 1, display: 'flex', flexDirection: 'column', gap: 8, fontSize: 13 }}>
                            {CATS.map((c, i) => (
                                <div key={c.name} style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                                    <span style={{ width: 8, height: 8, borderRadius: 4, background: CHART[i] }} />
                                    <span style={{ flex: 1, color: C.textSecondary }}>{c.name}</span>
                                    <span style={{ fontFamily: 'ui-monospace, Consolas, monospace' }}>{c.amount}</span>
                                    <span style={{ width: 36, textAlign: 'right', color: C.textSecondary }}>{c.pct}%</span>
                                </div>
                            ))}
                        </div>
                    </Panel>
                </FeatureCard>

                <FeatureCard bg={C.aiSubtle} border icon={ICON_CHAT} title="AI tư vấn 24/7" text="Hỏi bằng tiếng Việt, nhận câu trả lời kèm nguồn và số liệu của bạn.">
                    <Panel>
                        <div style={{ alignSelf: 'flex-end', background: C.brandSubtle, padding: '8px 16px', borderRadius: 12, fontSize: 14 }}>
                            Tháng này tôi chi nhiều nhất vào đâu?
                        </div>
                        <div style={{ display: 'flex', gap: 12 }}>
                            <div style={{ width: 32, height: 32, borderRadius: 16, background: C.aiSubtle, flexShrink: 0 }} />
                            <div style={{ display: 'flex', flexDirection: 'column', gap: 8, fontSize: 14, flex: 1 }}>
                                <span>Ăn uống chiếm nhiều nhất: 3.200.000 đ, tức 38% tổng chi tháng 11.</span>
                                {CATS.slice(0, 3).map((c, i) => (
                                    <div key={c.name} style={{ display: 'flex', alignItems: 'center', gap: 12, fontSize: 13 }}>
                                        <span style={{ width: 76, color: C.textSecondary }}>{c.name}</span>
                                        <div style={{ width: 200, height: 8, background: C.disabledBg, borderRadius: 4, overflow: 'hidden' }}>
                                            <div style={{ width: `${[100, 56, 47][i]}%`, height: 8, background: CHART[i] }} />
                                        </div>
                                        <span style={{ fontFamily: 'ui-monospace, Consolas, monospace' }}>{c.amount}</span>
                                    </div>
                                ))}
                            </div>
                        </div>
                    </Panel>
                </FeatureCard>

                <FeatureCard bg={C.warningSubtle} icon={ICON_BELL} title="Cảnh báo thông minh" text="Báo khi vượt ngân sách, có giao dịch bất thường hoặc sắp đến hạn trả nợ.">
                    <Panel>
                        <div style={{ background: C.warningSubtle, borderRadius: 8, padding: 14, display: 'flex', flexDirection: 'column', gap: 10 }}>
                            <div style={{ fontSize: 13 }}>Ăn uống vượt ngân sách</div>
                            <div style={{ height: 6, background: C.warning, borderRadius: 3 }} />
                            <div style={{ display: 'flex', justifyContent: 'space-between', fontFamily: 'ui-monospace, Consolas, monospace', fontSize: 13 }}>
                                <span>3.200.000 / 3.000.000 đ</span>
                                <span style={{ color: C.warning }}>107%</span>
                            </div>
                        </div>
                        <div style={{ background: C.brandSubtle, borderRadius: 8, padding: '10px 14px', fontSize: 13 }}>
                            Vay laptop đến hạn 15/11 · 1.500.000 đ
                        </div>
                        <div style={{ background: C.expenseSubtle, borderRadius: 8, padding: '10px 14px', fontSize: 13 }}>
                            Giao dịch bất thường -5.000.000 đ tại ABC Store
                        </div>
                    </Panel>
                </FeatureCard>
            </div>
        </section>
    );
}

function FeatureCard({
    bg,
    border,
    icon,
    title,
    text,
    children,
}: {
    bg: string;
    border?: boolean;
    icon: string;
    title: string;
    text: string;
    children: ReactNode;
}) {
    return (
        <div
            style={{
                background: bg,
                border: border ? `1px solid ${C.borderDefault}` : 'none',
                borderRadius: 12,
                padding: 24,
                display: 'flex',
                flexDirection: 'column',
                gap: 16,
                minWidth: 0,
                boxSizing: 'border-box',
            }}
        >
            <div style={{ width: 40, height: 40, borderRadius: 20, background: '#ffffff', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                <Ico d={icon} />
            </div>
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                <h3 style={{ fontSize: 22, fontWeight: 600, lineHeight: '30px', margin: 0 }}>{title}</h3>
                <p style={{ fontSize: 14, lineHeight: '22px', color: C.textSecondary, margin: 0 }}>{text}</p>
            </div>
            {children}
        </div>
    );
}

function Panel({ children, row = false }: { children: ReactNode; row?: boolean }) {
    return (
        <div
            style={{
                background: '#ffffff',
                borderRadius: 12,
                height: 224,
                padding: '12px 16px',
                display: 'flex',
                flexDirection: row ? 'row' : 'column',
                justifyContent: 'center',
                alignItems: row ? 'center' : 'stretch',
                gap: row ? 32 : 8,
                boxSizing: 'border-box',
            }}
        >
            {children}
        </div>
    );
}

function BankRow({ name, mask, badge, tone }: { name: string; mask: string; badge: string; tone: 'income' | 'warning' }) {
    const bg = tone === 'income' ? C.incomeSubtle : C.warningSubtle;
    const fg = tone === 'income' ? C.income : C.warning;
    return (
        <div
            style={{
                display: 'flex',
                alignItems: 'center',
                gap: 12,
                padding: '12px 16px',
                border: `1px solid ${C.borderDefault}`,
                borderRadius: 8,
                background: C.pageBg,
            }}
        >
            <span style={{ flex: 1, fontSize: 14, fontWeight: 500 }}>{name}</span>
            <span style={{ fontSize: 13, color: '#726f65' }}>{mask}</span>
            <span style={{ fontSize: 12, fontWeight: 500, padding: '3px 8px', borderRadius: 6, background: bg, color: fg }}>{badge}</span>
        </div>
    );
}

function HowItWorks() {
    const steps = [
        { n: '01', t: 'Đăng ký tài khoản', d: 'Tạo tài khoản bằng email, mất chưa đến một phút.' },
        { n: '02', t: 'Kết nối ngân hàng', d: 'Liên kết tài khoản để Finwise tự đồng bộ giao dịch.' },
        { n: '03', t: 'Nhận tư vấn từ AI', d: 'Hỏi về chi tiêu, ngân sách, nợ và nhận gợi ý cụ thể.' },
    ];
    return (
        <section id="how" style={{ padding: '72px 80px', display: 'flex', flexDirection: 'column', gap: 32, boxSizing: 'border-box' }}>
            <h2 style={sectionTitle}>Ba bước để bắt đầu</h2>
            <div style={{ display: 'flex', gap: 32 }}>
                {steps.map((st) => (
                    <div key={st.n} style={{ flex: 1, borderTop: `2px solid ${C.border}`, paddingTop: 20, display: 'flex', flexDirection: 'column', gap: 12 }}>
                        <span style={{ fontFamily: 'ui-monospace, Consolas, monospace', fontWeight: 700, fontSize: 20, color: C.brand }}>{st.n}</span>
                        <h3 style={{ fontSize: 22, fontWeight: 600, lineHeight: '30px', margin: 0 }}>{st.t}</h3>
                        <p style={{ fontSize: 14, lineHeight: '22px', color: C.textSecondary, margin: 0 }}>{st.d}</p>
                    </div>
                ))}
            </div>
            <div
                style={{
                    background: C.brand,
                    borderRadius: 12,
                    padding: '40px 48px',
                    display: 'flex',
                    alignItems: 'center',
                    gap: 16,
                    color: '#ffffff',
                    boxSizing: 'border-box',
                }}
            >
                <div style={{ flex: 1, display: 'flex', flexDirection: 'column', gap: 4 }}>
                    <p style={{ fontSize: 22, fontWeight: 600, lineHeight: '30px', margin: 0 }}>Sẵn sàng hiểu rõ tiền của mình?</p>
                    <p style={{ fontSize: 14, lineHeight: '22px', margin: 0, opacity: 0.85 }}>Miễn phí cho tài khoản cá nhân.</p>
                </div>
                <Link to="/register" style={outlineBtn}>Đăng ký miễn phí</Link>
            </div>
        </section>
    );
}

function Footer() {
    return (
        <footer
            style={{
                background: '#ffffff',
                borderTop: `1px solid ${C.borderDefault}`,
                padding: '40px 80px',
                display: 'flex',
                flexDirection: 'column',
                gap: 24,
                boxSizing: 'border-box',
            }}
        >
            <div style={{ display: 'flex', alignItems: 'center', gap: 24 }}>
                <Logo />
                <div style={{ flex: 1 }} />
                <LegalLink document="terms" style={footerLink}>Điều khoản sử dụng</LegalLink>
                <LegalLink document="privacy" style={footerLink}>Chính sách bảo mật</LegalLink>
                <span style={footerLink}>Liên hệ</span>
            </div>
            <p style={{ fontSize: 12, lineHeight: '18px', color: '#726f65', margin: 0 }}>
                © 2026 Finwise · Đồ án tốt nghiệp "AI Chatbot RAG hỗ trợ quản lý và tư vấn tài chính" · VJU
            </p>
        </footer>
    );
}
