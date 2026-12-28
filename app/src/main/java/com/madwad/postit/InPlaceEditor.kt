package com.madwad.postit

import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.max

/**
 * Editor laid exactly over a pinned note widget, styled like it, so typing looks like it
 * happens in the widget itself. Tap outside, press back, or tap ✓ to finish.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class InPlaceEditor(
    private val svc: NoteService,
    private val noteId: Long,
    bounds: Rect,
    private val onClose: () -> Unit
) : FrameLayout(ContextThemeWrapper(svc, android.R.style.Theme_DeviceDefault_Light)) {

    private val dens = resources.displayMetrics.density
    private fun dp(v: Int) = (v * dens).toInt()
    private val imm = context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager
    private val edit = EditText(context)
    private val done = TextView(context)
    private var closed = false

    val lp = WindowManager.LayoutParams(
        bounds.width(), bounds.height(),
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = bounds.left
        y = bounds.top
        softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
        if (Build.VERSION.SDK_INT >= 28) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    init {
        val n = Repo.notes[noteId]
        val color = n?.color ?: Repo.defaultColor
        val fg = textColorFor(color)
        background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(withAlpha(color, Repo.opacity))
        }

        edit.background = null
        edit.gravity = Gravity.TOP or Gravity.START
        edit.setPadding(dp(12), dp(12), dp(30), dp(12))
        edit.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        edit.setTextColor(fg)
        edit.setHintTextColor(withAlpha(fg, 0.45f))
        edit.hint = "Type your note…"
        edit.textSize = Repo.fontSize
        edit.typeface = Typeface.create(Repo.font, if (Repo.bold) Typeface.BOLD else Typeface.NORMAL)
        edit.setText(n?.text ?: "")
        edit.setSelection(edit.text.length)
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                Repo.updateText(noteId, s?.toString() ?: "")
            }
        })
        addView(edit, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        done.text = "✓"
        done.textSize = 18f
        done.gravity = Gravity.CENTER
        done.setTextColor(fg)
        done.alpha = 0.75f
        done.contentDescription = "Done"
        done.setOnClickListener { close() }
        addView(done, LayoutParams(dp(30), dp(30), Gravity.TOP or Gravity.END))

        // Lift above where the keyboard will appear, if the widget sits low on the screen.
        val sh = resources.displayMetrics.heightPixels
        val limit = (sh * 0.55f).toInt()
        if (lp.y + lp.height > limit) lp.y = max(0, limit - lp.height)
    }

    fun show() {
        svc.wm.addView(this, lp)
        edit.requestFocus()
        edit.postDelayed({ if (!closed) imm.showSoftInput(edit, 0) }, 200)
        edit.postDelayed({ if (!closed) imm.showSoftInput(edit, 0) }, 600)
    }

    fun close() {
        if (closed) return
        closed = true
        try {
            imm.hideSoftInputFromWindow(windowToken, 0)
        } catch (_: Exception) {
        }
        Repo.updateText(noteId, edit.text.toString())
        Repo.saveNow()
        try {
            svc.wm.removeViewImmediate(this)
        } catch (_: Exception) {
        }
        onClose()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            close()
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) close()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
