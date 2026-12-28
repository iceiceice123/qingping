package com.qingping.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RuleEngineTest {
    private val spec: DefaultSpec = RuleEngine.parseSpec(resource("default-config.json"))

    private fun resource(name: String): String {
        val stream = javaClass.classLoader?.getResourceAsStream(name)
        if (stream != null) return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        return File("src/test/resources/$name").readText(Charsets.UTF_8)
    }

    @Test
    fun defaultSpecLoadsBothTargetsAndFiveGroups() {
        assertEquals(listOf("bilibili", "zhihu"), spec.targets.map { it.id })
        assertEquals(listOf("core", "slang", "marriage", "rhetoric", "relationship"), spec.groups.map { it.id })
        assertTrue(spec.groups.all { it.words.size >= 10 })

        val config = RuleEngine.createDefaultConfig(spec)
        assertEquals(1, config.schemaVersion)
        assertTrue(config.enabled)
        assertEquals(mapOf("bilibili" to true, "zhihu" to true), config.targetStates)
        assertEquals("custom", config.groups.last().id)
        assertEquals(5, config.groups.count { it.builtin })
        assertEquals("对立议题", RuleEngine.matchText(config, "大家来聊男女对立", "bilibili")?.groupName)
        assertEquals("婚恋争议", RuleEngine.matchText(config, "聊聊彩礼", "zhihu")?.groupName)
    }

    @Test
    fun defaultRulesCatchRelationshipFeedExamplesWithoutCatchingFitness() {
        val config = RuleEngine.createDefaultConfig(spec)
        assertEquals("精神小妹", RuleEngine.matchText(config, "怎么找精神小妹?怎么追?", "zhihu")?.word)
        assertEquals("好老公", RuleEngine.matchText(config, "什么样的老公才是好老公啊?", "zhihu")?.word)
        assertNull(RuleEngine.matchText(config, "为什么我认真撸铁大半年，肌肉变化却不明显?", "zhihu"))
    }

    @Test
    fun sharedParityFixtureMatchesOnTheKotlinEngine() {
        val root = JSONObject(resource("matching-cases.json"))
        val rawConfigs = root.getJSONObject("configs")
        val configs = rawConfigs.keys().asSequence().associateWith { name ->
            RuleEngine.parseConfig(rawConfigs.getJSONObject(name), spec)
        }
        val cases = root.getJSONArray("cases")
        assertTrue(cases.length() >= 10)
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val actual = RuleEngine.matchText(
                configs.getValue(case.getString("config")),
                case.optString("text", ""),
                case.getString("target"),
            )
            val expected = if (case.isNull("expected")) null else case.getString("expected")
            assertEquals(case.getString("name"), expected, actual?.word)
        }
    }

    @Test
    fun normalizationFoldsWidthCaseSpacingAndSeparators() {
        assertEquals("男女对立", RuleEngine.normalizeText(" 男女　对立 "))
        assertEquals("男女对立", RuleEngine.normalizeText("男女·对立"))
        assertEquals("female", RuleEngine.normalizeText("ＦＥＭＡＬＥ"))
        assertEquals("天价彩礼", RuleEngine.normalizeText("天价\u200b彩礼"))
        assertEquals("", RuleEngine.normalizeText(null))
        assertEquals("男女 对立", RuleEngine.sanitizeWord("  男女\u200b   对立\u0000 "))
    }

    @Test
    fun parseConfigDropsDuplicatesUnknownTargetsAndBadIds() {
        val raw = JSONObject(
            """
            {
              "schemaVersion": 1,
              "enabled": false,
              "targetStates": {"bilibili": false, "weibo": true, "zhihu": "yes"},
              "groups": [
                {"id": "custom", "name": "  我的  话题 ", "words": ["  彩礼  ", "彩 礼", "彩礼", "男女 对立", 123, ""]},
                {"id": "../bad", "words": ["nope"]},
                {"id": "custom", "words": ["duplicate id"]}
              ]
            }
            """.trimIndent(),
        )
        val config = RuleEngine.parseConfig(raw, spec)
        assertEquals(false, config.enabled)
        assertEquals(mapOf("bilibili" to false, "zhihu" to true), config.targetStates)
        assertEquals(1, config.groups.size)
        assertEquals(listOf("彩礼", "男女 对立"), config.groups[0].words)
        assertEquals("我的 话题", config.groups[0].name)
    }

    @Test
    fun customGroupIsAppendedWhenAbsent() {
        val config = RuleEngine.parseConfig(JSONObject("""{"schemaVersion":1,"groups":[]}"""), spec)
        assertEquals(1, config.groups.size)
        assertEquals("custom", config.groups[0].id)
    }

    @Test
    fun mergeWithDefaultsKeepsChoicesAndUnionsNewBuiltinWords() {
        val saved = RuleEngine.parseConfig(
            JSONObject(
                """
                {
                  "schemaVersion": 1,
                  "enabled": false,
                  "targetStates": {"bilibili": false, "zhihu": true},
                  "groups": [
                    {"id": "slang", "name": "旧名字", "enabled": false, "builtin": true, "words": ["旧黑话", "普信男"]},
                    {"id": "extra", "name": "导入分组", "enabled": true, "builtin": false, "words": ["自定义扩展"]},
                    {"id": "custom", "name": "我的词", "enabled": true, "builtin": false, "words": ["我的关键词"]}
                  ]
                }
                """.trimIndent(),
            ),
            spec,
        )
        val merged = RuleEngine.mergeWithDefaults(saved, spec)
        assertEquals(false, merged.enabled)
        assertEquals(mapOf("bilibili" to false, "zhihu" to true), merged.targetStates)
        assertEquals(listOf("core", "slang", "marriage", "rhetoric", "relationship", "extra", "custom"), merged.groups.map { it.id })
        val slang = merged.groups[1]
        assertEquals("阵营黑话", slang.name)
        assertEquals(false, slang.enabled)
        assertTrue("旧黑话" in slang.words)
        assertTrue("女拳" in slang.words)
        assertEquals(1, slang.words.count { it == "普信男" })
        assertEquals("我的词", merged.groups.last().name)
        assertEquals(listOf("我的关键词"), merged.groups.last().words)
    }

    @Test
    fun mergeRoundTripDoesNotDuplicateCustomWords() {
        val first = RuleEngine.createDefaultConfig(spec)
        val edited = first.copy(
            groups = first.groups.map { if (it.id == "custom") it.copy(words = it.words + "循环测试") else it },
        )
        val roundTripped = RuleEngine.parseConfig(RuleEngine.toJson(edited), spec)
        val second = RuleEngine.mergeWithDefaults(roundTripped, spec)
        assertEquals(listOf("循环测试"), second.groups.last().words)
        assertEquals("custom", RuleEngine.matchText(second, "循环测试", "zhihu")?.groupId)
        assertEquals(RuleEngine.toJson(second).toString(), RuleEngine.toJson(RuleEngine.mergeWithDefaults(roundTripped, spec)).toString())
    }

    @Test
    fun switchesAndDisabledGroupsAffectMatchingImmediately() {
        val base = RuleEngine.createDefaultConfig(spec)
        assertNull(RuleEngine.matchText(base.copy(targetStates = mapOf("bilibili" to true, "zhihu" to false)), "男女对立", "zhihu"))
        assertNotNull(RuleEngine.matchText(base, "男女对立", "bilibili"))
        assertNull(RuleEngine.matchText(base.copy(enabled = false), "男女对立", "bilibili"))
        assertNull(RuleEngine.matchText(base, "男女对立", "weibo"))

        val onlyCustom = base.copy(
            groups = base.groups.map { group ->
                if (group.id == "custom") group.copy(words = listOf("只命中自定义")) else group.copy(enabled = false)
            },
        )
        assertEquals("只命中自定义", RuleEngine.matchText(onlyCustom, "男女对立 只命中自定义", "bilibili")?.word)
    }

    @Test
    fun targetPackageMappingUsesSharedSpec() {
        assertEquals("bilibili", RuleEngine.targetIdForPackage(spec, "tv.danmaku.bili"))
        assertEquals("zhihu", RuleEngine.targetIdForPackage(spec, "com.zhihu.android"))
        assertNull(RuleEngine.targetIdForPackage(spec, "com.example.other"))
        assertNull(RuleEngine.targetIdForPackage(spec, null))
    }
}
