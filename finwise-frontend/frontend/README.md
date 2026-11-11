# Finwise — Frontend

React 19 + Vite. Kết nối với backend `finwise-backend` (Spring Boot) qua proxy của Vite.

## Chạy cùng backend

1. Chạy backend (thư mục `../../finwise-backend`): `.\mvnw.cmd spring-boot:run` → `http://localhost:8080`
2. Chạy frontend:
   ```powershell
   npm install
   npm run dev      # http://localhost:5173
   ```
3. Đăng nhập: `minhanh@gmail.com` / `Finwise@2026` (người dùng) hoặc `admin@finwise.app` / `Admin@2026` (quản trị).

Cấu hình trong `.env.development`:

| Biến | Ý nghĩa |
|---|---|
| `VITE_USE_MOCK` | `false` = gọi backend thật; `true` = dữ liệu giả của FE |
| `VITE_API_BASE_URL` | Mặc định `/api/v1` (cùng origin, Vite chuyển tiếp sang backend) |
| `VITE_BACKEND_URL` | Địa chỉ backend cho proxy, mặc định `http://localhost:8080` |

FE gọi `/api/v1/...` trên cùng origin, `vite.config.ts` chuyển tiếp `/api` và `/files` sang backend, nên cookie
`refresh_token` (HttpOnly, SameSite=Strict) hoạt động mà không cần CORS. Khi deploy, đặt FE và backend sau cùng một domain
(reverse proxy) hoặc đặt `VITE_API_BASE_URL` trỏ tới backend và cấu hình `CORS_ORIGINS` + `COOKIE_SECURE=true` ở backend.

## Kết nối ngân hàng (Plaid Sandbox)

Trang **Tài khoản → Kết nối mới** mở cửa sổ Plaid Link thật. Chọn một ngân hàng sandbox (ví dụ *Tartan Bank*) và đăng nhập
bằng `user_good` / `pass_good` (hoặc `user_transactions_dynamic` / mật khẩu bất kỳ để có nhiều giao dịch hơn).

## Email khi phát triển

Backend chưa cấu hình SMTP thì in email (link xác thực, đặt lại mật khẩu, mã 2FA) ra log của backend, dòng `[DEV MAIL]`.

---

# React + TypeScript + Vite

This template provides a minimal setup to get React working in Vite with HMR and some ESLint rules.

Currently, two official plugins are available:

- [@vitejs/plugin-react](https://github.com/vitejs/vite-plugin-react/blob/main/packages/plugin-react) uses [Oxc](https://oxc.rs)
- [@vitejs/plugin-react-swc](https://github.com/vitejs/vite-plugin-react/blob/main/packages/plugin-react-swc) uses [SWC](https://swc.rs/)

## React Compiler

The React Compiler is not enabled on this template because of its impact on dev & build performances. To add it, see [this documentation](https://react.dev/learn/react-compiler/installation).

## Expanding the ESLint configuration

If you are developing a production application, we recommend updating the configuration to enable type-aware lint rules:

```js
export default defineConfig([
  globalIgnores(['dist']),
  {
    files: ['**/*.{ts,tsx}'],
    extends: [
      // Other configs...

      // Remove tseslint.configs.recommended and replace with this
      tseslint.configs.recommendedTypeChecked,
      // Alternatively, use this for stricter rules
      tseslint.configs.strictTypeChecked,
      // Optionally, add this for stylistic rules
      tseslint.configs.stylisticTypeChecked,

      // Other configs...
    ],
    languageOptions: {
      parserOptions: {
        project: ['./tsconfig.node.json', './tsconfig.app.json'],
        tsconfigRootDir: import.meta.dirname,
      },
      // other options...
    },
  },
])

```

You can also install [eslint-plugin-react-x](https://npmx.dev/package/eslint-plugin-react-x) and [eslint-plugin-react-dom](https://npmx.dev/package/eslint-plugin-react-dom) for React-specific lint rules:

```js
// eslint.config.js
import reactX from 'eslint-plugin-react-x'
import reactDom from 'eslint-plugin-react-dom'

export default defineConfig([
  globalIgnores(['dist']),
  {
    files: ['**/*.{ts,tsx}'],
    extends: [
      // Other configs...
      // Enable lint rules for React
      reactX.configs['recommended-typescript'],
      // Enable lint rules for React DOM
      reactDom.configs.recommended,
    ],
    languageOptions: {
      parserOptions: {
        project: ['./tsconfig.node.json', './tsconfig.app.json'],
        tsconfigRootDir: import.meta.dirname,
      },
      // other options...
    },
  },
])

```
