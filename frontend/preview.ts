import type { Plugin } from 'vite';

const TITLE = 'JobRadar: fresh jobs that fit your CV';
const TEXT =
  'Reads careers pages and job boards every hour, scores each job against your CV and helps you apply while it is new. Free demo, no sign-up.';

/**
 * What a shared link looks like in WhatsApp, LinkedIn, Slack and the like: a picture, a title and a line.
 * They need full addresses, so the site's own is given at build time (VITE_SITE_URL); without one the
 * title and the text still work.
 */
export function previewPlugin(siteUrl: string | undefined): Plugin {
  const site = siteUrl?.trim().replace(/\/*$/, '/');
  const property = (name: string, content: string) => ({
    tag: 'meta',
    attrs: { property: name, content },
    injectTo: 'head' as const,
  });
  return {
    name: 'jobradar-preview',
    apply: 'build',
    transformIndexHtml: () => [
      property('og:type', 'website'),
      property('og:site_name', 'JobRadar'),
      property('og:title', TITLE),
      property('og:description', TEXT),
      ...(site
        ? [
            property('og:url', site),
            property('og:image', `${site}preview.png`),
            property('og:image:width', '1200'),
            property('og:image:height', '630'),
            property('og:image:alt', 'The JobRadar radar with new jobs on it'),
          ]
        : []),
      { tag: 'meta', attrs: { name: 'twitter:card', content: 'summary_large_image' }, injectTo: 'head' },
    ],
  };
}
