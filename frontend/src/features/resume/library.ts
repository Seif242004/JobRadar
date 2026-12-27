import { useSyncExternalStore } from 'react';
import { z } from 'zod';
import { newId, resumeSchema, type Resume } from './model';
import { forgetOriginal, stashOriginal } from './originalFile';
import { loadResume, RESUME_KEY, saveResume } from './storage';

/**
 * The CV library: several named versions of the person's CV ("AI", "Backend", "Frontend"), each a
 * polished one-page CV, plus at most one "Main" CV that holds every detail and is only read from.
 *
 * The version being edited stays where the single CV always lived (RESUME_KEY, and the "cv-original"
 * file), so every screen that reads "the CV" keeps working. The other versions wait here. Switching
 * swaps them, which keeps one source of truth per version with no copies to fall out of step.
 */

export const LIBRARY_KEY = 'jobradar.cvs.v1';
const CHANGE_EVENT = 'jobradar:cv-library';

/** "page" is a finished one-page CV a job gets; "main" is the long reference CV with everything. */
export const cvKindSchema = z.enum(['page', 'main']);
export type CvKind = z.infer<typeof cvKindSchema>;

const entrySchema = z.object({
  id: z.string().min(1),
  name: z.string().default(''),
  kind: cvKindSchema.default('page'),
  /** Unset for the active version, whose CV lives at RESUME_KEY. */
  resume: resumeSchema.nullish(),
});
const librarySchema = z.object({
  version: z.literal(1).default(1),
  activeId: z.string().min(1),
  items: z.array(entrySchema).min(1),
});

type Entry = z.infer<typeof entrySchema>;
type Library = z.infer<typeof librarySchema>;

/** One version as screens see it: the active one carries the CV being edited. */
export interface CvVersionEntry {
  id: string;
  name: string;
  kind: CvKind;
  active: boolean;
  resume: Resume | null;
}

export const FIRST_ID = 'cv-first';

function readStored(): Library | null {
  try {
    const raw = window.localStorage.getItem(LIBRARY_KEY);
    if (!raw) return null;
    const parsed = librarySchema.safeParse(JSON.parse(raw));
    if (!parsed.success) return null;
    // A library whose active id points nowhere is repaired rather than thrown away.
    const lib = parsed.data;
    const firstItem = lib.items[0];
    if (firstItem && !lib.items.some((i) => i.id === lib.activeId)) lib.activeId = firstItem.id;
    return lib;
  } catch {
    return null;
  }
}

/** The stored library, or the one the single CV from before implies (named "My CV"). */
function current(): Library {
  return (
    readStored() ?? { version: 1, activeId: FIRST_ID, items: [{ id: FIRST_ID, name: '', kind: 'page' }] }
  );
}

function write(lib: Library): boolean {
  try {
    // The active version's CV is never stored twice.
    const items = lib.items.map((i) => (i.id === lib.activeId ? { ...i, resume: undefined } : i));
    window.localStorage.setItem(LIBRARY_KEY, JSON.stringify({ ...lib, items }));
  } catch {
    return false;
  }
  window.dispatchEvent(new Event(CHANGE_EVENT));
  return true;
}

let cachedKey: string | undefined;
let cachedList: CvVersionEntry[] = [];

/** Every version, the active one first in its place, with its CV. */
export function listVersions(): CvVersionEntry[] {
  let libRaw: string | null = null;
  let cvRaw: string | null = null;
  try {
    libRaw = window.localStorage.getItem(LIBRARY_KEY);
    cvRaw = window.localStorage.getItem(RESUME_KEY);
  } catch {
    // Storage is off: there is at most the CV in memory, so an empty list is honest.
  }
  const key = `${libRaw ?? ''}\u0000${cvRaw ?? ''}`;
  if (key === cachedKey) return cachedList;
  cachedKey = key;
  const lib = current();
  const active = loadResume();
  cachedList = lib.items.map((i: Entry) => ({
    id: i.id,
    name: i.name,
    kind: i.kind,
    active: i.id === lib.activeId,
    resume: i.id === lib.activeId ? active : (i.resume ?? null),
  }));
  return cachedList;
}

/** The name shown for a version: its own, or a sensible one when it has none yet. */
export function versionName(
  v: Pick<CvVersionEntry, 'name' | 'kind'>,
  index: number,
  fallback: string,
): string {
  if (v.name.trim()) return v.name.trim();
  if (v.kind === 'main') return 'Main';
  return index === 0 ? fallback : `${fallback} ${index + 1}`;
}

/**
 * Makes another version the one being edited. The CV and file being edited are put away under the
 * old version first, so nothing is lost if the page closes half way.
 */
