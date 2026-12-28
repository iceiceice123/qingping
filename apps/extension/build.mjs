import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { build } from 'esbuild';

const root = path.dirname(fileURLToPath(import.meta.url));
const pkg = JSON.parse(fs.readFileSync(path.join(root, 'package.json'), 'utf8'));
const src = path.join(root, 'src');
const publicDir = path.join(root, 'public');
const dist = path.join(root, 'dist');

const HOST_MATCHES = [
  '*://bilibili.com/*',
  '*://*.bilibili.com/*',
  '*://zhihu.com/*',
  '*://*.zhihu.com/*',
];

const sharedManifest = {
  manifest_version: 3,
  name: '清屏 · 信息流话题屏蔽',
  short_name: '清屏',
  version: pkg.version,
  description: '在哔哩哔哩和知乎信息流中，本地屏蔽男女对立等不想看的话题。',
  permissions: ['storage'],
  host_permissions: HOST_MATCHES,
  action: {
    default_title: '清屏 · 信息流话题屏蔽',
    default_popup: 'popup.html',
    default_icon: {
      16: 'icons/icon16.png',
      32: 'icons/icon32.png',
      48: 'icons/icon48.png',
      128: 'icons/icon128.png',
    },
  },
  icons: {
    16: 'icons/icon16.png',
    32: 'icons/icon32.png',
    48: 'icons/icon48.png',
    128: 'icons/icon128.png',
  },
  content_scripts: [
    {
      matches: HOST_MATCHES,
      js: ['content.js'],
      css: ['content.css'],
      run_at: 'document_idle',
    },
  ],
  options_ui: {
    page: 'popup.html',
    open_in_tab: true,
  },
};

const targets = [
  { name: 'chrome', browser: 'chrome', buildTarget: 'chrome109' },
  { name: 'firefox', browser: 'firefox', buildTarget: 'firefox115' },
];

fs.rmSync(dist, { recursive: true, force: true });

for (const target of targets) {
  const outdir = path.join(dist, target.name);
  fs.mkdirSync(outdir, { recursive: true });
  fs.cpSync(path.join(publicDir, 'icons'), path.join(outdir, 'icons'), { recursive: true });
  fs.copyFileSync(path.join(src, 'popup.html'), path.join(outdir, 'popup.html'));
  fs.copyFileSync(path.join(src, 'popup.css'), path.join(outdir, 'popup.css'));
  fs.copyFileSync(path.join(src, 'content.css'), path.join(outdir, 'content.css'));

  await build({
    entryPoints: {
      background: path.join(src, 'background.js'),
      content: path.join(src, 'content.js'),
      popup: path.join(src, 'popup.js'),
    },
    bundle: true,
    format: 'iife',
    target: target.buildTarget,
    outdir,
    minify: false,
    sourcemap: false,
    legalComments: 'none',
    logLevel: 'warning',
  });

  const manifest = {
    ...sharedManifest,
    ...(target.browser === 'firefox'
      ? {
          background: { scripts: ['background.js'] },
          browser_specific_settings: {
            gecko: {
              id: 'qingping@qingping.local',
              strict_min_version: '115.0',
            },
          },
        }
      : {
          background: { service_worker: 'background.js' },
          minimum_chrome_version: '109',
        }),
  };
  fs.writeFileSync(path.join(outdir, 'manifest.json'), `${JSON.stringify(manifest, null, 2)}\n`);
  console.log(`built ${target.name} -> ${path.relative(root, outdir)}`);
}
