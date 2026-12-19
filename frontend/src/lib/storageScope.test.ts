import { describe, expect, it } from 'vitest';
import { scopeStorage } from './storageScope';

/** A Storage-like object with its own prototype, so the test never patches the real Storage. */
function makeStore() {
  const data = new Map<string, string>();
  const proto = {
    get length() {
      return data.size;
    },
    key(i: number) {
      return [...data.keys()][i] ?? null;
    },
    getItem(k: string) {
      return data.get(k) ?? null;
    },
    setItem(k: string, v: string) {
      data.set(k, v);
    },
    removeItem(k: string) {
      data.delete(k);
    },
    clear() {
      data.clear();
    },
  };
  const store = Object.create(proto) as Storage;
  return { store, proto: proto as unknown as Storage, data };
}

describe('scopeStorage', () => {
  it('keeps the demo keys apart from the real site', () => {
    const { store, proto, data } = makeStore();
    data.set('jobradar.refreshToken', 'real-token');
    scopeStorage('demo:', proto);

    expect(store.getItem('jobradar.refreshToken')).toBeNull();
    store.setItem('jobradar.refreshToken', 'mock-token');
    expect(store.getItem('jobradar.refreshToken')).toBe('mock-token');
    expect(data.get('jobradar.refreshToken')).toBe('real-token');

    store.clear();
    expect(data.get('jobradar.refreshToken')).toBe('real-token');
    expect(data.has('demo:jobradar.refreshToken')).toBe(false);
  });
});
