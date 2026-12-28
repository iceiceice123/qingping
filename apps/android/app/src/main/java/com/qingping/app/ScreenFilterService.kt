package com.qingping.app

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat

/**
 * Reads the active window's accessibility tree on supported apps, matches
 * visible text against the local config, and asks the overlay to hide the
 * resulting card rectangles. It never performs clicks or gestures.
 */
class ScreenFilterService : AccessibilityService() {
    private lateinit var spec: DefaultSpec
    private var config: AppConfig? = null
    private var compiled: CompiledEngine? = null
    private var overlay: OverlayController? = null
    private var activePackage: String? = null
    private var receiverRegistered = false
    private var scanScheduled = false

    private val handler = Handler(Looper.getMainLooper())
    private val scanRunnable = Runnable {
        scanScheduled = false
        performScan()
    }

    private val configReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != RuleStore.ACTION_CONFIG_CHANGED) return
            reloadConfig()
            scheduleScan(0)
        }
    }

    private fun reloadConfig() {
        val loaded = RuleStore.load(this)
        config = loaded
        compiled = RuleEngine.compile(loaded)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        spec = RuleStore.spec(this)
        reloadConfig()
        overlay = OverlayController(this).also { it.attach() }

        if (!receiverRegistered) {
            val filter = IntentFilter(RuleStore.ACTION_CONFIG_CHANGED)
            ContextCompat.registerReceiver(
                this,
                configReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val packageName = event?.packageName?.toString() ?: return
        val windowChanged = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        if (packageName == this.packageName) {
            // Opening our own feedback screen or settings must not leave stale
            // feed rectangles drawn on top of that screen.
            if (windowChanged) {
                handler.removeCallbacks(scanRunnable)
                scanScheduled = false
                activePackage = null
                overlay?.clear()
            }
            return
        }

        val current = config ?: return
        val targetId = RuleEngine.targetIdForPackage(spec, packageName)
        // Content/scroll events from unrelated packages (keyboard, SystemUI clock,
        // etc.) must not evict the feed we are currently filtering. Only window
        // changes switch the active package; a target's own events can bootstrap
        // scanning when the service was enabled while that app was already open.
        if (!windowChanged) {
            if (activePackage != null && packageName != activePackage) return
            if (activePackage == null && targetId == null) return
        }
        activePackage = packageName

        if (current.enabled && targetId != null && current.targetStates[targetId] == true) {
            scheduleScan(110)
        } else {
            handler.removeCallbacks(scanRunnable)
            scanScheduled = false
            overlay?.clear()
        }
    }

    override fun onInterrupt() {
        handler.removeCallbacks(scanRunnable)
        scanScheduled = false
        overlay?.clear()
    }

    override fun onDestroy() {
        handler.removeCallbacks(scanRunnable)
        scanScheduled = false
        if (receiverRegistered) {
            runCatching { unregisterReceiver(configReceiver) }
            receiverRegistered = false
        }
        overlay?.detach()
        overlay = null
        super.onDestroy()
    }

    private fun scheduleScan(delayMillis: Long) {
        if (scanScheduled) return
        scanScheduled = true
        handler.postDelayed(scanRunnable, delayMillis)
    }

    private fun performScan() {
        val engine = compiled ?: run {
            reloadConfig()
            compiled
        } ?: return
        val current = engine.config
        val currentOverlay = overlay ?: return
        val packageName = activePackage ?: run {
            currentOverlay.clear()
            FeedbackSession.items = emptyList()
            return
        }
        val targetId = RuleEngine.targetIdForPackage(spec, packageName)
        if (targetId == null || !current.enabled || current.targetStates[targetId] != true) {
            currentOverlay.clear()
            FeedbackSession.items = emptyList()
            return
        }

        val root = rootInActiveWindow ?: run {
            currentOverlay.clear()
            FeedbackSession.items = emptyList()
            return
        }
        val nodes = ArrayList<ScreenNode>()
        flatten(root, -1, nodes, 0)

        val metrics = resources.displayMetrics
        val (screenWidth, screenHeight) = realScreenSize()
        val plan = OcclusionPlanner.plan(
            nodes = nodes,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            engine = engine,
            targetId = targetId,
            density = metrics.density,
        )
        currentOverlay.render(plan)
        if (plan.isEmpty()) {
            FeedbackSession.items = emptyList()
            currentOverlay.hideFeedbackChip()
        } else {
            FeedbackSession.items = plan.map { item ->
                BlockedItem(
                    text = item.snippet.ifBlank { item.word },
                    word = item.word,
                    groupName = item.groupName,
                )
            }
            currentOverlay.showFeedbackChip(plan.size) { openFeedback() }
        }
    }

    private fun openFeedback() {
        if (FeedbackSession.items.isEmpty()) return
        val intent = Intent(this, FeedbackActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP,
        )
        try {
            startActivity(intent)
        } catch (error: RuntimeException) {
            Log.w(TAG, "Unable to open feedback screen", error)
        }
    }

    private fun realScreenSize(): Pair<Int, Int> {
        val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val point = Point()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealSize(point)
            point.x to point.y
        }
    }

    private fun flatten(
        node: AccessibilityNodeInfo,
        parentIndex: Int,
        output: MutableList<ScreenNode>,
        depth: Int,
    ) {
        if (depth > MAX_DEPTH || output.size >= MAX_NODES) return

        val rect = Rect()
        node.getBoundsInScreen(rect)
        val text = buildString {
            node.text?.let { append(it) }
            node.contentDescription?.let {
                if (isNotEmpty()) append(' ')
                append(it)
            }
        }
        val index = output.size
        output.add(
            ScreenNode(
                text = text,
                className = node.className?.toString()?.take(160) ?: "",
                bounds = Box(rect.left, rect.top, rect.right, rect.bottom),
                parent = parentIndex,
                visible = node.isVisibleToUser,
            ),
        )

        for (childIndex in 0 until node.childCount) {
            if (output.size >= MAX_NODES) break
            val child = node.getChild(childIndex) ?: continue
            flatten(child, index, output, depth + 1)
            @Suppress("DEPRECATION")
            child.recycle()
        }
    }

    companion object {
        private const val TAG = "QingPingService"
        private const val MAX_NODES = 2500
        private const val MAX_DEPTH = 42
    }
}