export async function switchVersion(id: string): Promise<boolean> {
  const lib = current();
  if (id === lib.activeId || !lib.items.some((i) => i.id === id)) return false;
  const outgoing = loadResume();
  const target = lib.items.find((i) => i.id === id);
  const items = lib.items.map((i) => (i.id === lib.activeId ? { ...i, resume: outgoing } : i));
  // Put the outgoing CV in the library before touching the active slot.
  try {
    window.localStorage.setItem(LIBRARY_KEY, JSON.stringify({ ...lib, items }));
  } catch {
    return false;
  }
  await stashOriginal(lib.activeId, id);
  saveResume(target?.resume ?? null);
  return write({ ...lib, activeId: id, items });
}

/** Adds an empty version and makes it the one being edited, so the next step is uploading it. */
export async function addVersion(name: string, kind: CvKind): Promise<string | null> {
  const lib = current();
  // Only one Main: it is the reference every one-page version borrows from.
  const fixed =
    kind === 'main'
      ? lib.items.map((i) => (i.kind === 'main' ? { ...i, kind: 'page' as const } : i))
      : lib.items;
  const id = newId('cv');
  const next: Library = { ...lib, items: [...fixed, { id, name: name.trim(), kind }] };
  if (!write(next)) return null;
  return (await switchVersion(id)) ? id : null;
}

export function renameVersion(id: string, name: string): boolean {
  const lib = current();
  return write({ ...lib, items: lib.items.map((i) => (i.id === id ? { ...i, name: name.trim() } : i)) });
}

/** Marks a version as the Main reference CV (only one can be) or as a one-page CV. */
export function setVersionKind(id: string, kind: CvKind): boolean {
  const lib = current();
  return write({
    ...lib,
    items: lib.items.map((i) => {
      if (i.id === id) return { ...i, kind };
      return kind === 'main' && i.kind === 'main' ? { ...i, kind: 'page' as const } : i;
    }),
  });
}

export interface RemovedVersion {
  /** Puts the version back where it was, with its CV and its file. */
  undo: () => Promise<void>;
  /** Lets go of the file too, once there is no way back. */
  forget: () => Promise<void>;
}

/** Where the file of an only CV waits while its removal can still be undone. */
const NOWHERE = 'removed';

/**
 * Removes a version. Removing the active one switches to the next version first. The CV exists only in
 * this browser, so the answer carries the way back; null when nothing was removed.
 */
export async function removeVersion(id: string): Promise<RemovedVersion | null> {
  const before = current();
  const at = before.items.findIndex((i) => i.id === id);
  const entry = before.items[at];
  if (!entry) return null;
  const wasActive = id === before.activeId;
  const resume = wasActive ? loadResume() : (entry.resume ?? null);

  if (before.items.length <= 1) {
    await stashOriginal(id, NOWHERE);
    saveResume(null);
    if (!write({ ...before, items: [{ id, name: '', kind: 'page' }] })) return null;
    return {
      undo: async () => {
        await stashOriginal(NOWHERE, id);
        saveResume(resume);
        write({ ...current(), items: [{ ...entry, resume: undefined }] });
      },
      forget: () => forgetOriginal(id),
    };
  }

  if (wasActive) {
    const other = before.items.find((i) => i.id !== id);
    if (!other || !(await switchVersion(other.id))) return null;
  }
  const lib = current();
  if (!write({ ...lib, items: lib.items.filter((i) => i.id !== id) })) return null;
  return {
    undo: async () => {
      const now = current();
      const items = [...now.items];
      items.splice(Math.min(at, items.length), 0, { ...entry, resume });
      write({ ...now, items });
      if (wasActive) await switchVersion(id);
    },
    forget: () => forgetOriginal(id),
  };
}

function subscribe(onChange: () => void) {
  const onStorage = (e: StorageEvent) => {
    if (e.key === LIBRARY_KEY || e.key === RESUME_KEY) onChange();
  };
  window.addEventListener(CHANGE_EVENT, onChange);
  window.addEventListener('jobradar:resume', onChange);
  window.addEventListener('storage', onStorage);
  return () => {
    window.removeEventListener(CHANGE_EVENT, onChange);
    window.removeEventListener('jobradar:resume', onChange);
    window.removeEventListener('storage', onStorage);
  };
}

const NONE: CvVersionEntry[] = [];

/** Every version in the library, kept current across tabs. */
export function useCvLibrary(): CvVersionEntry[] {
  return useSyncExternalStore(subscribe, listVersions, () => NONE);
}

/** True when the library has a one-page CV to tailor, so the light, on-device tailoring can run. */
export function useCanTailorLocally(): boolean {
  const versions = useCvLibrary();
  return versions.some((v) => v.kind === 'page' && v.resume);
}
