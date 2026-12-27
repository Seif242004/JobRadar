import type { CareerField } from '@/api/common';

/** Examples in hints and samples, in the words of the field someone looks for work in. */
interface FieldWords {
  cvLede: string;
  cvNameHint: string;
  projectTools: string;
  toolsExample: string;
  skillGroup: string;
  skillsExample: string;
  headlineHint: string;
  linksHint: string;
  aboutMe: readonly string[];
}

const lede = (kinds: string) =>
  `Keep a polished one-page CV per kind of role (${kinds}) and one Main CV with everything. A job gets the one-page CV that fits it best.`;

export const fieldWords: Record<CareerField, FieldWords> = {
  TECH: {
    cvLede: lede('AI, Backend, Frontend'),
    cvNameHint: 'What it is for, like AI, Backend or Frontend.',
    projectTools: 'Built with',
    toolsExample: 'React, Spring Boot',
    skillGroup: 'Languages',
    skillsExample: 'Java, Python, SQL',
    headlineHint: 'One line, e.g. "Computer engineering student, backend and AI".',
    linksHint: 'One per line as Label | URL, e.g. GitHub | https://github.com/you',
    aboutMe: [
      'I interned at a telecom company as a backend developer',
      'Help me describe my graduation project',
      'Turn my course projects into bullets',
    ],
  },
  FINANCE: {
    cvLede: lede('Accounting, Audit, Financial analysis'),
    cvNameHint: 'What it is for, like Accounting, Audit or Financial analysis.',
    projectTools: 'Tools and methods',
    toolsExample: 'Excel, Power Query',
    skillGroup: 'Accounting',
    skillsExample: 'IFRS, Bank Reconciliation, VAT',
    headlineHint: 'One line, e.g. "Finance graduate, accounting and audit".',
    linksHint: 'One per line as Label | URL, e.g. LinkedIn | https://linkedin.com/in/you',
    aboutMe: [
      'I spent an audit season as an intern',
      'Help me describe my company valuation project',
      'Turn my bank training into bullets',
    ],
  },
  BUSINESS: {
    cvLede: lede('Marketing, HR, Supply chain'),
    cvNameHint: 'What it is for, like Marketing, HR or Supply chain.',
    projectTools: 'Tools and methods',
    toolsExample: 'Canva, Google Analytics',
    skillGroup: 'Marketing',
    skillsExample: 'Market Research, Meta Ads, Excel',
    headlineHint: 'One line, e.g. "Business graduate, marketing and events".',
    linksHint: 'One per line as Label | URL, e.g. LinkedIn | https://linkedin.com/in/you',
    aboutMe: [
      'I interned in the marketing team of a food company',
      'Help me describe my graduation project',
      'Turn my student club work into bullets',
    ],
  },
  MECHATRONICS: {
    cvLede: lede('Automation, Maintenance, Design'),
    cvNameHint: 'What it is for, like Automation, Maintenance or Design.',
    projectTools: 'Built with',
    toolsExample: 'Arduino, SolidWorks',
    skillGroup: 'Automation',
    skillsExample: 'PLC, TIA Portal, SCADA',
    headlineHint: 'One line, e.g. "Mechatronics graduate, automation and PLC".',
    linksHint: 'One per line as Label | URL, e.g. LinkedIn | https://linkedin.com/in/you',
    aboutMe: [
      'I trained in the maintenance team of a factory',
      'Help me describe my robotics graduation project',
      'Turn my course projects into bullets',
    ],
  },
};
