import DEFAULT_SPEC from './generated/default-config.js';

export { DEFAULT_SPEC };

export const LIMITS = Object.freeze({
  maxGroups: 64,
  maxWordsPerGroup: 400,
  maxWordChars: 48,
  maxGroupNameChars: 32,
  maxGroupDescriptionChars: 120,
  maxCustomWords: 100,
});

const GROUP_ID_PATTERN = /^[a-zA-Z0-9_-]{1,40}$/;
const INVISIBLE_CHARS = /[\u0000-\u001F\u007F\u200B-\u200D\u2060\uFEFF]/g;
const SEPARATORS = /[\s\u200B-\u200D\u2060\uFEFF·•・\-_—–\/\\|]+/g;

function isRecord(value) {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

/**
 * Normalize visible text before matching.
 * - NFKC folds full-width characters into their ASCII equivalents.
 * - Lowercasing makes Latin keywords case-insensitive.
 * - Whitespace, zero-width characters and common separators are dropped so
 *   "男女 对立", "男女·对立" and "男女\u200b对立" share one representation.
 */
export function normalizeText(value) {
  if (typeof value !== 'string') return '';
  return value
    .normalize('NFKC')
    .toLowerCase()
    .replace(SEPARATORS, '');
}

export function sanitizeWord(value) {
  if (typeof value !== 'string') return '';
  return value
    .replace(INVISIBLE_CHARS, '')
    .replace(/\s+/g, ' ')
    .trim();
}

function sanitizeName(value, fallback) {
  const cleaned = sanitizeWord(value).slice(0, LIMITS.maxGroupNameChars);
  return cleaned || fallback;
}

function sanitizeDescription(value) {
  if (typeof value !== 'string') return '';
  return value
    .replace(INVISIBLE_CHARS, '')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, LIMITS.maxGroupDescriptionChars);
}

function cleanWords(rawWords) {
  if (!Array.isArray(rawWords)) return [];
  const words = [];
  const seen = new Set();
  const limit = Math.min(rawWords.length, LIMITS.maxWordsPerGroup);

  for (let index = 0; index < limit; index += 1) {
    const word = sanitizeWord(rawWords[index]);
    const normalized = normalizeText(word);
    if (!normalized || normalized.length > LIMITS.maxWordChars || seen.has(normalized)) {
      continue;
    }
    seen.add(normalized);
    words.push(word);
  }
  return words;
}

function specTargets(spec) {
  return Array.isArray(spec?.targets) ? spec.targets.filter((target) => isRecord(target) && typeof target.id === 'string') : [];
}

function normalizeSpecGroup(rawGroup, index = 0) {
  const fallbackName = `话题分组 ${index + 1}`;
  return {
    id: typeof rawGroup.id === 'string' && GROUP_ID_PATTERN.test(rawGroup.id) ? rawGroup.id : `group-${index + 1}`,
    name: sanitizeName(rawGroup.name, fallbackName),
    description: sanitizeDescription(rawGroup.description),
    enabled: rawGroup.enabled !== false,
    builtin: true,
    words: cleanWords(rawGroup.words),
  };
}

function defaultCustomGroup() {
  return {
    id: 'custom',
    name: '自定义话题',
    description: '自己添加的关键词，只保存在当前设备',
    enabled: true,
    builtin: false,
    words: [],
  };
}

/**
 * Validate and clean a runtime config without adding or removing groups.
 * `spec` supplies the list of known targets and their default state.
 */
