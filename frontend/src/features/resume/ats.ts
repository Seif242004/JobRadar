import { filled, resumeToText, type Resume } from './model';

/**
 * An in-house ATS check, run entirely in the browser. It does what applicant tracking systems and
 * tools like Jobscan or Resumely look at: whether the CV mentions the posting's keywords, and whether
 * it is laid out and written so a parser and a recruiter can read it. Every finding comes with a fix.
 */

export type CheckId =
  | 'contact'
  | 'links'
  | 'sections'
  | 'bulletCount'
  | 'bulletLength'
  | 'quantified'
  | 'actionVerbs'
  | 'pronouns'
  | 'dates'
  | 'length'
  | 'characters';

export interface Check {
  id: CheckId;
  /** 0 to 1: how much of this check passes. */
  score: number;
  /** How much the check counts in the format score. */
  weight: number;
  /** Concrete things to change; empty when the check passes. */
  fixes: string[];
}

export interface KeywordResult {
  term: string;
  /** 2 for a known skill or tool, 1 for a word the posting repeats. */
  weight: number;
  /** A known skill or tool (the only kind listed as missing). */
  skill: boolean;
  found: boolean;
}

export interface AtsReport {
  /** 0 to 100. With a job: half keywords, half format. Without one: format only. */
  score: number;
  formatScore: number;
  keywordScore: number | null;
  keywords: KeywordResult[];
  checks: Check[];
  words: number;
  bulletCount: number;
}

