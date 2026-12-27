/**
 * A short port of matching-service's PostingFacets, so mock mode filters the way the server does.
 * Same order of rules: title first, then the structured fields, then the text.
 */

const WORKING_STUDENT =
  /working[- ]student|werkstudent|student (assistant|worker|job|position)|part[- ]time student/;
const INTERNSHIP = /\bintern(ship)?s?\b|\btrainee\b|summer training/;
const GRADUATE_PROGRAM =
  /graduate (program|programme|scheme|trainee)|grad program|new grad program|management trainee|rotational (program|programme)|(early careers?|leadership|talent) (program|programme)/;
const PART_TIME = /\bpart[ _-]?time\b/;
const CONTRACT = /\b(contract|contractor|freelance|freelancer|temporary)\b/;
const LEAD = /\b(lead|principal|staff|head of|manager|director|architect)\b/;
const SENIOR = /\b(senior|sr\.?)\b/;
const MID = /\b(mid[- ]?level|intermediate)\b|\b(ii|iii)\b/;
const ENTRY = /entry[- ]level|\bgraduates?\b|\bfresh(er| grad(uate)?s?)?\b|new grad/;
const JUNIOR = /\b(junior|jr\.?)\b/;
const FOR_STUDENTS = /\bstudents?\b|undergraduate|final[- ]year|currently enrolled|enrolled (in|at)/;
const FIELDS: [string, RegExp][] = [
  ['FINANCE', /financ|account(ant|ing)|audit|treasury|payroll|\btax\b/],
  ['MECHATRONICS', /mechatronic|mechanical|electrical|\bplc\b|maintenance|^automation engineer/],
  ['SECURITY', /secur|cyber|penetration|appsec/],
  ['DATA_AI', /\bdata\b|machine learning|\bml\b|\bai\b|\bnlp\b|computer vision|analytics|scientist|\bllm/],
  ['QA', /\bqa\b|quality (assurance|engineer)|\btest(er|ing)?\b/],
  ['INFRA', /devops|\bsre\b|cloud|platform engineer|infrastructure/],
  ['DESIGN', /design|\bux\b|\bui\b/],
  ['PRODUCT', /product (manager|owner|analyst)|project manager/],
  [
    'SOFTWARE',
    /software|developer|engineer|programmer|backend|frontend|full[- ]?stack|mobile|react|java|python/,
  ],
];
const SALARY =
  /(?:egp|eur|usd|aed|sar|€|\$)\s?\d{1,3}(?:[,.]\d{3})*\s?k?(?:\s?(?:-|–|to)\s?(?:egp|eur|usd|€|\$)?\s?\d{1,3}(?:[,.]\d{3})*\s?k?)?(?:\s?(?:per|a|\/)\s?(?:month|year|hour))?/i;
const COUNTRIES: [string, string][] = [
  ['egypt', 'Egypt'],
  ['cairo', 'Egypt'],
  ['giza', 'Egypt'],
  ['alexandria', 'Egypt'],
  ['germany', 'Germany'],
  ['berlin', 'Germany'],
  ['munich', 'Germany'],
  ['hamburg', 'Germany'],
  ['netherlands', 'Netherlands'],
  ['amsterdam', 'Netherlands'],
  ['dubai', 'United Arab Emirates'],
  ['uae', 'United Arab Emirates'],
  ['riyadh', 'Saudi Arabia'],
  ['saudi', 'Saudi Arabia'],
  ['london', 'United Kingdom'],
];

export interface Facets {
  kind: string;
  seniority: string;
  field: string;
  forStudents: boolean;
  salary: string | null;
  country: string | null;
}

export function facetsOf(p: {
  title: string;
  description?: string | null | undefined;
  location?: string | null | undefined;
  level?: string | null | undefined;
  jobType?: string | null | undefined;
}): Facets {
  const title = p.title.toLowerCase();
  const text = (p.description ?? '').toLowerCase();
  const kind = WORKING_STUDENT.test(title)
    ? 'WORKING_STUDENT'
    : GRADUATE_PROGRAM.test(title)
      ? 'GRADUATE_PROGRAM'
      : INTERNSHIP.test(title)
        ? 'INTERNSHIP'
        : PART_TIME.test(title)
          ? 'PART_TIME'
          : CONTRACT.test(title)
            ? 'CONTRACT'
            : ['INTERNSHIP', 'PART_TIME', 'CONTRACT'].includes(p.jobType ?? '')
              ? p.jobType!
              : WORKING_STUDENT.test(text)
                ? 'WORKING_STUDENT'
                : 'FULL_TIME';
  const seniority =
    kind === 'INTERNSHIP' || kind === 'WORKING_STUDENT'
      ? 'STUDENT'
      : LEAD.test(title)
        ? 'LEAD'
        : SENIOR.test(title)
          ? 'SENIOR'
          : MID.test(title)
            ? 'MID'
            : kind === 'GRADUATE_PROGRAM' || ENTRY.test(title)
              ? 'ENTRY'
              : JUNIOR.test(title) || p.level === 'JUNIOR'
                ? 'JUNIOR'
                : p.level === 'MID' || p.level === 'SENIOR' || p.level === 'LEAD'
                  ? p.level
                  : 'UNKNOWN';
  const forStudents = seniority === 'STUDENT' || FOR_STUDENTS.test(title) || FOR_STUDENTS.test(text);
  const field = FIELDS.find(([, re]) => re.test(title))?.[0] ?? 'OTHER';
  const hit = SALARY.exec(p.description ?? '');
  const salary =
    hit && /salary|stipend|pay|per month|\/month/i.test(p.description ?? '') ? hit[0].trim() : null;
  const where = ` ${(p.location ?? '').toLowerCase().replace(/[^\p{L}\p{N}]+/gu, ' ')} `;
  const country = COUNTRIES.find(([name]) => where.includes(` ${name} `))?.[1] ?? null;
  return { kind, seniority, field, forStudents, salary, country };
}
