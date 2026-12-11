import { defineConfig, loadEnv, searchForWorkspaceRoot } from 'vite';
import react from '@vitejs/plugin-react';
import { viteSingleFile } from 'vite-plugin-singlefile';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const pkg = JSON.parse(readFileSync(new URL('./package.json', import.meta.url), 'utf8'));
// Site chrome shared with the platform (single source at the repo root, also copied into the Docker build).
const SHARED_CHROME = fileURLToPath(new URL('../../shared/site-chrome/', import.meta.url));
// Platform account client (SSO phase 2), bundled into the game page from the same single source.
const SHARED_ACCOUNT = fileURLToPath(new URL('../../shared/account-client/', import.meta.url));

// Single-file build so dist/index.html can be published as-is (same artifact URL as before).
export default defineConfig(({ command, mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  // /api/csg/v1 goes to the Spring Boot backend when the dev server is not mocking (VITE_API_MOCK=false)
  // and for `vite preview`. The backend has no CORS, so the browser must see one origin.
  const proxy = { '/api': { target: env.API_PROXY_TARGET || 'http://localhost:8080', changeOrigin: true } };
  return {
    // The game is served under /vers/ (the platform owns /). API base stays /api/csg/v1 (root, see lib/api/client.js).
    base: '/vers/',
    plugins: [react(), viteSingleFile()],
    define: { __APP_VERSION__: JSON.stringify(pkg.version) },
    // public/ only holds the MSW service worker, which production never needs
    publicDir: command === 'serve' ? 'public' : false,
    // fs.allow: the dev server may serve the shared chrome from outside the project root
    server: { proxy: env.VITE_API_MOCK === 'true' ? undefined : proxy, fs: { allow: [searchForWorkspaceRoot(process.cwd()), SHARED_CHROME, SHARED_ACCOUNT] } },
    preview: { proxy },
    build: { target: 'es2020', assetsInlineLimit: 1e9, cssCodeSplit: false }
  };
});
