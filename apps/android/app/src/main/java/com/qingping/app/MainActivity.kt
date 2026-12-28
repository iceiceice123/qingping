package com.qingping.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar

class MainActivity : AppCompatActivity() {
    private lateinit var spec: DefaultSpec
    private lateinit var config: AppConfig

    private lateinit var rootScroll: android.view.View
    private lateinit var masterSwitch: MaterialSwitch
    private lateinit var serviceDot: android.view.View
    private lateinit var serviceTitle: TextView
    private lateinit var serviceDesc: TextView
    private lateinit var serviceButton: MaterialButton
    private lateinit var targetContainer: LinearLayout
    private lateinit var ruleContainer: LinearLayout
    private lateinit var customFormInput: EditText
    private lateinit var addWordButton: MaterialButton
    private lateinit var customEmpty: TextView
    private lateinit var customChips: com.google.android.material.chip.ChipGroup
    private lateinit var exampleInput: EditText
    private lateinit var addBlockExampleButton: MaterialButton
    private lateinit var addAllowExampleButton: MaterialButton
    private lateinit var exampleEmpty: TextView
    private lateinit var exampleChips: com.google.android.material.chip.ChipGroup
    private lateinit var versionText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val nightMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = !nightMode
        setContentView(R.layout.activity_main)

