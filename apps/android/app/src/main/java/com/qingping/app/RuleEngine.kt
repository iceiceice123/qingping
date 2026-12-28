package com.qingping.app

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale
import kotlin.math.sqrt

data class CompiledRule(
    val label: String,
    val any: List<String>,
    val all: List<List<String>>,
    val none: List<String>,
)

data class CompiledGroup(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val words: List<Pair<String, String>>,
    val rules: List<CompiledRule>,
)

data class CompiledExample(
    val text: String,
    val label: String,
    val grams: Set<String>,
)

data class CompiledEngine(
    val config: AppConfig,
    val groups: List<CompiledGroup>,
    val blockExamples: List<CompiledExample>,
    val allowExamples: List<CompiledExample>,
)

/**
 * Pure-Kotlin twin of packages/core/src/index.js. Both engines are checked
 * against shared/fixtures/matching-cases.json so Android and the extension
 * agree on keyword rules, context rules and local feedback examples.
 */
object RuleEngine {
    const val MAX_GROUPS = 64
    const val MAX_WORDS_PER_GROUP = 400
    const val MAX_RULES_PER_GROUP = 100
    const val MAX_RULE_ALL_GROUPS = 20
    const val MAX_WORD_CHARS = 48
    const val MAX_GROUP_NAME_CHARS = 32
    const val MAX_GROUP_DESCRIPTION_CHARS = 120
    const val MAX_CUSTOM_WORDS = 100
    const val MAX_FEEDBACK_EXAMPLES = 200
    const val MAX_FEEDBACK_TEXT_CHARS = 240

    // Cosine similarity on normalized character bigrams.
    const val ALLOW_THRESHOLD = 0.42
    const val ALLOW_TOLERANCE = 0.04
    const val BLOCK_THRESHOLD = 0.38
    const val BLOCK_MARGIN = 0.08

    private val GROUP_ID_PATTERN = Regex("^[a-zA-Z0-9_-]{1,40}$")
    private val RULE_ID_PATTERN = Regex("^[a-zA-Z0-9_-]{1,60}$")
    private val INVISIBLE_CHARS = Regex("[\\u0000-\\u001F\\u007F\\u200B-\\u200D\\u2060\\uFEFF]")
    private val SEPARATORS = Regex("[\\s\\u200B-\\u200D\\u2060\\uFEFF·•・\\-_—–/\\\\|]+")
    private val WHITESPACE = Regex("\\s+")

    fun normalizeText(value: String?): String {
        if (value == null) return ""
        return Normalizer.normalize(value, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .replace(SEPARATORS, "")
    }

    fun sanitizeWord(value: String?): String {
        if (value == null) return ""
        return value.replace(INVISIBLE_CHARS, "").replace(WHITESPACE, " ").trim()
    }

    private fun sanitizeName(value: String?, fallback: String, maxChars: Int = MAX_GROUP_NAME_CHARS): String =
        sanitizeWord(value).take(maxChars).ifBlank { fallback }

    private fun sanitizeDescription(value: String?): String {
        if (value == null) return ""
        return value.replace(INVISIBLE_CHARS, "").replace(WHITESPACE, " ").trim().take(MAX_GROUP_DESCRIPTION_CHARS)
    }

    private fun cleanWords(values: List<Any?>?): List<String> {
        if (values == null) return emptyList()
        val words = ArrayList<String>()
        val seen = HashSet<String>()
        for (index in 0 until minOf(values.size, MAX_WORDS_PER_GROUP)) {
            val raw = values[index] as? String ?: continue
            val word = sanitizeWord(raw)
            val normalized = normalizeText(word)
            if (normalized.isEmpty() || normalized.length > MAX_WORD_CHARS || !seen.add(normalized)) continue
            words.add(word)
        }
        return words
    }

    private fun cleanJsonWords(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val values = ArrayList<Any?>()
        val limit = minOf(array.length(), MAX_WORDS_PER_GROUP)
        for (index in 0 until limit) values.add(array.opt(index))
        return cleanWords(values)
    }

    private fun cleanRules(array: JSONArray?): List<ContextRule> {
        if (array == null) return emptyList()
        val rules = ArrayList<ContextRule>()
        val seenIds = HashSet<String>()
        val limit = minOf(array.length(), MAX_RULES_PER_GROUP)
        for (index in 0 until limit) {
            val raw = array.optJSONObject(index) ?: continue
            val any = cleanJsonWords(raw.optJSONArray("any"))
            val all = ArrayList<List<String>>()
            val rawAll = raw.optJSONArray("all")
            if (rawAll != null) {
                for (allIndex in 0 until minOf(rawAll.length(), MAX_RULE_ALL_GROUPS)) {
                    val words = cleanJsonWords(rawAll.optJSONArray(allIndex))
                    if (words.isNotEmpty()) all.add(words)
                }
            }
            val none = cleanJsonWords(raw.optJSONArray("none"))
            if (any.isEmpty() && all.isEmpty()) continue

            val rawId = (raw.opt("id") as? String)?.trim() ?: ""
            val baseId = if (RULE_ID_PATTERN.matches(rawId)) rawId else "rule-${index + 1}"
            var id = baseId
            var suffix = 2
            while (!seenIds.add(id)) {
                id = "$baseId-${suffix}"
                suffix += 1
            }
            val rawLabel = raw.opt("label") as? String ?: raw.opt("name") as? String
            rules.add(
                ContextRule(
                    id = id,
                    label = sanitizeName(rawLabel, "语境规则 ${index + 1}"),
                    any = any,
                    all = all,
                    none = none,
                ),
            )
        }
        return rules
    }

    private fun stringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val values = ArrayList<String>()
        for (index in 0 until array.length()) {
            val value = array.optString(index, "").trim()
            if (value.isNotEmpty()) values.add(value)
        }
        return values
    }

