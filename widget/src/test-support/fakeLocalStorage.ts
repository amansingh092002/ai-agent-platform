/**
 * A minimal in-memory stand-in for the {@code Storage} interface, used in tests via {@code
 * vi.stubGlobal('localStorage', createFakeLocalStorage())}. Needed because this Node/jsdom
 * combination's own native, experimental {@code localStorage} global (see the
 * "--localstorage-file was not provided" warning Node prints without it) leaves {@code
 * window.localStorage} undefined rather than falling back to jsdom's implementation -- storage.ts
 * itself is untouched and still just calls the real {@code window.localStorage} API at runtime.
 */
export function createFakeLocalStorage(): Storage {
  const store = new Map<string, string>()
  return {
    getItem: (key: string) => store.get(key) ?? null,
    setItem: (key: string, value: string) => {
      store.set(key, value)
    },
    removeItem: (key: string) => {
      store.delete(key)
    },
    clear: () => store.clear(),
    key: (index: number) => Array.from(store.keys())[index] ?? null,
    get length() {
      return store.size
    },
  }
}
