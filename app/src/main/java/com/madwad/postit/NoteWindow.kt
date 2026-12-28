package com.madwad.postit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Header strip that moves its window when dragged, while still letting its tabs be tapped. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class DragBar(
    ctx: Context,
    private val onStart: () -> Unit,
    private val onMove: (Float, Float) -> Unit,
    private val onEnd: () -> Unit,
    private val onTap: () -> Unit
) : LinearLayout(ctx) {
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false

    private fun past(e: MotionEvent) = abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX; downY = e.rawY; dragging = false
            }
            MotionEvent.ACTION_MOVE -> if (!dragging && past(e)) {
                dragging = true; onStart()
            }
        }
        return dragging
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX; downY = e.rawY; dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && past(e)) {
                    dragging = true; onStart()
                }
                if (dragging) onMove(e.rawX - downX, e.rawY - downY)
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) onEnd() else onTap()
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) onEnd()
                dragging = false
            }
        }
        return true
    }
}

@SuppressLint("ViewConstructor", "ClickableViewAccessibility", "SetTextI18n")
class NoteWindow(private val svc: NoteService, var board: Board) :
    FrameLayout(ContextThemeWrapper(svc, android.R.style.Theme_DeviceDefault_Light)) {

    private val dens = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * dens).toInt()
    private fun dp(v: Int): Int = (v * dens).toInt()

    val lp = WindowManager.LayoutParams(
        board.w, board.h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = board.x
        y = board.y
    }

    var attached = false
        private set
    var editing = false
        private set

    private val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    private var liftedFromY: Int? = null
    private var shownNoteId = -1L
    private var suppressWatcher = false
    private var menuOpen = false
    private var deleteArmed = false
    private var dragging = false
    private var startX = 0
    private var startY = 0
    private val tabViews = HashMap<Long, TextView>()

    private val card = LinearLayout(context)
    private val header = DragBar(context, ::onDragStart, ::onDragMove, ::onDragEnd, ::onHeaderTap)
    private val tabs = LinearLayout(context)
    private val addBtn = iconBtn("+")
    private val menuBtn = iconBtn("⋯")
    private val minBtn = iconBtn("–")
    private val menu = LinearLayout(context)
    private val swatches = LinearLayout(context)
    private val actions = LinearLayout(context)
    private val modeBtn = pill("")
    private val popBtn = pill("")
    private val closeBtn = pill("Close tab")
    private val delBtn = pill("Delete")
    private val gearBtn = pill("Settings")
    private val edit = EditText(context)
    private val grip = TextView(context)

    init {
        card.orientation = LinearLayout.VERTICAL

        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(4), dp(3), dp(2), dp(3))
        tabs.orientation = LinearLayout.HORIZONTAL
        header.addView(tabs, LinearLayout.LayoutParams(0, dp(30), 1f))
        header.addView(addBtn, LinearLayout.LayoutParams(dp(30), dp(30)))
        header.addView(menuBtn, LinearLayout.LayoutParams(dp(30), dp(30)))
        header.addView(minBtn, LinearLayout.LayoutParams(dp(30), dp(30)))
        card.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        menu.orientation = LinearLayout.VERTICAL
        menu.visibility = View.GONE
        swatches.orientation = LinearLayout.HORIZONTAL
        swatches.setPadding(dp(6), dp(5), dp(6), dp(3))
        actions.orientation = LinearLayout.HORIZONTAL
        actions.setPadding(dp(4), dp(3), dp(4), dp(5))
        val sw = HorizontalScrollView(context)
        sw.isHorizontalScrollBarEnabled = false
        sw.addView(swatches)
        val ac = HorizontalScrollView(context)
        ac.isHorizontalScrollBarEnabled = false
        ac.addView(actions)
        menu.addView(sw)
        menu.addView(ac)
        card.addView(menu, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        for (c in Repo.PALETTE) {
            val v = View(context)
            v.tag = c
            v.setOnClickListener { Repo.setColor(board.activeId, c) }
            swatches.addView(v, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(7) })
        }
        for (b in listOf(modeBtn, popBtn, closeBtn, delBtn, gearBtn)) {
            actions.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(30)).apply { marginEnd = dp(6) })
        }

        edit.background = null
        edit.gravity = Gravity.TOP or Gravity.START
        edit.setPadding(dp(10), dp(6), dp(10), dp(20))
        edit.hint = "Tap to write…"
        edit.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        edit.isVerticalScrollBarEnabled = true
        card.addView(edit, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        grip.text = "◢"
        grip.textSize = 13f
        grip.gravity = Gravity.CENTER
        grip.alpha = 0.5f
        addView(grip, LayoutParams(dp(30), dp(30), Gravity.BOTTOM or Gravity.END))

        wireUp()
    }

    private fun iconBtn(label: String) = TextView(context).apply {
        text = label
        textSize = 19f
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    private fun pill(label: String) = TextView(context).apply {
        text = label
        textSize = 12.5f
        gravity = Gravity.CENTER
        setPadding(dp(11), 0, dp(11), 0)
    }

    private fun wireUp() {
        addBtn.setOnClickListener {
            Repo.newNote(board)
            post { svc.startEditing(this) }
        }
        menuBtn.setOnClickListener {
            menuOpen = !menuOpen
            deleteArmed = false
            bind(board)
        }
        minBtn.setOnClickListener {
            svc.stopEditing(this)
            Repo.setMinimized(true)
        }
        modeBtn.setOnClickListener {
            if (board.mode == Repo.MODE_OVER) {
                if (!HomeWatcher.hasAccess(context)) {
                    Toast.makeText(context, "Allow Usage access in Mader Notes so notes can hide when an app opens", Toast.LENGTH_LONG).show()
                    svc.openSettings()
                }
                Repo.setMode(board, Repo.MODE_HOME)
            } else {
                Repo.setMode(board, Repo.MODE_OVER)
            }
        }
        popBtn.setOnClickListener {
            val isMain = Repo.boards.firstOrNull() === board
            if (isMain) Repo.popOut(board, board.activeId) else Repo.dock(board)
        }
        closeBtn.setOnClickListener {
            svc.stopEditing(this)
            Repo.closeNote(board, board.activeId)
        }
        delBtn.setOnClickListener {
            if (!deleteArmed) {
                deleteArmed = true
                delBtn.text = "Tap again to delete"
                postDelayed({
                    if (deleteArmed) {
                        deleteArmed = false
                        delBtn.text = "Delete"
                    }
                }, 3000)
            } else {
                deleteArmed = false
                svc.stopEditing(this)
                Repo.deleteNote(board.activeId)
            }
        }
        gearBtn.setOnClickListener {
            svc.stopEditing(this)
            svc.openSettings()
        }

        edit.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN && !editing) svc.startEditing(this)
            false
        }
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (suppressWatcher) return
                val id = board.activeId
                Repo.updateText(id, s?.toString() ?: "")
                val n = Repo.notes[id] ?: return
                tabViews[id]?.text = n.title
            }
        })

        var downRX = 0f
        var downRY = 0f
        var startW = 0
        var startH = 0
        grip.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRX = e.rawX; downRY = e.rawY; startW = lp.width; startH = lp.height
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.width = (startW + (e.rawX - downRX).toInt()).coerceIn(dp(150), screenW())
                    lp.height = (startH + (e.rawY - downRY).toInt()).coerceIn(dp(110), screenH())
                    updateLayout()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    board.w = lp.width
                    board.h = lp.height
                    Repo.saveSoon()
                }
            }
            true
        }
    }

    // ---------------- moving ----------------

    private fun screenW() = resources.displayMetrics.widthPixels
    private fun screenH() = resources.displayMetrics.heightPixels

    private fun clampPos() {
        val keep = dp(56)
        lp.x = lp.x.coerceIn(-lp.width + keep, max(0, screenW() - keep))
        lp.y = lp.y.coerceIn(0, max(0, screenH() - dp(44)))
    }

    private fun onDragStart() {
        dragging = true
        startX = lp.x
        startY = lp.y
    }

    private fun onDragMove(dx: Float, dy: Float) {
        lp.x = startX + dx.toInt()
        lp.y = startY + dy.toInt()
        clampPos()
        updateLayout()
    }

    private fun onDragEnd() {
        dragging = false
        liftedFromY = null
        board.x = lp.x
        board.y = lp.y
        Repo.saveSoon()
    }

    private fun onHeaderTap() {
        if (!editing) svc.bringToFront(this)
    }

    fun onScreenChanged() {
        lp.width = min(lp.width, screenW())
        lp.height = min(lp.height, screenH())
        clampPos()
        board.x = lp.x; board.y = lp.y; board.w = lp.width; board.h = lp.height
        updateLayout()
    }

    private fun updateLayout() {
        if (attached) {
            try {
                svc.wm.updateViewLayout(this, lp)
            } catch (_: Exception) {
            }
        }
    }

    // ---------------- showing / editing ----------------

    fun setShown(show: Boolean) {
        if (show && !attached) {
            try {
                svc.wm.addView(this, lp)
                attached = true
            } catch (_: Exception) {
            }
        } else if (!show && attached) {
            if (editing) setEditing(false)
            try {
                svc.wm.removeViewImmediate(this)
            } catch (_: Exception) {
            }
            attached = false
        }
    }

    private var hidden = false

    /** Invisible and untouchable but still on screen (used for "Home screen only" notes inside apps). */
    fun setHidden(h: Boolean) {
        if (h == hidden) return
        hidden = h
        if (h) {
            if (editing) setEditing(false)
            lp.alpha = 0f
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            lp.alpha = 1f
            lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        updateLayout()
    }

    fun setEditing(on: Boolean) {
        if (on == editing) return
        editing = on
        if (on) {
            lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
            lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            // Lift the note above where the keyboard will appear.
            val limit = (screenH() * 0.55f).toInt()
            if (lp.y + lp.height > limit && liftedFromY == null) {
                liftedFromY = lp.y
                lp.y = max(0, limit - lp.height)
            }
            updateLayout()
            edit.requestFocus()
            edit.postDelayed({ if (editing) imm.showSoftInput(edit, 0) }, 160)
        } else {
            imm.hideSoftInputFromWindow(windowToken, 0)
            edit.clearFocus()
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            liftedFromY?.let { lp.y = it }
            liftedFromY = null
            updateLayout()
            Repo.saveNow()
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            if (editing) svc.stopEditing(this)
            if (menuOpen) {
                menuOpen = false
                deleteArmed = false
                bind(board)
            }
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && editing) {
            if (event.action == KeyEvent.ACTION_UP) svc.stopEditing(this)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    // ---------------- drawing ----------------

    fun bind(b: Board) {
        board = b
        val note = Repo.notes[b.activeId] ?: return

        if (!dragging) {
            lp.x = b.x
            if (liftedFromY == null) lp.y = b.y
            lp.width = b.w
            lp.height = b.h
            updateLayout()
        }

        val a = Repo.opacity
        val base = note.color
        val r = dp(Repo.radiusDp).toFloat()
        val fg = textColorFor(base)

        card.background = GradientDrawable().apply {
            cornerRadius = r
            setColor(withAlpha(base, a))
            setStroke(max(1, dp(1)), withAlpha(shade(base, 0.7f), min(1f, a + 0.15f)))
        }
        header.background = GradientDrawable().apply {
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            setColor(withAlpha(shade(base, 0.88f), min(1f, a + 0.08f)))
        }

        edit.setTextColor(fg)
        edit.setHintTextColor(withAlpha(fg, 0.45f))
        edit.typeface = Typeface.create(Repo.font, if (Repo.bold) Typeface.BOLD else Typeface.NORMAL)
        edit.textSize = Repo.fontSize
        for (v in listOf(addBtn, menuBtn, minBtn, grip)) v.setTextColor(fg)

        if (shownNoteId != note.id || (!editing && edit.text.toString() != note.text)) {
            suppressWatcher = true
            edit.setText(note.text)
            edit.setSelection(edit.text.length)
            suppressWatcher = false
            shownNoteId = note.id
        }

        buildTabs()
        refreshMenu(note, fg)
    }

    private fun buildTabs() {
        tabs.removeAllViews()
        tabViews.clear()
        for (id in board.noteIds) {
            val n = Repo.notes[id] ?: continue
            val active = id == board.activeId
            val tc = textColorFor(n.color)

            val tab = LinearLayout(context)
            tab.orientation = LinearLayout.HORIZONTAL
            tab.gravity = Gravity.CENTER_VERTICAL
            tab.background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(withAlpha(n.color, if (active) min(1f, Repo.opacity + 0.22f) else Repo.opacity * 0.55f))
                if (active) setStroke(max(1, dp(1)), withAlpha(tc, 0.35f))
            }

            val t = TextView(context)
            t.text = n.title
            t.setSingleLine()
            t.ellipsize = TextUtils.TruncateAt.END
            t.gravity = Gravity.CENTER_VERTICAL
            t.textSize = 13f
            t.setPadding(dp(8), 0, dp(2), 0)
            t.setTextColor(tc)
            t.typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            tab.addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))

            // × closes only this tab. The note stays saved in the app.
            val x = TextView(context)
            x.text = "×"
            x.textSize = 16f
            x.gravity = Gravity.CENTER
            x.setTextColor(tc)
            x.alpha = if (active) 0.85f else 0.6f
            x.contentDescription = "Close tab"
            x.setOnClickListener {
                if (editing && board.activeId == id) svc.stopEditing(this)
                Repo.closeNote(board, id)
                Toast.makeText(context, "Tab closed. Reopen it from Mader Notes.", Toast.LENGTH_SHORT).show()
            }
            tab.addView(x, LinearLayout.LayoutParams(dp(22), LinearLayout.LayoutParams.MATCH_PARENT))

            val select = OnClickListener {
                if (board.activeId != id) Repo.activate(board, id)
                if (!editing) svc.bringToFront(this)
            }
            val pop = OnLongClickListener {
                if (board.noteIds.size > 1) {
                    Repo.popOut(board, id)
                    true
                } else false
            }
            tab.setOnClickListener(select)
            tab.setOnLongClickListener(pop)
            t.setOnClickListener(select)
            t.setOnLongClickListener(pop)

            tabs.addView(tab, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(3) })
            tabViews[id] = t
        }
    }

    private fun refreshMenu(note: Note, fg: Int) {
        menu.visibility = if (menuOpen) View.VISIBLE else View.GONE
        menuBtn.alpha = if (menuOpen) 1f else 0.75f
        for (i in 0 until swatches.childCount) {
            val v = swatches.getChildAt(i)
            val c = v.tag as Int
            val sel = c == note.color
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(c)
                setStroke(dp(if (sel) 3 else 1), if (sel) fg else withAlpha(fg, 0.3f))
            }
        }
        modeBtn.text = if (board.mode == Repo.MODE_HOME) "Shows: Home screen only" else "Shows: Over apps"
        val isMain = Repo.boards.firstOrNull() === board
        popBtn.visibility = if (!isMain || board.noteIds.size > 1) View.VISIBLE else View.GONE
        popBtn.text = if (isMain) "Pop out tab" else "Dock as tab"
        if (!deleteArmed) delBtn.text = "Delete"
        for (p in listOf(modeBtn, popBtn, closeBtn, delBtn, gearBtn)) {
            p.setTextColor(fg)
            p.background = GradientDrawable().apply {
                cornerRadius = dp(15).toFloat()
                setColor(withAlpha(fg, 0.12f))
            }
        }
    }
}
