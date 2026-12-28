import { review as t } from '@/i18n/review';
import { fmt } from '@/i18n/fmt';
import { dateRange, filled, type Resume } from '../model';
import { readDate, type Finding, type Target } from './review';

/**
 * Small mistakes that cost an interview all the same: an address with a letter out of place, a phone number one
 * digit short, a job that ends before it starts. Each is certain from the CV alone, so nothing is guessed.
 */

export type Slip = Pick<Finding, 'check' | 'cost' | 'title' | 'why' | 'place' | 'target' | 'how'> & {
  before?: string;
};

const MAIL: [RegExp, string][] = [
  [/@(?:gmial|gmai|gamil|gnail|gmal|gmaill|gmil|gimail|gemail)\.com$/i, '@gmail.com'],
  [/@gmail\.(?:con|cm|co|comm|om|cpm|vom|coom|comn)$/i, '@gmail.com'],
  [/@gmail$/i, '@gmail.com'],
  [/@(?:yaho|yahooo|yhaoo|yhoo)\.com$/i, '@yahoo.com'],
  [/@yahoo\.(?:con|cm|comm|cpm)$/i, '@yahoo.com'],
  [/@(?:hotmial|hotmal|hotmil|hotmai|hormail)\.com$/i, '@hotmail.com'],
  [/@hotmail\.(?:con|cm|comm)$/i, '@hotmail.com'],
  [/@(?:outlok|outloo|outlokk|oulook)\.com$/i, '@outlook.com'],
  [/@outlook\.(?:con|cm|comm)$/i, '@outlook.com'],
];
/** "name@gmial.com" → "name@gmail.com"; null when the address has no known slip. */
export function mailMeant(email: string): string | null {
  const found = MAIL.find(([re]) => re.test(email.trim()));
  return found ? email.trim().replace(found[0], found[1]) : null;
}

/** An Egyptian mobile number that no phone can call: too short, too long, or with a prefix nobody has. */
export function wrongMobile(phone: string): boolean {
  const digits = phone.replace(/\D/g, '');
  const own = /^(?:0020|20|0)?(1\d*)$/.exec(digits)?.[1];
  if (!own || (!digits.startsWith('0') && !digits.startsWith('20'))) return false;
  return !/^1[0125]\d{8}$/.test(own);
}

const plain = (s: string) =>
  s
    .toLowerCase()
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .trim();
/** A list of skills cut at its commas, those in brackets left whole. */
const SEPARATOR = /\s*[,;]\s*(?![^()]*\))/;

export function slips(
  r: Resume,
  placeOf: (list: 'experience' | 'projects' | 'education', id: string) => string,
  skillsPlace: string,
): Slip[] {
  const out: Slip[] = [];
  const meant = mailMeant(r.email);
  if (meant)
    out.push({
      check: 'contact',
      cost: 2.5,
      ...t.slips.mail,
      place: t.top,
      before: r.email,
      target: { at: 'contact', field: 'email' },
      how: { kind: 'swap', after: meant, safe: false },
    });
  if (wrongMobile(r.phone))
    out.push({
      check: 'contact',
      cost: 2.5,
      title: t.slips.phone.title,
      why: t.slips.phone.why,
      place: t.top,
      before: r.phone,
      target: { at: 'contact', field: 'phone' },
      how: { kind: 'write', label: t.contact.phone.label, placeholder: '+20 100 000 0000', start: r.phone },
    });
  r.links.forEach((l, i) => {
    if (!/^(?:https?:\/\/)?(?:\w+\.)?(?:linkedin\.com(?:\/in)?|github\.com)\/?$/i.test(l.url.trim())) return;
    out.push({
      check: 'links',
      cost: 1.5,
      ...t.slips.link,
      place: t.top,
      before: l.url,
      target: { at: 'link', i },
      how: { kind: 'write', label: t.link.label, placeholder: t.link.placeholder },
    });
  });

  const months = (s: string) => {
    const d = readDate(s);
    return d ? { first: d.year * 12 + (d.month ?? 0), last: d.year * 12 + (d.month ?? 11) } : null;
  };
  const backwards = (['experience', 'projects', 'education'] as const).flatMap((list) =>
    r[list].flatMap((e) => {
      const [from, to] = [months(e.start), months(e.end)];
      return from && to && from.first > to.last ? [{ list, e }] : [];
    }),
  );
  for (const { list, e } of backwards)
    out.push({
      check: 'dates',
      cost: 2 / backwards.length,
      ...t.slips.backwards,
      place: placeOf(list, e.id),
      before: dateRange(e.start, e.end),
      target: { at: 'dates', list, id: e.id },
      how: { kind: 'dates' },
    });

  const lines = (['experience', 'projects'] as const).flatMap((list) =>
    r[list].flatMap((e) => e.bullets.map((text, i) => ({ list, id: e.id, i, text: text.trim() }))),
  );
  const said = new Set<string>();
  for (const l of lines) {
    const key = plain(l.text);
    if (!key) continue;
    if (said.has(key))
      out.push({
        check: 'filler',
        cost: 1.5,
        title: t.slips.twice.title,
        why: t.slips.twice.why,
        place: placeOf(l.list, l.id),
        before: l.text,
        target: { at: 'bullet', list: l.list, id: l.id, i: l.i },
        how: { kind: 'act', label: t.slips.twice.act, safe: true },
      });
    said.add(key);
  }

  const written = lines.filter((l) => l.text);
  const stopped = written.filter((l) => endsWithStop(l.text)).length;
  if (written.length > 2 && stopped > 0 && stopped < written.length)
    out.push({
      check: 'spelling',
      cost: 0.5,
      title: t.slips.stops.title,
      why: fmt(t.slips.stops.why, { n: stopped, all: written.length }),
      place: t.wholeCv,
      target: { at: 'stops' },
      how: { kind: 'act', label: t.slips.stops.act, safe: true },
    });

  const named = new Set<string>();
  for (const g of r.skills) {
    const items = g.items.split(SEPARATOR).filter(Boolean);
    const kept = items.filter((x) => {
      const key = x.toLowerCase().trim();
      const again = named.has(key);
      named.add(key);
      return !again;
    });
    if (kept.length === items.length) continue;
    const target: Target = { at: 'skill', id: g.id };
    out.push({
      check: 'filler',
      cost: 0.5,
      ...t.slips.skill,
      place: skillsPlace,
      before: g.items,
      target,
      how: kept.length
        ? { kind: 'swap', after: kept.join(', '), safe: true }
        : { kind: 'act', label: t.slips.twice.act, safe: true },
    });
  }
  return out;
}

const endsWithStop = (s: string) => /[^.]\.$/.test(s) && !/\b(?:etc|co|inc|ltd|e\.g|i\.e)\.$/i.test(s);

/** Every line ends the way most of them do: with a full stop, or without one. */
export function sameEndings(r: Resume): Resume {
  const all = [...r.experience, ...r.projects].flatMap((e) => filled(e.bullets));
  const stop = all.filter(endsWithStop).length > all.length / 2;
  const set = (b: string) => {
    const s = b.trim();
    if (!s || endsWithStop(s) === stop) return b;
    return stop ? (/[.!?:;]$/.test(s) ? b : `${s}.`) : s.slice(0, -1);
  };
  const each = <T extends { bullets: string[] }>(e: T) => ({ ...e, bullets: e.bullets.map(set) });
  return { ...r, experience: r.experience.map(each), projects: r.projects.map(each) };
}
