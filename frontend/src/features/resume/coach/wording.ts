/**
 * Corrections to a line of a CV that need no judgement about the person's work: spelling, tool names,
 * filler, first person, and openings that hide the verb. A line keeps its facts: nothing here adds a
 * skill, a number or a claim. What would, is asked instead (review.ts).
 */

/** Openings a reader expects, in the past tense. */
export const PAST = new Set(
  `achieved acted adapted added addressed administered advised allocated analyzed analysed answered applied
  architected arranged assembled assessed assigned assisted attended audited authored automated awarded balanced
  benchmarked boosted booked briefed brought budgeted built calculated calibrated campaigned captured carried
  catalogued chaired championed checked cleaned cleared closed coached coded collaborated collected commissioned
  communicated compared compiled completed composed computed conceived conducted configured consolidated
  constructed consulted containerized contributed controlled converted convinced coordinated corrected counted
  created cultivated cut debugged decreased defined delegated delivered demonstrated deployed derived described
  designed detected determined developed devised diagnosed directed discovered dispatched distributed documented
  doubled drafted drew drove earned edited educated eliminated enabled encouraged engaged engineered enhanced
  ensured entered established estimated evaluated examined exceeded executed expanded expedited experimented
  explained explored exported extended extracted fabricated facilitated filed filtered finalized fine-tuned
  fixed followed forecasted forecast formatted formed formulated founded gathered generated grew grouped guided
  halved handled headed held helped hired hosted identified illustrated implemented imported improved
  incorporated increased influenced informed initiated innovated inspected installed instructed integrated
  interned interpreted interviewed introduced invented investigated invited invoiced issued joined kept labelled
  labeled launched learned led leveraged liaised listed loaded localized logged lowered machined made maintained
  managed mapped marketed matched maximized measured mediated mentored merged met migrated minimized modeled
  modelled moderated modernized modified monitored motivated moved navigated negotiated onboarded opened operated
  optimized orchestrated ordered organized organised outlined oversaw overhauled owned packaged participated
  partnered performed persuaded piloted pioneered pitched placed planned planted posted predicted prepared
  presented prevented prioritized processed procured produced profiled programmed projected promoted proposed
  prototyped proved provided published purchased raised ran ranked reached rebuilt received recommended
  reconciled recorded recovered recruited redesigned reduced reengineered refactored refined registered
  regulated released reorganized repaired replaced replied reported represented reproduced researched reserved
  resolved responded restored restructured resulted retained retrieved revamped reversed reviewed revised rewired
  rewrote routed saved scaled scanned scheduled scored screened scripted searched secured segmented selected
  sent separated served set shaped shipped shortened showcased simplified simulated sketched sold solved sorted
  sourced spearheaded specified sponsored staffed standardized started steered stored streamlined strengthened
  studied submitted summarized supervised supplied supported surpassed surveyed synthesized tailored targeted
  taught tested tracked traced trained transferred transformed translated treated trimmed tripled troubleshot
  tuned tutored unified updated upgraded used utilized validated valued verified visited visualized volunteered
  welded widened wired won worked wrote printed archived changed paid fitted drilled painted called talked
  went showed gave chose dealt did took cooked mixed`.split(/\s+/),
);

const IRREGULAR: Record<string, string> = {
  bring: 'brought',
  choose: 'chose',
  deal: 'dealt',
  do: 'did',
  give: 'gave',
  go: 'went',
  pay: 'paid',
  show: 'showed',
  take: 'took',
  build: 'built',
  cut: 'cut',
  draw: 'drew',
  drive: 'drove',
  forecast: 'forecast',
  grow: 'grew',
  hold: 'held',
  keep: 'kept',
  lead: 'led',
  make: 'made',
  meet: 'met',
  oversee: 'oversaw',
  rebuild: 'rebuilt',
  rewrite: 'rewrote',
  run: 'ran',
  sell: 'sold',
  send: 'sent',
  set: 'set',
  teach: 'taught',
  troubleshoot: 'troubleshot',
  win: 'won',
  write: 'wrote',
};
const ING: Record<string, string> = Object.fromEntries(
  Object.entries(IRREGULAR).flatMap(([base, past]) => {
    const last = base.slice(-1);
    const stem = last === 'e' && !base.endsWith('ee') ? base.slice(0, -1) : base;
    const doubled = ['cut', 'run', 'set', 'win'].includes(base) ? base + last : stem;
    return [[`${doubled}ing`, past]];
  }),
);

