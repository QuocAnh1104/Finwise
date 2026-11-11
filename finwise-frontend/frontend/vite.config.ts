import react from '@vitejs/plugin-react'
import { defineConfig, loadEnv } from 'vite'

// https://vite.dev/config/
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  // Backend Finwise (Spring Boot). FE gọi /api/v1/... cùng origin, Vite chuyển tiếp sang backend:
  // cookie refresh_token (SameSite=Strict, Path=/api/v1/auth) hoạt động mà không cần cấu hình CORS.
  const backend = env.VITE_BACKEND_URL || 'http://localhost:8080'
  return {
    plugins: [react()],
    server: {
      port: 5173,
      proxy: {
        '/api': { target: backend, changeOrigin: true },
        '/files': { target: backend, changeOrigin: true },
      },
    },
    preview: {
      port: 4173,
      proxy: {
        '/api': { target: backend, changeOrigin: true },
        '/files': { target: backend, changeOrigin: true },
      },
    },
  }
})