/** Known skills and tools, lower case. Multi-word terms are matched as phrases. */
const SKILLS = [
  'java',
  'python',
  'c++',
  'c#',
  'c',
  'go',
  'golang',
  'rust',
  'kotlin',
  'swift',
  'javascript',
  'typescript',
  'php',
  'ruby',
  'scala',
  'r',
  'matlab',
  'sql',
  'nosql',
  'bash',
  'lua',
  'luau',
  'dart',
  'html',
  'css',
  'spring',
  'spring boot',
  'spring cloud',
  'hibernate',
  'jpa',
  'maven',
  'gradle',
  'junit',
  'mockito',
  'react',
  'react native',
  'next.js',
  'vue',
  'angular',
  'svelte',
  'redux',
  'tailwind',
  'node.js',
  'express',
  'nestjs',
  'django',
  'flask',
  'fastapi',
  '.net',
  'asp.net',
  'laravel',
  'rails',
  'graphql',
  'rest',
  'grpc',
  'microservices',
  'kafka',
  'rabbitmq',
  'redis',
  'elasticsearch',
  'postgresql',
  'mysql',
  'mongodb',
  'oracle',
  'sqlite',
  'cassandra',
  'dynamodb',
  'docker',
  'kubernetes',
  'helm',
  'terraform',
  'ansible',
  'jenkins',
  'github actions',
  'gitlab ci',
  'ci/cd',
  'aws',
  'azure',
  'gcp',
  'google cloud',
  'linux',
  'git',
  'nginx',
  'prometheus',
  'grafana',
  'opentelemetry',
  'machine learning',
  'deep learning',
  'nlp',
  'computer vision',
  'pytorch',
  'tensorflow',
  'scikit-learn',
  'pandas',
  'numpy',
  'spark',
  'hadoop',
  'airflow',
  'dbt',
  'tableau',
  'power bi',
  'excel',
  'llm',
  'rag',
  'langchain',
  'openai',
  'prompt engineering',
  'data analysis',
  'data engineering',
  'etl',
  'statistics',
  'opengl',
  'vulkan',
  'directx',
  'glsl',
  'unity',
  'unreal engine',
  'roblox',
  'blender',
  'maya',
  'figma',
  'android',
  'ios',
  'flutter',
  'embedded',
  'rtos',
  'arm',
  'fpga',
  'verilog',
  'vhdl',
  'autosar',
  'can',
  'ros',
  'agile',
  'scrum',
  'jira',
  'tdd',
  'oop',
  'design patterns',
  'data structures',
  'algorithms',
  'distributed systems',
  'system design',
  'security',
  'oauth',
  'testing',
  'unit testing',
  'api',
  'cloud',
  'devops',
  'sre',
  'networking',
  'tcp/ip',
  'operating systems',
  // Finance, business and mechatronics, as in the server's skills.txt.
  'ifrs',
  'gaap',
  'financial modeling',
  'financial analysis',
  'financial reporting',
  'financial statements',
  'valuation',
  'variance analysis',
  'general ledger',
  'accounts payable',
  'accounts receivable',
  'journal entries',
  'bank reconciliation',
  'cost accounting',
  'internal audit',
  'external audit',
  'internal controls',
  'vat',
  'risk management',
  'aml',
  'kyc',
  'quickbooks',
  'cfa',
  'cma',
  'acca',
  'cpa',
  'pivot tables',
  'power query',
  'vba',
  'digital marketing',
  'seo',
  'google ads',
  'google analytics',
  'meta ads',
  'social media marketing',
  'content creation',
  'market research',
  'brand management',
  'crm',
  'hubspot',
  'canva',
  'business development',
  'business analysis',
  'stakeholder management',
  'requirements gathering',
  'lead generation',
  'talent acquisition',
  'employee relations',
  'hris',
  'supply chain management',
  'procurement',
  'inventory management',
  'demand planning',
  'lean six sigma',
  'plc',
  'scada',
  'hmi',
  'tia portal',
  'ladder logic',
  'modbus',
  'profinet',
  'profibus',
  'industrial automation',
  'control systems',
  'pid',
  'instrumentation',
  'solidworks',
  'autocad',
  'catia',
  'autodesk inventor',
  'ansys',
  'cad',
  'fea',
  'cnc',
  '3d printing',
  'simulink',
  'labview',
  'pcb design',
  'altium',
  'etap',
  'eplan',
  'power electronics',
  'preventive maintenance',
  'vfd',
  'hydraulics',
  'pneumatics',
  'hvac',
  // The rest of the server's skills.txt, so a posting's SAP or Salesforce is not passed over.
  'groovy',
  'objective-c',
  'julia',
  'perl',
  'haskell',
  'elixir',
  'erlang',
  'clojure',
  'f#',
  'powershell',
  'pl/sql',
  't-sql',
  'sass',
  'assembly',
  'solidity',
  'spring security',
  'spring data',
  'spring batch',
  'quarkus',
  'micronaut',
  'jakarta ee',
  'deno',
  'bun',
  'symfony',
  'entity framework',
  'soap',
  'websockets',
  'openapi',
  'activemq',
  'nats',
  'celery',
  'nuxt',
  'bootstrap',
  'material ui',
  'jquery',
  'webpack',
  'vite',
  'swiftui',
  'jetpack compose',
  'xamarin',
  'ionic',
  'electron',
  'mariadb',
  'sql server',
  'opensearch',
  'neo4j',
  'firebase',
  'supabase',
  'snowflake',
  'bigquery',
  'clickhouse',
  'pgvector',
  'pinecone',
  'milvus',
  'weaviate',
  'faiss',
  'amazon s3',
  'aws lambda',
  'ec2',
  'pulumi',
  'circleci',
  'argo cd',
  'gitlab',
  'bitbucket',
  'jaeger',
  'elk',
  'kibana',
  'datadog',
  'sentry',
  'yarn',
  'pnpm',
  'vercel',
  'netlify',
  'heroku',
  'cloudflare',
  'testcontainers',
  'testng',
  'selenium',
  'cypress',
  'playwright',
  'jest',
  'vitest',
  'mocha',
  'pytest',
  'postman',
  'jmeter',
  'k6',
  'keras',
  'xgboost',
  'lightgbm',
  'scipy',
  'matplotlib',
  'seaborn',
  'jupyter',
  'opencv',
  'hugging face',
  'llamaindex',
  'cnn',
  'rnn',
  'lstm',
  'gan',
  'reinforcement learning',
  'transfer learning',
  'databricks',
  'mlflow',
  'onnx',
  'cuda',
  'webgl',
  'three.js',
  'ffmpeg',
  'arduino',
  'raspberry pi',
  'embedded c',
  'stm32',
  'iot',
  'mqtt',
  'openid connect',
  'jwt',
  'keycloak',
  'saml',
  'owasp',
  'salesforce',
  'sap',
  'sitecore',
  'wordpress',
  'shopify',
  'stripe',
  'twilio',
  'confluence',
  'kanban',
  'ddd',
  'event sourcing',
  'cqrs',
  'erp',
  'odoo',
  'microsoft dynamics',
  'xero',
  'zoho',
  'bloomberg',
  'payroll',
  'budgeting',
  'forecasting',
  'taxation',
  'cash flow',
  'e-invoicing',
  'fp&a',
  'powerpoint',
  'microsoft office',
  'google sheets',
  'negotiation',
  'customer service',
  'e-commerce',
  'copywriting',
  'photoshop',
  'illustrator',
  'event planning',
  'recruitment',
  'logistics',
  'b2b sales',
  'cold calling',
  'account management',
  'merchandising',
  'email marketing',
  'performance marketing',
  'primavera',
  'ms project',
  'revit',
  'quality control',
  'root cause analysis',
  'fmea',
  'kaizen',
  'oee',
  'gmp',
  'haccp',
  'iso 9001',
  'cmms',
  'allen-bradley',
  'siemens s7',
  'gd&t',
  'p&id',
  'motor control',
  'calibration',
  'troubleshooting',
];

