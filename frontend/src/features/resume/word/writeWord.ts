import { companyWithTeam, dateRange, filled, sectionOrder, type Resume } from '../model';
import { zipFiles } from './zipFiles';

/**
 * The CV as a Word file, for sites and recruiters that ask for one: real headings and lists, one column,
 * dates on the right, no tables or boxes, so a hiring system reads it in order. A plain page, not the
 * uploaded file's look.
 */
export const WORD_TYPE = 'application/vnd.openxmlformats-officedocument.wordprocessingml.document';

const W = 'xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"';
const R = 'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"';
const HEAD = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>';
/** A4, in twentieths of a point. */
const PAGE = { width: 11906, height: 16838 };

/** How closely the file is set: type size in half points, line spacing in 240ths, margins, and the room between parts. */
export interface WordSetting {
  size: number;
  line: number;
  side: number;
  top: number;
  air: number;
}
/** From 10.5 pt with 1.9 cm sides down to 8.5 pt with 1 cm; fitWord.ts takes the first that keeps to one page. */
export const WORD_SETTINGS: readonly [WordSetting, ...WordSetting[]] = [
  { size: 21, line: 245, side: 1077, top: 900, air: 1 },
  { size: 20, line: 242, side: 1000, top: 820, air: 0.9 },
  { size: 20, line: 236, side: 850, top: 680, air: 0.7 },
  { size: 19, line: 236, side: 800, top: 640, air: 0.6 },
  { size: 19, line: 234, side: 720, top: 560, air: 0.5 },
  { size: 18, line: 245, side: 850, top: 700, air: 0.8 },
  { size: 18, line: 232, side: 720, top: 580, air: 0.5 },
  { size: 17, line: 228, side: 600, top: 480, air: 0.4 },
];

const TITLES: Record<string, string> = {
  summary: 'Summary',
  education: 'Education',
  experience: 'Experience',
  projects: 'Projects',
  skills: 'Technical Skills',
};

// Word refuses a file with control characters in its text.
const esc = (s: string) =>
  s
    // eslint-disable-next-line no-control-regex
    .replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f]/g, '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');

type Look = 'b' | 'i' | '';
/** Text with its tabs kept as tabs. */
const run = (s: string, look: Look = '') =>
  s
    ? `<w:r>${look ? `<w:rPr><w:${look}/></w:rPr>` : ''}${s
        .split('\t')
        .map((x) => `<w:t xml:space="preserve">${esc(x)}</w:t>`)
        .join('<w:tab/>')}</w:r>`
    : '';
const para = (style: string, runs: string) =>
  runs ? `<w:p><w:pPr><w:pStyle w:val="${style}"/></w:pPr>${runs}</w:p>` : '';
/** Something on the left with something on the right edge. */
const row = (left: string, look: Look, right: string, style = 'Entry') =>
  left.trim() || right.trim()
    ? para(style, run(left.trim(), look) + (right.trim() ? `<w:r><w:tab/></w:r>${run(right.trim())}` : ''))
    : '';

/** With `letter`, a cover letter under the same name and contact line instead of the CV. */
export function wordOf(
  r: Resume,
  letter?: string,
  set: WordSetting = WORD_SETTINGS[0],
): Uint8Array<ArrayBuffer> {
  const links: string[] = [];
  const link = (label: string, url: string) => {
    if (!/^(https?:\/\/|mailto:)/i.test(url)) return run(label);
    links.push(url);
    return `<w:hyperlink r:id="link${links.length}"><w:r><w:rPr><w:rStyle w:val="Hyperlink"/></w:rPr><w:t xml:space="preserve">${esc(label)}</w:t></w:r></w:hyperlink>`;
  };
  const contact = [
    r.email.trim() && link(r.email.trim(), `mailto:${r.email.trim()}`),
    run(r.phone.trim()),
    run(r.location.trim()),
    ...r.links
      .filter((l) => l.label.trim() || l.url.trim())
      .map((l) => link(l.label.trim() || l.url.trim(), l.url.trim())),
  ].filter(Boolean);
  const bullets = (list: string[]) =>
    filled(list)
      .map((b) => para('Bullet', run(b)))
      .join('');

  const body = [
    para('Title', run(r.name.trim())),
    ...(r.headline.trim() ? [para('Contact', run(r.headline.trim()))] : []),
    para('Contact', contact.join(run('  |  '))),
  ];
  if (letter !== undefined)
    for (const line of letter.split('\n')) body.push(line.trim() ? para('Letter', run(line.trim())) : '');
  for (const key of letter === undefined ? sectionOrder(r) : []) {
    const own = (r.headings[key] ?? '').trim();
    const heading = own === '' ? (TITLES[key] ?? '') : own;
    const parts: string[] = [];
    if (key === 'summary') parts.push(para('Normal', run(r.summary.trim())));
    else if (key === 'education')
      for (const e of r.education)
        parts.push(
          row(e.school, 'b', e.location),
          row(e.degree, 'i', dateRange(e.start, e.end), 'Detail'),
          ...e.details.split('\n').map((x) => para('Detail', run(x.trim()))),
        );
    else if (key === 'experience')
      for (const e of r.experience)
        parts.push(
          row(e.role, 'b', dateRange(e.start, e.end)),
          row(companyWithTeam(e.company, e.team), 'i', e.location, 'Detail'),
          bullets(e.bullets),
        );
    else if (key === 'projects')
      for (const p of r.projects)
        parts.push(
          row(
            [p.name, p.tech]
              .map((x) => x.trim())
              .filter(Boolean)
              .join(' | '),
            'b',
            [p.kind.trim(), dateRange(p.start, p.end)].filter(Boolean).join(', '),
          ),
          bullets(p.bullets),
        );
    else if (key === 'skills')
      for (const s of r.skills)
        if (s.items.trim())
          parts.push(para('Normal', run(s.label.trim() && `${s.label.trim()}: `, 'b') + run(s.items.trim())));
    const extra = r.extra.find((x) => x.id === key);
    if (extra)
      for (const line of extra.text.split('\n')) {
        const point = /^\s*[•●▪◦–—*-]\s+(.*)$/.exec(line);
        parts.push(point ? para('Bullet', run(point[1] ?? '')) : para('Normal', run(line.trim())));
      }
    const content = parts.join('');
    if (content) body.push(para('Heading1', run(extra ? extra.heading.trim() : heading)), content);
  }

  return zipFiles({
    '[Content_Types].xml': `${HEAD}<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="${WORD_TYPE}.main+xml"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/><Override PartName="/word/numbering.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"/></Types>`,
    '_rels/.rels': `${HEAD}<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="doc" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>`,
    'word/document.xml': `${HEAD}<w:document ${W} ${R}><w:body>${body.join('')}<w:sectPr><w:pgSz w:w="${PAGE.width}" w:h="${PAGE.height}"/><w:pgMar w:top="${set.top}" w:right="${set.side}" w:bottom="${set.top}" w:left="${set.side}" w:header="0" w:footer="0" w:gutter="0"/></w:sectPr></w:body></w:document>`,
    'word/_rels/document.xml.rels': `${HEAD}<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="styles" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/><Relationship Id="numbering" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering" Target="numbering.xml"/>${links
      .map(
        (url, i) =>
          `<Relationship Id="link${i + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink" Target="${esc(url)}" TargetMode="External"/>`,
      )
      .join('')}</Relationships>`,
    // The font of the chosen clean page, or the nearest one every Word has.
    'word/styles.xml': stylesOf(set).replaceAll('"Calibri"', `"${WORD_FONT[r.design ?? 'standard']}"`),
    'word/numbering.xml': `${HEAD}<w:numbering ${W}><w:abstractNum w:abstractNumId="0"><w:lvl w:ilvl="0"><w:start w:val="1"/><w:numFmt w:val="bullet"/><w:lvlText w:val="•"/><w:lvlJc w:val="left"/><w:pPr><w:ind w:left="284" w:hanging="227"/></w:pPr></w:lvl></w:abstractNum><w:num w:numId="1"><w:abstractNumId w:val="0"/></w:num></w:numbering>`,
  });
}

