import { useId, useState } from 'react';
import type { ReactNode } from 'react';
import { strongPassword } from '../account';
import { useText } from '../accountState';
import { BankIcon, IconBubble } from './bankingUi';
import { EyeOffIcon } from './authUi';
import { passwordLevel } from './authStyles';
import './account.css';

export function AccountTitle({ icon, children, small = false, tone = 'blue' }: {
    icon: string; children: ReactNode; small?: boolean; tone?: string;
}) {
    return <h2 className={`bank-inline g-title${small ? ' g-title-small' : ''}`}><IconBubble name={icon} tone={tone} size={small ? 28 : 32} />{children}</h2>;
}

export function AccountError({ error, retry }: { error: string; retry?: () => void }) {
    const tr = useText();
    return <div className="bank-actions g-error" role="alert"><span className="bank-error">{tr(error)}</span>
        {retry && <button type="button" className="bank-button" onClick={retry}>{tr('Tải lại', 'Retry')}</button>}
    </div>;
}

export function AccountField({ label, hint, children, wide = false }: { label: string; hint?: string; children: ReactNode; wide?: boolean }) {
    const tr = useText();
    return <label className={`g-field${wide ? ' g-field-wide' : ''}`}><span>{tr(label)}</span>{children}{hint && <small className="bank-muted">{tr(hint)}</small>}</label>;
}

export function AccountPassword({ label, value, onChange, next, placeholder, disabled }: {
    label: string; value: string; onChange: (value: string) => void; next?: boolean; placeholder?: string; disabled?: boolean;
}) {
    const [shown, setShown] = useState(false);
    const id = useId();
    const tr = useText();
    return <div className="g-field">
        <label htmlFor={id}>{tr(label)}</label>
        <div className="g-input-icon">
            <input id={id} type={shown ? 'text' : 'password'} autoComplete={next ? 'new-password' : 'current-password'} value={value}
                onChange={(event) => onChange(event.target.value)} placeholder={placeholder} disabled={disabled} />
            <button type="button" className="g-password-toggle" aria-pressed={shown} aria-controls={id}
                aria-label={shown ? tr('Ẩn mật khẩu', 'Hide password') : tr('Hiện mật khẩu', 'Show password')}
                onClick={() => setShown((visible) => !visible)}>
                <span aria-hidden="true">{shown ? <EyeOffIcon /> : <BankIcon name="gEye" />}</span>
            </button>
        </div>
    </div>;
}

export function AccountStrength({ value }: { value: string }) {
    const level = strongPassword(value) ? 3 : Math.min(2, passwordLevel(value));
    const tr = useText();
    if (!level) return null;
    const labels = [tr('Yếu', 'Weak'), tr('Trung bình', 'Fair'), tr('Mạnh', 'Strong')];
    return <div className="g-strength" data-level={level}>
        <div aria-hidden="true">{[1, 2, 3].map((segment) => <i key={segment} data-filled={segment <= level} />)}</div>
        <small>{tr('Độ mạnh', 'Strength')}: {labels[level - 1]}</small>
    </div>;
}

export function AccountSwitch({ label, checked, change, disabled }: { label: string; checked: boolean; change: (checked: boolean) => void; disabled?: boolean }) {
    const tr = useText();
    return <input className="f-switch" type="checkbox" role="switch" aria-label={tr(label)} checked={checked} disabled={disabled}
        onChange={(event) => change(event.target.checked)} />;
}
