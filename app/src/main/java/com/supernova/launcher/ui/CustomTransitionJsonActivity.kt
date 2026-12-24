@file:Suppress("LongMethod", "MagicNumber", "MaxLineLength")

package com.supernova.launcher.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.supernova.launcher.R
import com.supernova.launcher.data.CustomTransition
import com.supernova.launcher.data.CustomTransitionStore
import com.supernova.launcher.data.LauncherPreferences
import com.supernova.launcher.data.Pref
import kotlinx.coroutines.launch

class CustomTransitionJsonActivity : AppCompatActivity() {
    private lateinit var editor: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val background = ContextCompat.getColor(this, R.color.background)
        window.setBackgroundDrawable(ColorDrawable(background))
        window.statusBarColor = background
        window.navigationBarColor = background
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }

        val ink = ContextCompat.getColor(this, R.color.textPrimary)
        val soft = ContextCompat.getColor(this, R.color.textSecondary)
        val surface = ContextCompat.getColor(this, R.color.surface)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(background)
        }
        setContentView(root)

        val padLeft = dp(16)
        val padTop = dp(12)
        val padRight = dp(16)
        val padBottom = dp(12)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            view.setPadding(
                padLeft + bars.left,
                padTop + bars.top,
                padRight + bars.right,
                padBottom + maxOf(bars.bottom, ime)
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        bar.addView(
            MaterialButton(this, null, android.R.attr.borderlessButtonStyle).apply {
                text = getString(R.string.custom_transition_back)
                setTextColor(ink)
                setOnClickListener { finish() }
            }
        )
        bar.addView(
            TextView(this).apply {
                text = getString(R.string.custom_transition_json_title)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ink)
                setPadding(dp(6), 0, 0, 0)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        bar.addView(
            MaterialButton(this, null, com.google.android.material.R.attr.materialButtonStyle).apply {
                text = getString(R.string.save)
                setTextColor(ColorStateList.valueOf(surface))
                backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this@CustomTransitionJsonActivity, R.color.accent))
                setOnClickListener { save() }
            }
        )
        root.addView(bar)

        editor = EditText(this).apply {
            id = R.id.custom_transition_json_editor
            setText(
                intent.getStringExtra(EXTRA_JSON)
                    ?: CustomTransitionStore.raw(this@CustomTransitionJsonActivity)
                    ?: CustomTransition.encode(CustomTransition.example)
            )
            setTextColor(ink)
            setHintTextColor(soft)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(surface)
            setHorizontallyScrolling(false)
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_ALWAYS
        }
        root.addView(
            editor,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
    }

    private fun save() {
        val unlock = intent.getBooleanExtra(EXTRA_UNLOCK, false)
        val folderMotion = intent.getBooleanExtra(EXTRA_FOLDER_MOTION, false)
        val folderOpenMotion = intent.getBooleanExtra(EXTRA_FOLDER_OPEN_MOTION, false)
        val drawerMotion = intent.getBooleanExtra(EXTRA_DRAWER_MOTION, false)
        val raw = editor.text?.toString().orEmpty()
        if (unlock) {
            val parsed = com.supernova.launcher.data.UnlockMotionStore.parse(raw)
            if (parsed == null) {
                Toast.makeText(this, R.string.unlock_motion_invalid, Toast.LENGTH_LONG).show()
                return
            }
            val encoded = CustomTransition.encode(parsed)
            setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT, encoded))
            Toast.makeText(this, R.string.unlock_motion_saved, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        if (folderMotion) {
            val parsed = com.supernova.launcher.data.FolderMotionStore.parse(raw)
            if (parsed == null) {
                Toast.makeText(this, R.string.folder_motion_invalid, Toast.LENGTH_LONG).show()
                return
            }
            val encoded = CustomTransition.encode(parsed)
            setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT, encoded))
            Toast.makeText(this, R.string.folder_motion_saved, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        if (folderOpenMotion) {
            val parsed = com.supernova.launcher.data.FolderOpenMotionStore.parse(raw)
            if (parsed == null) {
                Toast.makeText(this, R.string.folder_open_motion_invalid, Toast.LENGTH_LONG).show()
                return
            }
            val encoded = CustomTransition.encode(parsed)
            setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT, encoded))
            Toast.makeText(this, R.string.folder_open_motion_saved, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        if (drawerMotion) {
            val parsed = com.supernova.launcher.data.DrawerMotionStore.parse(raw)
            if (parsed == null) {
                Toast.makeText(this, R.string.drawer_motion_invalid, Toast.LENGTH_LONG).show()
                return
            }
            val encoded = CustomTransition.encode(parsed)
            setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT, encoded))
            Toast.makeText(this, R.string.drawer_motion_saved, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val parsed = CustomTransition.parse(raw)
        if (parsed == null) {
            Toast.makeText(this, R.string.custom_transition_json_invalid, Toast.LENGTH_LONG).show()
            return
        }
        val encoded = CustomTransition.encode(parsed)
        if (intent.getBooleanExtra(EXTRA_SCENE_TRANSITION, false)) {
            setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT, encoded))
            Toast.makeText(this, R.string.custom_transition_json_saved, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        if (!CustomTransitionStore.save(this, encoded)) {
            Toast.makeText(this, R.string.custom_transition_json_invalid, Toast.LENGTH_LONG).show()
            return
        }
        lifecycleScope.launch {
            LauncherPreferences(applicationContext).set(Pref.scrollEffect, ScrollEffect.CUSTOM)
            setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT, encoded))
            Toast.makeText(
                this@CustomTransitionJsonActivity,
                R.string.custom_transition_json_saved,
                Toast.LENGTH_SHORT
            ).show()
            finish()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_JSON = "extra_json"
        const val EXTRA_RESULT = "extra_result"
        // Validate as unlock cold-open (identity at 1, empty outgoing) and
        // return the JSON without writing the page-transition store.
        const val EXTRA_UNLOCK = "extra_unlock"
        // Validate as nested-folder parent motion (SCALE/ALPHA/ROLL/BLUR, empty
        // outgoing) and return the JSON without writing the page-transition store.
        const val EXTRA_FOLDER_MOTION = "extra_folder_motion"
        // Validate as folder open animation (identity at 1, empty outgoing).
        const val EXTRA_FOLDER_OPEN_MOTION = "extra_folder_open_motion"
        // Validate as drawer open animation (identity at 1, empty outgoing).
        const val EXTRA_DRAWER_MOTION = "extra_drawer_motion"
        // Return a scene transition spec to its builder without changing the
        // page transition store or page effect.
        const val EXTRA_SCENE_TRANSITION = "extra_scene_transition"
    }
}
