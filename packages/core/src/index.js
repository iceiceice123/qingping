import DEFAULT_SPEC from './generated/default-config.js';

export { DEFAULT_SPEC };

export const LIMITS = Object.freeze({
  maxGroups: 64,
  maxWordsPerGroup: 400,
  maxRulesPerGroup: 100,
  maxRuleAllGroups: 20,
  maxWordChars: 48,
  maxGroupNameChars: 32,
  maxGroupDescriptionChars: 120,
  maxCustomWords: 100,
  maxFeedbackExamples: 200,
  maxFeedbackTextChars: 240,
});

// Cosine similarity on normalized character bigrams. Allow examples are
// checked first so a false-positive label can veto a literal keyword match.
export const FEEDBACK_THRESHOLDS = Object.freeze({
  allow: 0.42,
  allowTolerance: 0.04,
  block: 0.38,
  blockMargin: 0.08,
});

const GROUP_ID_PATTERN = /^[a-zA-Z0-9_-]{1,40}$/;
const RULE_ID_PATTERN = /^[a-zA-Z0-9_-]{1,60}$/;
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

function sanitizeName(value, fallback, maxChars = LIMITS.maxGroupNameChars) {
  const cleaned = sanitizeWord(value).slice(0, maxChars);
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

/**
 * Context rules are `any` (at least one), `all` (every inner array has at
 * least one hit) and `none` (any hit vetoes the rule). `all` and `none` can be
 * empty; at least one of `any` or `all` must be usable.
 */
function cleanRules(rawRules) {
  if (!Array.isArray(rawRules)) return [];
  const rules = [];
  const seenIds = new Set();
  const limit = Math.min(rawRules.length, LIMITS.maxRulesPerGroup);

  for (let index = 0; index < limit; index += 1) {
    const raw = rawRules[index];
    if (!isRecord(raw)) continue;

    const any = cleanWords(raw.any);
    const all = [];
    if (Array.isArray(raw.all)) {
      for (const required of raw.all.slice(0, LIMITS.maxRuleAllGroups)) {
        const words = cleanWords(required);
        if (words.length > 0) all.push(words);
      }
    }
    const none = cleanWords(raw.none);
    if (any.length === 0 && all.length === 0) continue;

    const baseId = typeof raw.id === 'string' && RULE_ID_PATTERN.test(raw.id.trim())
      ? raw.id.trim()
      : `rule-${index + 1}`;
    let id = baseId;
    let suffix = 2;
    while (seenIds.has(id)) {
      id = `${baseId}-${suffix}`;
      suffix += 1;
    }
    seenIds.add(id);

    rules.push({
      id,
      label: sanitizeName(raw.label ?? raw.name, `语境规则 ${index + 1}`),
      any,
      all,
      none,
    });
  }
  return rules;
}

function normalizeFeedback(rawFeedback) {
  const examples = [];
  if (!isRecord(rawFeedback) || rawFeedback.examples === undefined) return { examples };
  if (!Array.isArray(rawFeedback.examples)) throw new Error('feedback.examples 必须是数组');
  if (rawFeedback.examples.length > LIMITS.maxFeedbackExamples) {
    throw new Error(`示例最多保存 ${LIMITS.maxFeedbackExamples} 条`);
  }

  const indexByNormalized = new Map();
  for (const rawExample of rawFeedback.examples) {
    if (!isRecord(rawExample)) continue;
    const label = rawExample.label === 'block' || rawExample.label === 'allow' ? rawExample.label : null;
    if (!label) continue;
    const text = sanitizeWord(rawExample.text).slice(0, LIMITS.maxFeedbackTextChars);
    const normalized = normalizeText(text);
    if (!normalized || normalized.length > LIMITS.maxFeedbackTextChars) continue;
    if (indexByNormalized.has(normalized)) {
      examples[indexByNormalized.get(normalized)] = { text, label };
    } else {
      indexByNormalized.set(normalized, examples.length);
      examples.push({ text, label });
    }
  }
  return { examples };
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
    rules: cleanRules(rawGroup.rules),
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
    rules: [],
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
      rules: cleanRules(rawGroup.rules),
    });
  }

  if (!seenIds.has('custom')) groups.push(defaultCustomGroup());
  return {
    schemaVersion: 1,
    enabled: raw.enabled !== false,
    targetStates,
    groups,
    feedback: normalizeFeedback(raw.feedback),
  };
}

