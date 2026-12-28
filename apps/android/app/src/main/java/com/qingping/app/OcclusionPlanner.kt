package com.qingping.app

/**
 * Turns a flattened accessibility tree into non-touchable overlay rectangles.
 *
 * A matching text node is promoted to the largest ancestor that still looks
 * like a feed card: at least 72% of screen width, at most 62% of screen height,
 * and not inside a scroll container. This hides the whole card rather than
 * only the title line, while the height guard prevents covering the feed.
 */
object OcclusionPlanner {
    const val MAX_RECTS = 64
    private const val MAX_ASCENTS = 14
    private val SCROLL_CLASS_HINTS = listOf(
        "RecyclerView",
        "ListView",
        "ScrollView",
        "ViewPager",
        "HorizontalScrollView",
        "LazyLayout",
    )

    private fun isScrollContainer(className: String): Boolean =
        SCROLL_CLASS_HINTS.any { className.contains(it) }

    fun plan(
        nodes: List<ScreenNode>,
        screenWidth: Int,
        screenHeight: Int,
        engine: CompiledEngine,
        targetId: String,
        density: Float,
    ): List<OcclusionRect> {
        if (screenWidth <= 0 || screenHeight <= 0) return emptyList()
        val maxCardHeight = (screenHeight * 0.62f).toInt()
        val minCardWidth = (screenWidth * 0.72f).toInt()
        val minCardHeight = (72f * density).toInt().coerceAtLeast(1)

        val byBounds = LinkedHashMap<String, OcclusionRect>()
        for (index in nodes.indices) {
            val node = nodes[index]
            if (!node.visible) continue
            val bounds = node.bounds
            if (bounds.width() <= 0 || bounds.height() <= 0) continue
            if (bounds.right <= 0 || bounds.left >= screenWidth || bounds.bottom <= 0 || bounds.top >= screenHeight) continue
            val hit = RuleEngine.matchText(engine, node.text, targetId) ?: continue

            var chosen = bounds
            var current = node.parent
            var steps = 0
            while (current in nodes.indices && steps < MAX_ASCENTS) {
                val ancestor = nodes[current]
                if (isScrollContainer(ancestor.className)) break
                val box = ancestor.bounds
                if (box.height() > maxCardHeight) break
                if (box.width() >= minCardWidth && box.height() >= minCardHeight) {
                    chosen = box
                }
                current = ancestor.parent
                steps += 1
            }

            val clipped = chosen.intersectWithScreen(screenWidth, screenHeight)
            if (clipped.width() <= 0 || clipped.height() <= 0) continue
            val key = "${clipped.left},${clipped.top},${clipped.right},${clipped.bottom}"
            if (key !in byBounds) {
                byBounds[key] = OcclusionRect(
                    bounds = clipped,
                    groupName = hit.groupName,
                    word = hit.word,
                    snippet = node.text.take(RuleEngine.MAX_FEEDBACK_TEXT_CHARS),
                )
            }
            if (byBounds.size >= MAX_RECTS) break
        }

        val candidates = byBounds.values.toList()
        return candidates.filterIndexed { index, item ->
            candidates.indices.none { otherIndex ->
                otherIndex != index && candidates[otherIndex].bounds.contains(item.bounds)
            }
        }
    }

    fun plan(
        nodes: List<ScreenNode>,
        screenWidth: Int,
        screenHeight: Int,
        config: AppConfig,
        targetId: String,
        density: Float,
    ): List<OcclusionRect> = plan(nodes, screenWidth, screenHeight, RuleEngine.compile(config), targetId, density)
}