    fun parseSpec(jsonText: String): DefaultSpec {
        val root = JSONObject(jsonText)
        if (root.optInt("schemaVersion", -1) != 1) {
            throw IllegalArgumentException("不支持的规则版本，仅支持 schemaVersion: 1")
        }
        val targets = ArrayList<TargetSpec>()
        val targetArray = root.optJSONArray("targets") ?: JSONArray()
        for (index in 0 until targetArray.length()) {
            val item = targetArray.optJSONObject(index) ?: continue
            val id = item.optString("id", "").trim()
            if (id.isEmpty()) continue
            val shortName = item.optString("shortName", id).trim().ifEmpty { id }
            targets.add(
                TargetSpec(
                    id = id,
                    name = item.optString("name", id).trim().ifEmpty { id },
                    shortName = shortName,
                    mark = item.optString("mark", shortName.take(1)).trim().ifEmpty { shortName.take(1) },
                    color = item.optString("color", "#1E6B5C").trim(),
                    description = item.optString("description", "").trim(),
                    hosts = stringList(item.optJSONArray("hosts")),
                    androidPackages = stringList(item.optJSONArray("androidPackages")),
                    enabled = item.optBoolean("enabled", true),
                ),
            )
        }

        val groups = ArrayList<RuleGroupSpec>()
        val groupArray = root.optJSONArray("groups") ?: JSONArray()
        for (index in 0 until minOf(groupArray.length(), MAX_GROUPS)) {
            val item = groupArray.optJSONObject(index) ?: continue
            val id = item.optString("id", "").trim()
            if (!GROUP_ID_PATTERN.matches(id) || groups.any { it.id == id }) continue
            groups.add(
                RuleGroupSpec(
                    id = id,
                    name = sanitizeName(item.optString("name", ""), "话题分组 ${index + 1}"),
                    description = sanitizeDescription(item.optString("description", "")),
                    enabled = item.optBoolean("enabled", true),
                    words = cleanJsonWords(item.optJSONArray("words")),
                    rules = cleanRules(item.optJSONArray("rules")),
                ),
            )
        }
        return DefaultSpec(
            schemaVersion = 1,
            name = root.optString("name", "清屏默认规则"),
            targets = targets,
            groups = groups,
        )
    }

    private fun defaultCustomGroup() = RuleGroup(
        id = "custom",
        name = "自定义话题",
        description = "自己添加的关键词，只保存在当前设备",
        enabled = true,
        builtin = false,
        words = emptyList(),
        rules = emptyList(),
    )

