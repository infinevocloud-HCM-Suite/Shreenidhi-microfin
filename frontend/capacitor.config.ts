import type { CapacitorConfig } from '@capacitor/cli';

// T-30 rule 21: same app id and name as the legacy app (fe-main/capacitor.config.json:2-4), HTTPS only
// (plain HTTP is never allowed, N2), API calls over fetch + CORS (CapacitorHttp stays off). Edge-to-edge
// margins and system bars as legacy, for T-06's bottom bar.
const config: CapacitorConfig = {
  appId: 'com.ashtsiddhi.shreenidhifinance',
  appName: 'Shreenidhi Finance',
  webDir: 'dist-app',
  server: {
    androidScheme: 'https',
  },
  android: {
    adjustMarginsForEdgeToEdge: 'force',
  },
  plugins: {
    SystemBars: {
      insetsHandling: 'css',
      style: 'LIGHT',
    },
  },
};

export default config;
