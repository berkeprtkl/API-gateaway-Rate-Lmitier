import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '.', '');
  const gatewayTarget = env.VITE_GATEWAY_TARGET || 'http://localhost:8080';

  return {
    plugins: [react(), tailwindcss()],
    server: {
      port: 5173,
      proxy: {
        '/admin': {
          target: gatewayTarget,
          changeOrigin: true,
        },
        '/api': {
          target: gatewayTarget,
          changeOrigin: true,
        },
      },
    },
  };
});
