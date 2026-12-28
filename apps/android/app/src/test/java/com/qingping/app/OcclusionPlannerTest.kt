package com.qingping.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OcclusionPlannerTest {
    private val spec = RuleEngine.parseSpec(resource("default-config.json"))
    private val config = RuleEngine.createDefaultConfig(spec)

    private fun resource(name: String): String =
        javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader(Charsets.UTF_8).use { it.readText() }

    private fun node(
        text: String,
        box: Box,
        parent: Int,
        className: String = "android.widget.FrameLayout",
        visible: Boolean = true,
    ) = ScreenNode(text, className, box, parent, visible)

    @Test
    fun matchingTitleIsPromotedToWholeFeedCard() {
        val nodes = listOf(
            node("", Box(0, 0, 1080, 2400), -1, "android.widget.FrameLayout"),
            node("", Box(0, 150, 1080, 2230), 0, "androidx.recyclerview.widget.RecyclerView"),
            node("", Box(32, 300, 1048, 850), 1),
            node("今天聊聊男女对立", Box(60, 340, 1000, 420), 2, "android.widget.TextView"),
            node("普通描述", Box(60, 440, 1000, 520), 2, "android.widget.TextView"),
        )
        val plan = OcclusionPlanner.plan(nodes, 1080, 2400, config, "bilibili", 2.75f)
        assertEquals(1, plan.size)
        assertEquals(Box(32, 300, 1048, 850), plan[0].bounds)
        assertEquals("男女对立", plan[0].word)
        assertEquals("对立议题", plan[0].groupName)
    }

    @Test
    fun twoMatchesInOneCardProduceOneRectangle() {
        val nodes = listOf(
            node("", Box(0, 0, 1080, 2400), -1),
            node("", Box(0, 150, 1080, 2230), 0, "androidx.recyclerview.widget.RecyclerView"),
            node("", Box(32, 300, 1048, 850), 1),
            node("天价彩礼", Box(60, 340, 1000, 420), 2, "android.widget.TextView"),
            node("男女对立", Box(60, 440, 1000, 520), 2, "android.widget.TextView"),
        )
        val plan = OcclusionPlanner.plan(nodes, 1080, 2400, config, "zhihu", 2.75f)
        assertEquals(1, plan.size)
        assertEquals(Box(32, 300, 1048, 850), plan[0].bounds)
    }

    @Test
    fun fullHeightParentIsNeverCovered() {
        val nodes = listOf(
            node("", Box(0, 0, 1080, 2400), -1),
            node("", Box(0, 150, 1080, 2230), 0, "android.view.ViewGroup"),
            node("男女对立", Box(60, 340, 1000, 420), 1, "android.widget.TextView"),
        )
        val plan = OcclusionPlanner.plan(nodes, 1080, 2400, config, "bilibili", 2.75f)
        assertEquals(1, plan.size)
        assertEquals(Box(60, 340, 1000, 420), plan[0].bounds)
    }

    @Test
    fun disabledTargetsGroupsAndInvisibleNodesProduceNoRectangles() {
        val nodes = listOf(
            node("", Box(0, 0, 1080, 2400), -1),
            node("男女对立", Box(60, 340, 1000, 420), 0, "android.widget.TextView", visible = false),
            node("普通内容", Box(60, 440, 1000, 520), 0, "android.widget.TextView"),
        )
        assertTrue(OcclusionPlanner.plan(nodes, 1080, 2400, config, "bilibili", 2.75f).isEmpty())
        assertTrue(OcclusionPlanner.plan(nodes, 1080, 2400, config.copy(enabled = false), "bilibili", 2.75f).isEmpty())

        val targetOff = config.copy(targetStates = mapOf("bilibili" to true, "zhihu" to false))
        val visible = nodes.map { if (it.bounds.top == 340) it.copy(visible = true) else it }
        assertTrue(OcclusionPlanner.plan(visible, 1080, 2400, targetOff, "zhihu", 2.75f).isEmpty())
        assertTrue(OcclusionPlanner.plan(visible, 1080, 2400, config, "bilibili", 2.75f).isNotEmpty())
    }

    @Test
    fun containedDuplicateRectanglesAreCollapsed() {
        val nodes = listOf(
            node("", Box(0, 0, 1080, 2400), -1),
            node("男女对立", Box(40, 320, 1040, 760), 0, "android.widget.TextView"),
            node("男女对立 续", Box(60, 340, 1000, 700), 0, "android.widget.TextView"),
        )
        val plan = OcclusionPlanner.plan(nodes, 1080, 2400, config, "bilibili", 2.75f)
        assertEquals(1, plan.size)
        assertEquals(Box(40, 320, 1040, 760), plan[0].bounds)
    }

    @Test
    fun customTrimmedConfigIsAcceptedWithoutChangingSemantics() {
        val raw = JSONObject(
            """
            {
              "schemaVersion": 1,
              "enabled": true,
              "targetStates": {"bilibili": true, "zhihu": false},
              "groups": [{"id": "custom", "name": "自定义", "enabled": true, "builtin": false, "words": ["测试话题"]}]
            }
            """.trimIndent(),
        )
        val custom = RuleEngine.parseConfig(raw, spec)
        val nodes = listOf(node("这是一个测试话题", Box(100, 400, 600, 480), -1, "android.widget.TextView"))
        assertEquals(1, OcclusionPlanner.plan(nodes, 1080, 2400, custom, "bilibili", 2.75f).size)
        assertTrue(OcclusionPlanner.plan(nodes, 1080, 2400, custom, "zhihu", 2.75f).isEmpty())
    }

    @Test
    fun invalidScreenSizeReturnsEmptyPlan() {
        val nodes = listOf(node("男女对立", Box(0, 0, 100, 100), -1))
        assertTrue(OcclusionPlanner.plan(nodes, 0, 2400, config, "bilibili", 2.75f).isEmpty())
        assertTrue(OcclusionPlanner.plan(nodes, 1080, -1, config, "bilibili", 2.75f).isEmpty())
    }
}
