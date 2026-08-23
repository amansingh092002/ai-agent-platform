import type {} from 'vitest/config'
import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react'

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
  },
  test: {
    environment: 'jsdom',
    // jsdom only enables storage APIs (localStorage/sessionStorage) for a non-opaque origin --
    // its default test URL ("about:blank" in some jsdom/Vitest version combinations) leaves
    // window.localStorage undefined. An explicit http(s) URL fixes this.
    environmentOptions: {
      jsdom: {
        url: 'http://localhost:3000',
      },
    },
    globals: true,
    setupFiles: './src/test/setup.ts',
  },
})
