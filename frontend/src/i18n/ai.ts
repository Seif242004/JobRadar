/** What the AI may read, in words anyone can check: who gets it, what is sent, and what happens without it. */
export const ai = {
  title: 'AI and your CV',
  label: 'Let the AI read my CV',
  /** The one sentence at the switch: who, and what. */
  what: 'The lines of your CV (jobs, projects, skills, headline) then go to an AI model run by NVIDIA, a company in the US, to compare them with jobs and pick lines for a CV fitted to a job.',
  copilot: 'The Copilot can then read them too, with your city and education.',
  never:
    'Your name is not sent, and email addresses, phone numbers and LinkedIn or GitHub links are taken out first. A name or address you typed inside a line can still go.',
  /** From NVIDIA's notice on its free API: said beside every place that sends something. */
  logged:
    'NVIDIA logs what it receives and may use it to improve its products, AI models included. It asks for no confidential or personal data, so leave private things out.',
  off: 'Off: JobRadar compares your CV with jobs by the words they share, without AI. Matches can be less exact.',
  change:
    'You can change this at any time. Turning it off stops new sending; NVIDIA may keep what it already received under its own terms.',
  presses:
    'Buttons that say AI, such as Fit with AI, say what they send, and send nothing until you press them. Fit with AI then stays on until you turn it off.',
  /** The question on its card: who, what and what for, before the full text above. */
  short:
    'The lines of your CV would go to an AI model run by NVIDIA in the US, to compare them with jobs. NVIDIA logs what it receives and may use it to improve its products. Without it, JobRadar compares by shared words.',
  details: 'What exactly is sent',
  allow: 'Yes, let it read my CV',
  refuse: 'No, keep it off',
  more: 'You can change this under Settings, Privacy.',
  ask: 'May the AI read your CV?',
  saved: { on: 'The AI may read your CV now.', off: 'The AI no longer reads your CV.' },
  copilotOff:
    'The Copilot can’t see your CV. What you type here goes to the AI at NVIDIA, with your job search preferences, and NVIDIA logs it.',
  /** Why there is no AI answer (lib/noAnswer.ts); what was used instead follows it. */
  noAnswer: {
    notSetUp: 'JobRadar’s server has no key for an AI model. Whoever runs the server can add one.',
    busy: 'The AI model is too busy or slow right now.',
    limit: 'Today’s AI answers are used up. New ones come tomorrow.',
    noUse: 'The AI’s answer didn’t keep to the facts, so it isn’t used.',
    offline: 'JobRadar’s server can’t be reached right now.',
    refused: 'The AI can’t read this CV and job as they are.',
    failed: 'The AI didn’t answer this time.',
  },
  tryAgain: 'Try again',
} as const;
