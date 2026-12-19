/**
 * The demo site and the real site share one origin on GitHub Pages (/JobRadar/demo/ and /JobRadar/),
 * so they would share localStorage and sessionStorage: the demo's sample session and CV would replace
 * the real ones. The demo build calls this once at start-up to give every key its own prefix, so the
 * two never see each other's data. Only the demo build does this; the real site's keys stay as they are.
 */
export function scopeStorage(prefix: string, proto: Storage = Storage.prototype) {
  // The originals, taken off the prototype once; each is called with the storage it acts on.
  const getItem: (this: Storage, k: string) => string | null = Reflect.get(proto, 'getItem');
  const setItem: (this: Storage, k: string, v: string) => void = Reflect.get(proto, 'setItem');
  const removeItem: (this: Storage, k: string) => void = Reflect.get(proto, 'removeItem');
  const key: (this: Storage, i: number) => string | null = Reflect.get(proto, 'key');
  // Keys are read through the original methods so this wrapper never calls itself.
  const ownKeys = (store: Storage) => {
    const keys: string[] = [];
    for (let i = 0; i < store.length; i++) {
      const k = key.call(store, i);
      if (k?.startsWith(prefix)) keys.push(k);
    }
    return keys;
  };
  proto.getItem = function (this: Storage, k: string) {
    return getItem.call(this, prefix + k);
  };
  proto.setItem = function (this: Storage, k: string, value: string) {
    setItem.call(this, prefix + k, value);
  };
  proto.removeItem = function (this: Storage, k: string) {
    removeItem.call(this, prefix + k);
  };
  // clear() would also wipe the real site's keys, so it only removes this prefix's.
  proto.clear = function (this: Storage) {
    for (const k of ownKeys(this)) removeItem.call(this, k);
  };
}