/**
 * Merge persisted settings with the current default spec:
 * - built-in groups are kept in spec order and receive newly shipped words;
 * - saved on/off choices survive upgrades;
 * - built-in context rules follow the shipped spec;
 * - unknown/custom groups and local feedback examples are preserved;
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
    return {
      ...saved,
      name: specGroup.name,
      description: specGroup.description,
      builtin: true,
      // Built-in groups are spec-managed: words can move between high-confidence
      // lists and context rules in a new release, so always adopt the shipped
      // built-in definition while keeping the saved on/off choice.
      words: specGroup.words,
      rules: specGroup.rules,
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
  return {
    schemaVersion: 1,
    enabled: true,
    targetStates,
    groups,
    feedback: { examples: [] },
  };
}

function normalizeExampleText(value) {
  return sanitizeWord(value).slice(0, LIMITS.maxFeedbackTextChars);
}

/**
 * Add or relabel a local feedback example. The same normalized text replaces
 * its previous label rather than creating duplicates.
 */
export function appendFeedbackExample(config, text, label) {
  if (label !== 'block' && label !== 'allow') throw new Error('示例类型无效');
  const cleaned = normalizeExampleText(text);
  const normalized = normalizeText(cleaned);
  if (!normalized) throw new Error('请输入一条示例标题或内容');

  const current = normalizeFeedback(config?.feedback);
  const examples = current.examples.map((example) => ({ ...example }));
  const existingIndex = examples.findIndex((example) => normalizeText(example.text) === normalized);
  if (existingIndex >= 0) {
    examples[existingIndex] = { text: cleaned, label };
  } else {
    if (examples.length >= LIMITS.maxFeedbackExamples) {
      throw new Error(`示例最多保存 ${LIMITS.maxFeedbackExamples} 条`);
    }
    examples.push({ text: cleaned, label });
  }
  return { ...config, feedback: { examples } };
}

export function removeFeedbackExample(config, index) {
  const current = normalizeFeedback(config?.feedback);
  if (!Number.isInteger(index) || index < 0 || index >= current.examples.length) return config;
  return {
    ...config,
    feedback: { examples: current.examples.filter((_, itemIndex) => itemIndex !== index) },
  };
}

function bigrams(normalized) {
  const grams = new Set();
  if (!normalized) return grams;
  if (normalized.length === 1) {
    grams.add(normalized);
    return grams;
  }
  for (let index = 0; index < normalized.length - 1; index += 1) {
    grams.add(normalized.slice(index, index + 2));
  }
  return grams;
}

/**
 * Precompute normalized rules and feedback bigram sets. Content scripts and
 * Android should compile once per config change, then call matchText per card.
 */