export function normalizeConfig(raw, spec = DEFAULT_SPEC) {
  if (!isRecord(raw)) throw new Error('配置必须是 JSON 对象');
  if (raw.schemaVersion !== 1) throw new Error('不支持的配置版本，仅支持 schemaVersion: 1');
  if (raw.groups !== undefined && !Array.isArray(raw.groups)) throw new Error('groups 必须是数组');

  const rawGroups = Array.isArray(raw.groups) ? raw.groups : [];
  if (rawGroups.length > LIMITS.maxGroups) throw new Error(`话题分组不能超过 ${LIMITS.maxGroups} 个`);

  const targetStates = {};
  const rawTargetStates = isRecord(raw.targetStates) ? raw.targetStates : {};
  for (const target of specTargets(spec)) {
    const candidate = rawTargetStates[target.id];
    targetStates[target.id] = typeof candidate === 'boolean' ? candidate : target.enabled !== false;
  }

  const groups = [];
  const seenIds = new Set();
  for (let index = 0; index < rawGroups.length; index += 1) {
    const rawGroup = rawGroups[index];
    if (!isRecord(rawGroup) || typeof rawGroup.id !== 'string') continue;
    const id = rawGroup.id.trim();
    if (!GROUP_ID_PATTERN.test(id) || seenIds.has(id)) continue;
    seenIds.add(id);
    groups.push({
      id,
      name: sanitizeName(rawGroup.name, '未命名话题'),
      description: sanitizeDescription(rawGroup.description),
      enabled: rawGroup.enabled !== false,
      builtin: rawGroup.builtin === true,
      words: cleanWords(rawGroup.words),
    });
  }

  if (!seenIds.has('custom')) groups.push(defaultCustomGroup());
  return {
    schemaVersion: 1,
    enabled: raw.enabled !== false,
    targetStates,
    groups,
  };
}

/**
 * Merge persisted settings with the current default spec:
 * - built-in groups are kept in spec order and receive newly shipped words;
 * - saved on/off choices survive upgrades;
 * - unknown/custom groups are preserved after built-ins;
 * - the "custom" group always exists and stays last.
 */
export function mergeWithDefaults(raw, spec = DEFAULT_SPEC) {
  const normalized = normalizeConfig(raw, spec);
  const specGroups = (Array.isArray(spec?.groups) ? spec.groups : [])
    .filter((group) => isRecord(group) && typeof group.id === 'string')
    .map((group, index) => normalizeSpecGroup(group, index));
  const specIds = new Set(specGroups.map((group) => group.id));
  const savedById = new Map(normalized.groups.map((group) => [group.id, group]));
  const mergedBuiltins = specGroups.map((specGroup) => {
    const saved = savedById.get(specGroup.id);
    if (!saved) return specGroup;

    const words = [...saved.words];
    const seen = new Set(words.map((word) => normalizeText(word)));
    for (const word of specGroup.words) {
      const normalizedWord = normalizeText(word);
      if (normalizedWord && !seen.has(normalizedWord)) {
        seen.add(normalizedWord);
        words.push(word);
      }
    }
    return {
      ...saved,
      name: specGroup.name,
      description: specGroup.description,
      builtin: true,
      words,
    };
  });
  const extras = normalized.groups.filter((group) => !specIds.has(group.id) && group.id !== 'custom');
  const custom = savedById.get('custom') ?? defaultCustomGroup();

  return {
    ...normalized,
    groups: [...mergedBuiltins, ...extras, { ...custom, builtin: false, name: custom.name || '自定义话题' }],
  };
}

export function createDefaultConfig(spec = DEFAULT_SPEC) {
  const targetStates = {};
  for (const target of specTargets(spec)) {
    targetStates[target.id] = target.enabled !== false;
  }
  const groups = (Array.isArray(spec?.groups) ? spec.groups : [])
    .filter(isRecord)
    .map((group, index) => normalizeSpecGroup(group, index));
  groups.push(defaultCustomGroup());
  return { schemaVersion: 1, enabled: true, targetStates, groups };
}

/**
 * Return the first matching rule, or null when filtering is off for this
 * target. Group order, then word order, decides which rule is reported.
 */
export function matchText(engine, text, targetId) {
  if (!isRecord(engine) || engine.enabled === false) return null;
  if (typeof targetId !== 'string' || engine.targetStates?.[targetId] !== true) return null;

  const haystack = normalizeText(text);
  if (!haystack) return null;

  for (const group of Array.isArray(engine.groups) ? engine.groups : []) {
    if (!isRecord(group) || group.enabled === false) continue;
    for (const word of Array.isArray(group.words) ? group.words : []) {
      const needle = normalizeText(word);
      if (needle && haystack.includes(needle)) {
        return {
          groupId: group.id,
          groupName: group.name || group.id,
          word,
        };
      }
    }
  }
  return null;
}

export function countWords(engine) {
  return (Array.isArray(engine?.groups) ? engine.groups : []).reduce(
    (total, group) => total + (Array.isArray(group.words) ? group.words.length : 0),
    0,
  );
}
