/**
 * Holds the signed-in session. Both tokens are kept in localStorage: the refresh token so a reload can
 * mint a new access token, and the access token so a reload within its 15 minutes need not. Every open
 * used to start by waiting for a new one. It adds nothing to what a script reading the storage could
 * already do with the refresh token beside it. React reads the session through useSyncExternalStore.
 */
const REFRESH_KEY = 'jobradar.refreshToken';
const ACCESS_KEY = 'jobradar.accessToken';
/** A token about to run out would only be refused on its way. */
const MIN_LEFT_MS = 60_000;

export interface Tokens {
  accessToken: string;
  refreshToken: string;
}

type Listener = () => void;

/** Undefined until first asked for: the demo gives its storage its own keys before that (storageScope). */
let accessToken: string | null | undefined;
const listeners = new Set<Listener>();
let version = 0;

function emit() {
  version += 1;
  listeners.forEach((l) => {
    l();
  });
}

function readRefresh(): string | null {
  try {
    return localStorage.getItem(REFRESH_KEY);
  } catch {
    return null;
  }
}

/** When a token stops being accepted, from its own payload; 0 when it cannot be read. */
function expiresAt(token: string): number {
  try {
    const payload = (token.split('.')[1] ?? '').replace(/-/g, '+').replace(/_/g, '/');
    const { exp } = JSON.parse(atob(payload)) as { exp?: unknown };
    return typeof exp === 'number' ? exp * 1000 : 0;
  } catch {
    return 0;
  }
}

function readAccess(): string | null {
  try {
    const kept = localStorage.getItem(ACCESS_KEY);
    return kept && localStorage.getItem(REFRESH_KEY) && expiresAt(kept) - Date.now() > MIN_LEFT_MS
      ? kept
      : null;
  } catch {
    return null;
  }
}

export const session = {
  get accessToken() {
    if (accessToken === undefined) accessToken = readAccess();
    return accessToken;
  },
  get refreshToken() {
    return readRefresh();
  },
  get isSignedIn() {
    return this.accessToken !== null;
  },
  set(tokens: Tokens) {
    accessToken = tokens.accessToken;
    try {
      localStorage.setItem(REFRESH_KEY, tokens.refreshToken);
      if (tokens.accessToken) localStorage.setItem(ACCESS_KEY, tokens.accessToken);
      else localStorage.removeItem(ACCESS_KEY);
    } catch {
      /* private mode: the session simply will not survive a reload */
    }
    emit();
  },
  clear() {
    accessToken = null;
    try {
      localStorage.removeItem(REFRESH_KEY);
      localStorage.removeItem(ACCESS_KEY);
    } catch {
      /* ignore */
    }
    emit();
  },
  subscribe(listener: Listener) {
    listeners.add(listener);
    return () => {
      listeners.delete(listener);
    };
  },
  snapshot() {
    return version;
  },
};
