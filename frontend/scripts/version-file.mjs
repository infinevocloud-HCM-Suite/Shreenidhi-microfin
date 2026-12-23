// Writes dist/version.json after the web build (T-30 rule 25): the publish job's smoke test and the
// running web app read it to see which commit is live. SN_VERSION unset means a local build.
import { writeFileSync, existsSync } from 'node:fs';
import { resolve } from 'node:path';

const distDir = resolve(process.cwd(), 'dist');
if (!existsSync(distDir)) {
  console.error('version-file.mjs: dist/ does not exist; run vite build first.');
  process.exit(1);
}

const version = process.env.SN_VERSION && process.env.SN_VERSION.trim() ? process.env.SN_VERSION.trim() : 'local';
const builtAt = new Date().toLocaleString('sv-SE', { timeZone: 'Asia/Kolkata' }).replace(' ', 'T') + '+05:30';

const file = resolve(distDir, 'version.json');
writeFileSync(file, JSON.stringify({ version, builtAt }) + '\n');
console.log(`version-file.mjs: wrote ${file} (version=${version})`);
