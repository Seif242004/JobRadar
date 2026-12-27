/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** "true" runs the in-browser mock backend (demo mode). */
  readonly VITE_API_MOCK?: string;
  /** Absolute URL of the gateway's /api for a static build served from another host; empty means same origin. */
  readonly VITE_API_BASE_URL?: string;
  /** Path the app is served under, for example /JobRadar/ on GitHub Pages. */
  readonly VITE_BASE_PATH?: string;
  /** Path of the read-only demo site (a mock-mode build) that the real site links to, e.g. /JobRadar/demo/. */
  readonly VITE_DEMO_URL?: string;
  /** "true" in the demo site's own build: its browser storage is kept apart from the real site's. */
  readonly VITE_DEMO_SITE?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}

/** See shape.ts. */
declare const __KEPT_SHAPE__: string;
