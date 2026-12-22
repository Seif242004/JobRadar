import type { Plugin } from 'vite';

/**
 * The same content security policy as deploy/security-headers.conf, written into index.html at build
 * time. GitHub Pages cannot send response headers, so without this the live site had no policy at all.
 * A policy in a meta tag cannot set frame-ancestors; everything else applies.
 *
 * It allows scripts only from the site itself, so an injected script tag or event handler does not run
 * and cannot read the session from storage, and it lets the page talk only to itself and the API.
 */
export function contentSecurityPolicy(apiBaseUrl: string | undefined): string {
  const connect = ["'self'"];
  const api = apiOrigin(apiBaseUrl);
  if (api) connect.push(api);
  return [
    "default-src 'self'",
    "script-src 'self'",
    "style-src 'self' 'unsafe-inline'",
    "img-src 'self' data: blob:",
    "font-src 'self'",
    `connect-src ${connect.join(' ')}`,
    "worker-src 'self'",
    "manifest-src 'self'",
    "base-uri 'self'",
    "form-action 'self'",
    "object-src 'none'",
  ].join('; ');
}

/** The origin of VITE_API_BASE_URL, or null when the API is on the same origin (a relative /api). */
export function apiOrigin(apiBaseUrl: string | undefined): string | null {
  const value = apiBaseUrl?.trim();
  if (!value) return null;
  try {
    const url = new URL(value);
    return url.protocol === 'https:' || url.protocol === 'http:' ? url.origin : null;
  } catch {
    return null;
  }
}

/** Adds the policy to production builds only: the dev server needs inline scripts for hot reload. */
export function cspPlugin(apiBaseUrl: string | undefined): Plugin {
  return {
    name: 'jobradar-csp',
    apply: 'build',
    transformIndexHtml: () => [
      {
        tag: 'meta',
        attrs: { 'http-equiv': 'Content-Security-Policy', content: contentSecurityPolicy(apiBaseUrl) },
        injectTo: 'head-prepend',
      },
    ],
  };
}