const WORD_FONT = { standard: 'Calibri', classic: 'Times New Roman', modern: 'Arial' } as const;
const style = (id: string, name: string, p: string, r = '') =>
  `<w:style w:type="paragraph" w:styleId="${id}"${id === 'Normal' ? ' w:default="1"' : ''}><w:name w:val="${name}"/>${id === 'Normal' ? '' : '<w:basedOn w:val="Normal"/>'}<w:qFormat/><w:pPr>${p}</w:pPr><w:rPr>${r}</w:rPr></w:style>`;
function stylesOf({ size, line, side, air }: WordSetting) {
  // The right tab sits on the text's edge.
  const tab = `<w:tabs><w:tab w:val="right" w:pos="${PAGE.width - 2 * side}"/></w:tabs>`;
  const sized = (times: number) => {
    const s = Math.round(size * times);
    return `<w:sz w:val="${s}"/><w:szCs w:val="${s}"/>`;
  };
  const room = (n: number) => Math.round(n * air);
  return `${HEAD}<w:styles ${W}><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:cs="Calibri" w:eastAsia="Calibri"/>${sized(1)}<w:lang w:val="en-US"/></w:rPr></w:rPrDefault></w:docDefaults>${[
    style(
      'Normal',
      'Normal',
      `<w:spacing w:before="0" w:after="${room(20)}" w:line="${line}" w:lineRule="auto"/>`,
    ),
    style(
      'Title',
      'Title',
      `<w:spacing w:after="${room(20)}"/><w:jc w:val="center"/>`,
      `<w:b/>${sized(1.71)}`,
    ),
    style('Contact', 'Contact', `<w:spacing w:after="${room(60)}"/><w:jc w:val="center"/>`, sized(0.95)),
    style(
      'Heading1',
      'heading 1',
      `<w:keepNext/><w:pBdr><w:bottom w:val="single" w:sz="6" w:space="1" w:color="444444"/></w:pBdr><w:spacing w:before="${room(140)}" w:after="${room(60)}"/><w:outlineLvl w:val="0"/>`,
      `<w:b/><w:caps/>${sized(1.1)}`,
    ),
    style('Letter', 'Letter', '<w:spacing w:before="0" w:after="200" w:line="276" w:lineRule="auto"/>'),
    style('Entry', 'Entry', `<w:keepNext/>${tab}<w:spacing w:before="${room(50)}" w:after="0"/>`),
    style('Detail', 'Detail', `${tab}<w:spacing w:after="${room(10)}"/>`),
    style(
      'Bullet',
      'List Bullet',
      `<w:numPr><w:ilvl w:val="0"/><w:numId w:val="1"/></w:numPr><w:spacing w:after="${room(10)}"/><w:ind w:left="284" w:hanging="227"/>`,
    ),
  ].join(
    '',
  )}<w:style w:type="character" w:styleId="Hyperlink"><w:name w:val="Hyperlink"/><w:rPr><w:color w:val="1F4E9E"/><w:u w:val="single"/></w:rPr></w:style></w:styles>`;
}
