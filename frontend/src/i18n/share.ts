/** The words of one part of the app, loaded with it (see en.ts). */
export const share = {
  title: 'Add a job',
  lede: 'Paste a link to any job post or careers page, or share it straight from LinkedIn, Wuzzuf or Bayt.',
  link: 'Link to the job',
  linkHint: 'For example a LinkedIn, Wuzzuf, Bayt or company careers page.',
  text: 'Job description',
  textHint: 'Paste the whole post. JobRadar reads the title, company, location and deadline from it.',
  textInstead: 'Paste the text instead',
  linkInstead: 'Use a link instead',
  unreadableHost:
    '{site} does not let apps read its pages, so paste the job description below. JobRadar keeps your link as the apply link.',
  unreadable:
    'JobRadar could not read a job from that page. Paste the description below and it will keep your link.',
  unreachable: 'That page did not answer. Check the link, or paste the description below.',
  jobTitle: 'Job title (optional)',
  company: 'Company (optional)',
  paste: 'Paste',
  pasteBlocked: 'This browser did not allow reading what you copied. Hold the box and choose Paste.',
  pasteEmpty: 'Nothing copied yet. Copy the link of a job first.',
  save: 'Add to my radar',
  saving: 'Adding…',
  saved: 'Added to your radar.',
  needSomething: 'Paste a link or the job description.',
  badLink: 'That does not look like a web link. It should start with https://',
  bookmarkletTitle: 'Save jobs from your computer',
  bookmarkletBody:
    'Drag this button to your bookmarks bar. On any job page, click it to add that job to JobRadar.',
  bookmarklet: 'Save to JobRadar',
} as const;
