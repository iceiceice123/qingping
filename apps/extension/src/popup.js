import {
  DEFAULT_SPEC,
  LIMITS,
  appendFeedbackExample,
  createDefaultConfig,
  mergeWithDefaults,
  normalizeText,
  removeFeedbackExample,
  sanitizeWord,
} from '@qingping/core';

const STORAGE_KEY = 'qingpingConfig';
const version = '0.2.0';
const previewMode = new URLSearchParams(location.search).has('preview');

const $ = (id) => document.getElementById(id);
const els = {
  master: $('masterToggle'),
  statusDot: $('statusDot'),
  statusTitle: $('statusTitle'),
  statusText: $('statusText'),
  targetsList: $('targetsList'),
  groupsList: $('groupsList'),
  customForm: $('customForm'),
  customInput: $('customInput'),
  customChips: $('customChips'),
  customEmpty: $('customEmpty'),
  customCount: $('customCount'),
  exampleForm: $('exampleForm'),
  exampleInput: $('exampleInput'),
  addAllowExample: $('addAllowExample'),
  exampleEmpty: $('exampleEmpty'),
  exampleList: $('exampleList'),
  exampleCount: $('exampleCount'),
  exportBtn: $('exportBtn'),
  importBtn: $('importBtn'),
  importInput: $('importInput'),
  resetBtn: $('resetBtn'),
  toast: $('toast'),
  versionText: $('versionText'),
};

let config = createDefaultConfig();
let pageStatus = null;
let toastTimer = null;
let resetArmed = false;
let resetTimer = null;

function storageGet() {
  if (previewMode) return Promise.resolve(null);
  return new Promise((resolve) => {
    chrome.storage.local.get(STORAGE_KEY, (result) => {
      const error = chrome.runtime.lastError;
      resolve(error ? null : result?.[STORAGE_KEY] ?? null);
    });
  });
}

function storageSet(value) {
  if (previewMode) return Promise.resolve();
  return new Promise((resolve, reject) => {
    chrome.storage.local.set({ [STORAGE_KEY]: value }, () => {
      const error = chrome.runtime.lastError;
      if (error) reject(new Error(error.message));
      else resolve();
    });
  });
}

function queryActiveTab() {
  if (previewMode) return Promise.resolve({ site: 'bilibili', active: true, count: 12 });
  return new Promise((resolve) => {
    chrome.tabs.query({ active: true, currentWindow: true }, (tabs) => {
      const tabId = tabs?.[0]?.id;
      if (tabId === undefined) {
        resolve(null);
        return;
      }
      chrome.tabs.sendMessage(tabId, { type: 'QP_GET_STATS' }, (response) => {
        if (chrome.runtime.lastError || !response?.site) resolve(null);
        else resolve(response);
      });
    });
  });
}

function showToast(message) {
  window.clearTimeout(toastTimer);
  els.toast.textContent = message;
  els.toast.classList.add('show');
  toastTimer = window.setTimeout(() => els.toast.classList.remove('show'), 2400);
}

function targetById(id) {
  return DEFAULT_SPEC.targets.find((target) => target.id === id);
}

function makeSwitch(checked, ariaLabel, onChange) {
  const label = document.createElement('label');
  label.className = 'switch';
  const input = document.createElement('input');
  input.type = 'checkbox';
  input.checked = checked;
  input.setAttribute('aria-label', ariaLabel);
  input.addEventListener('change', () => onChange(input.checked));
  const track = document.createElement('span');
  track.className = 'track';
  label.append(input, track);
  return label;
}

function setStatus(kind, title, text) {
  els.statusDot.className = `status-dot${kind ? ` ${kind}` : ''}`;
  els.statusTitle.textContent = title;
  els.statusText.textContent = text;
}

function updateStatusView() {
  if (!config.enabled) {
    setStatus('', '清屏已暂停', '打开总开关后，规则才会在已启用的应用中生效。');
    return;
  }
  if (!pageStatus?.site) {
    setStatus('', '当前页面暂不可过滤', '打开 B站或知乎的信息流页面，这里会显示已折叠的数量。');
    return;
  }
  const target = targetById(pageStatus.site);
  const shortName = target?.shortName || pageStatus.site;
  if (!config.targetStates?.[pageStatus.site]) {
    setStatus('warn', `${shortName} 已关闭`, '在下方开启这个应用，或检查总开关。');
    return;
  }
  setStatus(
    'good',
    `正在守护 ${shortName}`,
    pageStatus.count > 0
      ? `当前页面已折叠 ${pageStatus.count} 条话题内容。`
      : '当前页面没有命中规则的内容，刷新或滚动后会持续检查。',
  );
}

async function refreshPageStatus() {
  pageStatus = await queryActiveTab();
  updateStatusView();
}