        spec = RuleStore.spec(this)
        config = RuleStore.load(this)
        bindViews()
        applyInsets()
        bindListeners()
        renderAll()
    }

    override fun onResume() {
        super.onResume()
        refreshServiceStatus()
    }

    private fun bindViews() {
        rootScroll = findViewById(R.id.root_scroll)
        masterSwitch = findViewById(R.id.master_switch)
        serviceDot = findViewById(R.id.service_dot)
        serviceTitle = findViewById(R.id.service_title)
        serviceDesc = findViewById(R.id.service_desc)
        serviceButton = findViewById(R.id.service_button)
        targetContainer = findViewById(R.id.target_container)
        ruleContainer = findViewById(R.id.rule_container)
        customFormInput = findViewById(R.id.custom_input)
        addWordButton = findViewById(R.id.add_word_button)
        customEmpty = findViewById(R.id.custom_empty)
        customChips = findViewById(R.id.custom_chips)
        exampleInput = findViewById(R.id.example_input)
        addBlockExampleButton = findViewById(R.id.add_block_example)
        addAllowExampleButton = findViewById(R.id.add_allow_example)
        exampleEmpty = findViewById(R.id.example_empty)
        exampleChips = findViewById(R.id.example_chips)
        versionText = findViewById(R.id.version_text)
        versionText.text = getString(R.string.footer_version, BuildConfig.VERSION_NAME)
    }

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(rootScroll) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
    }

    private fun bindListeners() {
        masterSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked == config.enabled) return@setOnCheckedChangeListener
            applyConfig(config.copy(enabled = checked))
        }
        serviceButton.setOnClickListener { openAccessibilitySettings() }
        addWordButton.setOnClickListener { addCustomWord() }
        addBlockExampleButton.setOnClickListener { addExample("block") }
        addAllowExampleButton.setOnClickListener { addExample("allow") }
        customFormInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                addCustomWord()
                true
            } else {
                false
            }
        }
    }

    private fun renderAll() {
        masterSwitch.setOnCheckedChangeListener(null)
        masterSwitch.isChecked = config.enabled
        masterSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked == config.enabled) return@setOnCheckedChangeListener
            applyConfig(config.copy(enabled = checked))
        }
        renderTargets()
        renderRuleGroups()
        renderCustomWords()
        renderExamples()
        refreshServiceStatus()
    }

    private fun renderTargets() {
        targetContainer.removeAllViews()
        for (target in spec.targets) {
            val view = layoutInflater.inflate(R.layout.item_target, targetContainer, false)
            val mark = view.findViewById<TextView>(R.id.target_mark)
            val name = view.findViewById<TextView>(R.id.target_name)
            val desc = view.findViewById<TextView>(R.id.target_desc)
            val toggle = view.findViewById<MaterialSwitch>(R.id.target_switch)

            mark.text = target.mark.ifBlank { target.shortName.take(1) }
            try {
                mark.backgroundTintList = ColorStateList.valueOf(Color.parseColor(target.color))
            } catch (_: IllegalArgumentException) {
                mark.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.qp_primary))
            }
            name.text = target.name
            desc.text = target.description

            toggle.setOnCheckedChangeListener(null)
            toggle.isChecked = config.targetStates[target.id] ?: false
            toggle.contentDescription = "启用 ${target.name} 屏蔽"
            toggle.setOnCheckedChangeListener { _, checked ->
                if ((config.targetStates[target.id] ?: false) == checked) return@setOnCheckedChangeListener
                val states = LinkedHashMap(config.targetStates)
                states[target.id] = checked
                applyConfig(config.copy(targetStates = states))
            }
            targetContainer.addView(view)
        }
    }

    private fun renderRuleGroups() {
        ruleContainer.removeAllViews()
        val groups = config.groups.filter { it.id != "custom" }
        for (group in groups) {
            val view = layoutInflater.inflate(R.layout.item_rule_group, ruleContainer, false)
            val name = view.findViewById<TextView>(R.id.group_name)
            val desc = view.findViewById<TextView>(R.id.group_desc)
            val summary = view.findViewById<TextView>(R.id.group_summary)
            val toggle = view.findViewById<MaterialSwitch>(R.id.group_switch)
            val card = view.findViewById<android.view.View>(R.id.group_card)

            name.text = group.name
            desc.text = group.description.ifBlank { "命中以下任意关键词时折叠内容" }
            val scope = if (group.builtin) "内置分组" else "扩展分组"
            val counts = ArrayList<String>()
            if (group.words.isNotEmpty()) counts.add("${group.words.size} 个关键词")
            if (group.rules.isNotEmpty()) counts.add("${group.rules.size} 条语境规则")
            summary.text = if (counts.isEmpty()) {
                "暂无规则 · $scope"
            } else {
                "${counts.joinToString(" + ")} · $scope · 点击查看"
            }

            toggle.setOnCheckedChangeListener(null)
            toggle.isChecked = group.enabled
            toggle.contentDescription = "启用话题分组：${group.name}"
            toggle.setOnCheckedChangeListener { _, checked ->
                val current = config.groups.firstOrNull { it.id == group.id } ?: return@setOnCheckedChangeListener
                if (current.enabled == checked) return@setOnCheckedChangeListener
                val nextGroups = config.groups.map { item ->
                    if (item.id == group.id) item.copy(enabled = checked) else item
                }
                applyConfig(config.copy(groups = nextGroups))
            }
            card.setOnClickListener { showGroupWords(group.id) }
            ruleContainer.addView(view)
        }
    }

    private fun renderCustomWords() {
        val custom = config.groups.firstOrNull { it.id == "custom" } ?: return
        customChips.removeAllViews()
        customEmpty.isVisible = custom.words.isEmpty()
        customChips.isVisible = custom.words.isNotEmpty()

        val background = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.qp_chip_bg))
        val textColor = ContextCompat.getColor(this, R.color.qp_chip_text)
        for (word in custom.words) {
            val chip = Chip(this).apply {
                text = word
                isCheckable = false
                isClickable = false
                isCloseIconVisible = true
                closeIconContentDescription = getString(R.string.chip_remove, word)
                chipBackgroundColor = background
                chipStrokeWidth = 0f
                setTextColor(textColor)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                textSize = 12.5f
                setOnCloseIconClickListener { removeCustomWord(word) }
            }
            customChips.addView(chip)
        }
    }

    private fun showGroupWords(groupId: String) {
        val group = config.groups.firstOrNull { it.id == groupId } ?: return
        val parts = ArrayList<String>()
        if (group.words.isNotEmpty()) parts.add(group.words.joinToString(" · "))
        for (rule in group.rules) {
            parts.add("【语境规则】${rule.label}")
        }
        val content = if (parts.isEmpty()) getString(R.string.group_empty_words) else parts.joinToString("\n\n")
        val message = content + if (!group.enabled) getString(R.string.group_disabled_note) else ""
        MaterialAlertDialogBuilder(this)
            .setTitle(group.name)
            .setMessage(message)
            .setPositiveButton(R.string.dialog_close, null)
            .show()
    }

    private fun renderExamples() {
        val examples = config.feedback.examples
        exampleChips.removeAllViews()
        exampleEmpty.isVisible = examples.isEmpty()
        exampleChips.isVisible = examples.isNotEmpty()

        for ((index, example) in examples.withIndex()) {
            val isBlock = example.label == "block"
            val background = ColorStateList.valueOf(
                ContextCompat.getColor(this, if (isBlock) R.color.qp_chip_bg else R.color.qp_amber_container),
            )
            val textColor = ContextCompat.getColor(
                this,
                if (isBlock) R.color.qp_chip_text else R.color.qp_on_amber_container,
            )
            val prefix = getString(if (isBlock) R.string.example_chip_block else R.string.example_chip_allow)
            val chip = Chip(this).apply {
                text = getString(R.string.example_chip_format, prefix, example.text)
                isCheckable = false
                isClickable = false
                isCloseIconVisible = true
                closeIconContentDescription = getString(R.string.chip_remove, example.text)
                chipBackgroundColor = background
                chipStrokeWidth = 0f
                setTextColor(textColor)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                textSize = 12f
                setOnCloseIconClickListener { removeExample(index) }
            }
            exampleChips.addView(chip)
        }
    }

    private fun addExample(label: String) {
        val raw = exampleInput.text?.toString().orEmpty()
        val next = try {
            RuleEngine.appendFeedbackExample(config, raw, label)
        } catch (error: IllegalArgumentException) {
            showMessage(error.message ?: getString(R.string.toast_empty_word))
            return
        }
        exampleInput.text?.clear()
        applyConfig(next)
        showMessage(getString(if (label == "block") R.string.example_added_block else R.string.example_added_allow))
    }

    private fun removeExample(index: Int) {
        if (index !in config.feedback.examples.indices) return
        applyConfig(RuleEngine.removeFeedbackExample(config, index))
        showMessage(getString(R.string.example_removed))
    }

    private fun addCustomWord() {
        val word = RuleEngine.sanitizeWord(customFormInput.text?.toString())
        val normalized = RuleEngine.normalizeText(word)
        if (normalized.isEmpty()) {
            showMessage(getString(R.string.toast_empty_word))
            return
        }
        if (normalized.length > RuleEngine.MAX_WORD_CHARS) {
            showMessage(getString(R.string.toast_word_too_long))
            return
        }
        val custom = config.groups.firstOrNull { it.id == "custom" } ?: return
        if (custom.words.size >= RuleEngine.MAX_CUSTOM_WORDS) {
            showMessage(getString(R.string.toast_word_limit))
            return
        }
        for (group in config.groups) {
            if (group.words.any { RuleEngine.normalizeText(it) == normalized }) {
                showMessage(getString(R.string.toast_word_exists, group.name))
                return
            }
        }

        val nextGroups = config.groups.map { group ->
            if (group.id == "custom") group.copy(enabled = true, words = group.words + word) else group
        }
        customFormInput.text?.clear()
        applyConfig(config.copy(groups = nextGroups))
        showMessage(getString(R.string.toast_word_added, word))
    }

    private fun removeCustomWord(word: String) {
        val nextGroups = config.groups.map { group ->
            if (group.id == "custom") group.copy(words = group.words.filterNot { it == word }) else group
        }
        applyConfig(config.copy(groups = nextGroups))
        showMessage(getString(R.string.toast_word_removed, word))
    }

    private fun applyConfig(nextConfig: AppConfig) {
        config = nextConfig
        RuleStore.save(this, config)
        renderAll()
    }

    private fun showMessage(message: String) {
        Snackbar.make(rootScroll, message, Snackbar.LENGTH_SHORT).show()
    }

    private fun refreshServiceStatus() {
        val serviceOn = isAccessibilityServiceEnabled()
        val active = serviceOn && config.enabled
        val (titleRes, descRes, dotColorRes) = when {
            !serviceOn -> Triple(R.string.service_off_title, R.string.service_off_desc, R.color.qp_dot_off)
            !config.enabled -> Triple(R.string.service_paused_title, R.string.service_paused_desc, R.color.qp_dot_paused)
            else -> Triple(R.string.service_on_title, R.string.service_on_desc, R.color.qp_dot_on)
        }
        serviceTitle.setText(titleRes)
        serviceDesc.setText(descRes)
        serviceDot.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, dotColorRes))
        serviceButton.setText(if (serviceOn) R.string.service_manage else R.string.service_go_enable)
        serviceTitle.contentDescription = if (active) "清屏正在守护" else getString(titleRes)
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expected = ComponentName(this, ScreenFilterService::class.java)
        val manager = getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val enabledInManager = manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { info ->
                val serviceInfo = info.resolveInfo?.serviceInfo ?: return@any false
                serviceInfo.packageName == expected.packageName && serviceInfo.name == expected.className
            }
        if (enabledInManager) return true

        val setting = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return setting.split(':').any { ComponentName.unflattenFromString(it.trim()) == expected }
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: Exception) {
            Toast.makeText(this, R.string.toast_service_unavailable, Toast.LENGTH_LONG).show()
        }
    }
}
