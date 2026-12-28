import { useEffect, useState } from 'react';

/**
 * The CV file as it was uploaded, kept in this browser (IndexedDB) so CV studio can show and
 * download the person's own PDF unchanged. What JobRadar read from it lives next to it in the
 * stored CV; this file is never rewritten. Nothing here leaves the device.
 */

const DEMO_DB = 'jobradar-demo';
/**
 * The demo site shares this origin with the real one, and a database is shared by origin: with one name, a CV
 * tried in the demo took the place of the file in the person's own account.
 */
const DB = import.meta.env.VITE_DEMO_SITE === 'true' ? DEMO_DB : 'jobradar';
const STORE = 'files';
const KEY = 'cv-original';
const CHANGE_EVENT = 'jobradar:cv-original';

export interface OriginalFile {
  name: string;
  type: string;
  size: number;
  savedAt: string;
  bytes: ArrayBuffer;
}

function open(name = DB): Promise<IDBDatabase | null> {
  if (typeof indexedDB === 'undefined') return Promise.resolve(null);
  return new Promise((resolve) => {
    try {
      const req = indexedDB.open(name, 1);
      req.onupgradeneeded = () => {
        if (!req.result.objectStoreNames.contains(STORE)) req.result.createObjectStore(STORE);
      };
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => resolve(null);
      req.onblocked = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
}

function run<T>(
  mode: IDBTransactionMode,
  act: (store: IDBObjectStore) => IDBRequest<T>,
  name = DB,
): Promise<T | null> {
  return open(name).then(
    (db) =>
      new Promise((resolve) => {
        if (!db) {
          resolve(null);
          return;
        }
        try {
          const tx = db.transaction(STORE, mode);
          const req = act(tx.objectStore(STORE));
          tx.oncomplete = () => {
            db.close();
            resolve(req.result);
          };
          tx.onerror = () => {
            db.close();
            resolve(null);
          };
        } catch {
          db.close();
          resolve(null);
        }
      }),
  );
}

/** The file a visitor uploaded in the demo, to bring along into their own account. */
export async function originalInDemo(): Promise<File | null> {
  const found = (await run<unknown>('readonly', (store) => store.get(KEY), DEMO_DB)) as OriginalFile | null;
  return found?.bytes ? new File([found.bytes], found.name, { type: found.type }) : null;
}

/** Keeps the uploaded file. Resolves false when this browser cannot store it (private mode). */
export async function saveOriginal(file: File): Promise<boolean> {
  const value: OriginalFile = {
    name: file.name,
    type: file.type || 'application/pdf',
    size: file.size,
    savedAt: new Date().toISOString(),
    bytes: await file.arrayBuffer(),
  };
  const ok = (await run('readwrite', (s) => s.put(value, KEY))) !== null;
  if (ok) window.dispatchEvent(new Event(CHANGE_EVENT));
  return ok;
}

export async function loadOriginal(): Promise<OriginalFile | null> {
  const value = await run<unknown>('readonly', (s) => s.get(KEY));
  if (!value || typeof value !== 'object' || !('bytes' in value)) return null;
  return value as OriginalFile;
}

export async function clearOriginal(): Promise<void> {
  await run('readwrite', (s) => s.delete(KEY));
  window.dispatchEvent(new Event(CHANGE_EVENT));
}

/**
 * Swaps files when the CV being edited changes version: the active file is put away under the
 * outgoing version's id, and the incoming version's file (if it has one) becomes the active file.
 */
export async function stashOriginal(fromId: string, toId: string): Promise<void> {
  const active = await run<unknown>('readonly', (s) => s.get(KEY));
  const incoming = await run<unknown>('readonly', (s) => s.get(`${KEY}:${toId}`));
  if (active) await run('readwrite', (s) => s.put(active, `${KEY}:${fromId}`));
  else await run('readwrite', (s) => s.delete(`${KEY}:${fromId}`));
  if (incoming) await run('readwrite', (s) => s.put(incoming, KEY));
  else await run('readwrite', (s) => s.delete(KEY));
  await run('readwrite', (s) => s.delete(`${KEY}:${toId}`));
  window.dispatchEvent(new Event(CHANGE_EVENT));
}

/** Deletes the file kept for a version that is gone. */
export async function forgetOriginal(id: string): Promise<void> {
  await run('readwrite', (s) => s.delete(`${KEY}:${id}`));
}

/** The kept file of any version: the active one's sits under the plain key. */
export async function loadOriginalOf(id: string, active: boolean): Promise<OriginalFile | null> {
  const value = await run<unknown>('readonly', (s) => s.get(active ? KEY : `${KEY}:${id}`));
  if (!value || typeof value !== 'object' || !('bytes' in value)) return null;
  return value as OriginalFile;
}

export const onOriginalChange = (fn: () => void) => {
  window.addEventListener(CHANGE_EVENT, fn);
  return () => window.removeEventListener(CHANGE_EVENT, fn);
};

/** The kept file, reloaded whenever a new one is saved. Undefined while it is being read. */
export function useOriginal(): OriginalFile | null | undefined {
  const [value, setValue] = useState<OriginalFile | null | undefined>(undefined);
  useEffect(() => {
    let live = true;
    const load = () => void loadOriginal().then((f) => live && setValue(f));
    load();
    const off = onOriginalChange(load);
    return () => {
      live = false;
      off();
    };
  }, []);
  return value;
}
