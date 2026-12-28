package com.qingping.app

data class TargetSpec(
    val id: String,
    val name: String,
    val shortName: String,
    val mark: String,
    val color: String,
    val description: String,
    val hosts: List<String>,
    val androidPackages: List<String>,
    val enabled: Boolean = true,
)

data class RuleGroupSpec(
    val id: String,
    val name: String,
    val description: String,
    val enabled: Boolean,
    val words: List<String>,
    val rules: List<ContextRule> = emptyList(),
)

data class DefaultSpec(
    val schemaVersion: Int,
    val name: String,
    val targets: List<TargetSpec>,
    val groups: List<RuleGroupSpec>,
)

data class RuleGroup(
    val id: String,
    val name: String,
    val description: String,
    val enabled: Boolean,
    val builtin: Boolean,
    val words: List<String>,
    val rules: List<ContextRule> = emptyList(),
)

data class ContextRule(
    val id: String,
    val label: String,
    val any: List<String>,
    val all: List<List<String>>,
    val none: List<String>,
)

data class FeedbackExample(
    val text: String,
    val label: String,
)

data class FeedbackConfig(
    val examples: List<FeedbackExample> = emptyList(),
)

data class AppConfig(
    val schemaVersion: Int = 1,
    val enabled: Boolean,
    val targetStates: Map<String, Boolean>,
    val groups: List<RuleGroup>,
    val feedback: FeedbackConfig = FeedbackConfig(),
)

data class RuleMatch(
    val groupId: String,
    val groupName: String,
    val word: String,
    val source: String = "rule",
)

data class Box(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    fun width(): Int = (right - left).coerceAtLeast(0)

    fun height(): Int = (bottom - top).coerceAtLeast(0)

    fun contains(other: Box): Boolean =
        left <= other.left && top <= other.top && right >= other.right && bottom >= other.bottom

    fun intersectWithScreen(screenWidth: Int, screenHeight: Int): Box {
        val clampedLeft = left.coerceIn(0, screenWidth)
        val clampedTop = top.coerceIn(0, screenHeight)
        val clampedRight = right.coerceIn(0, screenWidth)
        val clampedBottom = bottom.coerceIn(0, screenHeight)
        return Box(
            minOf(clampedLeft, clampedRight),
            minOf(clampedTop, clampedBottom),
            maxOf(clampedLeft, clampedRight),
            maxOf(clampedTop, clampedBottom),
        )
    }
}

data class ScreenNode(
    val text: String,
    val className: String,
    val bounds: Box,
    val parent: Int,
    val visible: Boolean,
)

data class OcclusionRect(
    val bounds: Box,
    val groupName: String,
    val word: String,
    val snippet: String = "",
)
