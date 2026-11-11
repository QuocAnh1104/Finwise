export type PlaidMetadata = {
    institution: { institution_id: string; name: string } | null;
    accounts: { id: string; name: string; mask: string | null; type: string; subtype: string | null }[];
};

type PlaidLink = { open: () => void; destroy: () => void };
type PlaidSdk = { create: (options: {
    token: string;
    onSuccess: (token: string, metadata: PlaidMetadata) => void;
    onExit: () => void;
}) => PlaidLink };

let loading: Promise<PlaidSdk> | undefined;
export function loadPlaid() {
    const browser = window as Window & { Plaid?: PlaidSdk };
    if (browser.Plaid) return Promise.resolve(browser.Plaid);
    loading ??= new Promise<PlaidSdk>((resolve, reject) => {
        const script = document.createElement('script');
        script.src = 'https://cdn.plaid.com/link/v2/stable/link-initialize.js';
        script.async = true;
        const fail = () => { script.remove(); reject(new Error('Không tải được Plaid. Vui lòng thử lại.')); };
        script.onload = () => { if (browser.Plaid) resolve(browser.Plaid); else fail(); };
        script.onerror = fail;
        document.head.appendChild(script);
    }).catch((error: unknown) => {
        loading = undefined;
        throw error;
    });
    return loading;
}
