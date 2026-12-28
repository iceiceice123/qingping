/**
 * Optional end-to-end smoke test for the built content script.
 *
 * It serves fixture feeds over local HTTP, maps their public hostnames to
 * 127.0.0.1 with Chrome's host-resolver-rules, and checks the DOM that Chrome
 * produces after the real bundled content.js has run. Requires a local Chrome
 * or Edge install (set CHROME_PATH to override discovery).
 */
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const dist = path.join(root, 'apps', 'extension', 'dist', 'chrome');
const contentJs = fs.readFileSync(path.join(dist, 'content.js'), 'utf8');
const contentCss = fs.readFileSync(path.join(dist, 'content.css'), 'utf8');

function findBrowser() {
  const candidates = [
    process.env.CHROME_PATH,
    'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe',
    'C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe',
    'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe',
    'C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe',
    '/usr/bin/google-chrome',
    '/usr/bin/chromium',
    '/usr/bin/chromium-browser',
  ].filter(Boolean);
  return candidates.find((candidate) => fs.existsSync(candidate)) ?? null;
}

const browser = findBrowser();
if (!browser) {
  console.error('smoke-web: no Chrome/Edge found; set CHROME_PATH to run this optional test');
  process.exit(2);
}

const mockChrome = (stored) => `
  window.__qpMessages = [];
  window.chrome = {
    storage: {
      local: {
        get(key, callback) { setTimeout(() => callback({ qingpingConfig: ${JSON.stringify(stored)} }), 0); },
        set(value, callback) { window.__qpStored = value; if (callback) callback(); }
      },
      onChanged: { addListener() {} }
    },
    runtime: {
      lastError: null,
      onMessage: { addListener(fn) { window.__qpGetStats = fn; } },
      sendMessage(message, callback) { window.__qpMessages.push(message); if (callback) callback({ ok: true }); }
    }
  };
`;

const defaultLike = {
  schemaVersion: 1,
  enabled: true,
  targetStates: { bilibili: true, zhihu: true },
  groups: [
    { id: 'core', name: '对立议题', enabled: true, builtin: true, words: ['男女对立', '性别对立'] },
    { id: 'marriage', name: '婚恋争议', enabled: true, builtin: true, words: ['彩礼'] },
    { id: 'custom', name: '自定义话题', enabled: true, builtin: false, words: ['量子力学'] },
  ],
};

const biliPage = (clickFeedback = false) => `<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><style>${contentCss}</style></head>
<body>
  <main id="feed">
    <article class="feed-card" id="safe"><div class="bili-video-card"><h3>今天吃什么</h3></div></article>
    <article class="feed-card" id="match-outer"><div class="bili-video-card"><h3>聊聊 男女 对立 这件事</h3><p>普通描述</p></div></article>
    <article class="bili-video-card" id="match-inner"><h3>天价彩礼又上热搜</h3></article>
    <article class="bili-video-card" id="custom"><h3>量子力学入门</h3></article>
    <div class="reply-item" id="comment">评论区也在说男女对立，但不在屏蔽范围</div>
  </main>
  <script>${mockChrome(defaultLike)}</script>
  <script src="/content.js"></script>
  <script>
    setTimeout(() => {
      const card = document.createElement('article');
      card.className = 'bili-dyn-list__item';
      card.id = 'dynamic';
      card.innerHTML = '<h3>动态加载：性别对立</h3>';
      document.getElementById('feed').appendChild(card);
    }, 400);
    setTimeout(() => {
      const last = window.__qpMessages[window.__qpMessages.length - 1];
      document.body.setAttribute('data-qp-count', String(last ? last.count : 'none'));
    }, 1000);
    ${
      clickFeedback
        ? `setTimeout(() => {
      const host = document.querySelector('.qingping-placeholder');
      host.shadowRoot.querySelector('button.danger').click();
    }, 700);
    setTimeout(() => {
      const last = window.__qpMessages[window.__qpMessages.length - 1];
      document.body.setAttribute('data-qp-count', String(last ? last.count : 'none'));
      const example = window.__qpStored?.qingpingConfig?.feedback?.examples?.[0];
      document.body.setAttribute('data-qp-example-label', example ? example.label : 'none');
    }, 1250);`
        : ''
    }
  </script>
</body></html>`;

const zhihuPage = (disabled) => `<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><style>${contentCss}</style></head>
<body>
  <main id="feed">
    <div class="TopstoryItem" id="safe"><h2>如何学习 Rust</h2></div>
    <div class="TopstoryItem" id="match"><h2>如何看待彩礼与婚恋市场</h2></div>
    <div class="SearchResult-Card" id="search-custom"><h2>量子力学导论</h2></div>
    <div class="AnswerItem" id="answer">回答正文里提到男女对立，但不属于卡片选择器</div>
  </main>
  <script>${mockChrome({ ...defaultLike, targetStates: { bilibili: true, zhihu: !disabled } })}</script>
  <script src="/content.js"></script>
</body></html>`;