export function compileEngine(config) {
  const rawExamples = Array.isArray(config?.feedback?.examples) ? config.feedback.examples : [];
  const examples = rawExamples
    .filter((example) => isRecord(example) && (example.label === 'block' || example.label === 'allow'))
    .map((example) => ({
      text: example.text,
      label: example.label,
      grams: bigrams(normalizeText(example.text)),
    }))
    .filter((example) => example.grams.size > 0);

  return {
    __qingpingCompiled: true,
    config,
    groups: (Array.isArray(config?.groups) ? config.groups : []).map((group) => ({
      id: group.id,
      name: group.name || group.id,
      enabled: group.enabled !== false,
      words: (Array.isArray(group.words) ? group.words : [])
        .map((raw) => ({ raw, norm: normalizeText(raw) }))
        .filter((word) => word.norm),
      rules: (Array.isArray(group.rules) ? group.rules : []).map((rule) => ({
        id: rule.id,
        label: rule.label || rule.id,
        any: (Array.isArray(rule.any) ? rule.any : []).map(normalizeText).filter(Boolean),
        all: (Array.isArray(rule.all) ? rule.all : [])
          .map((required) => (Array.isArray(required) ? required : []).map(normalizeText).filter(Boolean))
          .filter((required) => required.length > 0),
        none: (Array.isArray(rule.none) ? rule.none : []).map(normalizeText).filter(Boolean),
      })),
    })),
    blockExamples: examples.filter((example) => example.label === 'block'),
    allowExamples: examples.filter((example) => example.label === 'allow'),
  };
}

function maxSimilarity(grams, examples) {
  let best = 0;
  if (grams.size === 0) return best;
  for (const example of examples) {
    const other = example.grams;
    if (other.size === 0) continue;
    const [small, large] = grams.size <= other.size ? [grams, other] : [other, grams];
    let overlap = 0;
    for (const gram of small) {
      if (large.has(gram)) overlap += 1;
    }
    const similarity = overlap / Math.sqrt(grams.size * other.size);
    if (similarity > best) best = similarity;
  }
  return best;
}

/**
 * Return the first match, or null when filtering is off / allowed by feedback.
 * Order: feedback allow veto → keyword/context rules → feedback block examples.
 */
export function matchText(engineOrConfig, text, targetId) {
  const engine = engineOrConfig?.__qingpingCompiled === true
    ? engineOrConfig
    : compileEngine(engineOrConfig);
  const config = engine.config;
  if (!isRecord(config) || config.enabled === false) return null;
  if (typeof targetId !== 'string' || config.targetStates?.[targetId] !== true) return null;

  const haystack = normalizeText(text);
  if (!haystack) return null;
  const grams = bigrams(haystack);
  const allowScore = maxSimilarity(grams, engine.allowExamples);
  const blockScore = maxSimilarity(grams, engine.blockExamples);
  if (allowScore >= FEEDBACK_THRESHOLDS.allow && allowScore >= blockScore - FEEDBACK_THRESHOLDS.allowTolerance) {
    return null;
  }

  for (const group of engine.groups) {
    if (!group.enabled) continue;
    for (const word of group.words) {
      if (haystack.includes(word.norm)) {
        return { groupId: group.id, groupName: group.name, word: word.raw, source: 'rule' };
      }
    }
    for (const rule of group.rules) {
      const anyOk = rule.any.length === 0 || rule.any.some((term) => haystack.includes(term));
      if (!anyOk) continue;
      const allOk = rule.all.every((required) => required.some((term) => haystack.includes(term)));
      if (!allOk) continue;
      if (rule.none.some((term) => haystack.includes(term))) continue;
      return { groupId: group.id, groupName: group.name, word: rule.label, source: 'rule' };
    }
  }

  if (blockScore >= FEEDBACK_THRESHOLDS.block && blockScore >= allowScore + FEEDBACK_THRESHOLDS.blockMargin) {
    return { groupId: 'feedback', groupName: '本地示例学习', word: '类似你的屏蔽示例', source: 'example' };
  }
  return null;
}

export function countWords(engine) {
  return (Array.isArray(engine?.groups) ? engine.groups : []).reduce(
    (total, group) => total + (Array.isArray(group.words) ? group.words.length : 0),
    0,
  );
}

export function countRuleItems(engine) {
  return (Array.isArray(engine?.groups) ? engine.groups : []).reduce(
    (total, group) => total
      + (Array.isArray(group.words) ? group.words.length : 0)
      + (Array.isArray(group.rules) ? group.rules.length : 0),
    0,
  );
}
