import type { CSSProperties, ReactNode } from 'react';

export function LegalLink({ document, children, className, style }: {
    document: 'terms' | 'privacy'; children: ReactNode; className?: string; style?: CSSProperties;
}) {
    const url: unknown = document === 'terms' ? import.meta.env.VITE_TERMS_URL : import.meta.env.VITE_PRIVACY_URL;
    const href = typeof url === 'string' && /^https:\/\//i.test(url) ? url : `/legal/${document}`;
    return <a href={href} target="_blank" rel="noopener noreferrer" className={className} style={style}>{children}</a>;
}
