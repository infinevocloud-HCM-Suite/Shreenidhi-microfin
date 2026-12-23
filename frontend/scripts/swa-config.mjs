import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const scriptDir = path.dirname(fileURLToPath(import.meta.url));
const frontendRoot = path.resolve(scriptDir, '..');
const templatePath = path.join(frontendRoot, 'swa', 'staticwebapp.config.template.json');

const requireConfig = process.env.SWA_CONFIG === '1';
const rawOrigin = (process.env.SWA_API_ORIGIN ?? '').trim().replace(/\/+$/, '');

if (!rawOrigin) {
  if (requireConfig) {
    process.stderr.write('SWA_API_ORIGIN must be set when SWA_CONFIG=1.\n');
    process.exit(1);
  }
  process.stdout.write('SWA_API_ORIGIN not set and SWA_CONFIG != 1; skipping staticwebapp.config.json.\n');
  process.exit(0);
}

if (!rawOrigin.startsWith('https://')) {
  process.stderr.write(`SWA_API_ORIGIN must start with https:// (got: ${rawOrigin}).\n`);
  process.exit(1);
}

const outDir = process.argv[2]
  ? path.resolve(process.argv[2])
  : path.join(frontendRoot, 'dist');

fs.mkdirSync(outDir, { recursive: true });
const template = fs.readFileSync(templatePath, 'utf8');
const rendered = template.replaceAll('<SWA_API_ORIGIN>', rawOrigin);
const targetPath = path.join(outDir, 'staticwebapp.config.json');
fs.writeFileSync(targetPath, rendered, 'utf8');
process.stdout.write(`Wrote ${targetPath}\n`);
