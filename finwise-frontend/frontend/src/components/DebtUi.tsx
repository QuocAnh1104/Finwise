import { useText } from '../accountState';
import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { BankIcon, IconBubble } from './bankingUi';
import './debts.css';

export function DebtHeading({ title, subtitle, back, children }: { title: string; subtitle?: string; back?: { to: string; label: string; icon?: string }; children?: ReactNode }) {
    const tr = useText();
    return <>
        {back && <Link className="bank-text-link e-back" to={back.to}><BankIcon name={back.icon ?? 'eBack'} />{tr(back.label)}</Link>}
        <header className="bank-heading bank-between e-heading">
            <div><h1>{title}</h1>{subtitle && <p>{tr(subtitle)}</p>}</div>
            {children && <div className="bank-actions">{children}</div>}
        </header>
    </>;
}

export function DebtTitle({ icon, children, small = false }: { icon: string; children: ReactNode; small?: boolean }) {
    return <h2 className={`bank-inline e-title${small ? ' e-title-small' : ''}`}><IconBubble name={icon} size={small ? 28 : 32} />{children}</h2>;
}

export function DebtProgress({ value }: { value: number }) {
    const tr = useText();
    const percent = Math.min(100, Math.max(0, value));
    return <div className="e-progress" role="progressbar" aria-label={tr("Tỷ lệ đã trả")} aria-valuenow={percent} aria-valuemin={0} aria-valuemax={100}>
        <span style={{ width: `${percent}%` }} />
    </div>;
}

export function DebtFields({ rows }: { rows: [ReactNode, ReactNode][] }) {
    const tr = useText();
    return <dl className="e-fields">{rows.map(([label, value], i) => <div key={i}><dt>{typeof label === 'string' ? tr(label) : label}</dt><dd>{value}</dd></div>)}</dl>;
}

export function DebtError({ error, retry }: { error: string; retry?: () => void }) {
    const tr = useText();
    return <div className="bank-inline e-error" role="alert"><span className="bank-error">{tr(error)}</span>
        {retry && <button className="bank-button" onClick={retry}>{tr("Tải lại")}</button>}
    </div>;
}

export function DebtTable({ headings, rows }: { headings: string[]; rows: { id: string; cells: ReactNode[] }[] }) {
    const tr = useText();
    return <div className="e-table-scroll"><table className="e-table"><thead><tr>{headings.map((heading) => <th key={heading}>{tr(heading)}</th>)}</tr></thead>
        <tbody>{rows.map((row) => <tr key={row.id}>{row.cells.map((cell, i) => <td key={i}>{cell}</td>)}</tr>)}</tbody>
    </table></div>;
}

export function AmountInput({ value, onChange, ...props }: {
    value: string; onChange: (value: string) => void; id?: string; placeholder?: string; disabled?: boolean; 'aria-invalid'?: boolean;
}) {
    return <input {...props} type="text" inputMode="numeric" value={value ? Number(value).toLocaleString('vi-VN') : ''}
        onChange={(event) => onChange(event.target.value.replace(/[^0-9]/g, '').slice(0, 15))} />;
}
