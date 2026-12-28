import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import AdmZip from 'adm-zip';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const extensionRoot = path.join(root, 'apps', 'extension');
const pkg = JSON.parse(fs.readFileSync(path.join(extensionRoot, 'package.json'), 'utf8'));
const releaseDir = path.join(root, 'release');
fs.mkdirSync(releaseDir, { recursive: true });

for (const browser of ['chrome', 'firefox']) {
  const source = path.join(extensionRoot, 'dist', browser);
  if (!fs.existsSync(path.join(source, 'manifest.json'))) {
    throw new Error(`missing ${source}/manifest.json — run "npm run build" first`);
  }
  const zip = new AdmZip();
  zip.addLocalFolder(source);
  const out = path.join(releaseDir, `qingping-extension-${browser}-v${pkg.version}.zip`);
  zip.writeZip(out);
  console.log(`packaged ${path.relative(root, out)} (${(fs.statSync(out).size / 1024).toFixed(1)} KB)`);
}
