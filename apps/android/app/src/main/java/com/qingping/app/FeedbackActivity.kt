package com.qingping.app

import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar

class FeedbackActivity : AppCompatActivity() {
    private lateinit var root: View
    private lateinit var list: LinearLayout
    private lateinit var empty: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val nightMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = !nightMode
        setContentView(R.layout.activity_feedback)

        root = findViewById(R.id.feedback_root)
        list = findViewById(R.id.feedback_list)
        empty = findViewById(R.id.feedback_empty)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        findViewById<MaterialButton>(R.id.feedback_back).setOnClickListener { finish() }
        render()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val items = FeedbackSession.items
        list.removeAllViews()
        empty.isVisible = items.isEmpty()
        list.isVisible = items.isNotEmpty()
        for (item in items) {
            val row = layoutInflater.inflate(R.layout.item_feedback, list, false)
            val snippet = row.findViewById<TextView>(R.id.feedback_snippet)
            val reason = row.findViewById<TextView>(R.id.feedback_reason)
            val restore = row.findViewById<MaterialButton>(R.id.feedback_restore)
            snippet.text = item.text.ifBlank { item.word }
            reason.text = getString(R.string.feedback_reason, item.word, item.groupName)
            restore.setOnClickListener { restoreItem(item) }
            list.addView(row)
        }
    }

    private fun restoreItem(item: BlockedItem) {
        val next = try {
            RuleEngine.appendFeedbackExample(RuleStore.load(this), item.text, "allow")
        } catch (_: IllegalArgumentException) {
            Snackbar.make(root, R.string.feedback_save_failed, Snackbar.LENGTH_SHORT).show()
            return
        }
        RuleStore.save(this, next)
        FeedbackSession.items = FeedbackSession.items.filterNot { it == item }
        render()
        Snackbar.make(root, R.string.feedback_saved, Snackbar.LENGTH_SHORT).show()
    }
}