/** Spellings that mean the same thing, so "Postgres" in a CV matches "PostgreSQL" in a posting. */
const ALIASES: Record<string, string[]> = {
  javascript: ['js', 'ecmascript'],
  typescript: ['ts'],
  'node.js': ['node', 'nodejs'],
  postgresql: ['postgres', 'psql'],
  kubernetes: ['k8s'],
  'machine learning': ['ml'],
  'ci/cd': [
    'ci',
    'cd',
    'continuous integration',
    'continuous delivery',
    'github actions',
    'gitlab ci',
    'jenkins',
  ],
  golang: ['go'],
  go: ['golang'],
  gcp: ['google cloud'],
  'google cloud': ['gcp'],
  'react native': [],
  react: ['react.js', 'reactjs'],
  'next.js': ['nextjs'],
  'spring boot': ['springboot'],
  rest: ['restful', 'rest api', 'rest apis'],
  api: ['apis', 'rest', 'graphql', 'grpc'],
  llm: ['llms', 'large language model', 'large language models', 'gpt'],
  nlp: ['natural language processing'],
  'unit testing': ['junit', 'pytest', 'jest', 'vitest', 'unit tests'],
  testing: ['tests', 'junit', 'pytest', 'jest', 'testcontainers', 'unit testing'],
  oop: ['object-oriented', 'object oriented'],
  'scikit-learn': ['sklearn'],
  'power bi': ['powerbi'],
  sass: ['scss'],
  assembly: ['mips', 'x86 assembly', 'arm assembly'],
  'jakarta ee': ['java ee', 'j2ee'],
  websockets: ['websocket'],
  openapi: ['swagger'],
  nuxt: ['nuxt.js'],
  'material ui': ['mui'],
  'sql server': ['mssql', 'microsoft sql server'],
  firebase: ['firestore'],
  'amazon s3': ['s3'],
  'aws lambda': ['lambda'],
  'argo cd': ['argocd'],
  elk: ['elk stack'],
  'hugging face': ['huggingface'],
  cnn: ['cnns', 'convolutional neural networks'],
  rnn: ['rnns'],
  lstm: ['lstms'],
  gan: ['gans'],
  'three.js': ['threejs'],
  'openid connect': ['oidc'],
  jwt: ['json web tokens'],
  sitecore: ['sitecoreai'],
  ddd: ['domain driven design'],
  // Naming one is naming the kind.
  erp: ['enterprise resource planning', 'sap', 'odoo', 'microsoft dynamics', 'dynamics 365'],
  crm: ['salesforce', 'hubspot', 'zoho'],
  'microsoft dynamics': ['dynamics 365'],
  bloomberg: ['bloomberg terminal'],
  forecasting: ['financial forecasting'],
  taxation: ['tax returns', 'tax filing'],
  'cash flow': ['cash flows', 'cash flow forecasting'],
  'e-invoicing': ['e-invoice', 'e-invoices', 'electronic invoicing'],
  'fp&a': ['financial planning and analysis'],
  powerpoint: ['ms powerpoint'],
  'microsoft office': ['ms office'],
  negotiation: ['contract negotiation'],
  'customer service': ['customer support'],
  'e-commerce': ['ecommerce'],
  photoshop: ['adobe photoshop'],
  illustrator: ['adobe illustrator'],
  'event planning': ['event management'],
  recruitment: ['recruiting'],
  primavera: ['primavera p6'],
  'ms project': ['microsoft project'],
  'allen-bradley': ['allen bradley'],
  'siemens s7': ['s7-1200', 's7-1500', 'step 7'],
  'p&id': ['p&ids'],
};

