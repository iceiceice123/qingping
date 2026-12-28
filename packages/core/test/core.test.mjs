import assert from 'node:assert/strict';
import fs from 'node:fs';
import test from 'node:test';
import {
  DEFAULT_SPEC,
  LIMITS,
  appendFeedbackExample,
  compileEngine,
  countRuleItems,
  countWords,
  createDefaultConfig,
  matchText,
  mergeWithDefaults,
  normalizeConfig,
  normalizeText,
  removeFeedbackExample,
  sanitizeWord,
} from '../src/index.js';

const fixture = JSON.parse(
  fs.readFileSync(new URL('../../../shared/fixtures/matching-cases.json', import.meta.url), 'utf8'),
);

test('default spec ships both launch targets and five topic groups', () => {
  assert.deepEqual(DEFAULT_SPEC.targets.map((target) => target.id), ['bilibili', 'zhihu']);
  assert.deepEqual(DEFAULT_SPEC.groups.map((group) => group.id), ['core', 'slang', 'marriage', 'rhetoric', 'relationship']);
  assert.ok(DEFAULT_SPEC.groups.every((group) => group.words.length >= 10));
});

test('createDefaultConfig builds a usable config with a custom group', () => {
  const config = createDefaultConfig();
  assert.equal(config.schemaVersion, 1);
  assert.equal(config.enabled, true);
  assert.deepEqual(config.targetStates, { bilibili: true, zhihu: true });
  assert.equal(config.groups.at(-1).id, 'custom');
  assert.equal(config.groups.filter((group) => group.builtin).length, 5);
  assert.ok(countWords(config) >= 100);
  assert.equal(matchText(config, '大家来聊男女对立', 'bilibili')?.groupName, '对立议题');
  assert.equal(matchText(config, '聊聊彩礼', 'zhihu')?.groupName, '婚恋争议');
});

test('default rules catch relationship-feed examples without catching fitness', () => {
  const config = createDefaultConfig();
  assert.equal(matchText(config, '怎么找精神小妹?怎么追?', 'zhihu')?.word, '精神小妹');
  assert.equal(matchText(config, '什么样的老公才是好老公啊?', 'zhihu')?.word, '好老公');
  assert.equal(matchText(config, '为什么我认真撸铁大半年，肌肉变化却不明显?', 'zhihu'), null);
});

test('default context rules require co-occurring context and honor exclusions', () => {
  const config = createDefaultConfig();
  assert.equal(matchText(config, '我老公是程序员', 'zhihu'), null);
  assert.equal(matchText(config, '男朋友生日送什么', 'zhihu'), null);
  assert.equal(matchText(config, '老公该不该上交工资', 'zhihu')?.word, '伴侣称呼 + 情感语境');
  assert.equal(matchText(config, '什么样的老公才是好老公啊?', 'zhihu')?.word, '好老公');
  assert.equal(matchText(config, '拳击教练是优秀拳师', 'zhihu'), null);
  assert.equal(matchText(config, '这些拳师又开始带节奏了', 'zhihu')?.word, '拳师（性别语境）');
  assert.equal(countRuleItems(config), 108);
});

test('compiled engine reuses precomputed rules and examples', () => {
  let config = createDefaultConfig();
  config = appendFeedbackExample(config, '男生该不该给女生买礼物', 'block');
  const compiled = compileEngine(config);
  assert.equal(matchText(compiled, '男生该不该给女生准备礼物', 'zhihu')?.word, '类似你的屏蔽示例');
  assert.equal(matchText(compiled, '今天中午吃什么', 'zhihu'), null);
  assert.equal(matchText(compiled, '男生该不该给女生准备礼物', 'bilibili')?.source, 'example');
});

test('allow feedback overrides matching keywords and can be relabelled', () => {
  let config = appendFeedbackExample(createDefaultConfig(), '法院判决：彩礼返还纠纷普法', 'allow');
  assert.equal(matchText(config, '法院判决：彩礼返还纠纷怎么处理', 'zhihu'), null);
  assert.equal(matchText(config, '天价彩礼又引热议', 'zhihu')?.word, '彩礼');

  config = appendFeedbackExample(config, '法院判决：彩礼返还纠纷普法', 'block');
  assert.equal(config.feedback.examples.length, 1);
  assert.equal(config.feedback.examples[0].label, 'block');
  assert.equal(matchText(config, '法院判决：彩礼返还纠纷怎么处理', 'zhihu')?.word, '彩礼');

  config = appendFeedbackExample(config, '法院判决：彩礼返还纠纷普法', 'allow');
  assert.equal(matchText(config, '法院判决：彩礼返还纠纷怎么处理', 'zhihu'), null);
});