function renderTargets() {
  els.targetsList.replaceChildren();
  for (const target of DEFAULT_SPEC.targets) {
    const row = document.createElement('div');
    row.className = 'target-row';

    const mark = document.createElement('span');
    mark.className = 'target-mark';
    mark.style.background = target.color || '#1e6b5c';
    mark.textContent = target.mark || target.shortName?.slice(0, 1) || '?';
    mark.setAttribute('aria-hidden', 'true');

    const copy = document.createElement('div');
    copy.className = 'row-copy';
    const title = document.createElement('div');
    title.className = 'row-title';
    title.textContent = target.name;
    const desc = document.createElement('span');
    desc.className = 'row-desc';
    desc.textContent = target.description || '';
    copy.append(title, desc);

    const toggle = makeSwitch(Boolean(config.targetStates?.[target.id]), `启用 ${target.name} 屏蔽`, (checked) => {
      void applyConfig(
        { ...config, targetStates: { ...config.targetStates, [target.id]: checked } },
        `${target.name}已${checked ? '开启' : '关闭'}`,
      );
    });

    row.append(mark, copy, toggle);
    els.targetsList.append(row);
  }
}

function renderGroups() {
  els.groupsList.replaceChildren();
  const groups = config.groups.filter((group) => group.id !== 'custom');
  for (const group of groups) {
    const row = document.createElement('div');
    row.className = 'group-row';

    const copy = document.createElement('div');
    copy.className = 'group-copy';

    const title = document.createElement('div');
    title.className = 'row-title';
    const name = document.createElement('span');
    name.textContent = group.name;
    title.append(name);
    if (!group.builtin) {
      const tag = document.createElement('span');
      tag.className = 'extra-tag';
      tag.textContent = '扩展';
      title.append(tag);
    }

    const desc = document.createElement('span');
    desc.className = 'row-desc';
    desc.textContent = group.description || '命中关键词或语境规则时折叠内容';

    copy.append(title, desc);

    const terms = [
      ...group.words.map((word) => ({ kind: 'word', text: word })),
      ...(group.rules || []).map((rule) => ({ kind: 'rule', text: rule.label })),
    ];
    if (terms.length > 0) {
      const details = document.createElement('details');
      const summary = document.createElement('summary');
      const preview = document.createElement('span');
      preview.className = 'word-preview';
      const shown = terms
        .slice(0, 3)
        .map((term) => (term.kind === 'rule' ? `语境·${term.text}` : term.text))
        .join(' · ');
      preview.textContent = terms.length > 3 ? `${shown} 等 ${terms.length} 条规则` : shown;
      summary.append(preview);
      const cloud = document.createElement('div');
      cloud.className = 'word-cloud';
      for (const term of terms) {
        const pill = document.createElement('span');
        pill.className = term.kind === 'rule' ? 'word-pill rule-pill' : 'word-pill';
        pill.textContent = term.kind === 'rule' ? `语境 · ${term.text}` : term.text;
        cloud.append(pill);
      }
      details.append(summary, cloud);
      copy.append(details);
    }

    const toggle = makeSwitch(group.enabled, `启用话题分组：${group.name}`, (checked) => {
      const nextGroups = config.groups.map((item) =>
        item.id === group.id ? { ...item, enabled: checked } : item,
      );
      void applyConfig({ ...config, groups: nextGroups }, `${group.name}已${checked ? '开启' : '关闭'}`);
    });

    row.append(copy, toggle);
    els.groupsList.append(row);
  }
}

function renderCustom() {
  const custom = config.groups.find((group) => group.id === 'custom') || { words: [] };
  els.customCount.textContent = `${custom.words.length} / ${LIMITS.maxCustomWords}`;
  els.customEmpty.hidden = custom.words.length > 0;
  els.customChips.replaceChildren();

  for (const word of custom.words) {
    const chip = document.createElement('button');
    chip.type = 'button';
    chip.className = 'chip';
    chip.title = '点击移除这个关键词';
    chip.setAttribute('aria-label', `移除关键词 ${word}`);
    const text = document.createElement('span');
    text.textContent = word;
    const x = document.createElement('span');
    x.className = 'x';
    x.textContent = '×';
    chip.append(text, x);
    chip.addEventListener('click', () => {
      const nextGroups = config.groups.map((group) =>
        group.id === 'custom'
          ? { ...group, enabled: true, words: group.words.filter((item) => item !== word) }
          : group,
      );
      void applyConfig({ ...config, groups: nextGroups }, `已移除「${word}」`);
    });
    els.customChips.append(chip);
  }
}

function renderExamples() {
  const examples = config.feedback?.examples || [];
  els.exampleCount.textContent = `${examples.length} / ${LIMITS.maxFeedbackExamples}`;
  els.exampleEmpty.hidden = examples.length > 0;
  els.exampleList.replaceChildren();

  examples.forEach((example, index) => {
    const item = document.createElement('div');
    item.className = 'example-item';
    const label = document.createElement('span');
    label.className = `example-label ${example.label}`;
    label.textContent = example.label === 'block' ? '屏蔽' : '误伤';
    const text = document.createElement('span');
    text.className = 'example-text';
    text.textContent = example.text;
    const remove = document.createElement('button');
    remove.type = 'button';
    remove.className = 'example-remove';
    remove.textContent = '×';
    remove.title = '移除这条示例';
    remove.setAttribute('aria-label', `移除示例：${example.text}`);
    remove.addEventListener('click', () => {
      const next = removeFeedbackExample(config, index);
      void applyConfig(next, '已移除示例');
    });
    item.append(label, text, remove);
    els.exampleList.append(item);
  });
}

