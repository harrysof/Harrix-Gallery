package com.harrix.gallery.dialogs

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.extensions.renameFile
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import com.harrix.gallery.R
import com.harrix.gallery.adapters.RenamePreviewAdapter
import com.harrix.gallery.databinding.DialogBatchRenameBinding
import com.harrix.gallery.extensions.updateDBMediaPath
import com.harrix.gallery.helpers.BatchRenameEngine
import com.harrix.gallery.helpers.BatchRenameState
import com.harrix.gallery.helpers.CaseMode
import com.harrix.gallery.helpers.CaseOptions
import com.harrix.gallery.helpers.DateFormatOption
import com.harrix.gallery.helpers.DateOptions
import com.harrix.gallery.helpers.DatePlacement
import com.harrix.gallery.helpers.DateSource
import com.harrix.gallery.helpers.FolderOptions
import com.harrix.gallery.helpers.FolderPlacement
import com.harrix.gallery.helpers.NameMode
import com.harrix.gallery.helpers.NameOptions
import com.harrix.gallery.helpers.NumberCase
import com.harrix.gallery.helpers.NumberPlacement
import com.harrix.gallery.helpers.NumberType
import com.harrix.gallery.helpers.NumberingOptions
import com.harrix.gallery.helpers.PartsMode
import com.harrix.gallery.helpers.PartsOptions
import com.harrix.gallery.helpers.RegexOptions
import com.harrix.gallery.helpers.RemoveOptions
import com.harrix.gallery.helpers.RenameItem
import com.harrix.gallery.helpers.RenamePreview
import com.harrix.gallery.helpers.ReplaceOptions

/**
 * Full-screen batch rename tool with a live preview and ten rule tabs:
 * RegEx, Name, Replace, Case, Remove, Move/Copy parts, Add, Auto Date, Folder and Numbering.
 */
