package com.supernova.launcher.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.supernova.launcher.R
import com.supernova.launcher.data.ChipEdit
import com.supernova.launcher.data.CustomTransition
import com.supernova.launcher.data.FolderMotionPrompt
import com.supernova.launcher.data.FolderMotionStore
import com.supernova.launcher.data.LauncherPreferences
import com.supernova.launcher.data.Pref
import com.supernova.launcher.data.PrefWrite
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Nested-folder parent motion builder: one timeline lane of scale/fade/roll/blur
// chips over the stack animation, with a live parent/child preview.
class FolderMotionBuilderActivity : AppCompatActivity() {

    private class Field(val layout: TextInputLayout, val edit: TextInputEditText)
    private class Dropdown(
        val layout: TextInputLayout,
        val view: MaterialAutoCompleteTextView,
        val items: List<String>
    )

    private enum class Kind { FILLED, TONAL, OUTLINED, TEXT }

    private lateinit var parentCard: View
    private lateinit var childCard: View
    private lateinit var timeline: TransitionTimelineView
    private lateinit var timelineScroll: HorizontalScrollView
    private lateinit var channelDrop: Dropdown
    private lateinit var easeDrop: Dropdown
    private lateinit var fromField: Field
    private lateinit var valueField: Field
    private lateinit var atField: Field
    private lateinit var toField: Field
    private lateinit var chipEmpty: TextView
    private lateinit var chipSummary: TextView
    private lateinit var stackSwitch: SwitchCompat
    private lateinit var duplicateButton: MaterialButton
    private lateinit var deleteButton: MaterialButton
    private lateinit var looksGroup: ChipGroup
    private lateinit var durationControl: MotionDurationControl
    private lateinit var playPauseButton: MaterialButton

    private var spec: CustomTransition = CustomTransition(name = "Nested")
    private var populating = false
    private var playhead = 0f
    private var playing = false
    private var slowMo = false
    private val previewTick = object : Runnable {
        override fun run() {
            if (!playing || isFinishing || !::parentCard.isInitialized) return
            playhead += MotionDurationControl.previewStep(spec.durationMs, slowMo)
            if (playhead > 1f) playhead = 0f
            applyPreview(playhead)
            timeline.playhead = playhead
            parentCard.postDelayed(this, 16L)
        }
    }

