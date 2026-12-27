import type { Plugin } from 'vite';
import { apiOrigin } from './csp';

/** The one font file every screen's first line of text needs. */
const FIRST_FONT = /^assets\/figtree-latin-wght-normal-.*\.woff2$/;

/**
 * Two hints in the built page's head. The text font is asked for with the page instead of after the
 * stylesheet and the first render, and the connection to the API (another host, asleep or far away) is
 * opened while the scripts still load.
 */
export function speedupsPlugin(apiBaseUrl: string | undefined): Plugin {
  let base = '/';
  return {
    name: 'jobradar-speedups',
    apply: 'build',
    configResolved(config) {
      base = config.base;
    },
    transformIndexHtml: {
      order: 'post',
      handler: (_html, { bundle }) => {
        const font = Object.keys(bundle ?? {}).find((name) => FIRST_FONT.test(name));
        const api = apiOrigin(apiBaseUrl);
        return [
          ...(font
            ? [
                {
                  tag: 'link',
                  attrs: {
                    rel: 'preload',
                    as: 'font',
                    type: 'font/woff2',
                    crossorigin: '',
                    href: `${base}${font}`,
                  },
                  injectTo: 'head' as const,
                },
              ]
            : []),
          ...(api
            ? [
                {
                  tag: 'link',
                  attrs: { rel: 'preconnect', href: api, crossorigin: '' },
                  injectTo: 'head' as const,
                },
              ]
            : []),
        ];
      },
    },
  };
}
