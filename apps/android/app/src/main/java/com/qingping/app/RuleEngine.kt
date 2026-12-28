package com.qingping.app

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

/**
 * Pure-Kotlin twin of packages/core/src/index.js. Both engines are checked
 * against shared/fixtures/matching-cases.json so Android and the extension
 * agree on every matching decision.
 */
object RuleEngine {
    const val MAX_GROUPS = 64
    const val MAX_WORDS_PER_GROUP = 400
    const val MAX_WORD_CHARS = 48
    const val MAX_GROUP_NAME_CHARS = 32
    const val MAX_GROUP_DESCRIPTION_CHARS = 120
    const val MAX_CUSTOM_WORDS = 100

    private val GROUP_ID_PATTERN = Regex("^[a-zA-Z0-9_-]{1,40}$")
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

    private fun sanitizeName(value: String?, fallback: String): String =
        sanitizeWord(value).take(MAX_GROUP_NAME_CHARS).ifBlank { fallback }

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
    )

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
                ),
            )
        }
        if ("custom" !in seenIds) groups.add(defaultCustomGroup())

        return AppConfig(
            schemaVersion = 1,
            enabled = root.opt("enabled") as? Boolean ?: true,
            targetStates = targetStates,
            groups = groups,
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
        )
    }

    /**
     * Keep built-in groups in spec order, union newly shipped words into them,
     * retain saved switches and extra groups, and always keep "custom" last.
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
                val words = saved.words.toMutableList()
                val seen = words.map { normalizeText(it) }.toMutableSet()
                for (word in defaultGroup.words) {
                    val normalized = normalizeText(word)
                    if (normalized.isNotEmpty() && seen.add(normalized)) words.add(word)
                }
                saved.copy(
                    name = defaultGroup.name,
                    description = defaultGroup.description,
                    builtin = true,
                    words = words,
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

    fun matchText(config: AppConfig, text: String?, targetId: String?): RuleMatch? {
        if (!config.enabled || targetId == null || config.targetStates[targetId] != true) return null
        val haystack = normalizeText(text)
        if (haystack.isEmpty()) return null
        for (group in config.groups) {
            if (!group.enabled) continue
            for (word in group.words) {
                val needle = normalizeText(word)
                if (needle.isNotEmpty() && haystack.contains(needle)) {
                    return RuleMatch(group.id, group.name.ifBlank { group.id }, word)
                }
            }
        }
        return null
    }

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
            groups.put(item)
        }
        root.put("groups", groups)
        return root
    }
}
