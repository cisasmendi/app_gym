import { defineConfig } from 'vite'
import { sveltekit } from '@sveltejs/kit/vite'
import adapter from '@sveltejs/adapter-static'

// SPA estática para Capacitor (Android/iOS) y web. El fallback `index.html` sirve
// cualquier ruta del cliente; toda la app corre con ssr=false.
export default defineConfig({
  plugins: [
    // In SvelteKit 3 the app config lives here, not in svelte.config.js.
    sveltekit({ adapter: adapter({ fallback: 'index.html' }) }),
  ],
  build: { target: 'es2022' },
})
