/// <reference types="vitest/config" />
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// Dev proxy target: the dev backend by default; NOVA_API_TARGET=http://localhost:8088 uses the production-style stack.
const apiTarget = process.env.NOVA_API_TARGET ?? 'http://localhost:8080'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: 5173,
    proxy: {
      // Present the target's own origin so its CORS check accepts proxied dev requests.
      '/api': { target: apiTarget, headers: { origin: apiTarget } },
      '/ws': { target: apiTarget.replace(/^http/, 'ws'), ws: true },
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    css: false,
    // Full-app renders in StrictMode with axe checks; allow for a busy machine.
    testTimeout: 15_000,
  },
})
