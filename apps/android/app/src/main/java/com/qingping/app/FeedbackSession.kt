package com.qingping.app

data class BlockedItem(
    val text: String,
    val word: String,
    val groupName: String,
)

/**
 * In-memory hand-off from the accessibility service to FeedbackActivity.
 * Nothing here is persisted or uploaded; it is just the latest overlay plan.
 */
object FeedbackSession {
    @Volatile
    var items: List<BlockedItem> = emptyList()
}