/** "developing", "develop" or "develops" as "developed"; null for a word that is no known verb. */
export function pastOf(word: string): string | null {
  const w = word.toLowerCase();
  if (PAST.has(w)) return w;
  const known = (candidates: string[]) => candidates.find((c) => PAST.has(c)) ?? null;
  if (ING[w]) return ING[w];
  if (IRREGULAR[w]) return IRREGULAR[w];
  const forms = (s: string) => [`${s}ed`, `${s}d`, `${s}${s.slice(-1)}ed`, s.replace(/y$/, 'ied')];
  if (w.endsWith('ing')) return known(forms(w.slice(0, -3)));
  const plural = w.endsWith('s') && !w.endsWith('ss') ? w.slice(0, -1) : null;
  if (plural && IRREGULAR[plural]) return IRREGULAR[plural];
  return known(forms(w)) ?? (plural ? known(forms(plural)) : null);
}

export const capital = (s: string) => s.replace(/^\p{Ll}/u, (c) => c.toUpperCase());
export const firstWord = (s: string) => /^[^\p{L}]*([\p{L}-]+)/u.exec(s)?.[1]?.toLowerCase() ?? '';
export const opensWithVerb = (s: string) => PAST.has(firstWord(s)) || /^\p{L}{3,}ed$/u.test(firstWord(s));

const TYPOS: Record<string, string> = Object.fromEntries(
  `acheived achieved,acheive achieve,accomodate accommodate,adress address,advertisment advertisement,algorithim
  algorithm,analisys analysis,anaylsis analysis,analize analyze,aplication application,applicaton application,
  arabian arabian,automaticly automatically,bachlor bachelor,bachelour bachelor,begining beginning,buisness
  business,bussiness business,calender calendar,certficate certificate,certifcate certificate,colleage colleague,
  collegue colleague,comunication communication,communcation communication,comittee committee,commited committed,
  completly completely,costumer customer,costumers customers,custumer customer,databse database,definately
  definitely,developement development,devloped developed,devolped developed,developped developed,diffrent
  different,effecient efficient,effeciency efficiency,efficency efficiency,enginering engineering,engeneer
  engineer,engeneering engineering,enginner engineer,enviroment environment,exellent excellent,excelent
  excellent,experiance experience,expereince experience,experince experience,facebok facebook,finacial
  financial,finanical financial,freindly friendly,goverment government,graduted graduated,gratuated graduated,
  implementaion implementation,implmented implemented,improvment improvement,independant independent,intership
  internship,internshp internship,inventary inventory,knowlege knowledge,knowldge knowledge,langauge language,
  langauges languages,languge language,leadrship leadership,liason liaison,maintainance maintenance,maintenence
  maintenance,maintanance maintenance,managment management,mangement management,managing managing,marketting
  marketing,mechnical mechanical,mechanichal mechanical,neccessary necessary,occured occurred,oppurtunity
  opportunity,opportunty opportunity,orgnized organized,organizaton organization,perfomance performance,
  performence performance,preformed performed,persentation presentation,presantation presentation,proffesional
  professional,profesional professional,programing programming,progamming programming,recieve receive,recieved
  received,recomend recommend,refered referred,relevent relevant,reponsible responsible,responsable responsible,
  responsibile responsible,responsability responsibility,responsibilites responsibilities,sallary salary,
  secratary secretary,seperate separate,skils skills,sofware software,softwere software,succesful successful,
  succesfully successfully,successfuly successfully,sucessful successful,sucessfully successfully,supervisior
  supervisor,technicall technical,tecnical technical,tehnical technical,teh the,thier their,transfered
  transferred,univeristy university,universty university,univercity university,untill until,vechicle vehicle,
  volunter volunteer,volenteer volunteer,wich which,writting writing,wroked worked,youtub youtube`
    .replace(/\s+/g, ' ')
    .split(',')
    .map((p) => p.trim().split(' ') as [string, string])
    .filter(([a, b]) => a !== b),
);

