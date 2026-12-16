import { describe, expect, it } from 'vitest';
import routerSource from '@/app/router.tsx?raw';
import manifestSource from '../../public/manifest.webmanifest?raw';

/** Keeps the installable app honest: the share sheet lands on a real route and every icon exists. */
interface Manifest {
  start_url: string;
  scope: string;
  icons: { src: string; sizes: string; purpose?: string }[];
  share_target: { action: string; method: string; params: Record<string, string> };
}
const manifest = JSON.parse(manifestSource) as Manifest;
const publicFiles = Object.keys(import.meta.glob('../../public/**/*.{png,svg}', { query: '?url' })).map((p) =>
  p.replace('../../public/', ''),
);

describe('web app manifest', () => {
  it('uses relative URLs so it works under the GitHub Pages sub-path', () => {
    for (const u of [manifest.start_url, manifest.scope, manifest.share_target.action]) {
      expect(u.startsWith('./')).toBe(true);
    }
  });

  it('points every icon at a file and has a 512px maskable icon', () => {
    for (const icon of manifest.icons) expect(publicFiles).toContain(icon.src);
    expect(manifest.icons.some((i) => i.sizes === '512x512' && i.purpose === 'maskable')).toBe(true);
  });

  it('shares to the /share route with GET title, text and url', () => {
    expect(manifest.share_target.method).toBe('GET');
    expect(Object.keys(manifest.share_target.params).sort()).toEqual(['text', 'title', 'url']);
    expect(routerSource).toContain(`path: '${manifest.share_target.action.slice(2)}'`);
  });
});
