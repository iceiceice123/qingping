import {
  appendFeedbackExample,
  compileEngine,
  createDefaultConfig,
  matchText,
  mergeWithDefaults,
} from '@qingping/core';
import { SITE_ADAPTERS, detectSite } from './adapters.js';

const STORAGE_KEY = 'qingpingConfig';
const HIDDEN_ATTR = 'data-qingping-hidden';
const REASON_ATTR = 'data-qingping-reason';

const site = detectSite(location.hostname);
const adapter = site ? SITE_ADAPTERS[site] : null;

const PLACEHOLDER_CSS = `
  :host {
    all: initial;
    display: block;
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", "PingFang SC", "Microsoft YaHei", sans-serif;
  }
  .box {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
    padding: 10px 12px;
    border: 1px dashed #c9c3b6;
    border-radius: 12px;
    background: #faf8f3;
    color: #55625b;
    font-size: 12px;
    line-height: 1.45;
    box-sizing: border-box;
  }
  .text {
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .actions {
    display: flex;
    gap: 6px;
    flex-shrink: 0;
  }
  button {
    font: inherit;
    border: 1px solid #d8d2c6;
    background: #fff;
    color: #264b40;
    border-radius: 7px;
    padding: 4px 9px;
    cursor: pointer;
  }
  button:hover {
    background: #f1f6f3;
    border-color: #b8ccc5;
  }
  button.danger {
    color: #9a4a3d;
  }
  @media (prefers-color-scheme: dark) {
    .box {
      background: #18211e;
      color: #b8c9c1;
      border-color: #344a42;
    }
    button {
      background: #22312c;
      color: #d4e8df;
      border-color: #3d564c;
    }
    button:hover {
      background: #2a3d36;
    }
    button.danger {
      color: #f0b0a2;
    }
  }
`;

let currentConfig = createDefaultConfig();
let compiledEngine = compileEngine(currentConfig);
let hiddenElements = new Set();
let placeholders = new Map();
let placeholderText = new WeakMap();
let revealed = new WeakSet();
let hiddenCount = 0;
let lastReportedCount = -1;
let scanTimer = null;

function clearElement(el) {
  el.removeAttribute(HIDDEN_ATTR);
  el.removeAttribute(REASON_ATTR);
}

function removePlaceholder(card) {
  const host = placeholders.get(card);
  if (host?.isConnected) host.remove();
  placeholders.delete(card);
}

function clearDom() {
  for (const el of hiddenElements) {
    if (el.isConnected) clearElement(el);
  }
  document.querySelectorAll(`[${HIDDEN_ATTR}]`).forEach(clearElement);
  for (const host of placeholders.values()) {
    if (host.isConnected) host.remove();
  }
  hiddenElements = new Set();
  placeholders = new Map();
  revealed = new WeakSet();
  hiddenCount = 0;
}

function reportStats() {
  if (hiddenCount === lastReportedCount) return;
  lastReportedCount = hiddenCount;
  chrome.runtime.sendMessage({ type: 'QP_STATS', count: hiddenCount }, () => {
    // The service worker can be asleep; touching lastError prevents noisy logs.
    void chrome.runtime.lastError;
  });
}

function revealCard(card) {
  revealed.add(card);
  clearElement(card);
  hiddenElements.delete(card);
  removePlaceholder(card);
  scan();
}

function markFalsePositive(card) {
  const text = (card.innerText || card.textContent || '').slice(0, 6000);
  try {
    const next = appendFeedbackExample(currentConfig, text, 'allow');
    currentConfig = next;
    chrome.storage.local.set({ [STORAGE_KEY]: next }, () => {
      if (chrome.runtime.lastError) {
        console.warn('[清屏] 保存误伤示例失败：', chrome.runtime.lastError.message);
      }
    });
  } catch (error) {
    console.warn('[清屏] 无法记录误伤示例：', error);
  }
  revealCard(card);
}

function createPlaceholder(card) {
  const host = document.createElement('div');
  host.className = 'qingping-placeholder';
  host.setAttribute('data-qingping-placeholder', '1');
  host.style.cssText = 'display:block;box-sizing:border-box;width:100%;grid-column:1 / -1;flex:0 0 100%;margin:8px 0;';

  const shadow = host.attachShadow({ mode: 'open' });
  const style = document.createElement('style');
  style.textContent = PLACEHOLDER_CSS;
  const box = document.createElement('div');
  box.className = 'box';
  const text = document.createElement('span');
  text.className = 'text';
  const actions = document.createElement('div');
  actions.className = 'actions';

  const showButton = document.createElement('button');
  showButton.type = 'button';
  showButton.textContent = '显示';
  showButton.title = '只恢复这一条，直到设置变化或刷新页面';
  showButton.addEventListener('click', (event) => {
    event.preventDefault();
    event.stopPropagation();
    revealCard(card);
  });

  const falsePositiveButton = document.createElement('button');
  falsePositiveButton.type = 'button';
  falsePositiveButton.className = 'danger';
  falsePositiveButton.textContent = '误伤';
  falsePositiveButton.title = '恢复并记住这类内容，类似标题以后不再屏蔽';
  falsePositiveButton.addEventListener('click', (event) => {
    event.preventDefault();
    event.stopPropagation();
    markFalsePositive(card);
  });

  actions.append(showButton, falsePositiveButton);
  box.append(text, actions);
  shadow.append(style, box);
  placeholderText.set(host, text);
  return host;
}

