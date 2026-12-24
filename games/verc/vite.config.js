import { defineConfig, loadEnv, searchForWorkspaceRoot } from 'vite';
import react from '@vitejs/plugin-react';
import { viteSingleFile } from 'vite-plugin-singlefile';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const pkg = JSON.parse(readFileSync(new URL('./package.json', import.meta.url), 'utf8'));
// Platform account client, bundled from the single source at the repo root.
const SHARED_ACCOUNT = fileURLToPath(new URL('../../shared/account-client/', import.meta.url));

// Same shape as games/vers: single-file build, served under its own prefix, API on the same origin.
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  const proxy = { '/api': { target: env.API_PROXY_TARGET || 'http://localhost:8080', changeOrigin: true } };
  return {
    base: '/verc/',
    plugins: [react(), viteSingleFile()],
    define: { __APP_VERSION__: JSON.stringify(pkg.version) },
    server: { port: 5175, proxy, fs: { allow: [searchForWorkspaceRoot(process.cwd()), SHARED_ACCOUNT] } },
    preview: { port: 4175, proxy },
    build: { target: 'es2020', assetsInlineLimit: 1e9, cssCodeSplit: false },
  };
});
