import { Capacitor } from '@capacitor/core';

/** Synchronously checks whether the app is running inside the native/Android shell (T-57 rule 3). */
export function isAppShell(
  isNativePlatform: boolean = Capacitor.isNativePlatform(),
  clientKind: string | undefined = import.meta.env.VITE_CLIENT_KIND,
): boolean {
  return isNativePlatform || clientKind === 'APP';
}
