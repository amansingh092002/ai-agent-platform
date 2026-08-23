import '@testing-library/jest-dom/vitest'

// Node 20+'s own experimental global `localStorage` can shadow jsdom's window.localStorage in
// this Vitest/jsdom version combination, leaving the bare global `localStorage` undefined even
// though `window.localStorage` works fine. Every app module (tokenStorage.ts, userStorage.ts)
// uses the bare global, matching real browser code, so tests need it wired the same way.
if (typeof globalThis.localStorage === 'undefined' || globalThis.localStorage === null) {
  Object.defineProperty(globalThis, 'localStorage', {
    value: window.localStorage,
    writable: true,
  })
}