test('feedback examples validate, deduplicate, remove and enforce limits', () => {
  let config = createDefaultConfig();
  config = appendFeedbackExample(config, '  示例\u200b  A  ', 'block');
  assert.deepEqual(config.feedback.examples, [{ text: '示例 A', label: 'block' }]);
  assert.throws(() => appendFeedbackExample(config, '   ', 'allow'), /请输入/);
  assert.throws(() => appendFeedbackExample(config, '有效示例', 'other'), /示例类型无效/);
  assert.equal(removeFeedbackExample(config, 0).feedback.examples.length, 0);
  assert.equal(removeFeedbackExample(config, 9).feedback.examples.length, 1);

  let many = createDefaultConfig();
  for (let index = 0; index < LIMITS.maxFeedbackExamples; index += 1) {
    many = appendFeedbackExample(many, `示例标题 ${index}`, 'block');
  }
  assert.equal(many.feedback.examples.length, LIMITS.maxFeedbackExamples);
  assert.throws(() => appendFeedbackExample(many, '第 201 条示例', 'block'), /200/);
});

test('normalizeConfig cleans and relabels duplicate feedback examples', () => {
  const config = normalizeConfig({
    schemaVersion: 1,
    groups: [],
    feedback: {
      examples: [
        { text: 'Alpha', label: 'block' },
        { text: ' alpha ', label: 'allow' },
        { text: '', label: 'allow' },
        { text: 'Beta', label: 'invalid' },
      ],
    },
  });
  assert.deepEqual(config.feedback.examples, [{ text: 'alpha', label: 'allow' }]);
  assert.throws(
    () => normalizeConfig({ schemaVersion: 1, groups: [], feedback: { examples: new Array(201).fill({ text: 'x', label: 'block' }) } }),
    /200/,
  );
});

test('shared parity fixture matches on the JavaScript engine', () => {
  const configs = Object.fromEntries(
    Object.entries(fixture.configs).map(([name, raw]) => [name, normalizeConfig(raw)]),
  );
  for (const testCase of fixture.cases) {
    const actual = matchText(configs[testCase.config], testCase.text, testCase.target);
    assert.equal(actual?.word ?? null, testCase.expected, testCase.name);
  }
});

test('normalization folds width, case, spacing and common separators', () => {
  assert.equal(normalizeText(' 男女　对立 '), '男女对立');
  assert.equal(normalizeText('男女·对立'), '男女对立');
  assert.equal(normalizeText('ＦＥＭＡＬＥ'), 'female');
  assert.equal(normalizeText('天价\u200b彩礼'), '天价彩礼');
  assert.equal(normalizeText(null), '');
});

test('sanitizeWord strips invisible characters and collapses whitespace', () => {
  assert.equal(sanitizeWord('  男女\u200b   对立\u0000 '), '男女 对立');
  assert.equal(sanitizeWord(42), '');
});

test('normalizeConfig rejects bad envelopes', () => {
  assert.throws(() => normalizeConfig(null), /JSON 对象/);
  assert.throws(() => normalizeConfig({ schemaVersion: 2, groups: [] }), /schemaVersion/);
  assert.throws(() => normalizeConfig({ schemaVersion: 1, groups: {} }), /groups/);
  assert.throws(() => normalizeConfig({ schemaVersion: 1, groups: new Array(LIMITS.maxGroups + 1).fill({}) }), /64/);
});

