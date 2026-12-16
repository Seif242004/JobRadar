/**
 * Holds the signed-in session. The access token lives only in memory (a page reload or an XSS
 * read of storage cannot lift it); the refresh token is kept in localStorage so a reload can
 * mint a new access token. React reads the session through useSyncExternalStore.
 */
const REFRESH_KEY = 'jobradar.refreshToken';

export interface Tokens {
  accessToken: string;
  refreshToken: string;
}

type Listener = () => void;

let accessToken: string | null = null;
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

export const session = {
  get accessToken() {
    return accessToken;
  },
  get refreshToken() {
    return readRefresh();
  },
  get isSignedIn() {
    return accessToken !== null;
  },
  set(tokens: Tokens) {
    accessToken = tokens.accessToken;
    try {
      localStorage.setItem(REFRESH_KEY, tokens.refreshToken);
    } catch {
      /* private mode: the session simply will not survive a reload */
    }
    emit();
  },
  clear() {
    accessToken = null;
    try {
      localStorage.removeItem(REFRESH_KEY);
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
