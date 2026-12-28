import {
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

let engine = createDefaultConfig();
let hiddenElements = new Set();
let hiddenCount = 0;
let lastReportedCount = -1;
let scanTimer = null;

function clearElement(el) {
  el.removeAttribute(HIDDEN_ATTR);
  el.removeAttribute(REASON_ATTR);
}

function clearEverything() {
  for (const el of hiddenElements) {
    if (el.isConnected) clearElement(el);
  }
  hiddenElements = new Set();
  document.querySelectorAll(`[${HIDDEN_ATTR}]`).forEach(clearElement);
  hiddenCount = 0;
  reportStats();
}

function reportStats() {
  if (hiddenCount === lastReportedCount) return;
  lastReportedCount = hiddenCount;
  chrome.runtime.sendMessage({ type: 'QP_STATS', count: hiddenCount }, () => {
    // The service worker can be asleep; touching lastError prevents noisy logs.
    void chrome.runtime.lastError;
  });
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
  const active = engine.enabled !== false && engine.targetStates?.[site] === true;
  if (!active) {
    if (hiddenCount > 0 || hiddenElements.size > 0 || document.querySelector(`[${HIDDEN_ATTR}]`)) {
      clearEverything();
    }
    return;
  }

  const cards = topLevelCards();
  let count = 0;
  for (const el of cards) {
    const text = (el.innerText || el.textContent || '').slice(0, 6000);
    const hit = matchText(engine, text, site);
    if (hit) {
      el.setAttribute(HIDDEN_ATTR, '1');
      el.setAttribute(REASON_ATTR, hit.word);
      hiddenElements.add(el);
      count += 1;
    } else if (el.hasAttribute(HIDDEN_ATTR)) {
      clearElement(el);
      hiddenElements.delete(el);
    }
  }

  for (const el of [...hiddenElements]) {
    if (!cards.has(el) || !el.isConnected) {
      if (el.isConnected) clearElement(el);
      hiddenElements.delete(el);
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
    engine = stored ? mergeWithDefaults(stored) : createDefaultConfig();
  } catch (error) {
    console.warn('[清屏] 配置无效，已回退到默认规则：', error);
    engine = createDefaultConfig();
  }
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
      active: engine.enabled !== false && engine.targetStates?.[site] === true,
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
