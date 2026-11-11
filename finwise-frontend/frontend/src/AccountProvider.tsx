import { useEffect, useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { apiGet, apiPatch } from './api';
import { defaultPreferences } from './account';
import type { Preferences, UserProfile } from './account';
import { AccountContext } from './accountState';

export function AccountProvider({ children }: { children: ReactNode }) {
    const [user, setUser] = useState<UserProfile | null>(null);
    const [profileError, setProfileError] = useState('');
    const [loading, setLoading] = useState(true);
    const [preferences, setPreferences] = useState(defaultPreferences);
    const [preferencesError, setPreferencesError] = useState('');
    const [loadingPreferences, setLoadingPreferences] = useState(true);
    const [savingPreferences, setSavingPreferences] = useState(false);
    const [revision, setRevision] = useState(0);
    const saving = useRef(false);
    useEffect(() => {
        let active = true;
        apiGet('/me').then(({ status, body }) => {
            if (!active) return;
            if (status !== 200 || !body?.data?.user) throw new Error(body?.error?.message ?? 'Không tải được hồ sơ.');
            setUser(body.data.user);
            setProfileError('');
        }).catch((error: Error) => { if (active) setProfileError(error.message); })
            .finally(() => { if (active) setLoading(false); });
        apiGet('/me/preferences').then(({ status, body }) => {
            if (!active) return;
            if (status !== 200 || !body?.data) throw new Error(body?.error?.message ?? 'Không tải được cài đặt.');
            setPreferences(body.data);
            setPreferencesError('');
        }).catch((error: Error) => { if (active) setPreferencesError(error.message); })
            .finally(() => { if (active) setLoadingPreferences(false); });
        return () => { active = false; };
    }, [revision]);

    useEffect(() => {
        const html = document.documentElement;
        html.dataset.theme = preferences.theme;
        html.lang = preferences.language;
        return () => { delete html.dataset.theme; html.lang = 'vi'; };
    }, [preferences.theme, preferences.language]);

    async function savePreferences(patch: Partial<Preferences>) {
        if (saving.current || loadingPreferences) return;
        saving.current = true;
        const previous = preferences;
        setSavingPreferences(true);
        setPreferences({ ...preferences, ...patch });
        try {
            const { status, body } = await apiPatch('/me/preferences', patch);
            if (status !== 200 || !body?.data) throw new Error(body?.error?.message ?? 'Không lưu được cài đặt.');
            setPreferences(body.data);
        } catch (error) {
            setPreferences(previous);
            throw error;
        } finally {
            setSavingPreferences(false);
            saving.current = false;
        }
    }

    return <AccountContext.Provider value={{
        user, profileError, loading, preferences, preferencesError, loadingPreferences, savingPreferences,
        reload: () => { setLoading(true); setLoadingPreferences(true); setProfileError(''); setPreferencesError(''); setRevision((n) => n + 1); },
        updateUser: setUser, savePreferences,
        applyChannels: ({ inApp, email }) => setPreferences((current) => ({ ...current, notifyInApp: inApp, notifyEmail: email })),
    }}>{children}</AccountContext.Provider>;
}