/** Word families with one usual slip, whatever the ending. */
const STEMS: [RegExp, string][] = [
  [/^reciev/i, 'receiv'],
  [/^acheiv/i, 'achiev'],
  [/^experi(?:a|e)?nc(?=e)/i, 'experienc'],
  [/^developp/i, 'develop'],
  [/^costumer/i, 'customer'],
  [/^managm/i, 'managem'],
  [/^postion/i, 'position'],
  [/^oppurtun/i, 'opportun'],
  [/^shelfs$/i, 'shelves'],
  [/^peoples$/i, 'people'],
  [/^organis?zt/i, 'organizat'],
  [/^proffes/i, 'profes'],
];

/** How tools write their own names. Words that are also plain English are left alone. */
const NAMES = `JavaScript TypeScript Python Java HTML CSS SQL MySQL PostgreSQL MongoDB SQLite NoSQL PHP Kotlin
  GitHub GitLab LinkedIn Docker Kubernetes Linux Ubuntu Android iOS macOS JSON XML Node.js Next.js Vue.js Express.js
  jQuery Django FastAPI Laravel Hibernate PyTorch TensorFlow NumPy OpenCV MATLAB Simulink Arduino AutoCAD SolidWorks
  Figma Photoshop PowerPoint WordPress Shopify HubSpot Salesforce QuickBooks YouTube Facebook Instagram TikTok
  WhatsApp Firebase GraphQL OpenGL API APIs AWS SEO CRM ERP KPI KPIs IFRS GAAP VAT PLC SCADA HMI CNC CAD PCB IoT SAP`
  .split(/\s+/)
  .filter(Boolean);
const NAME_OF = new Map(NAMES.map((n) => [n.toLowerCase(), n]));
for (const [from, to] of [
  ['nodejs', 'Node.js'],
  ['nextjs', 'Next.js'],
  ['mongo db', 'MongoDB'],
  ['power point', 'PowerPoint'],
  ['git hub', 'GitHub'],
  ['linked in', 'LinkedIn'],
  ['power bi', 'Power BI'],
  ['spring boot', 'Spring Boot'],
  ['google analytics', 'Google Analytics'],
  ['google ads', 'Google Ads'],
  ['ms office', 'MS Office'],
  ['ms excel', 'MS Excel'],
  ['microsoft excel', 'Microsoft Excel'],
  ['microsoft office', 'Microsoft Office'],
  ['c++', 'C++'],
  ['english', 'English'],
  ['arabic', 'Arabic'],
  ['french', 'French'],
  ['german', 'German'],
  ['egypt', 'Egypt'],
  ['cairo', 'Cairo'],
  ['alexandria', 'Alexandria'],
  ['giza', 'Giza'],
] as const)
  NAME_OF.set(from, to);
/** Shorthand people type that is only a mistake in small letters. */
const SMALL_ONLY = new Set(['sap', 'java', 'vat', 'cad']);
const escaped = (s: string) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
const NAME_RE = new RegExp(
  `(?<![\\p{L}\\p{N}@./_-])(${[...NAME_OF.keys()]
    .sort((a, b) => b.length - a.length)
    .map(escaped)
    .join('|')})(?![\\p{L}\\p{N}@_+-]|\\.\\p{L}|/\\p{L}*\\.)`,
  'giu',
);

