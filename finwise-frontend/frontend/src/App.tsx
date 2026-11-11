import { lazy, Suspense } from 'react';
import { BrowserRouter, Routes, Route, Navigate, Outlet } from 'react-router-dom';
import LandingPage from './pages/LandingPage';
import RegisterPage from './pages/RegisterPage';
import LoginPage from './pages/LoginPage';
import TwoFactorPage from './pages/TwoFactorPage';
import ForgotPasswordPage from './pages/ForgotPasswordPage';
import ResetPasswordPage from './pages/ResetPasswordPage';
import VerifyEmailPage from './pages/VerifyEmailPage';
import LegalPage from './pages/LegalPage';
import DashboardPage from './pages/DashboardPage';
import AccountsPage from './pages/AccountsPage';
import AccountDetailPage from './pages/AccountDetailPage';
import ConnectPage from './pages/ConnectPage';
import TransactionsPage from './pages/TransactionsPage';
import AnalyticsPage from './pages/AnalyticsPage';
import ChatPage from './pages/ChatPage';
import DebtsPage from './pages/DebtsPage';
import DebtFormPage from './pages/DebtFormPage';
import DebtDetailPage from './pages/DebtDetailPage';
import DebtCalculatorPage from './pages/DebtCalculatorPage';
import DebtStrategyPage from './pages/DebtStrategyPage';
import { ChatProvider } from './ChatProvider';
import { AlertBadgeProvider } from './AlertBadgeProvider';
import NotificationsPage from './pages/NotificationsPage';
import AlertSettingsPage from './pages/AlertSettingsPage';
import ForecastPage from './pages/ForecastPage';
import { AccountProvider } from './AccountProvider';
import { USE_MOCK } from './api';
import { mockSignedOut } from './accountMock';
import ProfilePage from './pages/ProfilePage';
import SecurityPage from './pages/SecurityPage';
import DeleteAccountPage from './pages/DeleteAccountPage';
import SettingsPage from './pages/SettingsPage';

const AdminLayout = lazy(() => import('./pages/AdminLayout'));
const AdminOverviewPage = lazy(() => import('./pages/AdminOverviewPage'));
const AdminUsersPage = lazy(() => import('./pages/AdminUsersPage'));
const AdminRagPage = lazy(() => import('./pages/AdminRagPage'));
const AdminLogsPage = lazy(() => import('./pages/AdminLogsPage'));
const AdminChatbotConfigPage = lazy(() => import('./pages/AdminChatbotConfigPage'));

function PrivateArea() {
  if (USE_MOCK && mockSignedOut()) return <Navigate to="/login" replace />;
  return <ChatProvider><AlertBadgeProvider><Outlet /></AlertBadgeProvider></ChatProvider>;
}

export default function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/" element={<LandingPage />} />
        <Route path="/register" element={<RegisterPage />} />
        <Route path="/login" element={<LoginPage />} />
        <Route path="/2fa" element={<TwoFactorPage />} />
        <Route path="/forgot-password" element={<ForgotPasswordPage />} />
        <Route path="/reset-password" element={<ResetPasswordPage />} />
        <Route path="/verify-email" element={<VerifyEmailPage />} />
        <Route path="/legal/:document" element={<LegalPage />} />
        <Route element={<AccountProvider><Outlet /></AccountProvider>}>
          <Route element={<PrivateArea />}>
            <Route path="/dashboard" element={<DashboardPage />} />
            <Route path="/accounts" element={<AccountsPage />} />
            <Route path="/accounts/connect" element={<ConnectPage />} />
            <Route path="/accounts/:accountId" element={<AccountDetailPage />} />
            <Route path="/transactions" element={<TransactionsPage />} />
            <Route path="/transactions/:transactionId" element={<TransactionsPage />} />
            <Route path="/analytics" element={<AnalyticsPage />} />
            <Route path="/chat" element={<ChatPage />} />
            <Route path="/debts" element={<DebtsPage />} />
            <Route path="/debts/new" element={<DebtFormPage />} />
            <Route path="/debts/strategies" element={<DebtStrategyPage />} />
            <Route path="/debts/:debtId" element={<DebtDetailPage />} />
            <Route path="/debts/:debtId/edit" element={<DebtFormPage />} />
            <Route path="/debts/:debtId/calculate" element={<DebtCalculatorPage />} />
            <Route path="/alerts" element={<NotificationsPage />} />
            <Route path="/alert-settings" element={<AlertSettingsPage />} />
            <Route path="/forecast" element={<ForecastPage />} />
            <Route path="/profile" element={<ProfilePage />} />
            <Route path="/profile/security" element={<SecurityPage />} />
            <Route path="/profile/delete" element={<DeleteAccountPage />} />
            <Route path="/settings" element={<SettingsPage />} />
          </Route>
          <Route path="/admin" element={<Suspense fallback={<p role="status">Đang tải khu quản trị…</p>}><AdminLayout /></Suspense>}>
            <Route index element={<AdminOverviewPage />} />
            <Route path="users" element={<AdminUsersPage />} />
            <Route path="rag" element={<AdminRagPage />} />
            <Route path="logs" element={<AdminLogsPage />} />
            <Route path="chatbot-config" element={<AdminChatbotConfigPage />} />
          </Route>
        </Route>
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </BrowserRouter>
  );
}
