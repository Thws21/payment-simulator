import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: {
    host: '127.0.0.1', port: 5173, strictPort: true,
    proxy: {
      '/api': { target: process.env.V2_API_TARGET || 'http://127.0.0.1:8082' },
      '/ws': { target: process.env.V2_API_TARGET || 'http://127.0.0.1:8082', ws: true },
    },
  },
  test: { environment: 'jsdom', setupFiles: ['./src/test/setup.js'], restoreMocks: true },
});
