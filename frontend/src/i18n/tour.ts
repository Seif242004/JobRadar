/** The words of one part of the app, loaded with it (see en.ts). */
export const tour = {
  label: 'Guided tour',
  progress: 'Step {n} of {total}',
  skip: 'Skip tour',
  back: 'Back',
  next: 'Next',
  finish: 'Start using JobRadar',
  restart: 'Take the tour again',
  restartLede: 'A one-minute walk through the main parts of JobRadar.',
  steps: [
    {
      target: '',
      title: 'Welcome to JobRadar',
      body: 'This takes about a minute and shows where everything is. You can leave at any time with Escape.',
    },
    {
      target: 'radar',
      title: 'Radar: today at a glance',
      body: 'The best new jobs sit closest to the centre. Tap a dot to see the job and why it fits.',
    },
    {
      target: 'matches',
      title: 'Matches: every job, filtered your way',
      body: 'Use the Students quick pick for internships and working-student roles, then narrow by country, level and date.',
    },
    {
      target: 'add-job',
      title: 'Add a job from anywhere',
      body: 'Found something on LinkedIn, Wuzzuf or Bayt? Paste the link here and it gets scored like the rest.',
    },
    {
      target: 'cv',
      title: 'CV studio: score it, fix it, fit it',
      body: 'See what costs your CV points and fix it, then fit a version to each job you apply to.',
    },
    {
      target: 'applications',
      title: 'Applications: you approve every send',
      body: 'Queued applications wait here for your yes. The tracker keeps the replies and follow-ups.',
    },
    {
      target: 'copilot',
      title: 'Copilot: ask anything',
      body: 'Ask which jobs suit you best this week, or build your CV in a chat.',
    },
    {
      target: 'account',
      title: 'Your account menu',
      body: 'Settings, Help, the light or dark theme and Sign out live here. You can retake this tour from Help.',
    },
  ],
} as const;
