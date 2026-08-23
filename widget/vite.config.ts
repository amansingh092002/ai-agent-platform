/// <reference types="vitest/config" />
import { resolve } from 'node:path'
import { defineConfig } from 'vite'

// Builds a single, dependency-free IIFE bundle (widget.js) that runs immediately as a plain
// <script> tag -- no <script type="module">, no separate chunks, no CSS file to also link.
// This is deliberately NOT a Vite "app" build: there is no index.html entry point, because this
// artifact is never opened directly -- it is embedded into arbitrary third-party pages.
export default defineConfig({
  build: {
    lib: {
      entry: resolve(__dirname, 'src/main.ts'),
      name: 'AiAgentWidget',
      formats: ['iife'],
      fileName: () => 'widget.js',
    },
    rollupOptions: {
      output: {
        // Everything (including the injected CSS-in-JS below) lives in the one file that gets
        // embedded -- a host site's <script> tag must not have to also discover/load a second
        // stylesheet URL.
        inlineDynamicImports: true,
      },
    },
    // Bundle size on a script every visited third-party page downloads directly matters far
    // more than for the authenticated dashboard app -- minified is the only production output.
    minify: true,
  },
  test: {
    environment: 'jsdom',
    // jsdom only enables storage APIs (localStorage/sessionStorage) for a non-opaque origin --
    // its default test URL ("about:blank" in some jsdom/Vitest version combinations) leaves
    // window.localStorage undefined, which storage.ts depends on. Same fix as the dashboard
    // frontend's vite.config.ts.
    environmentOptions: {
      jsdom: {
        url: 'http://localhost:3000',
      },
    },
    globals: true,
  },
})