const STOPWORDS = new Set(
  `a about above after again against all also am an and any are as at be because been before being below
  between both but by can could did do does doing down during each etc few for from further had has have
  having he her here hers him his how i if in into is it its itself just me more most my no nor not now of
  off on once only or other our ours out over own same she should so some such than that the their them
  then there these they this those through to too under until up very was we were what when where which
  while who whom why will with would you your yours able across work working job role team teams company
  candidate candidates experience years year strong good great excellent knowledge skills skill ability
  including within using use used new must plus preferred required requirements responsibilities
  qualifications looking join help build building support environment opportunity well like least based
  per day days week weeks month months time full part etc e.g i.e we're you'll you're it's apply software
  engineer engineers engineering developer developers development intern interns internship internships
  position positions student students university degree offer offers benefits salary location office
  hybrid remote onsite click today please equal employer applicants applicant description summary
  technical graduated graduate graduates computer science bachelor bachelors level operations assistant
  services solutions technologies duties tasks daily business clients client customer customers department
  members member communication`.split(/\s+/),
);

const ACTION_VERBS = new Set(
  `answered assembled assessed audited budgeted calibrated checked closed collected commissioned compared
  counted drew earned estimated explained forecasted found hired hosted inspected interviewed invoiced
  logged machined marketed matched measured met moved onboarded opened operated ordered pitched posted
  prepared processed procured promoted purchased received rewrote taught reconciled recorded recovered recruited repaired
  reported reviewed rewired saved scheduled screened served sold sourced started surveyed tracked traced
  valued verified visited welded wired worked achieved added analyzed architected automated balanced built calculated championed coached collaborated
  completed configured consolidated constructed contributed converted coordinated created cut debugged
  decreased defined delivered deployed designed developed devised diagnosed directed documented doubled
  drove eliminated enabled engineered enhanced established evaluated expanded experimented extended
  facilitated fixed formulated founded generated grew guided halved identified implemented improved
  increased initiated innovated installed integrated introduced launched lead led maintained managed
  mentored migrated minimized modeled modernized monitored negotiated optimized orchestrated organized
  overhauled owned partnered performed pioneered planned presented prioritized produced profiled
  programmed prototyped published raised rebuilt reduced refactored redesigned reengineered released
  replaced researched resolved restructured revamped scaled scripted secured shipped simplified solved
  spearheaded standardized streamlined strengthened supervised taught tested trained transformed
  translated tripled tuned unified upgraded validated visualized wrote grade run ran write teach lead
  build design develop maintain manage mentor own support`.split(/\s+/),
);

const WEAK_OPENERS = [
  /^responsible for\b/i,
  /^worked on\b/i,
  /^helped\b/i,
  /^assisted\b/i,
  /^tasked with\b/i,
  /^involved in\b/i,
  /^duties included\b/i,
];
const PRONOUNS = /\b(i|me|my|mine|we|our|us)\b/i;
const NUMBER =
  /(\d|%|\bone\b|\btwo\b|\bthree\b|\bfour\b|\bfive\b|\bten\b|\bhundred|\bthousand|\bmillion|\bdozen)/i;
