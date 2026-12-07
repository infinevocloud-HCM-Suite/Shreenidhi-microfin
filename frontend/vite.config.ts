import { defineConfig, loadEnv, type Plugin } from 'vite';
import react from '@vitejs/plugin-react';

function requireApiBaseUrl(apiBaseUrl: string | undefined): Plugin {
  return {
    name: 'require-vite-api-base-url',
    configResolved(config) {
      if (config.command === 'build' && (!apiBaseUrl || !apiBaseUrl.trim())) {
        throw new Error(
          'VITE_API_BASE_URL is required for production builds. Set it before running vite build.',
        );
      }
    },
  };
}

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  const apiBaseUrl = process.env.VITE_API_BASE_URL ?? env.VITE_API_BASE_URL;

  return {
    plugins: [react(), requireApiBaseUrl(apiBaseUrl)],
    server: {
      port: 5173,
      strictPort: true,
    },
  };
});
