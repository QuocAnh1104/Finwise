import { createContext, useContext } from 'react';

export const AlertBadgeContext = createContext<{ count: number; update: (count: number) => void; refresh: () => void }>({
    count: 0, update: () => {}, refresh: () => {},
});
export const useAlertBadge = () => useContext(AlertBadgeContext);
