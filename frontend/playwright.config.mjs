import { defineConfig } from '@playwright/test';
const baseURL = process.env.RM_SMOKE_BASE_URL;
if (!baseURL) throw new Error('Set RM_SMOKE_BASE_URL to the running local RM smoke origin');
const base = new URL(baseURL);
if (!['http:', 'https:'].includes(base.protocol) || !['localhost','127.0.0.1','[::1]'].includes(base.hostname) || base.username || base.password || base.search || base.hash)
  throw new Error('Smoke tests are local-only');
export default defineConfig({
  testDir: './tests/e2e', use: { baseURL: base.href.endsWith('/') ? base.href : base.href+'/' },
  projects: [{ name:'desktop', use:{viewport:{width:1440,height:900}} }, { name:'mobile', use:{viewport:{width:390,height:844}} }]
});
