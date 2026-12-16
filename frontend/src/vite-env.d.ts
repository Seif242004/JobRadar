/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** "true" runs the in-browser mock backend (demo mode). */
  readonly VITE_API_MOCK?: string;
  /** Absolute URL of the gateway's /api for a static build served from another host; empty means same origin. */
  readonly VITE_API_BASE_URL?: string;
  /** Path the app is served under, for example /JobRadar/ on GitHub Pages. */
  readonly VITE_BASE_PATH?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
