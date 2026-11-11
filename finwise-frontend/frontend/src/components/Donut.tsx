export function Donut({
    size,
    label,
    data,
    strokeWidth = 16,
}: {
    size: number;
    label?: string;
    data: { color: string; pct: number }[];
    strokeWidth?: number;
}) {
    const R = 50;
    const CIRC = 2 * Math.PI * R;
    const GAP = 3.5; // khoảng trắng giữa các phần

    let offset = GAP / 2;
    const segments: { color: string; length: number; offset: number }[] = [];
    for (const { color, pct } of data) {
        const full = (CIRC * pct) / 100;
        segments.push({ color, length: Math.max(full - GAP, 0), offset });
        offset += full;
    }
    return (
        <svg width={size} height={size} viewBox="0 0 120 120" style={{ display: 'block' }}>
            <g transform="rotate(-90 60 60)">
                {segments.map((segment, i) => (
                    <circle
                        key={i}
                        cx="60"
                        cy="60"
                        r={R}
                        fill="none"
                        stroke={segment.color}
                        strokeWidth={strokeWidth}
                        strokeDasharray={`${segment.length} ${CIRC}`}
                        strokeDashoffset={-segment.offset}
                    />
                ))}
            </g>
            {label && (
                <text
                    x="60"
                    y="66"
                    textAnchor="middle"
                    fontSize="14"
                    fontWeight="500"
                    fontFamily="'JetBrains Mono', ui-monospace, monospace"
                    fill="var(--text-primary)"
                >
                    {label}
                </text>
            )}
        </svg>
    );
}