const server = http.createServer((req, res) => {
  const url = new URL(req.url, 'http://localhost');
  if (url.pathname === '/content.js') {
    res.writeHead(200, { 'content-type': 'application/javascript; charset=utf-8' });
    res.end(contentJs);
    return;
  }
  const host = String(req.headers.host || '').split(':')[0];
  let body = null;
  if (host === 'www.bilibili.com') body = biliPage(url.pathname === '/feedback');
  else if (host === 'www.zhihu.com') body = zhihuPage(url.pathname === '/off');
  res.writeHead(body ? 200 : 404, { 'content-type': 'text/html; charset=utf-8' });
  res.end(body ?? 'not found');
});

await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
const port = server.address().port;

function dump(url) {
  return new Promise((resolve, reject) => {
    const child = spawn(
      browser,
      [
        '--headless=new',
        '--disable-gpu',
        '--no-first-run',
        '--no-default-browser-check',
        '--disable-features=HttpsUpgrades,HTTPS-FirstMode',
        '--host-resolver-rules=MAP www.bilibili.com 127.0.0.1, MAP www.zhihu.com 127.0.0.1',
        '--virtual-time-budget=1800',
        '--dump-dom',
        url,
      ],
      { stdio: ['ignore', 'pipe', 'pipe'] },
    );
    let stdout = '';
    let stderr = '';
    child.stdout.setEncoding('utf8');
    child.stderr.setEncoding('utf8');
    child.stdout.on('data', (chunk) => {
      stdout += chunk;
    });
    child.stderr.on('data', (chunk) => {
      stderr += chunk;
    });
    const timer = setTimeout(() => child.kill(), 40000);
    child.on('error', (error) => {
      clearTimeout(timer);
      reject(error);
    });
    child.on('close', (code) => {
      clearTimeout(timer);
      if (code !== 0) reject(new Error(`browser exited ${code}: ${stderr.slice(-500)}`));
      else resolve(stdout);
    });
  });
}

function isHidden(html, id) {
  const tag = html.match(new RegExp(`<[^>]+id="${id}"[^>]*>`))?.[0] ?? '';
  return tag.includes('data-qingping-hidden="1"');
}

function check(label, actual, expected) {
  if (actual !== expected) throw new Error(`${label}: expected ${expected}, got ${actual}`);
  console.log(`ok ${label}`);
}

try {
  const bili = await dump(`http://www.bilibili.com:${port}/feed`);
  check('bilibili safe card stays visible', isHidden(bili, 'safe'), false);
  check('bilibili outer matching card is hidden', isHidden(bili, 'match-outer'), true);
  check('bilibili standalone matching card is hidden', isHidden(bili, 'match-inner'), true);
  check('bilibili custom keyword card is hidden', isHidden(bili, 'custom'), true);
  check('bilibili comments are untouched', isHidden(bili, 'comment'), false);
  check('bilibili dynamically inserted card is hidden', isHidden(bili, 'dynamic'), true);
  check('bilibili hidden count is reported', /data-qp-count="4"/.test(bili), true);
  check('bilibili renders one placeholder per folded card', (bili.match(/class="qingping-placeholder"/g) || []).length === 4, true);

  const feedback = await dump(`http://www.bilibili.com:${port}/feedback`);
  check('clicking 误伤 reveals the card', isHidden(feedback, 'match-outer'), false);
  check('clicking 误伤 stores an allow example', /data-qp-example-label="allow"/.test(feedback), true);
  check('clicking 误伤 decrements the hidden count', /data-qp-count="3"/.test(feedback), true);
  check('clicking 误伤 removes its placeholder', (feedback.match(/class="qingping-placeholder"/g) || []).length === 3, true);

  const zhihu = await dump(`http://www.zhihu.com:${port}/feed`);
  check('zhihu safe card stays visible', isHidden(zhihu, 'safe'), false);
  check('zhihu matching card is hidden', isHidden(zhihu, 'match'), true);
  check('zhihu custom keyword search card is hidden', isHidden(zhihu, 'search-custom'), true);
  check('zhihu answers are untouched', isHidden(zhihu, 'answer'), false);
  check('zhihu renders placeholders for folded cards', (zhihu.match(/class="qingping-placeholder"/g) || []).length === 2, true);

  const zhihuOff = await dump(`http://www.zhihu.com:${port}/off`);
  check('disabled zhihu target hides nothing', isHidden(zhihuOff, 'match'), false);
  check('disabled zhihu target leaves custom card visible', isHidden(zhihuOff, 'search-custom'), false);
  check('disabled zhihu target renders no placeholders', (zhihuOff.match(/class="qingping-placeholder"/g) || []).length === 0, true);
  console.log('smoke-web: all checks passed');
} finally {
  server.close();
}