function render() {
  els.master.checked = config.enabled;
  renderTargets();
  renderGroups();
  renderCustom();
  renderExamples();
  els.versionText.textContent = `v${version}`;
  updateStatusView();
}

async function applyConfig(nextConfig, message) {
  config = nextConfig;
  render();
  try {
    await storageSet(config);
    if (message) showToast(message);
    window.setTimeout(() => void refreshPageStatus(), 180);
  } catch (error) {
    showToast(`保存失败：${error.message}`);
  }
}

function addCustomWord() {
  const raw = els.customInput.value;
  const word = sanitizeWord(raw);
  const normalized = normalizeText(word);
  if (!normalized) {
    showToast('请输入有效的关键词');
    return;
  }
  if (normalized.length > LIMITS.maxWordChars) {
    showToast(`关键词过长，最多 ${LIMITS.maxWordChars} 个字符`);
    return;
  }

  const custom = config.groups.find((group) => group.id === 'custom');
  if (!custom) {
    showToast('自定义分组不存在，请恢复默认配置后重试');
    return;
  }
  if (custom.words.length >= LIMITS.maxCustomWords) {
    showToast(`自定义关键词最多 ${LIMITS.maxCustomWords} 个`);
    return;
  }

  for (const group of config.groups) {
    if (group.words.some((item) => normalizeText(item) === normalized)) {
      showToast(`该关键词已在「${group.name}」中`);
      return;
    }
  }

  const nextGroups = config.groups.map((group) =>
    group.id === 'custom' ? { ...group, enabled: true, words: [...group.words, word] } : group,
  );
  els.customInput.value = '';
  void applyConfig({ ...config, groups: nextGroups }, `已添加「${word}」`);
}

function addExample(label) {
  const raw = els.exampleInput.value;
  let next;
  try {
    next = appendFeedbackExample(config, raw, label);
  } catch (error) {
    showToast(error.message || '无法添加示例');
    return;
  }
  els.exampleInput.value = '';
  void applyConfig(next, label === 'block' ? '已加入屏蔽示例，类似内容会更积极屏蔽' : '已加入误伤示例，类似内容会放行');
}

function exportConfig() {
  const stamp = new Date().toISOString().slice(0, 10).replaceAll('-', '');
  const blob = new Blob([`${JSON.stringify(config, null, 2)}\n`], { type: 'application/json' });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = `qingping-config-${stamp}.json`;
  document.body.append(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  showToast('配置已导出');
}

async function importConfig(file) {
  try {
    const parsed = JSON.parse(await file.text());
    const imported = mergeWithDefaults(parsed);
    await applyConfig(imported, '配置已导入');
    els.customInput.value = '';
  } catch (error) {
    showToast(`导入失败：${error.message || '不是有效的配置文件'}`);
  }
}

function handleReset() {
  if (!resetArmed) {
    resetArmed = true;
    els.resetBtn.textContent = '再次点击确认';
    window.clearTimeout(resetTimer);
    resetTimer = window.setTimeout(() => {
      resetArmed = false;
      els.resetBtn.textContent = '恢复默认';
    }, 3500);
    return;
  }
  resetArmed = false;
  window.clearTimeout(resetTimer);
  els.resetBtn.textContent = '恢复默认';
  void applyConfig(createDefaultConfig(), '已恢复默认配置');
}

async function init() {
  const stored = await storageGet();
  if (stored) {
    try {
      config = mergeWithDefaults(stored);
    } catch (error) {
      console.warn('[清屏] 已保存的配置无效，将使用默认配置：', error);
      config = createDefaultConfig();
      showToast('已保存的配置无效，已载入默认配置');
    }
  } else {
    config = createDefaultConfig();
  }
  render();
  await refreshPageStatus();

  if (previewMode) {
    // Keep the static preview deterministic while still allowing clicks to work.
    els.versionText.textContent = `v${version} · 预览`;
  }
}

els.master.addEventListener('change', () => {
  void applyConfig({ ...config, enabled: els.master.checked }, els.master.checked ? '清屏已开启' : '清屏已暂停');
});

els.customForm.addEventListener('submit', (event) => {
  event.preventDefault();
  addCustomWord();
});

els.exampleForm.addEventListener('submit', (event) => {
  event.preventDefault();
  addExample('block');
});
els.addAllowExample.addEventListener('click', () => addExample('allow'));

els.exportBtn.addEventListener('click', exportConfig);
els.importBtn.addEventListener('click', () => {
  els.importInput.value = '';
  els.importInput.click();
});
els.importInput.addEventListener('change', () => {
  const file = els.importInput.files?.[0];
  if (file) void importConfig(file);
});
els.resetBtn.addEventListener('click', handleReset);

void init();
