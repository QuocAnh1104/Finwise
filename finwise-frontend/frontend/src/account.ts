export type UserProfile = {
    id: string; fullName: string; email: string; emailVerified?: boolean; phone?: string | null;
    dateOfBirth?: string | null; gender?: string | null; address?: string | null; avatarUrl?: string | null;
    currency: string; language?: string; createdAt: string; role: string;
};
export type ProfilePatch = Partial<Pick<UserProfile, 'fullName' | 'phone' | 'dateOfBirth' | 'gender' | 'address'>>;
export type Preferences = {
    theme: 'light' | 'dark'; language: 'vi' | 'en'; notifyInApp: boolean; notifyEmail: boolean; syncFrequency: '6h' | '12h';
};
export const defaultPreferences: Preferences = { theme: 'light', language: 'vi', notifyInApp: true, notifyEmail: false, syncFrequency: '6h' };
export type MfaMethod = 'email' | 'totp';
export type Security = { twoFactorEnabled: boolean; method: MfaMethod | null; backupCodesRemaining: number; passwordChangedAt?: string | null };
export type MfaSetup = { method: MfaMethod; secret?: string; qrCodeDataUrl?: string; resendAfterSeconds?: number };
export type Session = {
    id: string; device: string; browser: string; ip: string; location?: string; lastActiveAt: string; current: boolean;
};
export const strongPassword = (value: string) => value.length >= 8 && /[A-Z]/.test(value) && /\d/.test(value) && /[^A-Za-z0-9\s]/.test(value);
export const validPhone = (value: string) => /^\+?\d{9,15}$/.test(value);
export const avatarLimit = 2 * 1024 * 1024;
export const avatarTypes = ['image/jpeg', 'image/png'];
export function accountDisplayIdentity(user: Pick<UserProfile, 'fullName' | 'role'> | null) {
    const admin = user?.role === 'admin';
    const fullName = user?.fullName.trim() || (admin ? 'Quản trị viên' : '');
    const words = fullName.split(/\s+/);
    const lastWords = words.slice(-2);
    const roleName = admin && words.join(' ').toLocaleLowerCase('vi') === 'quản trị viên';
    const avatarWords = roleName ? words.slice(0, 2) : lastWords;
    return {
        name: admin ? fullName : lastWords.join(' '),
        initials: avatarWords.map((word) => word[0] ?? '').join('').toLocaleUpperCase('vi'),
    };
}