/** Spelling, tool names and spacing. */
export function spell(text: string): string {
  return text
    .replace(/\p{L}+/gu, (w) => {
      const family = STEMS.find(([re]) => re.test(w));
      const right =
        TYPOS[w.toLowerCase()] ?? (family ? w.toLowerCase().replace(family[0], family[1]) : undefined);
      if (!right || right === w.toLowerCase()) return w;
      return w === w.toUpperCase() && w.length > 1
        ? right.toUpperCase()
        : /^\p{Lu}/u.test(w)
          ? capital(right)
          : right;
    })
    .replace(NAME_RE, (w) => {
      const name = NAME_OF.get(w.toLowerCase()) ?? w;
      if (w === name || w === w.toUpperCase()) return w;
      if (SMALL_ONLY.has(w.toLowerCase()) && w !== w.toLowerCase()) return w;
      return name;
    })
    .replace(
      /\b((?:used|using|in|on|with|ms|microsoft|advanced)\s+)(excel|word|access|outlook)\b/gi,
      (m, a: string, b: string) =>
        /^(?:excel|outlook)$/i.test(b) || /microsoft|ms/i.test(a) ? a + capital(b.toLowerCase()) : m,
    )
    .replace(/\b(the|a|an|and|of|to|in|for|with|on|is)\s+\1\b/gi, '$1')
    .replace(/ {2,}/g, ' ')
    .replace(/ +([,;:.!?])(?=\s|$)/g, '$1')
    .replace(/,(?=[A-Za-z])/g, ', ');
}

const isUpper = (s: string) => /\p{Lu}{2}/u.test(s) && s === s.toUpperCase();
/** Short forms that stay in capitals: known ones, and those no one could say as a word ("HTTP", "GCSE"). */
const SHORT =
  /^(?:ai|ml|ui|ux|hr|pr|qa|cv|gpa|iti|auc|guc|usa|uk|uae|api|apis|erp|crm|cad|cam|cnc|plc|cpa|cfa|cma|acca|icdl|ielts|toefl|mba|pmp|hse|seo|kpi|vat|ii|iii|iv)$/i;
const DEGREES: Record<string, string> = { bsc: 'BSc', msc: 'MSc', beng: 'BEng', meng: 'MEng', phd: 'PhD' };
const spoken = (w: string) =>
  /[aeiouy]/i.test(w) && !/^(?!sch|str|thr|chr|spr|spl|scr|shr|phr)[^aeiouy]{3}/i.test(w);
const lowered = (text: string, word: (w: string, i: number) => string) => {
  let i = 0;
  return spell(
    text.replace(/[\p{L}\p{N}'’.@+#-]*\p{L}[\p{L}\p{N}'’@+#-]*/gu, (w) => {
      const at = i++;
      if (w.includes('@')) return w.toLowerCase();
      const known = NAME_OF.get(w.toLowerCase()) ?? OFFICE.get(w.toLowerCase()) ?? DEGREES[w.toLowerCase()];
      return known ?? (SHORT.test(w) || !spoken(w) ? w : word(w.toLowerCase(), at));
    }),
  );
};
/** "BUILT A WEBSITE USING PHP." as "Built a website using PHP."; text not in capitals stays. */
export const inSentence = (text: string) =>
  isUpper(text)
    ? lowered(text, (w) => w).replace(
        /(^|[.!?]\s+)(\p{Ll})/gu,
        (_, a: string, c: string) => a + c.toUpperCase(),
      )
    : text;
/** "GIZA COMPUTING INSTITUTE" as "Giza Computing Institute". */
export const inTitle = (text: string) =>
  isUpper(text)
    ? lowered(text, (w, i) =>
        w === 'it'
          ? 'IT'
          : i > 0 && /^(?:and|or|of|in|on|at|to|for|the|a|an|with|by)$/.test(w)
            ? w
            : capital(w),
      )
    : text;

const OFFICE = new Map(
  [
    'Excel',
    'Word',
    'Access',
    'Outlook',
    'Canva',
    'Git',
    'React',
    'Flutter',
    'Unity',
    'Blender',
    'Oracle',
    'Teams',
  ].map((n) => [n.toLowerCase(), n]),
);
/** What describes a person, not something they can do; a list of skills is stronger without it. */
export const SOFT =
  /^(?:(?:a )?(?:hard|fast|quick)[- ]?(?:working|worker|learner|learning)|team ?(?:player|work|working)|work(?:ing)? under (?:pressure|stress)|self[- ]motivated|motivated|punctual(?:ity)?|flexib(?:le|ility)|ambitious|honest(?:y)?|creative|responsib(?:le|ility)|willing(?:ness)? to learn|multi-?tasking|positive attitude)$/i;
