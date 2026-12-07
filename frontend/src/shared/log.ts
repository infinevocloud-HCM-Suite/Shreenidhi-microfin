const isDev = import.meta.env.DEV;

/** Safe dev-only logger; never log customer data, tokens, or request/response bodies. */
export const log = {
  debug(message: string, ...meta: unknown[]) {
    if (isDev) console.debug(message, ...meta);
  },
  info(message: string, ...meta: unknown[]) {
    if (isDev) console.info(message, ...meta);
  },
  warn(message: string, ...meta: unknown[]) {
    if (isDev) console.warn(message, ...meta);
  },
  error(message: string, ...meta: unknown[]) {
    if (isDev) console.error(message, ...meta);
  },
};
