/** The words of one part of the app, loaded with it (see en.ts). */
export const landing = {
  title: 'Fresh jobs, ranked against your CV',
  nav: 'JobRadar home',
  signIn: 'Sign in',
  tryDemo: 'Try the demo',
  createAccount: 'Create an account',
  openRadar: 'Open my radar',
  eyebrow: 'For students, graduates and people early in their career',
  heroTitle: 'Catch new jobs while the ink is still wet.',
  heroLede:
    'JobRadar reads job boards, company careers pages and Google for Jobs about every hour, scores each posting against your CV, and has you applying in the first few days, when your odds are best.',
  seeHow: 'See how it works',
  demoNote: 'The demo runs in your browser with sample jobs. No sign-up needed. See it as someone in:',
  demoAsLabel: 'Open the demo for a field',
  haveInvite: 'Have an invite code?',
  scopeLabel: 'A radar with three new matches near the centre',
  blips: [
    { title: 'Working student, Backend', place: 'Berlin', score: 92 },
    { title: 'Audit Associate', place: 'Cairo', score: 88 },
    { title: 'Junior Automation Engineer', place: '10th of Ramadan', score: 81 },
  ],
  facts: [
    {
      value: 'Job boards + careers pages',
      label: 'Greenhouse, Lever, Ashby, Workable, SmartRecruiters and more, in one list',
    },
    {
      value: 'Student filters',
      label: 'Internships, working-student roles and graduate programmes, by country',
    },
    { value: 'You approve every send', label: 'Nothing goes to an employer without your yes' },
  ],
  howTitle: 'How it works',
  howLede: 'Three steps, then it runs on its own every day.',
  how: [
    {
      title: 'Add your CV',
      body: 'Upload it or build it in a chat. JobRadar turns it into bullets you confirm.',
    },
    {
      title: 'Let the radar sweep',
      body: 'New postings are read on a schedule and scored. Top match means apply today.',
    },
    {
      title: 'Apply with a tailored CV',
      body: 'Tailor your CV to one job, approve the application and track the replies.',
    },
  ],
  insideTitle: 'What you can do inside',
  insideLede: 'Each part does one job. Pick where to start.',
  sections: [
    {
      to: '/',
      icon: 'radar',
      name: 'Radar',
      body: 'Today at a glance: the best new matches, closest to the centre.',
    },
    {
      to: '/matches',
      icon: 'filter',
      name: 'Matches',
      body: 'Every scored job, with filters for country, internships, working-student roles and level.',
    },
    {
      to: '/share',
      icon: 'plus',
      name: 'Add a job',
      body: 'Paste a LinkedIn, Wuzzuf or Bayt link, or track a whole careers page.',
    },
    {
      to: '/cv',
      icon: 'file',
      name: 'CV studio',
      body: 'Your bullets and the CV versions tailored to each job.',
    },
    {
      to: '/applications',
      icon: 'briefcase',
      name: 'Applications',
      body: 'The review queue, the tracker and follow-up reminders.',
    },
    {
      to: '/copilot',
      icon: 'chat',
      name: 'Copilot',
      body: 'Ask about your matches, or build your CV in a chat.',
    },
  ],
  open: 'Open {name}',
  ctaTitle: 'Ready to see your matches?',
  ctaLede: 'Open the demo now, or create a free account.',
  ctaLedeLive: 'Create a free account and add your CV. JobRadar scores every open posting against it.',
  ctaLedeInvite: 'Look around the demo with sample jobs, or sign up with an invite code.',
  footer: 'Built with Spring Boot microservices, React and an AI agent.',
  source: 'Source code on GitHub',
} as const;