    private fun parseFeedback(raw: JSONObject?): FeedbackConfig {
        if (raw == null || !raw.has("examples")) return FeedbackConfig()
        val array = raw.opt("examples") as? JSONArray
            ?: throw IllegalArgumentException("feedback.examples 必须是数组")
        if (array.length() > MAX_FEEDBACK_EXAMPLES) {
            throw IllegalArgumentException("示例最多保存 $MAX_FEEDBACK_EXAMPLES 条")
        }
        val byNormalized = LinkedHashMap<String, FeedbackExample>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val label = item.opt("label") as? String
            if (label != "block" && label != "allow") continue
            val text = sanitizeWord(item.opt("text") as? String).take(MAX_FEEDBACK_TEXT_CHARS)
            val normalized = normalizeText(text)
            if (normalized.isEmpty() || normalized.length > MAX_FEEDBACK_TEXT_CHARS) continue
            byNormalized[normalized] = FeedbackExample(text, label)
        }
        return FeedbackConfig(byNormalized.values.toList())
    }

    /**
     * Validate and clean a runtime configuration without adding or removing
     * groups. Target states are limited to the targets in [spec].
     */
    fun parseConfig(root: JSONObject, spec: DefaultSpec): AppConfig {
        if (root.optInt("schemaVersion", -1) != 1) {
            throw IllegalArgumentException("不支持的配置版本，仅支持 schemaVersion: 1")
        }
        val rawGroups: JSONArray = if (root.has("groups")) {
            val value = root.opt("groups")
            value as? JSONArray ?: throw IllegalArgumentException("groups 必须是数组")
        } else {
            JSONArray()
        }
        if (rawGroups.length() > MAX_GROUPS) {
            throw IllegalArgumentException("话题分组不能超过 $MAX_GROUPS 个")
        }

        val rawTargetStates = root.optJSONObject("targetStates")
        val targetStates = LinkedHashMap<String, Boolean>()
        for (target in spec.targets) {
            val candidate = rawTargetStates?.opt(target.id)
            targetStates[target.id] = candidate as? Boolean ?: target.enabled
        }

        val groups = ArrayList<RuleGroup>()
        val seenIds = HashSet<String>()
        for (index in 0 until rawGroups.length()) {
            val item = rawGroups.optJSONObject(index) ?: continue
            val id = (item.opt("id") as? String)?.trim() ?: continue
            if (!GROUP_ID_PATTERN.matches(id) || !seenIds.add(id)) continue
            groups.add(
                RuleGroup(
                    id = id,
                    name = sanitizeName(item.opt("name") as? String, "未命名话题"),
                    description = sanitizeDescription(item.opt("description") as? String),
                    enabled = item.opt("enabled") as? Boolean ?: true,
                    builtin = item.opt("builtin") as? Boolean ?: false,
                    words = cleanJsonWords(item.optJSONArray("words")),
                    rules = cleanRules(item.optJSONArray("rules")),
                ),
            )
        }
        if ("custom" !in seenIds) groups.add(defaultCustomGroup())

        return AppConfig(
            schemaVersion = 1,
            enabled = root.opt("enabled") as? Boolean ?: true,
            targetStates = targetStates,
            groups = groups,
            feedback = parseFeedback(root.optJSONObject("feedback")),
        )
    }

    private fun specGroups(spec: DefaultSpec): List<RuleGroup> = spec.groups.mapIndexed { index, group ->
        RuleGroup(
            id = group.id,
            name = sanitizeName(group.name, "话题分组 ${index + 1}"),
            description = sanitizeDescription(group.description),
            enabled = group.enabled,
            builtin = true,
            words = cleanWords(group.words),
            rules = group.rules,
        )
    }

    fun createDefaultConfig(spec: DefaultSpec): AppConfig {
        val targetStates = LinkedHashMap<String, Boolean>()
        for (target in spec.targets) targetStates[target.id] = target.enabled
        return AppConfig(
            schemaVersion = 1,
            enabled = true,
            targetStates = targetStates,
            groups = specGroups(spec) + defaultCustomGroup(),
            feedback = FeedbackConfig(),
        )
    }

    /**
     * Keep built-in groups in spec order, union newly shipped words into them,
     * apply the shipped context rules, retain saved switches, extra groups and
     * local feedback examples, and always keep "custom" last.
     */
    fun mergeWithDefaults(config: AppConfig, spec: DefaultSpec): AppConfig {
        val defaults = specGroups(spec)
        val specIds = defaults.map { it.id }.toSet()
        val savedById = config.groups.associateBy { it.id }
        val mergedBuiltins = defaults.map { defaultGroup ->
            val saved = savedById[defaultGroup.id]
            if (saved == null) {
                defaultGroup
            } else {
                saved.copy(
                    name = defaultGroup.name,
                    description = defaultGroup.description,
                    builtin = true,
                    // Built-in groups are spec-managed; adopt the shipped word and
                    // context-rule split while keeping the user's on/off choice.
                    words = defaultGroup.words,
                    rules = defaultGroup.rules,
                )
            }
        }
        val extras = config.groups.filter { it.id !in specIds && it.id != "custom" }
        val custom = savedById["custom"] ?: defaultCustomGroup()
        return config.copy(
            groups = mergedBuiltins + extras + listOf(
                custom.copy(
                    builtin = false,
                    name = custom.name.ifBlank { "自定义话题" },
                ),
            ),
        )
    }

    fun normalizeConfig(root: JSONObject, spec: DefaultSpec): AppConfig =
        mergeWithDefaults(parseConfig(root, spec), spec)

    fun appendFeedbackExample(config: AppConfig, text: String?, label: String?): AppConfig {
        if (label != "block" && label != "allow") throw IllegalArgumentException("示例类型无效")
        val cleaned = sanitizeWord(text).take(MAX_FEEDBACK_TEXT_CHARS)
        val normalized = normalizeText(cleaned)
        if (normalized.isEmpty()) throw IllegalArgumentException("请输入一条示例标题或内容")

        val examples = config.feedback.examples.toMutableList()
        val existingIndex = examples.indexOfFirst { normalizeText(it.text) == normalized }
        if (existingIndex >= 0) {
            examples[existingIndex] = FeedbackExample(cleaned, label)
        } else {
            if (examples.size >= MAX_FEEDBACK_EXAMPLES) {
                throw IllegalArgumentException("示例最多保存 $MAX_FEEDBACK_EXAMPLES 条")
            }
            examples.add(FeedbackExample(cleaned, label))
        }
        return config.copy(feedback = FeedbackConfig(examples))
    }

    fun removeFeedbackExample(config: AppConfig, index: Int): AppConfig {
        if (index !in config.feedback.examples.indices) return config
        val examples = config.feedback.examples.filterIndexed { itemIndex, _ -> itemIndex != index }
        return config.copy(feedback = FeedbackConfig(examples))
    }

    private fun bigrams(normalized: String): Set<String> {
        val grams = LinkedHashSet<String>()
        if (normalized.isEmpty()) return grams
        if (normalized.length == 1) {
            grams.add(normalized)
            return grams
        }
        for (index in 0 until normalized.length - 1) grams.add(normalized.substring(index, index + 2))
        return grams
    }

    fun compile(config: AppConfig): CompiledEngine {
        val examples = config.feedback.examples
            .filter { it.label == "block" || it.label == "allow" }
            .map { CompiledExample(it.text, it.label, bigrams(normalizeText(it.text))) }
            .filter { it.grams.isNotEmpty() }

        val groups = config.groups.map { group ->
            CompiledGroup(
                id = group.id,
                name = group.name.ifBlank { group.id },
                enabled = group.enabled,
                words = group.words.map { it to normalizeText(it) }.filter { it.second.isNotEmpty() },
                rules = group.rules.map { rule ->
                    CompiledRule(
                        label = rule.label.ifBlank { rule.id },
                        any = rule.any.map { normalizeText(it) }.filter { it.isNotEmpty() },
                        all = rule.all.map { required -> required.map { normalizeText(it) }.filter { it.isNotEmpty() } }
                            .filter { it.isNotEmpty() },
                        none = rule.none.map { normalizeText(it) }.filter { it.isNotEmpty() },
                    )
                },
            )
        }
        return CompiledEngine(
            config = config,
            groups = groups,
            blockExamples = examples.filter { it.label == "block" },
            allowExamples = examples.filter { it.label == "allow" },
        )
    }

    private fun maxSimilarity(grams: Set<String>, examples: List<CompiledExample>): Double {
        if (grams.isEmpty()) return 0.0
        var best = 0.0
        for (example in examples) {
            val other = example.grams
            if (other.isEmpty()) continue
            val small = if (grams.size <= other.size) grams else other
            val large = if (grams.size <= other.size) other else grams
            var overlap = 0
            for (gram in small) if (gram in large) overlap += 1
            val similarity = overlap / sqrt((grams.size * other.size).toDouble())
            if (similarity > best) best = similarity
        }
        return best
    }

    fun matchText(engine: CompiledEngine, text: String?, targetId: String?): RuleMatch? {
        val config = engine.config
        if (!config.enabled || targetId == null || config.targetStates[targetId] != true) return null
        val haystack = normalizeText(text)
        if (haystack.isEmpty()) return null

        val grams = bigrams(haystack)
        val allowScore = maxSimilarity(grams, engine.allowExamples)
        val blockScore = maxSimilarity(grams, engine.blockExamples)
        if (allowScore >= ALLOW_THRESHOLD && allowScore >= blockScore - ALLOW_TOLERANCE) return null

        for (group in engine.groups) {
            if (!group.enabled) continue
            for (word in group.words) {
                if (haystack.contains(word.second)) {
                    return RuleMatch(group.id, group.name, word.first, "rule")
                }
            }
            for (rule in group.rules) {
                val anyOk = rule.any.isEmpty() || rule.any.any { haystack.contains(it) }
                if (!anyOk) continue
                val allOk = rule.all.all { required -> required.any { haystack.contains(it) } }
                if (!allOk) continue
                if (rule.none.any { haystack.contains(it) }) continue
                return RuleMatch(group.id, group.name, rule.label, "rule")
            }
        }

        if (blockScore >= BLOCK_THRESHOLD && blockScore >= allowScore + BLOCK_MARGIN) {
            return RuleMatch("feedback", "本地示例学习", "类似你的屏蔽示例", "example")
        }
        return null
    }

    fun matchText(config: AppConfig, text: String?, targetId: String?): RuleMatch? =
        matchText(compile(config), text, targetId)

    fun targetIdForPackage(spec: DefaultSpec, packageName: String?): String? {
        if (packageName == null) return null
        return spec.targets.firstOrNull { packageName in it.androidPackages }?.id
    }

    fun toJson(config: AppConfig): JSONObject {
        val root = JSONObject()
        root.put("schemaVersion", config.schemaVersion)
        root.put("enabled", config.enabled)
        val states = JSONObject()
        for ((id, enabled) in config.targetStates) states.put(id, enabled)
        root.put("targetStates", states)
        val groups = JSONArray()
        for (group in config.groups) {
            val item = JSONObject()
            item.put("id", group.id)
            item.put("name", group.name)
            item.put("description", group.description)
            item.put("enabled", group.enabled)
            item.put("builtin", group.builtin)
            val words = JSONArray()
            for (word in group.words) words.put(word)
            item.put("words", words)
            val rules = JSONArray()
            for (rule in group.rules) {
                val ruleJson = JSONObject()
                ruleJson.put("id", rule.id)
                ruleJson.put("label", rule.label)
                ruleJson.put("any", JSONArray(rule.any))
                val allJson = JSONArray()
                for (required in rule.all) allJson.put(JSONArray(required))
                ruleJson.put("all", allJson)
                ruleJson.put("none", JSONArray(rule.none))
                rules.put(ruleJson)
            }
            item.put("rules", rules)
            groups.put(item)
        }
        root.put("groups", groups)
        val feedback = JSONObject()
        val examples = JSONArray()
        for (example in config.feedback.examples) {
            val item = JSONObject()
            item.put("text", example.text)
            item.put("label", example.label)
            examples.put(item)
        }
        feedback.put("examples", examples)
        root.put("feedback", feedback)
        return root
    }

    fun countRuleItems(config: AppConfig): Int =
        config.groups.sumOf { group -> group.words.size + group.rules.size }
}
