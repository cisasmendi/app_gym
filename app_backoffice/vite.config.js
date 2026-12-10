import { defineConfig } from 'vite'
import { sveltekit } from '@sveltejs/kit/vite'
import adapter from '@sveltejs/adapter-node'

// Exercise media is served by the /exercise-media route (real files when MEDIA_DIR exists,
// a local placeholder otherwise), so no Vite middleware is needed here.
export default defineConfig({
  plugins: [
    // In SvelteKit 3 the app config lives here, not in svelte.config.js.
    sveltekit({ adapter: adapter() }),
  ],
  build: { target: 'es2022' },
})