    private val channels = FolderMotionStore.channels
    private val eases = CustomTransition.Ease.entries
    private val accent by lazy {
        MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary, ContextCompat.getColor(this, R.color.accent))
    }
    private val ink by lazy { ContextCompat.getColor(this, R.color.textPrimary) }
    private val inkSoft by lazy { ContextCompat.getColor(this, R.color.textSecondary) }
    private val hairline by lazy { ContextCompat.getColor(this, R.color.settingsDivider) }
    private val pill by lazy {
        val fill = MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorSurface,
            ContextCompat.getColor(this, R.color.surface)
        )
        blend(fill, ink, 0.08f)
    }

    private val jsonEditor = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val raw = result.data?.getStringExtra(CustomTransitionJsonActivity.EXTRA_RESULT) ?: return@registerForActivityResult
        val parsed = FolderMotionStore.parse(raw) ?: return@registerForActivityResult
        spec = parsed
        timeline.selected = null
        looksGroup.clearCheck()
        refresh(play = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            val prefs = withContext(Dispatchers.IO) { LauncherPreferences(applicationContext).snapshot() }
            spec = FolderMotionStore.resolve(this@FolderMotionBuilderActivity, prefs)
            buildUi()
            refresh(play = true)
        }
    }

    override fun onDestroy() {
        stopPreview()
        super.onDestroy()
    }

    private fun buildUi() {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val background = ContextCompat.getColor(this, R.color.background)
        window.setBackgroundDrawable(ColorDrawable(background))
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.statusBarColor = background
        window.navigationBarColor = background
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(background)
        }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            view.setPadding(
                bars.left + dp(16), bars.top + dp(12), bars.right + dp(16),
                maxOf(bars.bottom, ime) + dp(20)
            )
            insets
        }
        setContentView(scroll)
        // Edge-to-edge: without this the first frame often gets 0 insets and
        // the top bar sits under the status bar permanently.
        ViewCompat.requestApplyInsets(scroll)

        root.addView(topBar())
        root.addView(previewCard())
        root.addView(durationCard())
        root.addView(timelineCard())
        root.addView(chipCard())
        root.addView(specCard())
        root.addView(promptCard())

        timeline.onChanged = {
            spec = timeline.transition.copy(outgoing = emptyList())
            applyPreview(timeline.playhead)
            looksGroup.clearCheck()
            syncAtTo()
        }
        timeline.onSelected = { populate() }
        timeline.onEditStart = { }
        timelineScroll.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val width = right - left
            if (width > 0 && timeline.baseWidthPx != width) timeline.baseWidthPx = width
        }
    }

    private fun topBar(): View {
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        titleRow.addView(
            button("", Kind.TEXT) { finish() }.apply {
                icon = ContextCompat.getDrawable(this@FolderMotionBuilderActivity, R.drawable.ic_back)
                iconTint = ColorStateList.valueOf(ink)
                contentDescription = getString(R.string.custom_transition_back)
                minWidth = dp(40)
            },
            LinearLayout.LayoutParams(dp(44), dp(44))
        )
        titleRow.addView(
            TextView(this).apply {
                text = getString(R.string.folder_motion_builder)
                textSizeOf(R.dimen.text_title)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ink)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        titleRow.addView(button(getString(R.string.save), Kind.FILLED) { save() })
        column.addView(titleRow)
        return column
    }

    private fun previewCard(): View {
        val card = card(getString(R.string.custom_transition_section_preview))
        val frame = FrameLayout(this).apply {
            setBackgroundColor(blend(ContextCompat.getColor(this@FolderMotionBuilderActivity, R.color.surface), 0xFF1A1A1A.toInt(), 0.15f))
            minimumHeight = dp(180)
        }
        parentCard = previewFolder(getString(R.string.nested_folder_parent_sample), accent)
        childCard = previewFolder(getString(R.string.nested_folder_child_sample), blend(accent, Color.WHITE, 0.25f))
        frame.addView(
            parentCard,
            FrameLayout.LayoutParams(dp(200), dp(120), Gravity.CENTER).apply {
                leftMargin = -dp(18)
                topMargin = -dp(8)
            }
        )
        frame.addView(
            childCard,
            FrameLayout.LayoutParams(dp(200), dp(120), Gravity.CENTER).apply {
                leftMargin = dp(28)
                topMargin = dp(18)
            }
        )
        card.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(180)))
        looksGroup = ChipGroup(this).apply {
            isSingleSelection = true
            setPadding(0, dp(8), 0, 0)
        }
        NestedFolderMotion.entries.filter { it != NestedFolderMotion.CUSTOM }.forEach { look ->
            looksGroup.addView(
                Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
                    text = getString(com.supernova.launcher.ui.settings.EnumLabels.of(look))
                    isCheckable = true
                    setOnClickListener {
                        val values = look.valuesOrNull() ?: return@setOnClickListener
                        recordFromPeaks(values.zoom, values.dim, values.tilt, values.blur)
                        refresh(play = true)
                    }
                }
            )
        }
        card.addView(looksGroup)
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        playPauseButton = button(getString(R.string.motion_preview_pause), Kind.TONAL) { togglePreview() }
        controls.addView(playPauseButton)
        controls.addView(
            button(getString(R.string.custom_transition_replay), Kind.OUTLINED) { refresh(play = true) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8)
            }
        )
        controls.addView(
            Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
                text = getString(R.string.motion_preview_slowmo)
                isCheckable = true
                setOnCheckedChangeListener { _, checked -> slowMo = checked }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8)
            }
        )
        card.addView(
            controls,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
        )
        return card
    }

    private fun previewFolder(label: String, color: Int): View =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSizeOf(R.dimen.text_body)
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(color)
            }
            elevation = dp(6).toFloat()
        }

    private fun durationCard(): View {
        val card = card(getString(R.string.motion_duration_title))
        durationControl = MotionDurationControl(this, ink, inkSoft, accent, defaultCustomMs = 250) { ms ->
            spec = spec.copy(durationMs = ms)
            timeline.transition = spec.copy(outgoing = emptyList())
        }
        card.addView(durationControl.view)
        return card
    }

    private fun timelineCard(): View {
        val card = card(getString(R.string.custom_transition_section_timeline))
        card.addView(
            TextView(this).apply {
                text = getString(R.string.folder_motion_timeline_hint)
                textSizeOf(R.dimen.text_secondary)
                setTextColor(inkSoft)
                setPadding(0, 0, 0, dp(8))
            }
        )
        timelineScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        timeline = TransitionTimelineView(this).apply {
            singleLane = true
            laneLabel = getString(R.string.folder_motion_lane)
        }
        timelineScroll.addView(
            timeline,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        card.addView(timelineScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return card
    }

    private fun chipCard(): View {
        val card = card(getString(R.string.custom_transition_builder_chip))
        chipSummary = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(ink)
            setTypeface(typeface, Typeface.BOLD)
            text = getString(R.string.custom_transition_builder_no_chip)
        }
        card.addView(chipSummary)
        chipEmpty = TextView(this).apply {
            text = getString(R.string.custom_transition_chip_empty)
            textSizeOf(R.dimen.text_secondary)
            setTextColor(inkSoft)
            setPadding(0, dp(2), 0, 0)
        }
        card.addView(chipEmpty)

        channelDrop = dropdown(getString(R.string.custom_transition_builder_channel), channels.map { channelLabel(it) }) { index ->
            editSelected { it.copy(channel = channels[index]) }
        }
        easeDrop = dropdown(getString(R.string.custom_transition_builder_easing), eases.map { easeLabel(it) }) { index ->
            editSelected { it.copy(ease = eases[index]) }
        }
        card.addView(equalRow(listOf(channelDrop.layout, easeDrop.layout)))

        fromField = numberField(getString(R.string.custom_transition_builder_from)) { value ->
            editSelected { it.copy(from = value) }
        }
        valueField = numberField(getString(R.string.custom_transition_builder_value)) { value ->
            editSelected { it.copy(value = value) }
        }
        card.addView(equalRow(listOf(fromField.layout, valueField.layout)))

        atField = numberField(getString(R.string.custom_transition_at)) { value ->
            editSelected { ChipEdit.resizeStart(it, value) }
        }
        toField = numberField(getString(R.string.custom_transition_to)) { value ->
            editSelected { ChipEdit.resizeEnd(it, value) }
        }
        card.addView(equalRow(listOf(atField.layout, toField.layout)))

        stackSwitch = SwitchCompat(this).apply {
            showText = false
            textOn = ""
            textOff = ""
            text = getString(R.string.custom_transition_stack_switch)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(ink)
            setPadding(0, dp(10), 0, dp(2))
            setOnCheckedChangeListener { _, checked -> if (!populating) editSelected { it.copy(add = checked) } }
        }
        card.addView(stackSwitch)

        val add = button(getString(R.string.custom_transition_builder_add_chip), Kind.TONAL) { addChip() }
        duplicateButton = button(getString(R.string.custom_transition_builder_duplicate), Kind.OUTLINED) { duplicateChip() }
        deleteButton = button(getString(R.string.custom_transition_builder_delete), Kind.TEXT) { deleteChip() }.apply {
            setTextColor(ContextCompat.getColor(this@FolderMotionBuilderActivity, R.color.accentRed))
        }
        card.addView(equalRow(listOf(add, duplicateButton, deleteButton)))
        card.addView(
            TextView(this).apply {
                text = getString(R.string.folder_motion_builder_values)
                textSizeOf(R.dimen.text_secondary)
                setTextColor(inkSoft)
                setPadding(0, dp(10), 0, 0)
            }
        )
        return card
    }

    private fun specCard(): View {
        val card = card(getString(R.string.custom_transition_section_spec))
        card.addView(
            button(getString(R.string.custom_transition_edit_json), Kind.FILLED) {
                jsonEditor.launch(
                    Intent(this, CustomTransitionJsonActivity::class.java)
                        .putExtra(CustomTransitionJsonActivity.EXTRA_JSON, CustomTransition.encode(spec))
                        .putExtra(CustomTransitionJsonActivity.EXTRA_FOLDER_MOTION, true)
                )
            }
        )
        return card
    }

    private fun promptCard(): View {
        val card = card(getString(R.string.custom_transition_prompt_title))
        card.addView(
            TextView(this).apply {
                text = getString(R.string.folder_motion_prompt_body)
                textSizeOf(R.dimen.text_secondary)
                setTextColor(inkSoft)
            }
        )
        card.addView(
            button(getString(R.string.custom_transition_prompt_copy), Kind.FILLED) {
                val clipboard = getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(
                    ClipData.newPlainText(
                        getString(R.string.custom_transition_prompt_title),
                        FolderMotionPrompt.build(spec)
                    )
                )
                Toast.makeText(this, R.string.custom_transition_prompt_copied, Toast.LENGTH_SHORT).show()
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        )
        return card
    }

    private fun refresh(play: Boolean) {
        timeline.transition = spec.copy(outgoing = emptyList())
        durationControl.sync(spec.durationMs)
        populate()
        if (play) loopPreview() else applyPreview(playhead)
    }

    private fun stopPreview() {
        playing = false
        if (::parentCard.isInitialized) parentCard.removeCallbacks(previewTick)
        if (::playPauseButton.isInitialized) playPauseButton.text = getString(R.string.motion_preview_play)
    }

    private fun togglePreview() {
        if (playing) {
            stopPreview()
        } else {
            playing = true
            playPauseButton.text = getString(R.string.motion_preview_pause)
            parentCard.removeCallbacks(previewTick)
            parentCard.post(previewTick)
        }
    }

    private fun loopPreview() {
        stopPreview()
        playing = true
        if (::playPauseButton.isInitialized) playPauseButton.text = getString(R.string.motion_preview_pause)
        playhead = 0f
        applyPreview(0f)
        timeline.playhead = 0f
        parentCard.post(previewTick)
    }

    private fun applyPreview(progress: Float) {
        val frame = spec.sample(incomingLane = true, progress = progress.coerceIn(0f, 1f))
        parentCard.pivotX = 0f
        parentCard.pivotY = parentCard.height.toFloat().coerceAtLeast(1f)
        parentCard.scaleX = frame.scale
        parentCard.scaleY = frame.scale
        parentCard.rotation = -frame.roll
        parentCard.alpha = frame.alpha
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            parentCard.setRenderEffect(
                if (frame.blur > 0.1f) {
                    val r = (frame.blur * density()).coerceAtLeast(1f)
                    android.graphics.RenderEffect.createBlurEffect(
                        r, r, android.graphics.Shader.TileMode.CLAMP
                    )
                } else {
                    null
                }
            )
        }
    }

    private fun populate() {
        populating = true
        val chip = timeline.selected?.takeIf { it.incoming }?.let { spec.incoming.getOrNull(it.index) }
        chipEmpty.visibility = if (chip == null) View.VISIBLE else View.GONE
        val selected = chip != null
        listOf(channelDrop, easeDrop).forEach {
            it.layout.isEnabled = selected
            it.view.isEnabled = selected
        }
        listOf(fromField, valueField, atField, toField).forEach {
            it.layout.isEnabled = selected
            it.edit.isEnabled = selected
        }
        stackSwitch.isEnabled = selected
        duplicateButton.isEnabled = selected
        deleteButton.isEnabled = selected
        if (chip != null) {
            chipSummary.text = getString(
                R.string.custom_transition_builder_span,
                channelLabel(chip.channel), chip.at, chip.to
            )
            channelDrop.view.setText(channelLabel(chip.channel), false)
            easeDrop.view.setText(easeLabel(chip.ease), false)
            fromField.edit.setText(fmt(chip.from))
            valueField.edit.setText(fmt(chip.value))
            atField.edit.setText(fmt(chip.at))
            toField.edit.setText(fmt(chip.to))
            stackSwitch.isChecked = chip.add
        } else {
            chipSummary.text = getString(R.string.custom_transition_builder_no_chip)
            channelDrop.view.setText("", false)
            easeDrop.view.setText("", false)
            fromField.edit.setText("")
            valueField.edit.setText("")
            atField.edit.setText("")
            toField.edit.setText("")
            stackSwitch.isChecked = false
        }
        populating = false
    }

    private fun syncAtTo() {
        val chip = timeline.selected?.takeIf { it.incoming }?.let { spec.incoming.getOrNull(it.index) } ?: return
        populating = true
        atField.edit.setText(fmt(chip.at))
        toField.edit.setText(fmt(chip.to))
        populating = false
        chipSummary.text = getString(
            R.string.custom_transition_builder_span,
            channelLabel(chip.channel), chip.at, chip.to
        )
    }

    private fun editSelected(change: (CustomTransition.Chip) -> CustomTransition.Chip) {
        if (populating) return
        val selected = timeline.selected?.takeIf { it.incoming } ?: return
        val chips = spec.incoming.toMutableList()
        if (selected.index !in chips.indices) return
        chips[selected.index] = change(chips[selected.index])
        val next = FolderMotionStore.parse(CustomTransition.encode(spec.copy(incoming = chips, outgoing = emptyList())))
            ?: return
        spec = next
        timeline.transition = next
        looksGroup.clearCheck()
        applyPreview(timeline.playhead)
        next.incoming.getOrNull(selected.index)?.let { updated ->
            chipSummary.text = getString(
                R.string.custom_transition_builder_span,
                channelLabel(updated.channel), updated.at, updated.to
            )
        }
    }

    private fun addChip() {
        val at = timeline.playhead.coerceIn(0f, 0.8f)
        val chip = CustomTransition.Chip(
            at = at, to = (at + 0.35f).coerceAtMost(1f),
            channel = CustomTransition.Channel.SCALE,
            from = 1f, value = 0.92f,
            ease = CustomTransition.Ease.EASE_OUT
        )
        val next = FolderMotionStore.parse(
            CustomTransition.encode(spec.copy(incoming = spec.incoming + chip, outgoing = emptyList()))
        ) ?: return
        spec = next
        timeline.transition = next
        timeline.selected = TransitionTimelineView.Selection(true, next.incoming.lastIndex)
        looksGroup.clearCheck()
        populate()
        applyPreview(timeline.playhead)
    }

    private fun duplicateChip() {
        val selected = timeline.selected?.takeIf { it.incoming } ?: return
        val source = spec.incoming.getOrNull(selected.index) ?: return
        val chip = source.copy(
            at = (source.at + 0.05f).coerceAtMost(0.95f),
            to = (source.to + 0.05f).coerceAtMost(1f)
        )
        val next = FolderMotionStore.parse(
            CustomTransition.encode(spec.copy(incoming = spec.incoming + chip, outgoing = emptyList()))
        ) ?: return
        spec = next
        timeline.transition = next
        timeline.selected = TransitionTimelineView.Selection(true, next.incoming.lastIndex)
        looksGroup.clearCheck()
        populate()
    }

    private fun deleteChip() {
        val selected = timeline.selected?.takeIf { it.incoming } ?: return
        val chips = spec.incoming.toMutableList()
        if (selected.index !in chips.indices) return
        chips.removeAt(selected.index)
        val next = FolderMotionStore.parse(
            CustomTransition.encode(spec.copy(incoming = chips, outgoing = emptyList()))
        ) ?: CustomTransition(name = "Nested", incoming = chips)
        spec = next
        timeline.selected = null
        timeline.transition = next
        looksGroup.clearCheck()
        populate()
        applyPreview(timeline.playhead)
    }

    private fun recordFromPeaks(zoom: Int, dim: Int, tilt: Int, blur: Int) {
        spec = CustomTransition(
            name = "Nested",
            incoming = listOf(
                CustomTransition.Chip(0f, 1f, CustomTransition.Channel.SCALE, 1f, 1f - zoom / 100f, CustomTransition.Ease.EASE_OUT),
                CustomTransition.Chip(0f, 1f, CustomTransition.Channel.ALPHA, 1f, 1f - dim / 100f, CustomTransition.Ease.EASE_OUT),
                CustomTransition.Chip(0f, 1f, CustomTransition.Channel.ROLL, 0f, tilt.toFloat(), CustomTransition.Ease.EASE_OUT),
                CustomTransition.Chip(0f, 1f, CustomTransition.Channel.BLUR, 0f, blur.toFloat(), CustomTransition.Ease.EASE_OUT)
            ),
            durationMs = spec.durationMs
        )
        timeline.selected = null
    }

    private fun save() {
        val cleaned = FolderMotionStore.parse(CustomTransition.encode(spec.copy(outgoing = emptyList())))
        if (cleaned == null || !FolderMotionStore.save(this, cleaned)) {
            Toast.makeText(this, R.string.folder_motion_invalid, Toast.LENGTH_SHORT).show()
            return
        }
        val peaks = FolderMotionStore.peaks(cleaned)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                LauncherPreferences(applicationContext).setAll(
                    listOf(
                        PrefWrite(Pref.nestedFolderZoom, peaks.zoom),
                        PrefWrite(Pref.nestedFolderDim, peaks.dim),
                        PrefWrite(Pref.nestedFolderTilt, peaks.tilt),
                        PrefWrite(Pref.nestedFolderBlur, peaks.blur)
                    )
                )
            }
            Toast.makeText(this@FolderMotionBuilderActivity, R.string.folder_motion_saved, Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun card(title: String): LinearLayout {
        val fill = MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorSurface,
            ContextCompat.getColor(this, R.color.surface)
        )
        val radius = resources.getDimension(R.dimen.picker_card_radius)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
            background = GradientDrawable().apply {
                cornerRadius = radius
                setColor(fill)
                setStroke(density().toInt().coerceAtLeast(1), hairline)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            addView(
                TextView(this@FolderMotionBuilderActivity).apply {
                    text = title
                    textSizeOf(R.dimen.text_secondary)
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(inkSoft)
                    letterSpacing = 0.04f
                    setPadding(0, 0, 0, dp(10))
                }
            )
        }
    }

    private fun button(text: String, kind: Kind, onClick: () -> Unit): MaterialButton {
        val attr = when (kind) {
            Kind.FILLED, Kind.TONAL -> com.google.android.material.R.attr.materialButtonStyle
            Kind.OUTLINED -> com.google.android.material.R.attr.materialButtonOutlinedStyle
            Kind.TEXT -> android.R.attr.borderlessButtonStyle
        }
        return MaterialButton(this, null, attr).apply {
            this.text = text
            textSizeOf(R.dimen.text_secondary)
            insetTop = 0
            insetBottom = 0
            minHeight = dp(40)
            minimumHeight = dp(40)
            setPadding(dp(14), 0, dp(14), 0)
            cornerRadius = dp(20)
            when (kind) {
                Kind.TONAL -> {
                    backgroundTintList = ColorStateList.valueOf(pill)
                    setTextColor(ink)
                    rippleColor = ColorStateList.valueOf(ColorUtils.setAlphaComponent(ink, 30))
                }
                Kind.OUTLINED -> {
                    strokeWidth = dp(1)
                    strokeColor = ColorStateList.valueOf(hairline)
                    setTextColor(ink)
                    backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
                }
                Kind.TEXT -> setTextColor(accent)
                Kind.FILLED -> Unit
            }
            setOnClickListener { onClick() }
        }
    }

    private fun equalRow(views: List<View>): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) }
        views.forEachIndexed { index, view ->
            addView(
                view,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index > 0) marginStart = dp(8)
                }
            )
        }
    }

    private fun numberField(hint: String, onValue: (Float) -> Unit): Field {
        val layout = TextInputLayout(this, null, com.google.android.material.R.attr.textInputOutlinedStyle).apply {
            this.hint = hint
            setBoxCornerRadii(dp(12).toFloat(), dp(12).toFloat(), dp(12).toFloat(), dp(12).toFloat())
        }
        val edit = TextInputEditText(layout.context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or
                InputType.TYPE_NUMBER_FLAG_SIGNED
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(ink)
            setSingleLine()
            doAfterTextChanged { text ->
                if (populating) return@doAfterTextChanged
                text?.toString()?.toFloatOrNull()?.let(onValue)
            }
        }
        layout.addView(edit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return Field(layout, edit)
    }

    private fun dropdown(hint: String, items: List<String>, onPick: (Int) -> Unit): Dropdown {
        val layout = TextInputLayout(
            this, null, com.google.android.material.R.attr.textInputOutlinedExposedDropdownMenuStyle
        ).apply {
            this.hint = hint
            setBoxCornerRadii(dp(12).toFloat(), dp(12).toFloat(), dp(12).toFloat(), dp(12).toFloat())
        }
        val view = MaterialAutoCompleteTextView(layout.context).apply {
            setSimpleItems(items.toTypedArray())
            inputType = InputType.TYPE_NULL
            keyListener = null
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(ink)
            setOnItemClickListener { _, _, index, _ -> if (!populating) onPick(index) }
        }
        layout.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return Dropdown(layout, view, items)
    }

    private fun channelLabel(channel: CustomTransition.Channel): String = when (channel) {
        CustomTransition.Channel.SCALE -> getString(R.string.custom_transition_channel_scale)
        CustomTransition.Channel.ALPHA -> getString(R.string.custom_transition_channel_fade)
        CustomTransition.Channel.ROLL -> getString(R.string.custom_transition_channel_roll)
        CustomTransition.Channel.BLUR -> getString(R.string.custom_transition_channel_blur)
        else -> channel.name
    }

    private fun easeLabel(ease: CustomTransition.Ease): String = when (ease) {
        CustomTransition.Ease.LINEAR -> getString(R.string.custom_transition_ease_linear)
        CustomTransition.Ease.EASE_IN -> getString(R.string.custom_transition_ease_in)
        CustomTransition.Ease.EASE_OUT -> getString(R.string.custom_transition_ease_out)
        CustomTransition.Ease.EASE_IN_OUT -> getString(R.string.custom_transition_ease_in_out)
        CustomTransition.Ease.OVERSHOOT -> getString(R.string.custom_transition_ease_overshoot)
    }

    private fun fmt(value: Float): String = String.format(java.util.Locale.US, "%.2f", value)
    private fun density() = resources.displayMetrics.density
    private fun dp(value: Int) = (value * density()).toInt()

    private fun blend(a: Int, b: Int, t: Float): Int {
        val u = t.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * u).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * u).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * u).toInt()
        )
    }
}
