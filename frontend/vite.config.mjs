import { defineConfig } from 'vite';
export default defineConfig({
  base: './',
  server: {
    host: '127.0.0.1', port: 5173, strictPort: true, cors: false,
    proxy: { '/api/v1/health': {
      target: process.env.RM_DEV_PROXY_TARGET || 'http://127.0.0.1:8080',
      changeOrigin: false
    }}
  }
});
