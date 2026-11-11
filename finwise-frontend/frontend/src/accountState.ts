import { createContext, useContext } from 'react';
import { defaultPreferences } from './account';
import type { Preferences, UserProfile } from './account';
import { englishMessages } from './i18n';

type AccountState = {
    user: UserProfile | null; profileError: string; loading: boolean; preferences: Preferences;
    preferencesError: string; loadingPreferences: boolean; savingPreferences: boolean;
    reload: () => void; updateUser: (user: UserProfile) => void;
    savePreferences: (patch: Partial<Preferences>) => Promise<void>;
    applyChannels: (channels: { inApp: boolean; email: boolean }) => void;
};
export const AccountContext = createContext<AccountState>({
    user: null, profileError: '', loading: true, preferences: defaultPreferences, preferencesError: '', loadingPreferences: true, savingPreferences: false,
    reload: () => {}, updateUser: () => {}, savePreferences: async () => {}, applyChannels: () => {},
});
export const useAccount = () => useContext(AccountContext);
export type Translate = (vi: string, en?: string, ...values: unknown[]) => string;
export function useText(): Translate {
    const english = useAccount().preferences.language === 'en';
    return (vi, en, ...values) => {
        const key = vi.trim();
        const localized = english ? en ?? (Object.hasOwn(englishMessages, key)
            ? vi.replace(key, englishMessages[key]) : vi) : vi;
        return localized.replace(/\{(\d+)\}/g, (placeholder, index: string) =>
            Number(index) < values.length ? String(values[Number(index)]) : placeholder);
    };
}
