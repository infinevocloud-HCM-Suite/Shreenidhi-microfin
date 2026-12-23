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

function requireAppVersionCode(clientKind: string | undefined, versionCode: string | undefined): Plugin {
  return {
    name: 'require-vite-app-version-code',
    configResolved(config) {
      if (config.command === 'build' && clientKind === 'APP' && (!versionCode || !versionCode.trim())) {
        throw new Error(
          'VITE_APP_VERSION_CODE is required for app builds (VITE_CLIENT_KIND=APP). Set it before running vite build.',
        );
      }
    },
  };
}

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  const apiBaseUrl = process.env.VITE_API_BASE_URL ?? env.VITE_API_BASE_URL;
  const clientKind = process.env.VITE_CLIENT_KIND ?? env.VITE_CLIENT_KIND;
  const appVersionCode = process.env.VITE_APP_VERSION_CODE ?? env.VITE_APP_VERSION_CODE;

  return {
    plugins: [react(), requireApiBaseUrl(apiBaseUrl), requireAppVersionCode(clientKind, appVersionCode)],
    server: {
      port: 5173,
      strictPort: true,
    },
  };
});
