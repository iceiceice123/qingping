package com.qingping.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat

/**
 * Draws opaque, non-touchable placeholders over matched feed cards. The
 * overlay uses TYPE_ACCESSIBILITY_OVERLAY, so it needs no draw-over-other-apps
 * permission and never intercepts scrolling or taps.
 */
class OverlayController(private val service: AccessibilityService) {
    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var container: FrameLayout? = null
    private var feedbackChip: TextView? = null
    private var feedbackClick: (() -> Unit)? = null

    fun attach() {
        if (container != null) return
        val root = FrameLayout(service).apply {
            isFocusable = false
            isClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "QingPingOverlay"
        }
        try {
            windowManager.addView(root, params)
            container = root
        } catch (error: RuntimeException) {
            Log.w(TAG, "Unable to attach overlay", error)
        }
    }

    fun clear() {
        container?.removeAllViews()
        hideFeedbackChip()
    }

    fun detach() {
        hideFeedbackChip()
        val root = container ?: return
        container = null
        try {
            windowManager.removeView(root)
        } catch (error: RuntimeException) {
            Log.w(TAG, "Unable to detach overlay", error)
        }
    }

    fun render(items: List<OcclusionRect>) {
        val root = container ?: return
        root.removeAllViews()
        if (items.isEmpty()) return

        val density = service.resources.displayMetrics.density
        val surfaceColor = ContextCompat.getColor(service, R.color.qp_surface)
        val strokeColor = ContextCompat.getColor(service, R.color.qp_line)
        val textColor = ContextCompat.getColor(service, R.color.qp_muted)
        val corner = 14f * density
        val stroke = (1f * density).coerceAtLeast(1f)

        for (item in items.take(OcclusionPlanner.MAX_RECTS)) {
            val width = item.bounds.width().coerceAtLeast(1)
            val height = item.bounds.height().coerceAtLeast(1)
            val horizontalPadding = minOf(10f * density, width / 8f).toInt().coerceAtLeast(0)

            val label = TextView(service).apply {
                text = service.getString(R.string.blocked_label, item.word)
                setTextColor(textColor)
                textSize = if (height < 46f * density) 11f else 13f
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
                setPadding(horizontalPadding, 0, horizontalPadding, 0)
                background = GradientDrawable().apply {
                    setColor(surfaceColor)
                    this.cornerRadius = corner
                    setStroke(stroke.toInt(), strokeColor)
                }
                elevation = 1f * density
                isFocusable = false
                isClickable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val params = FrameLayout.LayoutParams(width, height).apply {
                leftMargin = item.bounds.left
                topMargin = item.bounds.top
            }
            root.addView(label, params)
        }
    }

    /**
     * A single small, touchable badge that opens the false-positive feedback
     * screen. Everything outside the badge still passes through to the feed.
     */
    fun showFeedbackChip(count: Int, onClick: () -> Unit) {
        if (count <= 0) {
            hideFeedbackChip()
            return
        }
        feedbackClick = onClick
        var chip = feedbackChip
        if (chip == null) {
            val density = service.resources.displayMetrics.density
            val primary = ContextCompat.getColor(service, R.color.qp_primary)
            val onPrimary = ContextCompat.getColor(service, R.color.qp_on_primary)
            chip = TextView(service).apply {
                setTextColor(onPrimary)
                textSize = 12f
                gravity = Gravity.CENTER
                includeFontPadding = false
                setPadding(
                    (10f * density).toInt(),
                    (6f * density).toInt(),
                    (10f * density).toInt(),
                    (6f * density).toInt(),
                )
                background = GradientDrawable().apply {
                    setColor(primary)
                    cornerRadius = 999f * density
                    setStroke((1f * density).toInt().coerceAtLeast(1), onPrimary)
                }
                elevation = 6f * density
                isFocusable = true
                isClickable = true
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                setOnClickListener { feedbackClick?.invoke() }
            }
            val metrics = service.resources.displayMetrics
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = (10f * density).toInt()
                y = (metrics.heightPixels * 0.42f).toInt()
                title = "QingPingFeedbackChip"
            }
            try {
                windowManager.addView(chip, params)
                feedbackChip = chip
            } catch (error: RuntimeException) {
                Log.w(TAG, "Unable to attach feedback chip", error)
                feedbackChip = null
                return
            }
        }
        chip.text = service.getString(R.string.feedback_chip, count)
        chip.contentDescription = service.getString(R.string.feedback_chip_description, count)
    }

    fun hideFeedbackChip() {
        val chip = feedbackChip ?: return
        feedbackChip = null
        try {
            windowManager.removeView(chip)
        } catch (error: RuntimeException) {
            Log.w(TAG, "Unable to remove feedback chip", error)
        }
    }

    companion object {
        private const val TAG = "QingPingOverlay"
    }
}
