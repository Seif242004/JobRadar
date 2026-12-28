import { contentOf, headingOf, type Resume } from '../model';
import { headingOf as sectionNamed, parseResumeText } from '../parse';
import { readDoc } from '../pdfText';
import { applyEdits, likeness, lookOf, pairUp } from './applyEdits';
import { plainFlow, plainLook, stylesOf } from './compose';
import { bare } from './editFlow';
import { familyOf, loadFaces, type Faces } from './fonts';
import { lineText, type Flow, type LayoutProblems, type TextStyle } from './model';
import { readPages } from './readPage';
import { paginate, writePdf } from './writePdf';

/**
 * The CV as a PDF, made in this browser: the uploaded file itself while nothing has changed, the same page
 * with the changes set into it once something has, or a clean page for a CV that never was a file.
 */

export interface CvPage {
  bytes: ArrayBuffer;
  /** The person's own file, untouched. */
  untouched: boolean;
  /** Set on JobRadar's plain page instead of the file's own layout. */
  clean: boolean;
  /** Fonts of the file that only have a near likeness here. */
  otherFonts: string[];
  /** Sections that had to be set anew because their words could not be found on the page. */
  reset: string[];
  pages: number;
}

interface FileRead {
  flow: Flow;
  problems: LayoutProblems;
  resume: Resume;
}

const reads = new WeakMap<ArrayBuffer, Promise<FileRead>>();

/** Reads a file once: its layout and what it says. */
export function readFile(bytes: ArrayBuffer): Promise<FileRead> {
  const known = reads.get(bytes);
  if (known) return known;
  const read = (async () => {
    const [pdfjs, worker] = await Promise.all([
      import('pdfjs-dist'),
      import('pdfjs-dist/build/pdf.worker.min.mjs?url'),
    ]);
    pdfjs.GlobalWorkerOptions.workerSrc = worker.default;
    const task = pdfjs.getDocument({ data: bytes.slice(0), fontExtraProperties: true, verbosity: 0 });
    try {
      const doc = await task.promise;
      const resume = parseResumeText(await readDoc(doc));
      const { flow, problems } = await readPages(doc, pdfjs.OPS);
      return { flow, problems, resume };
    } finally {
      void task.destroy();
    }
  })();
  reads.set(bytes, read);
  read.catch(() => reads.delete(bytes));
  return read;
}

const untitledPage = (flow: Flow) => !flow.lines.some((l) => sectionNamed(lineText(l.atoms)));

/** What the review needs to know about a file's layout. */
export function layoutOf(read: FileRead): NonNullable<Resume['layout']> {
  const titles = new Set(
    ['summary', 'education', 'experience', 'projects', 'skills'].map((k) => bare(headingOf(read.resume, k))),
  );
  for (const x of read.resume.extra) titles.add(bare(x.heading));
  const texts = read.flow.lines.map((l) => lineText(l.atoms));
  const end = texts.findIndex(
    (l, i) => i > 0 && titles.has(bare(l.replace(/^\s*(?:\d{1,2}|[IVX]{1,4})[.)]\s*/, ''))),
  );
  const untitled = !read.problems.columns && untitledPage(read.flow);
  return { ...read.problems, untitled, header: end > 0 ? texts.slice(0, end) : [] };
}

/** Gives the entries read from a file the ids of the same entries in the CV that is being edited. */
export function withIdsOf(read: Resume, now: Resume): Resume {
  const matched = <T extends { id: string }>(a: T[], b: { id: string }[], title: (x: never) => string) => {
    const pairs = pairUp(
      a.map((x) => title(x as never)),
      b.map((x) => title(x as never)),
    );
    return a.map((x, i) => {
      const j = pairs.find(([p]) => p === i)?.[1] ?? -1;
      return j >= 0 ? { ...x, id: b[j]?.id ?? x.id } : x;
    });
  };
  const extra = matched(read.extra, now.extra, (x: Resume['extra'][number]) => x.heading);
  const ids = new Map(read.extra.map((x, i) => [x.id, extra[i]?.id ?? x.id]));
  return {
    ...read,
    extra,
    order: read.order.map((k) => ids.get(k) ?? k),
    education: matched(
      read.education,
      now.education,
      (x: Resume['education'][number]) => `${x.degree} ${x.school}`,
    ),
    experience: matched(
      read.experience,
      now.experience,
      (x: Resume['experience'][number]) => `${x.role} ${x.company} ${x.team}`,
    ),
    projects: matched(read.projects, now.projects, (x: Resume['projects'][number]) => x.name),
    skills: matched(read.skills, now.skills, (x: Resume['skills'][number]) => `${x.label} ${x.items}`),
  };
}

