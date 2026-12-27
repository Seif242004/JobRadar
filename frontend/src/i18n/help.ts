/** The words of one part of the app, loaded with it (see en.ts). */
export const help = {
  title: 'How JobRadar works',
  lede: 'What each part does and what to do next.',
  flowTitle: 'The daily loop',
  flow: [
    {
      title: 'Jobs come in',
      body: 'Job boards, company careers pages and Google for Jobs are read about every hour. You can add any job yourself with Add a job.',
    },
    {
      title: 'Each job gets a score',
      body: 'It compares the job with your CV and with the jobs you kept or hid before. Top match means apply today, Good match means this week, Possible match means no rush.',
    },
    {
      title: 'You pick, it prepares',
      body: 'Open a match to see why it scored as it did, tailor your CV to it in CV studio, and queue the application.',
    },
    {
      title: 'You approve every send',
      body: 'Nothing goes out without your yes in the review queue. The tracker then keeps the follow-ups.',
    },
  ],
  pagesTitle: 'Where things are',
  pages: [
    {
      to: '/',
      name: 'Radar',
      body: 'Today at a glance: the best new matches and anything waiting on you.',
    },
    {
      to: '/matches',
      name: 'Matches',
      body: 'Every scored job, with filters for place, type, level and date.',
    },
    {
      to: '/share',
      name: 'Add a job',
      body: 'Paste a link or the text of any posting, including LinkedIn ones.',
    },
    { to: '/applications', name: 'Applications', body: 'The review queue, the tracker and follow-ups.' },
    { to: '/cv', name: 'CV studio', body: 'Your bullets, base CVs and the versions tailored to each job.' },
    { to: '/copilot', name: 'Copilot', body: 'Ask about your matches, or build your CV in a chat.' },
    {
      to: '/settings',
      name: 'Settings',
      body: 'Preferences, job sources, alerts, AI providers and your data.',
    },
  ],
  scoreTitle: 'What the score means',
  score: [
    {
      name: 'Closeness to your CV',
      body: 'How much the job’s wording overlaps with your confirmed CV bullets.',
    },
    {
      name: 'Like jobs you kept before',
      body: 'It learns from what you keep, apply to and hide. It starts neutral.',
    },
    {
      name: 'AI read of the posting',
      body: 'A language model reads the posting against your CV, when a provider is set up.',
    },
  ],
  shortcutsTitle: 'Keyboard shortcuts',
  shortcutsLede:
    'Press ? anywhere to come back here, or g, then a letter, to jump to a page. Shortcuts pause while you type in a field.',
  goTo: 'g then {key}',
  privacyTitle: 'Your data',
  privacy:
    'Your CV and applications stay in your account. You can download or delete everything under Settings, Privacy.',
} as const;