/** A list of skills: each spelled and written as its own name. */
export const spellSkills = (text: string) =>
  spell(text)
    .split(/(\s*[,;|]\s*)(?![^()]*\))/)
    .map(
      (x) =>
        OFFICE.get(x.toLowerCase()) ??
        (/^\p{Ll}{2}/u.test(x) && !/^(?:i[A-Z]|dbt|npm)/.test(x) ? capital(x) : x),
    )
    .join('');
export function withoutSoft(text: string): string | null {
  const items = text.split(/\s*[,;]\s*(?![^()]*\))/).filter(Boolean);
  const kept = items.filter((x) => !SOFT.test(x.trim()));
  return kept.length < items.length && kept.length > 0 ? kept.join(', ') : null;
}

const FILLER: [RegExp, string][] = [
  [/\bin order to\b/gi, 'to'],
  [/\bdue to the fact that\b/gi, 'because'],
  [/\bon a (daily|weekly|monthly) basis\b/gi, '$1'],
  [/\bin a timely manner\b/gi, 'on time'],
  [/\ba (?:wide |large )?(?:number|variety|range) of\b/gi, 'several'],
  [/\bvarious (?:different )?/gi, 'several '],
  [/\bmany different\b/gi, 'many'],
  [/\b(?:utiliz|utilis)ed\b/g, 'used'],
  [/\b(?:Utiliz|Utilis)ed\b/g, 'Used'],
  [/\b(?:utiliz|utilis)ing\b/gi, 'using'],
  [/\butiliz(?:e|es)\b/gi, 'use'],
  [/\bas well as\b/gi, 'and'],
  [/\bwas able to\b/gi, ''],
  [/\b(?:very|really|basically|actually|highly efficient and effective)\s+/gi, ''],
  [/,?\s*(?:\betc\b\.?|\band so on\b|\band more\b)(?=\s*[.,;)]|\s*$)/gi, ''],
  [/,?\s*(?:and\s+)?(?:any\s+)?other (?:things|tasks|work|stuff)\b[^.;]*\.?$/gi, ''],
];
/** Words that take room and say nothing. */
export function tighten(text: string): string {
  let out = text;
  for (const [re, to] of FILLER) out = out.replace(re, to);
  return out === text ? text : out.replace(/ {2,}/g, ' ').trim();
}

export const ODD_CHARS = /[\u{1F000}-\u{1FAFF}\u{2600}-\u{27BF}★☆✓✔✗→⇒■□▪▸►◆◇●○]|\u{FE0F}/u;
export const withoutOdd = (text: string) =>
  text
    .replace(/\s*[→⇒]\s*/g, ' to ')
    .replace(new RegExp(ODD_CHARS.source, 'gu'), '')
    .replace(/ {2,}/g, ' ')
    .trim();