/** The CV as read from its file: kept since the upload, or read again for one uploaded before that. */
function baselineOf(resume: Resume, file: FileRead): Resume | null {
  if (resume.read) return resume.read;
  if (resume.origin === 'pdf') return resume;
  const again = withIdsOf(file.resume, resume);
  const text = (r: Resume) => [r.name, r.email, ...r.experience.map((e) => e.role + e.company)].join(' ');
  // A CV saved before the line under the name was read has none to compare.
  if (!resume.headline) again.headline = '';
  // A file left from another CV is no guide to this one.
  return likeness(text(again), text(resume)) > 0.6 ? again : null;
}

type Fetch = Parameters<typeof loadFaces>[1];
const plainStyles = (r: Resume) => stylesOf(plainLook(undefined, r.design));
const stylesIn = (flow: Flow): TextStyle[] => flow.lines.flatMap((l) => l.atoms.map((a) => a.style));

export interface PageOptions {
  get?: Fetch;
  read?: (bytes: ArrayBuffer) => Promise<FileRead>;
  /** For a CV that has to be one page: the lines of a longer file may move up onto the first page too. */
  onePage?: boolean;
}

/** The CV set on its page, before it is written out; `flow` is null while the file stays as it is. */
interface Laid {
  flow: Flow | null;
  faces: Faces | null;
  source: FileRead | null;
  reset: string[];
}

async function layOut(
  resume: Resume,
  file: ArrayBuffer | null,
  { get, read = readFile, onePage = false }: PageOptions,
): Promise<Laid> {
  const clean = async (): Promise<Laid> => {
    const faces = await loadFaces(plainStyles(resume), get);
    return { flow: plainFlow(faces, resume), faces, source: null, reset: [] };
  };
  if (!file || resume.look === 'clean') return clean();
  const same = resume.origin === 'pdf' && (!resume.read || contentOf(resume.read) === contentOf(resume));
  // How many pages the file has is only asked for a CV that has to be one.
  if (same && !onePage) return { flow: null, faces: null, source: null, reset: [] };
  const source = await read(file);
  if (same) return { flow: null, faces: null, source, reset: [] };
  const was = baselineOf(resume, source);
  if (!was || source.problems.columns || untitledPage(source.flow)) return clean();
  if (contentOf(was) === contentOf(resume)) return { flow: null, faces: null, source, reset: [] };

  const used = [...stylesIn(source.flow), ...stylesOf(lookOf(source.flow, was))];
  const faces: Faces = await loadFaces(used, get);
  const { flow, reset } = applyEdits({ faces, flow: source.flow }, was, resume);
  return { flow: onePage ? { ...flow, pages: 1 } : flow, faces, source, reset };
}

const pagesOf = ({ flow, source }: Laid) => (flow ? paginate(flow).length : (source?.problems.pages ?? 1));

/** How many pages the CV takes, without writing the file. */
export async function countPages(resume: Resume, file: ArrayBuffer | null, options: PageOptions = {}) {
  return pagesOf(await layOut(resume, file, options));
}

export async function makePage(
  resume: Resume,
  file: ArrayBuffer | null,
  options: PageOptions = {},
): Promise<CvPage> {
  const about = { title: `${resume.name || 'CV'} CV`, author: resume.name };
  const laid = await layOut(resume, file, options);
  const { flow, faces, source, reset } = laid;
  const pages = pagesOf(laid);
  if (!flow || !faces) {
    if (!file) throw new Error('no page');
    return { bytes: file, untouched: true, clean: false, otherFonts: [], reset: [], pages };
  }
  const bytes = await writePdf(flow, faces, about);
  if (!source)
    return { bytes: bytes.slice().buffer, untouched: false, clean: true, otherFonts: [], reset: [], pages };
  // A font used for a word or two is not worth a remark.
  const amount = new Map<string, number>();
  let total = 0;
  for (const a of source.flow.lines.flatMap((l) => l.atoms)) {
    total += a.text.length;
    if (!familyOf(a.style).same)
      amount.set(fontName(a.style.font), (amount.get(fontName(a.style.font)) ?? 0) + a.text.length);
  }
  const otherFonts = [...amount].filter(([name, n]) => name && n > total * 0.05).map(([name]) => name);
  return { bytes: bytes.slice().buffer, untouched: false, clean: false, otherFonts, reset, pages };
}

/** "ABCDEF+Trebuchet-BoldMT" as "Trebuchet". */
const fontName = (font: string) =>
  font
    .replace(/^[A-Z]{6}\+/, '')
    .replace(/[-,]?(?:bold|italic|oblique|regular|roman|medium|light|semibold|PSMT|MT)+$/gi, '')
    .replace(/[-,]+$/, '')
    .replace(/(\p{Ll})(\p{Lu})/gu, '$1 $2')
    .trim();
