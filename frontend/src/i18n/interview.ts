/** The words of one part of the app, loaded with it (see en.ts). */
export const interview = {
  title: 'Get ready for the interview',
  menu: 'Practise the interview',
  lede: 'Made from this job and your CV, {cv}. Nothing leaves this device.',
  ledeNoCv: 'Made from this job. Add a one-page CV in CV studio to practise your own work too.',
  ready: '{n} of {of} ready',
  practise: 'Practise one at a time',
  again: 'Go through them all again',
  backToList: 'All questions',
  show: 'Show what to cover',
  next: 'Next question',
  gotIt: 'I can answer this',
  markReady: 'Ready: {question}',
  timer: 'Say it out loud. Two minutes is long enough.',
  time: '{time} so far',
  done: 'You have an answer for every question.',
  copilot: 'Ask the copilot for more',
  groups: {
    you: 'About you',
    cv: 'About your CV',
    job: 'About the job’s own list',
    field: 'What this work is about',
  },
  askTitle: 'Ask them',
  askLede: 'Pick two. Leave out whatever they have already answered.',
  dayTitle: 'On the day',
  yourLine: 'From your CV: “{line}”',
  you: {
    aboutYou: 'Tell me about yourself.',
    aboutYouCover:
      'Three sentences: who you are, the work that fits this job best, and why you want this role.',
    aboutYouWho: 'Start with: “I’m {who}.”',
    why: 'Why do you want to work at {company}?',
    whyNoCompany: 'Why do you want this job?',
    whyCover:
      'One thing they do that you looked up yourself, and how the work you have done fits it. Leave out praise that fits any company.',
    wrong: 'Tell me about something that went wrong.',
    wrongCover:
      'Pick something real. Say what your part in it was, what you did about it, and what you do differently since.',
    pay: 'What pay do you expect?',
    payCover:
      'Look up what this role pays in Egypt first, and give a range you would take. You can also ask what they have set aside for it.',
    payGiven: 'The job says {pay}. Know the lowest figure you would take before you go in.',
  },
  cv: {
    line: 'Tell me about this: “{line}”',
    lineCover: 'What the problem was, what you did yourself, and what came of it.',
    lineNumber: 'Have a number ready: how many, how often or how much faster.',
  },
  job: {
    have: 'How have you used {skill}?',
    haveCover: 'Name one place you used it, what for, and one thing that was hard about it.',
    haveNoLine: 'Your CV lists it without an example, so have one ready.',
    missing: 'The job asks for {skills}. How much do you know?',
    missingCover:
      'Your CV does not show it, so say so plainly. Then name the closest thing you have done and how you would learn the rest.',
  },
  ask: [
    'What would a good first three months in this role look like?',
    'Who would I work with every day, and who checks my work?',
    'What is the team busiest with right now?',
    'What did the last person who did well in this role do differently?',
    'What happens after today, and when will I hear from you?',
  ],
  day: [
    'Open the CV you sent them, and read every line as if you had to explain it.',
    'Check the time, and the address or the call link, the evening before.',
    'For a call, test the sound, the camera and the internet where you will sit.',
    'Write down the names of the people you meet, for your thank-you message.',
  ],
} as const;
