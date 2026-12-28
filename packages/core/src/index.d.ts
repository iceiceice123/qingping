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

export interface RuleGroupSpec {
  id: string;
  name: string;
  description?: string;
  enabled?: boolean;
  words: string[];
}

export interface DefaultSpec {
  schemaVersion: number;
  name?: string;
  targets: TargetSpec[];
  groups: RuleGroupSpec[];
}

export interface RuleGroup {
  id: string;
  name: string;
  description: string;
  enabled: boolean;
  builtin: boolean;
  words: string[];
}

export interface AppConfig {
  schemaVersion: 1;
  enabled: boolean;
  targetStates: Record<string, boolean>;
  groups: RuleGroup[];
}

export interface RuleMatch {
  groupId: string;
  groupName: string;
  word: string;
}

export const DEFAULT_SPEC: DefaultSpec;
export const LIMITS: Readonly<Record<string, number>>;
export function normalizeText(value: unknown): string;
export function sanitizeWord(value: unknown): string;
export function normalizeConfig(raw: unknown, spec?: DefaultSpec): AppConfig;
export function mergeWithDefaults(raw: unknown, spec?: DefaultSpec): AppConfig;
export function createDefaultConfig(spec?: DefaultSpec): AppConfig;
export function matchText(engine: AppConfig, text: string, targetId: string): RuleMatch | null;
export function countWords(engine: AppConfig): number;
