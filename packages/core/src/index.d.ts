export interface TargetSpec {
  id: string;
  name: string;
  shortName?: string;
  mark?: string;
  color?: string;
  description?: string;
  hosts?: string[];
  androidPackages?: string[];
  enabled?: boolean;
}

export interface ContextRuleSpec {
  id?: string;
  label?: string;
  any?: string[];
  all?: string[][];
  none?: string[];
}

export interface RuleGroupSpec {
  id: string;
  name: string;
  description?: string;
  enabled?: boolean;
  words?: string[];
  rules?: ContextRuleSpec[];
}

export interface DefaultSpec {
  schemaVersion: number;
  name?: string;
  targets: TargetSpec[];
  groups: RuleGroupSpec[];
}

export interface ContextRule {
  id: string;
  label: string;
  any: string[];
  all: string[][];
  none: string[];
}

export interface RuleGroup {
  id: string;
  name: string;
  description: string;
  enabled: boolean;
  builtin: boolean;
  words: string[];
  rules: ContextRule[];
}

export type FeedbackLabel = 'block' | 'allow';

export interface FeedbackExample {
  text: string;
  label: FeedbackLabel;
}

export interface FeedbackConfig {
  examples: FeedbackExample[];
}

export interface AppConfig {
  schemaVersion: 1;
  enabled: boolean;
  targetStates: Record<string, boolean>;
  groups: RuleGroup[];
  feedback: FeedbackConfig;
}

export interface RuleMatch {
  groupId: string;
  groupName: string;
  word: string;
  source: 'rule' | 'example';
}

export interface CompiledEngine {
  readonly __qingpingCompiled: true;
  readonly config: AppConfig;
}

export const DEFAULT_SPEC: DefaultSpec;
export const LIMITS: Readonly<Record<string, number>>;
export const FEEDBACK_THRESHOLDS: Readonly<Record<string, number>>;
export function normalizeText(value: unknown): string;
export function sanitizeWord(value: unknown): string;
export function normalizeConfig(raw: unknown, spec?: DefaultSpec): AppConfig;
export function mergeWithDefaults(raw: unknown, spec?: DefaultSpec): AppConfig;
export function createDefaultConfig(spec?: DefaultSpec): AppConfig;
export function compileEngine(config: AppConfig): CompiledEngine;
export function matchText(engineOrConfig: CompiledEngine | AppConfig, text: string, targetId: string): RuleMatch | null;
export function appendFeedbackExample(config: AppConfig, text: string, label: FeedbackLabel): AppConfig;
export function removeFeedbackExample(config: AppConfig, index: number): AppConfig;
export function countWords(engine: AppConfig | CompiledEngine): number;
export function countRuleItems(engine: AppConfig | CompiledEngine): number;