test('normalizeConfig cleans words, drops duplicates and unknown targets', () => {
  const config = normalizeConfig({
    schemaVersion: 1,
    enabled: false,
    targetStates: { bilibili: false, weibo: true, zhihu: 'yes' },
    groups: [
      {
        id: 'custom',
        name: ' 我的  话题 ',
        enabled: true,
        words: ['  彩礼  ', '彩 礼', '彩礼', '男女 对立', 123, '', 'x'.repeat(LIMITS.maxWordChars + 1)],
      },
      { id: '../bad', words: ['nope'] },
      { id: 'custom', words: ['duplicate id'] },
    ],
  });
  assert.equal(config.enabled, false);
  assert.deepEqual(config.targetStates, { bilibili: false, zhihu: true });
  assert.equal(config.groups.length, 1);
  assert.deepEqual(config.groups[0].words, ['彩礼', '男女 对立']);
  assert.equal(config.groups[0].name, '我的 话题');
});

test('custom group is appended when absent', () => {
  const config = normalizeConfig({ schemaVersion: 1, groups: [] });
  assert.equal(config.groups.length, 1);
  assert.equal(config.groups[0].id, 'custom');
});

test('mergeWithDefaults preserves choices, refreshes built-ins and keeps extras', () => {
  const saved = {
    schemaVersion: 1,
    enabled: false,
    targetStates: { bilibili: false, zhihu: true },
    groups: [
      { id: 'slang', name: '旧名字', enabled: false, builtin: true, words: ['旧黑话', '普信男'] },
      { id: 'extra', name: '导入分组', enabled: true, builtin: false, words: ['自定义扩展'] },
      { id: 'custom', name: '我的词', enabled: true, builtin: false, words: ['我的关键词'] },
    ],
  };
  const merged = mergeWithDefaults(saved);
  assert.equal(merged.enabled, false);
  assert.deepEqual(merged.targetStates, { bilibili: false, zhihu: true });
  assert.deepEqual(merged.groups.map((group) => group.id), ['core', 'slang', 'marriage', 'rhetoric', 'relationship', 'extra', 'custom']);
  assert.equal(merged.groups[1].name, '阵营黑话');
  assert.equal(merged.groups[1].enabled, false);
  assert.ok(merged.groups[1].words.includes('女拳'));
  assert.ok(!merged.groups[1].words.includes('旧黑话'));
  assert.equal(merged.groups[1].words.filter((word) => word === '普信男').length, 1);
  assert.equal(merged.groups.at(-1).name, '我的词');
  assert.deepEqual(merged.groups.at(-1).words, ['我的关键词']);
});

test('mergeWithDefaults migrates legacy plain words into shipped context rules', () => {
  const legacy = createDefaultConfig();
  legacy.groups.find((group) => group.id === 'slang').words.push('拳师');
  legacy.groups.find((group) => group.id === 'relationship').words.push('老公');
  const merged = mergeWithDefaults(JSON.parse(JSON.stringify(legacy)));
  assert.ok(!merged.groups.find((group) => group.id === 'slang').words.includes('拳师'));
  assert.ok(!merged.groups.find((group) => group.id === 'relationship').words.includes('老公'));
  assert.equal(matchText(merged, '拳击教练是优秀拳师', 'zhihu'), null);
  assert.equal(matchText(merged, '我老公是程序员', 'zhihu'), null);
});

test('mergeWithDefaults does not add custom words twice after a round trip', () => {
  const first = createDefaultConfig();
  first.groups.at(-1).words.push('循环测试');
  const second = mergeWithDefaults(JSON.parse(JSON.stringify(first)));
  assert.deepEqual(second.groups.at(-1).words, ['循环测试']);
  assert.equal(matchText(second, '循环测试', 'zhihu')?.groupId, 'custom');
});

test('target and master switches stop matching immediately', () => {
  const config = createDefaultConfig();
  config.targetStates.zhihu = false;
  assert.equal(matchText(config, '男女对立', 'zhihu'), null);
  assert.ok(matchText(config, '男女对立', 'bilibili'));
  config.enabled = false;
  assert.equal(matchText(config, '男女对立', 'bilibili'), null);
});

test('disabled groups are ignored in favor of later enabled groups', () => {
  const config = createDefaultConfig();
  for (const group of config.groups) group.enabled = group.id === 'custom';
  config.groups.at(-1).words.push('只命中自定义');
  assert.equal(matchText(config, '男女对立 只命中自定义', 'bilibili')?.word, '只命中自定义');
});