export const PRONOUNS = /(?<![\p{L}/.])(i|me|my|mine|we|our|us|i'm|i've|we've)(?![\p{L}/.])/iu;

const ADVERB =
  /^(?:solely|successfully|actively|personally|effectively|efficiently|independently|proactively|continuously|consistently|constantly|carefully|closely|currently|also|then|directly|regularly)\s+(?=[\p{L}]+)/iu;

const NOUNS: Record<string, string> = Object.fromEntries(
  `development developed,design designed,management managed,maintenance maintained,implementation implemented,testing
  tested,analysis analyzed,preparation prepared,installation installed,coordination coordinated,creation created,
  supervision supervised,organization organized,valuation valued,evaluation evaluated,calculation calculated,
  programming programmed,inspection inspected,assembly assembled,calibration calibrated,comparison compared,
  collection collected,review reviewed,simulation simulated,optimization optimized,integration integrated,
  automation automated,migration migrated,deployment deployed,translation translated,distribution distributed,
  promotion promoted,recruitment recruited,training trained,monitoring monitored,follow-up followed`
    .replace(/\s+/g, ' ')
    .split(',')
    .map((p) => p.trim().split(' ') as [string, string]),
);
/** "Design of a robot" as "Designed a robot". */
function fromNoun(text: string): string | null {
  const m = /^(?:the\s+)?([\p{L}-]+)\s+of\s+(.+)$/isu.exec(text.trim());
  const verb = NOUNS[m?.[1]?.toLowerCase() ?? ''];
  if (verb && m?.[2]) return `${capital(verb)} ${m[2]}`;
  const entry = /^data entry\b\s*(.*)$/i.exec(text.trim());
  return entry ? `Entered data ${entry[1] ?? ''}`.trim() : null;
}

export interface Reworded {
  text: string;
  /** False when the person should check that it still says what they did. */
  sure: boolean;
}

/** The line with its verb first and without "I", "my" and "we"; null when the verb cannot be known. */
export function verbFirst(text: string): Reworded | null {
  const next = opening(text.trim());
  if (!next || !PRONOUNS.test(next.text)) return next;
  const rest = next.text
    .replace(/\b(?:and\s+)?also\s+(?:i|we)\s+(?:was|were)\s+(\p{L}+ing)\b/giu, (m, w: string) =>
      pastOf(w) ? `and ${pastOf(w) ?? ''}` : m,
    )
    .replace(/\b(and|then|while|so|because)\s+(?:also\s+)?(?:i|we)\s+(?=\p{L}+(?:ed|t|de)\b)/giu, '$1 ')
    // "… and I prepare the bank reconciliation" does the same in the present.
    .replace(
      /\b(and|then|while|so)\s+(?:also\s+)?(?:i|we)\s+(?:also\s+|(?:am|was|were|are)\s+)?(\p{L}+)\b/giu,
      (m, by: string, w: string) => (pastOf(w) ? `${by} ${pastOf(w) ?? ''}` : m),
    )
    .replace(/\b(?:my|our)\s+(?=\p{L})/giu, 'the ')
    .replace(/\s+(?:with|to|for|by|from)\s+(?:me|us)\b/giu, '');
  return PRONOUNS.test(rest) ? null : { ...next, text: rest };
}

function opening(t: string): Reworded | null {
  const put = (verb: string, rest: string, sure = true): Reworded => ({
    text: `${capital(verb)} ${rest.trim()}`,
    sure,
  });
  const verbAnd = (s: string) => /^([\p{L}-]+)\s+(.+)$/su.exec(s.trim());

  // "I was responsible for developing X", "Responsible for the development of X", "My role was to test X".
  const owned =
    /^(?:i\s+)?(?:was\s+|am\s+|we\s+were\s+)?(?:mainly\s+|fully\s+)?(?:responsible (?:for|of)|in charge of|tasked with|duties (?:include|included):?|my (?:role|job|task|main task) (?:was|is) (?:to|in)?|responsibilities (?:include|included):?)\s*(.+)$/isu.exec(
      t,
    );
  if (owned?.[1]) {
    const rest = verbAnd(owned[1]);
    const past = rest?.[1] ? pastOf(rest[1]) : null;
    if (past && rest?.[2]) return put(past, joinVerbs(rest[2]));
    const act = fromNoun(owned[1]);
    if (act) return { text: act, sure: true };
    return { text: `Handled ${owned[1]}`, sure: false };
  }

  const noun = fromNoun(t);
  if (noun) return { text: noun, sure: true };

  // "Helped the team to develop X", "Assisted in preparing X", "Involved in testing X".
  const helped =
    /^(?:i\s+|we\s+)?(?:was\s+|were\s+)?(?:helped|assisted|supported|involved|participated|took part|worked)\s+(?:(?:the|my|our)\s+(?:team|manager|department|company)\s+)?(?:(?:in|with|to|on)\s+)?([\p{L}-]+)\s+(.+)$/isu.exec(
      t,
    );
  if (helped?.[1] && helped[2]) {
    const past = pastOf(helped[1]);
    const verbForm = /ing$/i.test(helped[1]) || /^(?:i\s+|we\s+)?(?:helped|assisted|supported)\s/i.test(t);
    if (past && verbForm && !/^(?:the|a|an|my|our)$/i.test(helped[1])) {
      const team = /\b(?:the|my|our) team\b/i.test(t) && !/team/i.test(helped[2]) ? ' with the team' : '';
      return /^(?:i\s+)?worked/i.test(t)
        ? put(past, helped[2])
        : {
            text: `Contributed to ${ingOf(helped[1])} ${helped[2].replace(/^of\s+/i, '')}${team}`,
            sure: false,
          };
    }
  }

  // "Helping the accountant with the closing": help for a person is support.
  const person =
    /^(?:i\s+|we\s+)?(?:help(?:ed|ing)?|assist(?:ed|ing)?)\s+((?:the|my|our|other)\s+.+|[\p{L}]+s\b.+)$/isu.exec(
      t,
    );
  if (person?.[1]) return { text: `Supported ${person[1].replace(/^(?:my|our)\b/i, 'the')}`, sure: true };

  let s = t;
  let sure = true;
  const adverb = ADVERB.exec(s);
  if (adverb) {
    const rest = s.slice(adverb[0].length);
    const verb = pastOf(firstWord(rest));
    if (verb) {
      const alone = /^(?:solely|independently)/i.test(adverb[0]);
      const after = rest.slice(rest.indexOf(' ') + 1);
      const colon = after.indexOf(':');
      // "Solely wrote a catalogue: …" says it was written alone, and still does.
      const kept = alone
        ? colon > 0
          ? `${after.slice(0, colon)} alone${after.slice(colon)}`
          : `${after.replace(/\.$/, '')}, alone`
        : after;
      s = `${capital(verb)} ${kept}`;
    }
  }
  const subject = /^(?:i|we)(?:'ve|'m| have| had| was| am| were| also)*\s+(.+)$/isu.exec(s);
  if (subject?.[1]) {
    const rest = verbAnd(subject[1]);
    const past = rest?.[1] ? pastOf(rest[1]) : null;
    if (!past || !rest?.[2]) return null;
    s = `${capital(past)} ${joinVerbs(rest[2])}`;
    if (/^we\b/i.test(t)) sure = false;
  }
  const word = firstWord(s);
  if (!PAST.has(word)) {
    // "Developing X" and "Develops X" name a verb in another form; a noun does not.
    const past =
      /(?:ing|s)$/.test(word) || IRREGULAR[word] || PAST.has(`${word}ed`) || PAST.has(`${word}d`)
        ? pastOf(word)
        : null;
    if (!past) return null;
    s = `${capital(past)} ${joinVerbs(s.slice(s.search(/\p{L}/u) + word.length))}`;
  }
  s = capital(s.replace(/ {2,}/g, ' ').trim());
  return { text: s, sure };
}

const THINGS =
  /^(?:testing|marketing|engineering|accounting|programming|training|planning|banking|wiring|pricing|billing|budgeting|meeting|shipping|networking|modeling|modelling|reporting|building|machining|welding|branding|advertising|editing|writing)$/i;
/** "organizing the store and receive goods and making offers": every verb of the list goes to the past. */
function joinVerbs(rest: string): string {
  return rest
    .trim()
    .replace(
      /(^|\s)(,|,? ?and|&)\s+([\p{L}]+)\b(?=(\s+\S+)?)/giu,
      (m, lead: string, by: string, word: string, after = '') => {
        const next = String(after).trim();
        const listed = /ing$/i.test(word);
        if (THINGS.test(word) && !/^(?:(?:the|a|an|new|their|and|,)\b|\p{Ll}+s\b)/iu.test(next)) return m;
        // Without "-ing" only a plain verb with its object is one: "and receive the goods", not "and design".
        if (!listed && !/^(?:the|a|an|it|them|their|new|all|any|offers|with|to|up|\p{Ll}+s)\b/iu.test(next))
          return m;
        if (PAST.has(word.toLowerCase())) return m;
        const past = pastOf(word);
        return past ? `${lead}${by} ${past}` : m;
      },
    );
}

function ingOf(word: string): string {
  const w = word.toLowerCase();
  if (w.endsWith('ing')) return w;
  const known = Object.entries(IRREGULAR).find(([base, past]) => base === w || past === w)?.[0];
  if (known)
    return (
      Object.entries(ING).find(
        ([ing, past]) => past === IRREGULAR[known] && ing.startsWith(known.slice(0, 2)),
      )?.[0] ?? `${known}ing`
    );
  const base = w.endsWith('ed') ? w.slice(0, -2) : w.replace(/e$/, '');
  return `${base}ing`;
}

/** Parts a long line in two where its second half can stand alone; null when there is no such place. */
export function splitLine(text: string): [string, string] | null {
  const found: { at: number; first: string; second: string }[] = [];
  const add = (index: number, second: string | null) => {
    const first = text.slice(0, index).replace(/[,;.\s]+$/, '');
    if (second && first.length >= 50 && second.length >= 40)
      found.push({ at: index, first, second: capital(second) });
  };
  for (const m of text.matchAll(/(?:;|\.)\s+(?=\S)/g)) {
    const rest = text.slice(m.index + m[0].length);
    add(m.index, pastOf(firstWord(rest)) ? rest : null);
  }
  for (const m of text.matchAll(/(?:,|\s)\s*(?:and|while|then)\s+(\p{L}+)\s/gu)) {
    const verb = PAST.has(m[1]?.toLowerCase() ?? '')
      ? m[1]
      : (m[1] ?? '').endsWith('ing')
        ? pastOf(m[1] ?? '')
        : null;
    if (verb) add(m.index, `${verb} ${joinVerbs(text.slice(m.index + m[0].length))}`);
  }
  for (const m of text.matchAll(/,\s+(\p{L}+ing)\s/gu)) {
    const verb = pastOf(m[1] ?? '');
    if (verb && !/^(?:us|includ|be)ing$/i.test(m[1] ?? ''))
      add(m.index, `${verb} ${joinVerbs(text.slice(m.index + m[0].length))}`);
  }
  const best = found.sort((a, b) => Math.abs(a.at - text.length / 2) - Math.abs(b.at - text.length / 2))[0];
  return best ? [best.first, best.second] : null;
}

const CLICHES =
  /\b(?:highly |very |extremely )?(?:motivated|hard[- ]?working|hardworking|passionate|enthusiastic|ambitious|dynamic|results?[- ]driven|detail[- ]oriented|self[- ]motivated|dedicated|energetic|fast learner|quick learner|team player|go[- ]getter|goal[- ]oriented)\b/gi;
/** Describing words every CV uses; null when the text has none, or would not stand without them. */
export function withoutCliches(text: string): string | null {
  if (!CLICHES.test(text)) return null;
  CLICHES.lastIndex = 0;
  const out = text
    .replace(
      new RegExp(`(?:an?\\s+)?${CLICHES.source}(?:\\s*(?:,|and|&)\\s*(?=${CLICHES.source}))?`, 'gi'),
      '',
    )
    .replace(/^[\s,]*(?:and|&)?\s*/i, '')
    .replace(/([.!?]\s+)(?:,|and)\s+/gi, '$1')
    .replace(/\s*,(?:\s*,)+/g, ',')
    .replace(/ {2,}/g, ' ')
    .replace(/\s+([,.])/g, '$1')
    .trim();
  const words = out.split(/\s+/).filter(Boolean).length;
  return words >= 6 && !/\bi am\b/i.test(out) && !/\b(?:and|with|a|an|as)\s*[.,]/i.test(out)
    ? capital(out)
    : null;
}