const ODD_CHARS = /[\u{1F300}-\u{1FAFF}\u{2600}-\u{27BF}★☆✓✔✗→⇒■□▪▸►◆◇●○]/u;
const MONTH = '(jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?';
const DATE_STYLES: [string, RegExp][] = [
  ['Mon YYYY', new RegExp(`^${MONTH} \\d{4}$`, 'i')],
  ['MM/YYYY', /^\d{1,2}\/\d{4}$/],
  ['YYYY', /^\d{4}$/],
];

/** Skills that are also everyday words ("the rest of", "spring 2027", "excel at"). */
const STRICT: Record<string, RegExp> = {
  c: /\bC\b(?![+#&])/,
  r: /\bR\b(?![+#&])/,
  go: /\bGo\b(?!-)|golang/i,
  can: /\bCAN\b/,
  arm: /\bARM\b/,
  rest: /\bREST\b|\b[Rr]estful\b/,
  spring: /\bSpring\b(?!\s+(?:19|20)\d\d)/,
  excel: /\bExcel\b/,
  express: /\bExpress(?:\.js)?\b/,
  unity: /\bUnity\b/,
  security: /\bsecurity\b/i,
  // Names that are also words or people: only as the skill is written.
  julia: /(?<!\w)Julia(?!\w)/,
  assembly: /(?<!\w)Assembly(?!\w)/,
  bun: /(?<!\w)Bun(?!\w)/,
  soap: /(?<!\w)SOAP(?!\w)/,
  nats: /(?<!\w)NATS(?!\w)/,
  celery: /(?<!\w)Celery(?!\w)/,
  bootstrap: /(?<!\w)Bootstrap(?!\w)/,
  ionic: /(?<!\w)Ionic(?!\w)/,
  electron: /(?<!\w)Electron(?!\w)/,
  snowflake: /(?<!\w)Snowflake(?!\w)/,
  pinecone: /(?<!\w)Pinecone(?!\w)/,
  sentry: /(?<!\w)Sentry(?!\w)/,
  yarn: /(?<!\w)Yarn(?!\w)/,
  selenium: /(?<!\w)Selenium(?!\w)/,
  cypress: /(?<!\w)Cypress(?!\w)/,
  playwright: /(?<!\w)Playwright(?!\w)/,
  jest: /(?<!\w)Jest(?!\w)/,
  mocha: /(?<!\w)Mocha(?!\w)/,
  postman: /(?<!\w)Postman(?!\w)/,
  cnn: /(?<!\w)CNN(?!\w)/,
  gan: /(?<!\w)GAN(?!\w)/,
  sap: /(?<!\w)SAP(?!\w)/,
  stripe: /(?<!\w)Stripe(?!\w)/,
  confluence: /(?<!\w)Confluence(?!\w)/,
  erp: /(?<!\w)ERP(?!\w)/,
  bloomberg: /(?<!\w)Bloomberg(?!\w)/,
  illustrator: /(?<!\w)Illustrator(?!\w)/,
  fmea: /(?<!\w)FMEA(?!\w)/,
  oee: /(?<!\w)OEE(?!\w)/,
  gmp: /(?<!\w)GMP(?!\w)/,
  haccp: /(?<!\w)HACCP(?!\w)/,
  cmms: /(?<!\w)CMMS(?!\w)/,
  'p&id': /(?<!\w)P&ID(?!\w)/,
};

const escape = (s: string) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

/** Lower case, with punctuation that ends sentences turned into spaces, so phrases match cleanly. */
export function normalize(s: string): string {
  return ` ${s
    .toLowerCase()
    .replace(/[(),;:!?"“”'‘’|•·\n\r\t]/g, ' ')
    .replace(/\s+/g, ' ')} `;
}

/** Whole-word (or whole-phrase) match that copes with terms like c++, .net and ci/cd. */
export function mentions(haystack: string, term: string): boolean {
  const t = term.toLowerCase();
  const re = new RegExp(`(^|[\\s/,])${escape(t)}(?=$|[\\s/,.])`);
  return re.test(haystack);
}

export function mentionsAny(haystack: string, term: string): boolean {
  if (mentions(haystack, term)) return true;
  return (ALIASES[term] ?? []).some((a) => mentions(haystack, a));
}

/**
 * Whether the posting offers this skill as one of several and the CV names another of them: with SAP on the
 * CV, "an ERP such as SAP or Oracle" does not miss Oracle.
 */
export function coveredByAnother(jobText: string, cv: string, term: string, terms: string[]): boolean {
  const text = normalize(jobText.replace(/,/g, ' , '));
  return terms.some((other) => {
    if (other === term || !mentionsAny(cv, other)) return false;
    const pair = (a: string, b: string) => new RegExp(`\\s${escape(a)} ?(?:or|/) ?${escape(b)}(?=[\\s/.])`);
    return pair(term, other).test(text) || pair(other, term).test(text);
  });
}

/** The keywords a posting asks for: known skills it names, then words it repeats. Most 30. */
export function extractKeywords(jobText: string): { term: string; weight: number }[] {
  const text = normalize(jobText);
  const out = new Map<string, number>();
  for (const skill of SKILLS) {
    // Terms that are also plain English only count when written the way the skill is written.
    const strict = STRICT[skill];
    if (strict && !strict.test(jobText)) continue;
    if (mentions(text, skill)) out.set(skill, 2);
  }
  // Drop a shorter skill that is part of a longer one found (spring inside spring boot).
  for (const term of [...out.keys()]) {
    if ([...out.keys()].some((o) => o !== term && o.includes(term) && o.split(' ').includes(term)))
      out.delete(term);
  }
  const counts = new Map<string, number>();
  for (const word of text.split(' ')) {
    const w = word.replace(/^[^a-z0-9+#]+|[^a-z0-9+#]+$/g, '');
    if (w.length < 4 || STOPWORDS.has(w) || /^\d+$/.test(w)) continue;
    counts.set(w, (counts.get(w) ?? 0) + 1);
  }
  const repeated = [...counts.entries()]
    .filter(([w, n]) => n >= 2 && !out.has(w) && ![...out.keys()].some((k) => k.split(' ').includes(w)))
    .sort((a, b) => b[1] - a[1])
    .slice(0, 10);
  for (const [w] of repeated) out.set(w, 1);
  return [...out.entries()].slice(0, 30).map(([term, weight]) => ({ term, weight }));
}

function allBullets(r: Resume): string[] {
  return [...r.experience.flatMap((e) => filled(e.bullets)), ...r.projects.flatMap((p) => filled(p.bullets))];
}

const ratio = (part: number, whole: number) => (whole === 0 ? 0 : part / whole);
const clip = (s: string, n = 60) => (s.length > n ? `${s.slice(0, n - 1)}…` : s);
const firstWord = (s: string) =>
  s
    .trim()
    .split(/\s+/)[0]
    ?.toLowerCase()
    .replace(/[^a-z]/g, '') ?? '';

/** Formatting and writing checks that do not depend on the job. */
export function formatChecks(r: Resume): Check[] {
  const checks: Check[] = [];
  const bullets = allBullets(r);

  const contactMissing = [
    !r.name.trim() && 'your full name',
    !/^\S+@\S+\.\S+$/.test(r.email.trim()) && 'an email address',
    !/\d{6,}/.test(r.phone.replace(/\D/g, '')) && 'a phone number',
    !r.location.trim() && 'your city and country',
  ].filter((x): x is string => Boolean(x));
  checks.push({
    id: 'contact',
    weight: 3,
    score: 1 - contactMissing.length / 4,
    fixes: contactMissing.length ? [`Add ${contactMissing.join(', ')} under Contact.`] : [],
  });

  const hasProfile = r.links.some((l) =>
    /linkedin|github|gitlab|portfolio|behance|\.dev|\.io/i.test(`${l.label} ${l.url}`),
  );
  checks.push({
    id: 'links',
    weight: 1,
    score: hasProfile ? 1 : 0,
    fixes: hasProfile ? [] : ['Add a LinkedIn or portfolio link so recruiters can check your work.'],
  });

  const sectionsMissing = [
    r.education.length === 0 && 'Education',
    r.experience.length + r.projects.length === 0 && 'Experience or Projects',
    r.skills.length === 0 && 'Technical Skills',
  ].filter((x): x is string => Boolean(x));
  checks.push({
    id: 'sections',
    weight: 3,
    score: 1 - sectionsMissing.length / 3,
    fixes: sectionsMissing.length ? [`Add a ${sectionsMissing.join(' section, a ')} section.`] : [],
  });

  const entries = [
    ...r.experience.map((e) => ({
      name: e.role || e.company || 'an experience entry',
      n: filled(e.bullets).length,
    })),
    ...r.projects.map((p) => ({ name: p.name || 'a project', n: filled(p.bullets).length })),
  ];
  const badCount = entries.filter((e) => e.n < 2 || e.n > 5);
  checks.push({
    id: 'bulletCount',
    weight: 2,
    score: entries.length ? 1 - ratio(badCount.length, entries.length) : 0,
    fixes: badCount.map((e) =>
      e.n < 2
        ? `Give “${clip(e.name, 40)}” at least 2 bullets.`
        : `Cut “${clip(e.name, 40)}” to 5 bullets or fewer.`,
    ),
  });

  const tooLong = bullets.filter((b) => b.length > 200);
  const tooShort = bullets.filter((b) => b.length < 40);
  checks.push({
    id: 'bulletLength',
    weight: 2,
    score: bullets.length ? 1 - ratio(tooLong.length + tooShort.length, bullets.length) : 0,
    fixes: [
      ...tooLong.map((b) => `Shorten to one or two lines: “${clip(b)}”`),
      ...tooShort.map((b) => `Say what you did and what came of it: “${clip(b)}”`),
    ],
  });

  const withNumbers = bullets.filter((b) => NUMBER.test(b));
  const quantifiedShare = ratio(withNumbers.length, bullets.length);
  checks.push({
    id: 'quantified',
    weight: 3,
    score: Math.min(1, quantifiedShare / 0.5),
    fixes:
      quantifiedShare >= 0.5 || bullets.length === 0
        ? []
        : bullets
            .filter((b) => !NUMBER.test(b))
            .slice(0, 4)
            .map((b) => `Add a number (users, %, time saved, size): “${clip(b)}”`),
  });

  const weak = bullets.filter((b) => WEAK_OPENERS.some((re) => re.test(b.trim())));
  const noVerb = bullets.filter((b) => {
    const w = firstWord(b);
    return !ACTION_VERBS.has(w) && !w.endsWith('ed');
  });
  const verbProblems = new Set([...weak, ...noVerb]);
  checks.push({
    id: 'actionVerbs',
    weight: 2,
    score: bullets.length ? 1 - ratio(verbProblems.size, bullets.length) : 0,
    fixes: [...verbProblems]
      .slice(0, 4)
      .map((b) => `Start with a strong past-tense verb (Built, Cut, Led): “${clip(b)}”`),
  });

  const pronouns = bullets.filter((b) => PRONOUNS.test(b));
  checks.push({
    id: 'pronouns',
    weight: 1,
    score: bullets.length ? 1 - ratio(pronouns.length, bullets.length) : 1,
    fixes: pronouns.slice(0, 3).map((b) => `Drop “I”, “my” and “we”: “${clip(b)}”`),
  });

  // "Graduated 2022" and "2027 (Expected)" are the year written the usual way.
  const bare = (d: string) =>
    d
      .trim()
      .replace(/\s*\((expected|anticipated|planned)\)$/i, '')
      .replace(/^(expected|graduated|graduating|since|from|class of)\s+/i, '');
  const styleSet = (entries: { start: string; end: string }[]) =>
    new Set(
      entries
        .flatMap((e) => [e.start, e.end])
        .map(bare)
        .filter((d) => d && !/^(present|current|now)$/i.test(d))
        .map((d) => DATE_STYLES.find(([, re]) => re.test(d))?.[0] ?? 'other'),
    );
  // Schools often give years only while jobs give months, which is fine: each must be consistent.
  // So may projects: "Graduation Project, 2026" beside "Jul 2025 – Oct 2025" is how most CVs are written.
  const workStyles = styleSet(r.experience);
  const projectStyles = styleSet(r.projects);
  const schoolStyles = styleSet(r.education);
  const styles = new Set([...workStyles, ...[...schoolStyles].map((x) => (x === 'other' ? x : ''))]);
  styles.delete('');
  for (const own of [schoolStyles, projectStyles]) if (own.size > 1) styles.add('mixed dates');
  if (projectStyles.has('other')) styles.add('other');
  // A project with its kind written ("Academic Project") needs no dates.
  const datedEntries = [...r.experience, ...r.projects.filter((p) => !p.kind.trim()), ...r.education];
  const undated = datedEntries.filter((e) => !e.start.trim() && !e.end.trim()).length;
  checks.push({
    id: 'dates',
    weight: 1,
    score:
      datedEntries.length === 0
        ? 0
        : (styles.size <= 1 && !styles.has('other') ? 0.6 : 0.2) + (undated === 0 ? 0.4 : 0),
    fixes: [
      ...(styles.size > 1 || styles.has('other')
        ? ['Write every date the same way, for example “Jun 2026 – Present”.']
        : []),
      ...(undated ? [`Add dates to ${undated} ${undated === 1 ? 'entry' : 'entries'}.`] : []),
    ],
  });

  const words = resumeToText(r).split(/\s+/).filter(Boolean).length;
  checks.push({
    id: 'length',
    weight: 2,
    score:
      words >= 250 && words <= 750 ? 1 : words < 250 ? words / 250 : Math.max(0, 1 - (words - 750) / 500),
    fixes:
      words < 250
        ? [`At ${words} words the page looks thin. Add a project or more detail to your bullets.`]
        : words > 750
          ? [`At ${words} words it will run past one page. Cut the oldest or weakest bullets.`]
          : [],
  });

  const odd = [r.name, ...bullets, ...r.skills.map((s) => s.items)].filter((s) => ODD_CHARS.test(s));
  checks.push({
    id: 'characters',
    weight: 1,
    score: odd.length ? 0 : 1,
    fixes: odd.length ? ['Remove emoji and symbols like ★ or →. Parsers often turn them into garbage.'] : [],
  });

  return checks;
}

/** The full report. Pass the posting's text to include keyword matching. */
export function analyze(resume: Resume, jobText = ''): AtsReport {
  const checks = formatChecks(resume);
  const totalWeight = checks.reduce((s, c) => s + c.weight, 0);
  const formatScore = Math.round((100 * checks.reduce((s, c) => s + c.score * c.weight, 0)) / totalWeight);

  const haystack = normalize(resumeToText(resume));
  const asked = jobText.trim() ? extractKeywords(jobText) : [];
  const terms = asked.map((k) => k.term);
  const keywords = asked
    .map((k) => ({ ...k, skill: k.weight === 2, found: mentionsAny(haystack, k.term) }))
    .filter((k) => k.found || !coveredByAnother(jobText, haystack, k.term, terms));
  const kwWeight = keywords.reduce((s, k) => s + k.weight, 0);
  const keywordScore = keywords.length
    ? Math.round((100 * keywords.filter((k) => k.found).reduce((s, k) => s + k.weight, 0)) / kwWeight)
    : null;

  return {
    score: keywordScore === null ? formatScore : Math.round((formatScore + keywordScore) / 2),
    formatScore,
    keywordScore,
    keywords,
    checks,
    words: haystack.trim().split(' ').length,
    bulletCount: allBullets(resume).length,
  };
}