class BatchRenameDialog(
    private val activity: BaseSimpleActivity,
    paths: List<String>,
    private val onComplete: () -> Unit,
) {
    private val binding = DialogBatchRenameBinding.inflate(activity.layoutInflater)
    private val dialog = Dialog(activity, R.style.HarrixFullScreenDialog)
    private val density = activity.resources.displayMetrics.density

    private val backgroundColor = activity.getProperBackgroundColor()
    private val textColor = activity.getProperTextColor()
    private val primaryColor = activity.getProperPrimaryColor()
    private val primaryContrast = primaryColor.getContrastColor()
    private val mistColor = ColorUtils.setAlphaComponent(textColor, 165)
    private val faintColor = ColorUtils.setAlphaComponent(textColor, 100)
    private val surfaceColor = ColorUtils.blendARGB(backgroundColor, textColor, 0.065f)
    private val surfaceHighColor = ColorUtils.blendARGB(backgroundColor, textColor, 0.105f)
    private val hairlineColor = ColorUtils.blendARGB(backgroundColor, textColor, 0.14f)
    private val errorColor = 0xFFFF6B6B.toInt()

    private val regularFont = ResourcesCompat.getFont(activity, R.font.manrope_regular) ?: Typeface.DEFAULT
    private val mediumFont = ResourcesCompat.getFont(activity, R.font.manrope_medium) ?: Typeface.DEFAULT
    private val semiboldFont = ResourcesCompat.getFont(activity, R.font.manrope_semibold) ?: Typeface.DEFAULT_BOLD
    private val boldFont = ResourcesCompat.getFont(activity, R.font.manrope_bold) ?: Typeface.DEFAULT_BOLD

    private val items: List<RenameItem> = BatchRenameEngine.sortItems(paths.map { RenameItem.fromPath(it) })
    private val existingNames = BatchRenameEngine.collectExistingNames(items)
    private var state = BatchRenameState()
    private var preview: RenamePreview = BatchRenameEngine.computePreview(items, state, existingNames)
    private var activeTab = 0

    private val previewAdapter = RenamePreviewAdapter(activity) { code -> errorText(code) }
    private val tabViews = ArrayList<TextView>()
    private val previewHandler = Handler(Looper.getMainLooper())
    private val previewRunnable = Runnable { refreshPreviewNow() }

    private var isApplying = false
    private var renameSuccess = 0
    private var renameFailed = 0
    private var completionCalled = false

    private val tabLabels = intArrayOf(
        R.string.tab_regex,
        R.string.tab_name,
        R.string.tab_replace,
        R.string.tab_case,
        R.string.tab_remove,
        R.string.tab_parts,
        R.string.tab_add,
        R.string.tab_date,
        R.string.tab_folder,
        R.string.tab_numbering,
    )

    fun show() {
        dialog.setContentView(binding.root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            WindowCompat.setDecorFitsSystemWindows(this, false)
            statusBarColor = Color.TRANSPARENT
            navigationBarColor = Color.TRANSPARENT
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            val darkBackground = ColorUtils.calculateLuminance(backgroundColor) < 0.5
            val controller = WindowCompat.getInsetsController(this, decorView)
            controller.isAppearanceLightStatusBars = !darkBackground
            controller.isAppearanceLightNavigationBars = !darkBackground
        }
        dialog.setOnShowListener {
            dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        dialog.setOnDismissListener {
            previewHandler.removeCallbacksAndMessages(null)
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.ime() or
                    WindowInsetsCompat.Type.displayCutout()
            )
            view.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            insets
        }

        styleScaffold()
        buildTabs()
        refreshTabStyles()
        showActiveTab()
        refreshPreviewNow()
        dialog.show()
    }

    private fun styleScaffold() {
        binding.root.setBackgroundColor(backgroundColor)
        binding.batchRenameTitle.setTextColor(textColor)
        binding.batchRenameSubtitle.setTextColor(mistColor)
        binding.batchRenameSubtitle.typeface = mediumFont
        binding.batchRenameSubtitle.text = activity.getString(R.string.batch_rename_items, items.size)
        binding.batchRenameClose.imageTintList = ColorStateList.valueOf(textColor)
        binding.batchRenameClose.setOnClickListener {
            if (!isApplying) dialog.dismiss()
        }

        binding.batchRenameReset.setTextColor(textColor)
        binding.batchRenameReset.background = roundedDrawable(surfaceColor, 999, hairlineColor)
        binding.batchRenameReset.setOnClickListener {
            if (isApplying) return@setOnClickListener
            state = BatchRenameState()
            refreshTabStyles()
            showActiveTab()
            refreshPreviewNow()
        }

        binding.batchRenamePreviewCard.background = roundedDrawable(
            ColorUtils.setAlphaComponent(surfaceColor, 235),
            24,
            hairlineColor,
        )
        binding.batchRenamePreviewTitle.setTextColor(mistColor)
        binding.batchRenameSummary.typeface = mediumFont
        binding.batchRenamePreviewList.layoutManager = LinearLayoutManager(activity)
        binding.batchRenamePreviewList.adapter = previewAdapter
        binding.batchRenamePreviewList.itemAnimator = null
        binding.batchRenamePreviewList.isNestedScrollingEnabled = false
        binding.batchRenamePreviewEmpty.isVisible = false

        binding.batchRenameApply.typeface = semiboldFont
        binding.batchRenameApply.setOnClickListener { applyRenames() }
        binding.batchRenameError.setTextColor(errorColor)
        binding.batchRenameError.typeface = mediumFont
        binding.batchRenameTabRow.background = null
    }

    // ---------------------------------------------------------------------------------------
    // Tabs
    // ---------------------------------------------------------------------------------------

    private fun buildTabs() {
        binding.batchRenameTabRow.removeAllViews()
        tabViews.clear()
        tabLabels.forEachIndexed { index, labelRes ->
            val tab = TextView(activity).apply {
                text = activity.getString(labelRes)
                typeface = semiboldFont
                textSize = 13f
                gravity = Gravity.CENTER
                minHeight = dp(48)
                setPadding(dp(16), 0, dp(16), 0)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (activeTab != index) {
                        activity.hideKeyboard()
                        activeTab = index
                        refreshTabStyles()
                        showActiveTab()
                    }
                }
            }
            val params = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(48)
            ).apply { marginEnd = dp(8) }
            binding.batchRenameTabRow.addView(tab, params)
            tabViews.add(tab)
        }
    }

    private fun refreshTabStyles() {
        tabViews.forEachIndexed { index, tab ->
            val enabled = ruleEnabled(index)
            val selected = index == activeTab
            val label = activity.getString(tabLabels[index])
            tab.text = if (enabled && !selected) "• $label" else label
            val background = when {
                selected -> roundedDrawable(primaryColor, 999, null)
                enabled -> roundedDrawable(surfaceHighColor, 999, hairlineColor)
                else -> roundedDrawable(surfaceColor, 999, hairlineColor)
            }
            tab.background = background
            tab.setTextColor(
                when {
                    selected -> primaryContrast
                    enabled -> primaryColor
                    else -> mistColor
                }
            )
            if (selected) {
                binding.batchRenameTabScroll.post {
                    val target = (tab.left - dp(14)).coerceAtLeast(0)
                    binding.batchRenameTabScroll.smoothScrollTo(target, 0)
                }
            }
        }
    }

    private fun ruleEnabled(index: Int): Boolean = when (index) {
        0 -> state.regex.enabled
        1 -> state.name.enabled
        2 -> state.replace.enabled
        3 -> state.case.enabled
        4 -> state.remove.enabled
        5 -> state.parts.enabled
        6 -> state.add.enabled
        7 -> state.date.enabled
        8 -> state.folder.enabled
        9 -> state.numbering.enabled
        else -> false
    }

    private fun showActiveTab() {
        binding.batchRenameFormContainer.removeAllViews()
        binding.batchRenameFormScroll.scrollTo(0, 0)
        when (activeTab) {
            0 -> buildRegexForm()
            1 -> buildNameForm()
            2 -> buildReplaceForm()
            3 -> buildCaseForm()
            4 -> buildRemoveForm()
            5 -> buildPartsForm()
            6 -> buildAddForm()
            7 -> buildDateForm()
            8 -> buildFolderForm()
            9 -> buildNumberingForm()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Preview
    // ---------------------------------------------------------------------------------------

    private fun updateState(transform: (BatchRenameState) -> BatchRenameState) {
        state = transform(state)
        previewHandler.removeCallbacks(previewRunnable)
        previewHandler.postDelayed(previewRunnable, 35L)
    }

    private fun refreshPreviewNow() {
        preview = BatchRenameEngine.computePreview(items, state, existingNames)
        previewAdapter.submit(preview.items)

        val globalError = preview.globalError
        val errorSummary = when {
            globalError != null -> errorText(globalError)
            preview.errorCount > 0 -> activity.getString(
                R.string.batch_rename_summary_errors,
                preview.errorCount
            )
            else -> null
        }
        val summaryText = when {
            globalError != null -> errorText(globalError)
            !state.hasAnyRule -> activity.getString(R.string.batch_rename_no_rules)
            errorSummary != null -> activity.getString(
                R.string.batch_rename_summary_changes,
                preview.changedCount,
                preview.items.size
            ) + " · " + errorSummary
            preview.changedCount == 0 -> activity.getString(R.string.batch_rename_no_changes)
            else -> activity.getString(
                R.string.batch_rename_summary_changes,
                preview.changedCount,
                preview.items.size
            )
        }
        binding.batchRenameSummary.text = summaryText
        binding.batchRenameSummary.setTextColor(
            if (globalError != null || preview.errorCount > 0) errorColor else mistColor
        )

        val blockApply = !preview.canApply && (preview.errorCount > 0 || globalError != null)
        binding.batchRenameError.isVisible = blockApply && !isApplying
        binding.batchRenameError.text = activity.getString(R.string.batch_rename_fix_errors)

        if (isApplying) {
            binding.batchRenameApply.isEnabled = false
            binding.batchRenameApply.alpha = 0.5f
            return
        }
        binding.batchRenameApply.isEnabled = preview.canApply
        binding.batchRenameApply.alpha = if (preview.canApply) 1f else 0.32f
        binding.batchRenameApply.background = roundedDrawable(primaryColor, 999, null)
        binding.batchRenameApply.setTextColor(primaryContrast)
        binding.batchRenameApply.text = if (preview.changedCount > 0) {
            activity.getString(R.string.batch_rename_apply_count, preview.changedCount)
        } else {
            activity.getString(R.string.batch_rename_apply)
        }
    }

    private fun errorText(code: String?): String = when (code) {
        null -> ""
        "INVALID_REGEX" -> activity.getString(R.string.batch_rename_error_invalid_regex)
        "EMPTY_NAME" -> activity.getString(R.string.batch_rename_error_empty)
        "INVALID_NAME" -> activity.getString(R.string.batch_rename_error_invalid_name)
        "INVALID_CHARS" -> activity.getString(R.string.batch_rename_error_invalid_chars)
        "DUPLICATE_TARGET" -> activity.getString(R.string.batch_rename_error_duplicate)
        "TARGET_EXISTS" -> activity.getString(R.string.batch_rename_error_exists)
        "NAME_TOO_LONG" -> activity.getString(R.string.batch_rename_error_too_long)
        else -> code
    }

    // ---------------------------------------------------------------------------------------
    // Form builders — each tab rebuilds its form from the current state
    // ---------------------------------------------------------------------------------------

    private fun buildRuleHeader(enabled: Boolean, onToggle: (Boolean) -> Unit) {
        val checkbox = createCheckBox(activity.getString(R.string.batch_rename_rule_apply), enabled)
        checkbox.typeface = semiboldFont
        checkbox.setOnCheckedChangeListener { _, checked ->
            onToggle(checked)
            refreshTabStyles()
        }
        binding.batchRenameFormContainer.addView(checkbox)
        addDivider()
    }

    private fun buildRegexForm() {
        val opts = state.regex
        buildRuleHeader(opts.enabled) { checked ->
            updateState { it.copy(regex = it.regex.copy(enabled = checked)) }
        }
        val patternField = addTextField(
            label = activity.getString(R.string.regex_pattern),
            hint = "",
            value = opts.pattern,
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            monospace = true,
        ) { value -> updateState { it.copy(regex = it.regex.copy(pattern = value)) } }
        addTextField(
            label = activity.getString(R.string.regex_replacement),
            hint = "",
            value = opts.replacement,
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            monospace = true,
        ) { value -> updateState { it.copy(regex = it.regex.copy(replacement = value)) } }

        val assistant = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        assistant.addView(createSectionLabel(activity.getString(R.string.regex_assistant)))
        assistant.addView(createCaption(activity.getString(R.string.regex_assistant_hint)))
        val tokenGroup = ChipGroup(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            chipSpacingHorizontal = dp(8)
            chipSpacingVertical = dp(6)
        }
        val tokens = listOf(
            RegexToken(activity.getString(R.string.regex_token_digits), "\\d+", 0),
            RegexToken(activity.getString(R.string.regex_token_letters), "[A-Za-z]+", 0),
            RegexToken(activity.getString(R.string.regex_token_any), ".*", 0),
            RegexToken(activity.getString(R.string.regex_token_spaces), "\\s+", 0),
            RegexToken(activity.getString(R.string.regex_token_group), "()", 1),
            RegexToken(activity.getString(R.string.regex_token_underscore), "_", 0),
            RegexToken(activity.getString(R.string.regex_token_date), "\\d{4}-\\d{2}-\\d{2}", 0),
        )
        tokens.forEach { token ->
            val chip = createActionChip(token.label) {
                val start = patternField.selectionStart.takeIf { it >= 0 } ?: patternField.length()
                val index = start.coerceIn(0, patternField.length())
                patternField.text.insert(index, token.insertText)
                val newCursor = index + token.insertText.length - token.cursorBack
                patternField.setSelection(newCursor.coerceIn(0, patternField.length()))
                patternField.requestFocus()
            }
            tokenGroup.addView(chip)
        }
        assistant.addView(tokenGroup)
        assistant.isVisible = !opts.simple
        binding.batchRenameFormContainer.addView(assistant)

        addCheckBoxRow(
            listOf(
                CheckSpec(activity.getString(R.string.regex_include_extension), opts.includeExtension) { checked ->
                    updateState { it.copy(regex = it.regex.copy(includeExtension = checked)) }
                },
                CheckSpec(activity.getString(R.string.regex_v2), opts.useV2) { checked ->
                    updateState { it.copy(regex = it.regex.copy(useV2 = checked)) }
                },
            )
        )
        val simpleCheck = addCheckBox(
            activity.getString(R.string.regex_simple),
            opts.simple
        ) { checked ->
            updateState { it.copy(regex = it.regex.copy(simple = checked)) }
            assistant.isVisible = !checked
            refreshTabStyles()
        }
        simpleCheck.layoutParams = (simpleCheck.layoutParams as LinearLayout.LayoutParams).apply {
            topMargin = dp(2)
        }
    }

    private fun buildNameForm() {
        val opts = state.name
        buildRuleHeader(opts.enabled) { checked ->
            updateState { it.copy(name = it.name.copy(enabled = checked)) }
        }
        addSectionLabel(activity.getString(R.string.name_base), topMargin = 14)
        var fixedField: EditText? = null
        addChipGroup(
            labels = listOf(
                activity.getString(R.string.name_keep),
                activity.getString(R.string.name_remove),
                activity.getString(R.string.name_set_fixed),
            ),
            selectedIndex = opts.mode.ordinal,
        ) { index ->
            val mode = NameMode.entries.getOrNull(index) ?: NameMode.KEEP
            updateState { it.copy(name = it.name.copy(mode = mode)) }
            fixedField?.isVisible = mode == NameMode.SET_FIXED
            refreshTabStyles()
        }
        fixedField = addTextField(
            label = activity.getString(R.string.name_fixed_hint),
            hint = "",
            value = opts.fixedName,
            inputType = InputType.TYPE_CLASS_TEXT,
        ) { value -> updateState { it.copy(name = it.name.copy(fixedName = value)) } }
        fixedField.isVisible = opts.mode == NameMode.SET_FIXED
    }

    private fun buildReplaceForm() {
        val opts = state.replace
        buildRuleHeader(opts.enabled) { checked ->
            updateState { it.copy(replace = it.replace.copy(enabled = checked)) }
        }
        addTextField(
            label = activity.getString(R.string.replace_find),
            hint = "",
            value = opts.find,
            inputType = InputType.TYPE_CLASS_TEXT,
        ) { value -> updateState { it.copy(replace = it.replace.copy(find = value)) } }
        addTextField(
            label = activity.getString(R.string.replace_with),
            hint = "",
            value = opts.replace,
            inputType = InputType.TYPE_CLASS_TEXT,
        ) { value -> updateState { it.copy(replace = it.replace.copy(replace = value)) } }
        addCheckBoxRow(
            listOf(
                CheckSpec(activity.getString(R.string.replace_match_case), opts.matchCase) { checked ->
                    updateState { it.copy(replace = it.replace.copy(matchCase = checked)) }
                },
                CheckSpec(activity.getString(R.string.replace_first), opts.firstOnly) { checked ->
                    updateState { it.copy(replace = it.replace.copy(firstOnly = checked)) }
                },
            )
        )
    }

    private fun buildCaseForm() {
        val opts = state.case
        buildRuleHeader(opts.enabled) { checked ->
            updateState { it.copy(case = it.case.copy(enabled = checked)) }
        }
        addSectionLabel(activity.getString(R.string.case_mode), topMargin = 14)
        addChipGroup(
            labels = CaseMode.entries.map { activity.getString(it.labelRes) },
            selectedIndex = opts.mode.ordinal,
        ) { index ->
            val mode = CaseMode.entries.getOrNull(index) ?: CaseMode.SAME
            updateState { it.copy(case = it.case.copy(mode = mode)) }
        }
        addTextField(
            label = activity.getString(R.string.case_exceptions),
            hint = activity.getString(R.string.case_exceptions_hint),
            value = opts.exceptions,
            inputType = InputType.TYPE_CLASS_TEXT,
        ) { value -> updateState { it.copy(case = it.case.copy(exceptions = value)) } }
    }

    private fun buildRemoveForm() {
        val opts = state.remove
        buildRuleHeader(opts.enabled) { checked ->
            updateState { it.copy(remove = it.remove.copy(enabled = checked)) }
        }
        addSectionLabel(activity.getString(R.string.remove_strip), topMargin = 14)
        addTextFieldRow(
            listOf(
                NumberFieldSpec(activity.getString(R.string.remove_first_n), opts.firstN) { value ->
                    updateState { it.copy(remove = it.remove.copy(firstN = value)) }
                },
                NumberFieldSpec(activity.getString(R.string.remove_last_n), opts.lastN) { value ->
                    updateState { it.copy(remove = it.remove.copy(lastN = value)) }
                },
            )
        )
        addTextFieldRow(
            listOf(
                NumberFieldSpec(activity.getString(R.string.remove_from), opts.fromPosition) { value ->
                    updateState { it.copy(remove = it.remove.copy(fromPosition = value)) }
                },
                NumberFieldSpec(activity.getString(R.string.remove_to), opts.toPosition) { value ->
                    updateState { it.copy(remove = it.remove.copy(toPosition = value)) }
                },
            )
        )
        addTextField(
            label = activity.getString(R.string.remove_chars),
            hint = "",
            value = opts.chars,
            inputType = InputType.TYPE_CLASS_TEXT,
        ) { value -> updateState { it.copy(remove = it.remove.copy(chars = value)) } }
        addTextField(
            label = activity.getString(R.string.remove_words),
            hint = activity.getString(R.string.remove_words_hint),
            value = opts.words,
            inputType = InputType.TYPE_CLASS_TEXT,
        ) { value -> updateState { it.copy(remove = it.remove.copy(words = value)) } }
        addTextFieldRow(
            listOf(
                TextFieldSpec(activity.getString(R.string.remove_before), "", opts.removeBefore) { value ->
                    updateState { it.copy(remove = it.remove.copy(removeBefore = value)) }
                },
                TextFieldSpec(activity.getString(R.string.remove_after), "", opts.removeAfter) { value ->
                    updateState { it.copy(remove = it.remove.copy(removeAfter = value)) }
                },
            )
        )

        addSectionLabel(activity.getString(R.string.remove_cleanup), topMargin = 18)
        addCheckBoxGrid(
            listOf(
                CheckSpec(activity.getString(R.string.clean_digits), opts.cleanDigits) { checked ->
                    updateState { it.copy(remove = it.remove.copy(cleanDigits = checked)) }
                },
                CheckSpec(activity.getString(R.string.clean_high), opts.cleanHighChars) { checked ->
                    updateState { it.copy(remove = it.remove.copy(cleanHighChars = checked)) }
                },
                CheckSpec(activity.getString(R.string.clean_double_spaces), opts.cleanDoubleSpaces) { checked ->
                    updateState { it.copy(remove = it.remove.copy(cleanDoubleSpaces = checked)) }
                },
                CheckSpec(activity.getString(R.string.clean_accents), opts.cleanAccents) { checked ->
                    updateState { it.copy(remove = it.remove.copy(cleanAccents = checked)) }
                },
                CheckSpec(activity.getString(R.string.clean_symbols), opts.cleanSymbols) { checked ->
                    updateState { it.copy(remove = it.remove.copy(cleanSymbols = checked)) }
                },
                CheckSpec(activity.getString(R.string.clean_letters), opts.cleanLetters) { checked ->
                    updateState { it.copy(remove = it.remove.copy(cleanLetters = checked)) }
                },
                CheckSpec(activity.getString(R.string.clean_trim), opts.trim) { checked ->
                    updateState { it.copy(remove = it.remove.copy(trim = checked)) }
                },
                CheckSpec(activity.getString(R.string.clean_lead_dots), opts.leadDots) { checked ->
                    updateState { it.copy(remove = it.remove.copy(leadDots = checked)) }
                },
            )
        )
    }

    private fun buildPartsForm() {
        val opts = state.parts
        buildRuleHeader(opts.enabled) { checked ->
            updateState { it.copy(parts = it.parts.copy(enabled = checked)) }
        }
        addTextFieldRow(
            listOf(
                NumberFieldSpec(activity.getString(R.string.parts_from), opts.from, min = 1) { value ->
                    updateState { it.copy(parts = it.parts.copy(from = value.coerceAtLeast(1))) }
                },
                NumberFieldSpec(activity.getString(R.string.parts_count), opts.count, min = 0) { value ->
                    updateState { it.copy(parts = it.parts.copy(count = value.coerceAtLeast(0))) }
                },
            )
        )
        addTextFieldRow(
            listOf(
                NumberFieldSpec(activity.getString(R.string.parts_to), opts.to, min = 1) { value ->
                    updateState { it.copy(parts = it.parts.copy(to = value.coerceAtLeast(1))) }
                },
            )
        )
        addTextField(
            label = activity.getString(R.string.parts_separator),
            hint = "",
            value = opts.separator,
            inputType = InputType.TYPE_CLASS_TEXT,
        ) { value -> updateState { it.copy(parts = it.parts.copy(separator = value)) } }
        addSectionLabel(activity.getString(R.string.parts_mode), topMargin = 14)
        addChipGroup(
            labels = listOf(
                activity.getString(R.string.parts_copy),
                activity.getString(R.string.parts_move),
            ),
            selectedIndex = if (opts.mode == PartsMode.COPY) 0 else 1,
        ) { index ->
            val mode = if (index == 0) PartsMode.COPY else PartsMode.MOVE
            updateState { it.copy(parts = it.parts.copy(mode = mode)) }
        }
    }

    private fun buildAddForm() {
        val opts = state.add
        buildRuleHeader(opts.enabled) { checked ->
            updateState { it.copy(add = it.add.copy(enabled = checked)) }
        }
        addTextFieldRow(
            listOf(
                TextFieldSpec(activity.getString(R.string.add_prefix), "", opts.prefix) { value ->
                    updateState { it.copy(add = it.add.copy(prefix = value)) }
                },
                TextFieldSpec(activity.getString(R.string.add_suffix), "", opts.suffix) { value ->
                    updateState { it.copy(add = it.add.copy(suffix = value)) }
                },
            )
        )
        addTextFieldRow(
            listOf(
                TextFieldSpec(activity.getString(R.string.add_insert), "", opts.insertText) { value ->
                    updateState { it.copy(add = it.add.copy(insertText = value)) }
                },
                NumberFieldSpec(activity.getString(R.string.add_position), opts.insertPosition, min = 0) { value ->
                    updateState { it.copy(add = it.add.copy(insertPosition = value.coerceAtLeast(0))) }
                },
            )
        )
        addCheckBox(
            activity.getString(R.string.add_word_space),
            opts.wordSpace
        ) { checked ->
            updateState { it.copy(add = it.add.copy(wordSpace = checked)) }
        }
    }

    private fun buildDateForm() {
        val opts = state.date
        buildRuleHeader(opts.enabled) { checked ->
            updateState { it.copy(date = it.date.copy(enabled = checked)) }
        }
        addSectionLabel(activity.getString(R.string.date_source), topMargin = 14)
        addChipGroup(
            labels = listOf(
                activity.getString(R.string.date_created),
                activity.getString(R.string.date_modified),
                activity.getString(R.string.date_current),
            ),
            selectedIndex = opts.source.ordinal,
        ) { index ->
            val source = DateSource.entries.getOrNull(index) ?: DateSource.MODIFIED
            updateState { it.copy(date = it.date.copy(source = source)) }
        }
        addSectionLabel(activity.getString(R.string.date_placement), topMargin = 14)
        addChipGroup(
            labels = listOf(
                activity.getString(R.string.placement_prefix),
                activity.getString(R.string.placement_suffix),
            ),
            selectedIndex = if (opts.placement == DatePlacement.PREFIX) 0 else 1,
        ) { index ->
            val placement = if (index == 0) DatePlacement.PREFIX else DatePlacement.SUFFIX
            updateState { it.copy(date = it.date.copy(placement = placement)) }
        }
        addSectionLabel(activity.getString(R.string.date_format), topMargin = 14)
        var customField: EditText? = null
        addChipGroup(
            labels = DateFormatOption.entries.map { activity.getString(it.labelRes) },
            selectedIndex = opts.format.ordinal,
        ) { index ->
            val format = DateFormatOption.entries.getOrNull(index) ?: DateFormatOption.YMD
            updateState { it.copy(date = it.date.copy(format = format)) }
            customField?.isVisible = format == DateFormatOption.CUSTOM
        }
        customField = addTextField(
            label = activity.getString(R.string.date_custom_format),
            hint = "",
            value = opts.customFormat,
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            monospace = true,
        ) { value -> updateState { it.copy(date = it.date.copy(customFormat = value)) } }
        customField.isVisible = opts.format == DateFormatOption.CUSTOM
        addTextFieldRow(
            listOf(
                TextFieldSpec(activity.getString(R.string.date_separator), "", opts.separator) { value ->
                    updateState { it.copy(date = it.date.copy(separator = value)) }
                },
                SignedNumberFieldSpec(activity.getString(R.string.date_offset), opts.offsetDays) { value ->
                    updateState { it.copy(date = it.date.copy(offsetDays = value)) }
                },
            )
        )
        addCheckBox(
            activity.getString(R.string.date_century),
            opts.includeCentury
        ) { checked ->
            updateState { it.copy(date = it.date.copy(includeCentury = checked)) }
        }
    }

    private fun buildFolderForm() {
        val opts = state.folder
        buildRuleHeader(opts.enabled) { checked ->
            updateState { it.copy(folder = it.folder.copy(enabled = checked)) }
        }
        addSectionLabel(activity.getString(R.string.folder_placement), topMargin = 14)
        addChipGroup(
            labels = listOf(
                activity.getString(R.string.placement_prefix),
                activity.getString(R.string.placement_suffix),
            ),
            selectedIndex = if (opts.placement == FolderPlacement.PREFIX) 0 else 1,
        ) { index ->
            val placement = if (index == 0) FolderPlacement.PREFIX else FolderPlacement.SUFFIX
            updateState { it.copy(folder = it.folder.copy(placement = placement)) }
        }
        addTextFieldRow(
            listOf(
                NumberFieldSpec(activity.getString(R.string.folder_levels), opts.levels, min = 1, max = 8) { value ->
                    updateState { it.copy(folder = it.folder.copy(levels = value.coerceIn(1, 8))) }
                },
                TextFieldSpec(activity.getString(R.string.folder_separator), "", opts.separator) { value ->
                    updateState { it.copy(folder = it.folder.copy(separator = value)) }
                },
            )
        )
    }

    private fun buildNumberingForm() {
        val opts = state.numbering
        buildRuleHeader(opts.enabled) { checked ->
            updateState { it.copy(numbering = it.numbering.copy(enabled = checked)) }
        }
        addSectionLabel(activity.getString(R.string.number_placement), topMargin = 14)
        var positionField: EditText? = null
        addChipGroup(
            labels = listOf(
                activity.getString(R.string.number_prefix),
                activity.getString(R.string.number_suffix),
                activity.getString(R.string.number_insert),
            ),
            selectedIndex = opts.placement.ordinal,
        ) { index ->
            val placement = NumberPlacement.entries.getOrNull(index) ?: NumberPlacement.SUFFIX
            updateState { it.copy(numbering = it.numbering.copy(placement = placement)) }
            positionField?.isVisible = placement == NumberPlacement.INSERT
        }
        positionField = addTextField(
            label = activity.getString(R.string.number_position),
            hint = "",
            value = opts.insertPosition.toString(),
            inputType = InputType.TYPE_CLASS_NUMBER,
        ) { value ->
            val parsed = value.toIntOrNull() ?: 0
            updateState { it.copy(numbering = it.numbering.copy(insertPosition = parsed.coerceAtLeast(0))) }
        }
        positionField.isVisible = opts.placement == NumberPlacement.INSERT
        addTextFieldRow(
            listOf(
                NumberFieldSpec(activity.getString(R.string.number_start), opts.start, signed = true) { value ->
                    updateState { it.copy(numbering = it.numbering.copy(start = value)) }
                },
                NumberFieldSpec(activity.getString(R.string.number_increment), opts.increment, signed = true) { value ->
                    updateState { it.copy(numbering = it.numbering.copy(increment = value)) }
                },
                NumberFieldSpec(activity.getString(R.string.number_padding), opts.padding, min = 0, max = 12) { value ->
                    updateState { it.copy(numbering = it.numbering.copy(padding = value.coerceIn(0, 12))) }
                },
            )
        )
        addTextFieldRow(
            listOf(
                NumberFieldSpec(activity.getString(R.string.number_break), opts.breakEvery, min = 0) { value ->
                    updateState { it.copy(numbering = it.numbering.copy(breakEvery = value.coerceAtLeast(0))) }
                },
                TextFieldSpec(activity.getString(R.string.number_separator), "", opts.separator) { value ->
                    updateState { it.copy(numbering = it.numbering.copy(separator = value)) }
                },
            )
        )
        addSectionLabel(activity.getString(R.string.number_type), topMargin = 14)
        addChipGroup(
            labels = listOf(
                activity.getString(R.string.number_type_decimal),
                activity.getString(R.string.number_type_hex),
                activity.getString(R.string.number_type_letters),
                activity.getString(R.string.number_type_roman),
            ),
            selectedIndex = opts.type.ordinal,
        ) { index ->
            val type = NumberType.entries.getOrNull(index) ?: NumberType.DECIMAL
            updateState { it.copy(numbering = it.numbering.copy(type = type)) }
        }
        addSectionLabel(activity.getString(R.string.number_case), topMargin = 14)
        addChipGroup(
            labels = listOf(
                activity.getString(R.string.number_case_upper),
                activity.getString(R.string.number_case_lower),
            ),
            selectedIndex = if (opts.casing == NumberCase.UPPER) 0 else 1,
        ) { index ->
            val casing = if (index == 0) NumberCase.UPPER else NumberCase.LOWER
            updateState { it.copy(numbering = it.numbering.copy(casing = casing)) }
        }
        addCheckBox(
            activity.getString(R.string.number_per_folder),
            opts.perFolder
        ) { checked ->
            updateState { it.copy(numbering = it.numbering.copy(perFolder = checked)) }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Form building helpers
    // ---------------------------------------------------------------------------------------

    private fun addSectionLabel(text: String, topMargin: Int = 12) {
        val label = TextView(activity).apply {
            this.text = text
            typeface = semiboldFont
            textSize = 11.5f
            letterSpacing = 0.06f
            isAllCaps = true
            setTextColor(mistColor)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { this.topMargin = dp(topMargin) }
        }
        binding.batchRenameFormContainer.addView(label)
    }

    private fun createSectionLabel(text: String): TextView = TextView(activity).apply {
        this.text = text
        typeface = semiboldFont
        textSize = 11.5f
        letterSpacing = 0.06f
        isAllCaps = true
        setTextColor(mistColor)
    }

    private fun createCaption(text: String): TextView = TextView(activity).apply {
        this.text = text
        typeface = regularFont
        textSize = 12f
        setTextColor(faintColor)
        setPadding(0, dp(2), 0, 0)
    }

    private fun addTextField(
        label: String?,
        hint: String,
        value: String,
        inputType: Int = InputType.TYPE_CLASS_TEXT,
        monospace: Boolean = false,
        onChange: (String) -> Unit,
    ): EditText {
        if (label != null) {
            val labelView = TextView(activity).apply {
                text = label
                typeface = mediumFont
                textSize = 12.5f
                setTextColor(mistColor)
            }
            binding.batchRenameFormContainer.addView(
                labelView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(14) }
            )
        }
        val editText = createEditText(hint, value, inputType, monospace, label == null)
        editText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                onChange(s?.toString().orEmpty())
            }
        })
        binding.batchRenameFormContainer.addView(editText)
        return editText
    }

    private fun addTextFieldRow(specs: List<FieldSpec>) {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        specs.forEachIndexed { index, spec ->
            val column = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = if (index == specs.lastIndex) 0 else dp(10)
                }
            }
            val label = spec.label
            if (label != null) {
                column.addView(TextView(activity).apply {
                    text = label
                    typeface = mediumFont
                    textSize = 12.5f
                    setTextColor(mistColor)
                })
            }
            when (spec) {
                is TextFieldSpec -> {
                    val editText = createEditText("", spec.value, InputType.TYPE_CLASS_TEXT, false, false)
                    editText.addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                        override fun afterTextChanged(s: Editable?) {
                            spec.onChange(s?.toString().orEmpty())
                        }
                    })
                    column.addView(editText)
                }
                is NumberFieldSpec -> {
                    val inputType = if (spec.signed) {
                        InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
                    } else {
                        InputType.TYPE_CLASS_NUMBER
                    }
                    val editText = createEditText("", spec.value.toString(), inputType, false, false)
                    editText.addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                        override fun afterTextChanged(s: Editable?) {
                            val raw = s?.toString().orEmpty()
                            if (raw.isEmpty() || raw == "-") {
                                spec.onChange(0)
                                return
                            }
                            val parsed = raw.toIntOrNull() ?: return
                            val clamped = when {
                                spec.min != null && parsed < spec.min -> spec.min
                                spec.max != null && parsed > spec.max -> spec.max
                                else -> parsed
                            }
                            spec.onChange(clamped)
                        }
                    })
                    column.addView(editText)
                }
                is SignedNumberFieldSpec -> {
                    val editText = createEditText(
                        "",
                        spec.value.toString(),
                        InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED,
                        false,
                        false
                    )
                    editText.addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                        override fun afterTextChanged(s: Editable?) {
                            val raw = s?.toString().orEmpty()
                            spec.onChange(raw.toIntOrNull() ?: 0)
                        }
                    })
                    column.addView(editText)
                }
            }
            row.addView(column)
        }
        binding.batchRenameFormContainer.addView(row)
    }

    private fun createEditText(
        hint: String,
        value: String,
        inputType: Int,
        monospace: Boolean,
        useHint: Boolean,
    ): EditText {
        return EditText(activity).apply {
            this.inputType = inputType
            isSingleLine = true
            setText(value)
            this.hint = if (useHint) hint else ""
            textSize = 14.5f
            setTextColor(textColor)
            setHintTextColor(faintColor)
            typeface = if (monospace) Typeface.MONOSPACE else mediumFont
            background = roundedDrawable(surfaceHighColor, 12, hairlineColor)
            setPadding(dp(13), dp(11), dp(13), dp(11))
            minHeight = dp(46)
            includeFontPadding = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { if (!useHint) topMargin = dp(6) else topMargin = dp(8) }
        }
    }

    private fun addChipGroup(
        labels: List<String>,
        selectedIndex: Int,
        onSelected: (Int) -> Unit,
    ): ChipGroup {
        val group = ChipGroup(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            isSingleSelection = true
            isSelectionRequired = true
            chipSpacingHorizontal = dp(8)
            chipSpacingVertical = dp(8)
        }
        labels.forEachIndexed { index, label ->
            val chip = createSelectableChip(label)
            chip.id = View.generateViewId()
            chip.tag = index
            group.addView(chip)
        }
        val checkedChip = group.getChildAt(selectedIndex.coerceIn(0, group.childCount - 1)) as? Chip
        if (checkedChip != null) {
            checkedChip.isChecked = true
        }
        group.setOnCheckedStateChangeListener { _, checkedIds ->
            val id = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val chip = group.findViewById<Chip>(id) ?: return@setOnCheckedStateChangeListener
            val index = chip.tag as? Int ?: return@setOnCheckedStateChangeListener
            if (index != selectedIndex) {
                onSelected(index)
            }
        }
        binding.batchRenameFormContainer.addView(group)
        return group
    }

    private fun createSelectableChip(text: String): Chip {
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        return Chip(activity).apply {
            this.text = text
            isCheckable = true
            isCheckedIconVisible = false
            isChipIconVisible = false
            chipStartPadding = dp(6).toFloat()
            chipEndPadding = dp(6).toFloat()
            textStartPadding = dp(8).toFloat()
            textEndPadding = dp(8).toFloat()
            textSize = 13f
            typeface = semiboldFont
            setTextColor(ColorStateList(states, intArrayOf(primaryContrast, textColor)))
            chipBackgroundColor = ColorStateList(states, intArrayOf(primaryColor, surfaceHighColor))
            chipStrokeColor = ColorStateList(states, intArrayOf(primaryColor, hairlineColor))
            chipStrokeWidth = dp(1).toFloat()
            chipCornerRadius = dp(18).toFloat()
            rippleColor = ColorStateList.valueOf(ColorUtils.setAlphaComponent(primaryColor, 40))
        }
    }

    private fun createActionChip(text: String, onClick: () -> Unit): Chip {
        return Chip(activity).apply {
            this.text = text
            isCheckable = false
            isClickable = true
            isCheckedIconVisible = false
            isChipIconVisible = false
            chipStartPadding = dp(6).toFloat()
            chipEndPadding = dp(6).toFloat()
            textStartPadding = dp(8).toFloat()
            textEndPadding = dp(8).toFloat()
            textSize = 12.5f
            typeface = mediumFont
            setTextColor(ColorStateList.valueOf(primaryColor))
            chipBackgroundColor = ColorStateList.valueOf(surfaceHighColor)
            chipStrokeColor = ColorStateList.valueOf(hairlineColor)
            chipStrokeWidth = dp(1).toFloat()
            chipCornerRadius = dp(18).toFloat()
            rippleColor = ColorStateList.valueOf(ColorUtils.setAlphaComponent(primaryColor, 40))
            setOnClickListener { onClick() }
        }
    }

    private fun createCheckBox(text: String, checked: Boolean): AppCompatCheckBox {
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        return AppCompatCheckBox(activity).apply {
            this.text = text
            this.isChecked = checked
            textSize = 14f
            typeface = regularFont
            setTextColor(textColor)
            buttonTintList = ColorStateList(states, intArrayOf(primaryColor, faintColor))
            minHeight = dp(44)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
    }

    private fun addCheckBox(text: String, checked: Boolean, onChange: (Boolean) -> Unit): AppCompatCheckBox {
        val checkbox = createCheckBox(text, checked)
        checkbox.setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
        binding.batchRenameFormContainer.addView(checkbox)
        return checkbox
    }

    private fun addCheckBoxRow(specs: List<CheckSpec>) {
        addCheckBoxGrid(specs)
    }

    private fun addCheckBoxGrid(specs: List<CheckSpec>) {
        var index = 0
        while (index < specs.size) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            for (columnIndex in 0..1) {
                val spec = specs.getOrNull(index + columnIndex)
                if (spec == null) {
                    row.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
                    continue
                }
                val checkbox = createCheckBox(spec.label, spec.checked)
                checkbox.setOnCheckedChangeListener { _, isChecked -> spec.onChange(isChecked) }
                checkbox.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = if (columnIndex == 0) dp(8) else 0
                    topMargin = 0
                }
                row.addView(checkbox)
            }
            binding.batchRenameFormContainer.addView(row)
            index += 2
        }
    }

    private fun addDivider() {
        val divider = View(activity).apply {
            setBackgroundColor(hairlineColor)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1).coerceAtLeast(1)
            ).apply { topMargin = dp(10) }
        }
        binding.batchRenameFormContainer.addView(divider)
    }

    private fun roundedDrawable(fillColor: Int, radiusDp: Int, strokeColor: Int?): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * density
            setColor(fillColor)
            if (strokeColor != null) {
                setStroke(dp(1).coerceAtLeast(1), strokeColor)
            }
        }
    }

    private fun dp(value: Int): Int = (value * density).toInt().coerceAtLeast(1)

    // ---------------------------------------------------------------------------------------
    // Applying renames
    // ---------------------------------------------------------------------------------------

    private fun applyRenames() {
        if (isApplying || !preview.canApply) return
        activity.hideKeyboard()
        isApplying = true
        renameSuccess = 0
        renameFailed = 0
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)
        binding.batchRenameClose.isEnabled = false
        binding.batchRenameClose.alpha = 0.4f
        binding.batchRenameReset.isEnabled = false
        binding.batchRenameReset.alpha = 0.4f
        binding.batchRenameApply.text = activity.getString(R.string.batch_rename_in_progress)
        binding.batchRenameApply.isEnabled = false
        binding.batchRenameApply.alpha = 0.5f

        val changed = preview.items.filter { it.changed && it.error == null }
        val sourcePaths = changed.map { it.item.path }.toHashSet()
        val needsTwoPhase = changed.any { sourcePaths.contains(it.newPath) }
        if (needsTwoPhase) {
            renameTwoPhase(changed)
        } else {
            renameDirect(changed, 0)
        }
    }

    private fun renameDirect(entries: List<com.harrix.gallery.helpers.RenamePreviewItem>, index: Int) {
        if (index >= entries.size) {
            finishApply()
            return
        }
        val entry = entries[index]
        val oldPath = entry.item.path
        val newPath = entry.newPath
        activity.renameFile(oldPath, newPath, false) { success, _ ->
            if (success) {
                renameSuccess++
                notifyRenamed(oldPath, newPath, entry.item.isDirectory)
            } else {
                renameFailed++
            }
            binding.root.post {
                if (activity.isFinishing || activity.isDestroyed) {
                    finishApply()
                } else {
                    renameDirect(entries, index + 1)
                }
            }
        }
    }

    private data class TempRename(
        val entry: com.harrix.gallery.helpers.RenamePreviewItem,
        val tempPath: String,
    )

    private fun renameTwoPhase(entries: List<com.harrix.gallery.helpers.RenamePreviewItem>) {
        val stamp = System.currentTimeMillis()
        val pending = entries.mapIndexed { index, entry ->
            val parent = entry.item.parentPath
            var suffix = 0
            var candidate: String
            do {
                val tempName = ".harrix_tmp_${stamp}_${index}_$suffix${entry.item.extension}"
                candidate = if (parent.isEmpty()) tempName else "$parent/$tempName"
                suffix++
            } while (java.io.File(candidate).exists())
            TempRename(entry, candidate)
        }
        phaseOne(pending, 0, ArrayList(), entries.size)
    }

    private fun phaseOne(pending: List<TempRename>, index: Int, completed: MutableList<TempRename>, total: Int) {
        if (index >= pending.size) {
            phaseTwo(pending, 0)
            return
        }
        val current = pending[index]
        activity.renameFile(current.entry.item.path, current.tempPath, false) { success, _ ->
            binding.root.post {
                if (success) {
                    completed.add(current)
                    phaseOne(pending, index + 1, completed, total)
                } else {
                    // Roll back any items already moved to their temporary names.
                    rollbackTemps(completed, 0) {
                        renameFailed = total
                        finishApply()
                    }
                }
            }
        }
    }

    private fun phaseTwo(pending: List<TempRename>, index: Int) {
        if (index >= pending.size) {
            finishApply()
            return
        }
        val current = pending[index]
        activity.renameFile(current.tempPath, current.entry.newPath, false) { success, _ ->
            binding.root.post {
                if (success) {
                    renameSuccess++
                    notifyRenamed(current.entry.item.path, current.entry.newPath, current.entry.item.isDirectory)
                    phaseTwo(pending, index + 1)
                } else {
                    renameFailed++
                    // Restore this item's original name, then continue with the remaining items.
                    activity.renameFile(current.tempPath, current.entry.item.path, false) { _, _ ->
                        binding.root.post { phaseTwo(pending, index + 1) }
                    }
                }
            }
        }
    }

    private fun rollbackTemps(completed: List<TempRename>, index: Int, onDone: () -> Unit) {
        if (index >= completed.size) {
            onDone()
            return
        }
        val item = completed[index]
        activity.renameFile(item.tempPath, item.entry.item.path, false) { _, _ ->
            binding.root.post { rollbackTemps(completed, index + 1, onDone) }
        }
    }

    private fun notifyRenamed(oldPath: String, newPath: String, isDirectory: Boolean) {
        if (isDirectory) return
        ensureBackgroundThread {
            activity.updateDBMediaPath(oldPath, newPath)
        }
    }

    private fun finishApply() {
        if (completionCalled) return
        completionCalled = true
        val success = renameSuccess
        val failed = renameFailed
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            when {
                success > 0 && failed == 0 -> {
                    activity.toast(
                        activity.resources.getQuantityString(R.plurals.batch_rename_completed, success, success)
                    )
                }
                success > 0 -> activity.toast(activity.getString(R.string.batch_rename_partial, success, failed))
                else -> activity.toast(activity.getString(R.string.batch_rename_failed))
            }
            if (dialog.isShowing) {
                dialog.dismiss()
            }
            onComplete()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Small helper types
    // ---------------------------------------------------------------------------------------

    private data class RegexToken(val label: String, val insertText: String, val cursorBack: Int)
    private data class CheckSpec(val label: String, val checked: Boolean, val onChange: (Boolean) -> Unit)

    private sealed class FieldSpec {
        abstract val label: String?
        open val value: String get() = ""
    }

    private data class TextFieldSpec(
        override val label: String?,
        val hint: String,
        override val value: String,
        val onChange: (String) -> Unit,
    ) : FieldSpec()

    private data class NumberFieldSpec(
        override val label: String?,
        val intValue: Int,
        val min: Int? = null,
        val max: Int? = null,
        val signed: Boolean = false,
        val onChange: (Int) -> Unit,
    ) : FieldSpec() {
        override val value: String get() = intValue.toString()
    }

    private data class SignedNumberFieldSpec(
        override val label: String?,
        val intValue: Int,
        val onChange: (Int) -> Unit,
    ) : FieldSpec() {
        override val value: String get() = intValue.toString()
    }
}