function ensurePlaceholder(card, hit) {
  let host = placeholders.get(card);
  if (host && !host.isConnected) {
    host = null;
  }
  if (!host) {
    host = createPlaceholder(card);
    placeholders.set(card, host);
  }
  if (!host.isConnected) card.insertAdjacentElement('afterend', host);
  const text = placeholderText.get(host);
  if (text) {
    text.textContent = hit.source === 'example'
      ? '清屏已折叠 · 命中「类似你的屏蔽示例」'
      : `清屏已折叠 · 命中「${hit.word}」`;
  }
}

function topLevelCards() {
  if (!adapter) return [];
  const candidates = new Set();
  for (const selector of adapter.cardSelectors) {
    try {
      document.querySelectorAll(selector).forEach((el) => candidates.add(el));
    } catch {
      // A malformed selector should not disable the other selectors.
    }
  }

  const topLevel = new Set();
  for (const el of candidates) {
    let parent = el.parentElement;
    let nested = false;
    while (parent && parent !== document.body) {
      if (candidates.has(parent)) {
        nested = true;
        break;
      }
      parent = parent.parentElement;
    }
    if (!nested) topLevel.add(el);
  }
  return topLevel;
}

function scan() {
  if (!site || !adapter) return;
  const active = currentConfig.enabled !== false && currentConfig.targetStates?.[site] === true;
  if (!active) {
    if (hiddenCount > 0 || hiddenElements.size > 0 || placeholders.size > 0 || document.querySelector(`[${HIDDEN_ATTR}]`)) {
      clearDom();
    }
    reportStats();
    return;
  }

  const cards = topLevelCards();
  let count = 0;
  for (const el of cards) {
    if (revealed.has(el)) {
      if (el.hasAttribute(HIDDEN_ATTR)) clearElement(el);
      hiddenElements.delete(el);
      removePlaceholder(el);
      continue;
    }

    const text = (el.innerText || el.textContent || '').slice(0, 6000);
    const hit = matchText(compiledEngine, text, site);
    if (hit) {
      el.setAttribute(HIDDEN_ATTR, '1');
      el.setAttribute(REASON_ATTR, hit.word);
      hiddenElements.add(el);
      ensurePlaceholder(el, hit);
      count += 1;
    } else {
      if (el.hasAttribute(HIDDEN_ATTR)) clearElement(el);
      hiddenElements.delete(el);
      removePlaceholder(el);
    }
  }

  for (const el of [...hiddenElements]) {
    if (!cards.has(el) || !el.isConnected) {
      if (el.isConnected) clearElement(el);
      removePlaceholder(el);
      hiddenElements.delete(el);
    }
  }
  for (const [card, host] of [...placeholders]) {
    if (!card.isConnected || !hiddenElements.has(card)) {
      if (host.isConnected) host.remove();
      placeholders.delete(card);
    }
  }

  hiddenCount = count;
  reportStats();
}

function scheduleScan(delay = 130) {
  if (scanTimer !== null) return;
  scanTimer = window.setTimeout(() => {
    scanTimer = null;
    scan();
  }, delay);
}

function adoptConfig(stored) {
  try {
    currentConfig = stored ? mergeWithDefaults(stored) : createDefaultConfig();
  } catch (error) {
    console.warn('[清屏] 配置无效，已回退到默认规则：', error);
    currentConfig = createDefaultConfig();
  }
  compiledEngine = compileEngine(currentConfig);
  clearDom();
  scan();
  lastReportedCount = -1;
  reportStats();
}

if (site && adapter) {
  chrome.storage.local.get(STORAGE_KEY, (result) => {
    void chrome.runtime.lastError;
    adoptConfig(result?.[STORAGE_KEY]);
  });

  chrome.storage.onChanged.addListener((changes, areaName) => {
    if (areaName === 'local' && changes[STORAGE_KEY]) {
      adoptConfig(changes[STORAGE_KEY].newValue);
    }
  });

  chrome.runtime.onMessage.addListener((message, _sender, sendResponse) => {
    if (message?.type !== 'QP_GET_STATS') return undefined;
    sendResponse({
      ready: true,
      site,
      active: currentConfig.enabled !== false && currentConfig.targetStates?.[site] === true,
      count: hiddenCount,
    });
    return undefined;
  });

  const observer = new MutationObserver((mutations) => {
    for (const mutation of mutations) {
      if (mutation.type === 'childList' || mutation.type === 'characterData') {
        scheduleScan();
        return;
      }
    }
  });
  observer.observe(document.documentElement, {
    childList: true,
    subtree: true,
    characterData: true,
  });

  window.addEventListener('popstate', () => scheduleScan());
  window.addEventListener('hashchange', () => scheduleScan());

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', () => scheduleScan(0), { once: true });
  } else {
    scheduleScan(0);
  }
}
