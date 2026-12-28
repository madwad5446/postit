package com.madwad.postit

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var root: LinearLayout
    private lateinit var statusBox: LinearLayout
    private lateinit var notesBox: LinearLayout
    private lateinit var swatchRow: LinearLayout
    private lateinit var preview: TextView

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Repo.init(this)
        title = "Mader Notes"

        val scroll = ScrollView(this)
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(18), dp(12), dp(18), dp(40))
        scroll.addView(root)
        setContentView(scroll)

        // ---- quick actions ----
        val actions1 = row()
        actions1.addView(button("New note") {
            if (ensureOverlay()) {
                NoteService.send(this, NoteService.ACTION_NEW)
                moveTaskToBack(true)
            }
        }, weighted())
        actions1.addView(button("Show notes") {
            if (ensureOverlay()) NoteService.send(this, NoteService.ACTION_SHOW)
        }, weighted())
        root.addView(actions1)
        val actions2 = row()
        actions2.addView(button("Minimize") {
            if (NoteService.running) NoteService.send(this, NoteService.ACTION_HIDE) else Repo.setMinimized(true)
        }, weighted())
        actions2.addView(button("Turn off") {
            if (NoteService.running) NoteService.send(this, NoteService.ACTION_STOP)
            Toast.makeText(this, "Notes are off. Your notes are still saved.", Toast.LENGTH_SHORT).show()
        }, weighted())
        root.addView(actions2)

        section("Setup")
        statusBox = LinearLayout(this)
        statusBox.orientation = LinearLayout.VERTICAL
        root.addView(statusBox)

        section("Your notes")
        notesBox = LinearLayout(this)
        notesBox.orientation = LinearLayout.VERTICAL
        root.addView(notesBox)

        section("Look and feel")
        val frame = FrameLayout(this)
        frame.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF3A6EA5.toInt(), 0xFF7A4FA0.toInt(), 0xFFE07A5F.toInt())
        ).apply { cornerRadius = dp(12).toFloat() }
        frame.setPadding(dp(28), dp(22), dp(28), dp(22))
        preview = TextView(this)
        preview.text = "Grocery run\nMilk, coffee, turkey\nCall back at 3"
        preview.setPadding(dp(14), dp(12), dp(14), dp(12))
        frame.addView(preview, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        root.addView(frame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })

        label("Default color for new notes")
        swatchRow = LinearLayout(this)
        swatchRow.orientation = LinearLayout.HORIZONTAL
        swatchRow.setPadding(0, dp(4), 0, dp(4))
        val hs = HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(swatchRow)
        root.addView(hs)
        for (c in Repo.PALETTE) {
            val v = View(this)
            v.tag = c
            v.setOnClickListener { Repo.defaultColor = c; styleChanged() }
            swatchRow.addView(v, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(8) })
        }
        val hexRow = row()
        val hex = EditText(this)
        hex.hint = "Custom color, like FFD54F"
        hex.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        hex.setSingleLine()
        hexRow.addView(hex, weighted())
        hexRow.addView(button("Use") {
            try {
                val c = Color.parseColor("#" + hex.text.toString().trim().removePrefix("#"))
                Repo.defaultColor = Color.rgb(Color.red(c), Color.green(c), Color.blue(c))
                styleChanged()
            } catch (_: Exception) {
                Toast.makeText(this, "Use 6 characters, like FFD54F", Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(hexRow)
        root.addView(button("Apply this color to all notes") {
            val c = Repo.defaultColor
            Repo.notes.values.forEach { it.color = c }
            Repo.changed()
            styleChanged()
        })

        seek("See-through", 20, 100, (Repo.opacity * 100).toInt(), { "${100 - it}% clear" }) {
            Repo.opacity = it / 100f; styleChanged()
        }
        choice("Font", Repo.FONT_NAMES, Repo.FONTS.indexOf(Repo.font).coerceAtLeast(0)) {
            Repo.font = Repo.FONTS[it]; styleChanged()
        }
        seek("Text size", 11, 32, Repo.fontSize.toInt(), { "${it}sp" }) {
            Repo.fontSize = it.toFloat(); styleChanged()
        }
        val textModes = arrayOf("auto", "dark", "light")
        choice("Text color", arrayOf("Automatic", "Dark", "Light"), textModes.indexOf(Repo.textColorMode).coerceAtLeast(0)) {
            Repo.textColorMode = textModes[it]; styleChanged()
        }
        toggle("Bold text", Repo.bold) { Repo.bold = it; styleChanged() }
        seek("Corner roundness", 0, 28, Repo.radiusDp, { "${it}dp" }) {
            Repo.radiusDp = it; styleChanged()
        }

        section("Behavior")
        val modes = arrayOf(Repo.MODE_OVER, Repo.MODE_HOME)
        choice("New notes show", arrayOf("Over apps (always on top)", "Home screen only (apps cover them)"), modes.indexOf(Repo.defaultMode).coerceAtLeast(0)) {
            Repo.defaultMode = modes[it]
        }
        toggle("Bring notes back after a restart", Repo.startOnBoot) { Repo.startOnBoot = it }

        section("How to use")
        val tips = TextView(this)
        tips.textSize = 14f
        tips.setLineSpacing(0f, 1.25f)
        tips.text = """
            • Drag a note by its top bar to move it anywhere, even over app icons.
            • Drag the ◢ corner to resize.
            • Tabs along the top switch between notes. + adds a new tab, and × on a tab closes just that tab.
            • Hold a tab to pop it out into its own note. Use ⋯ then "Dock as tab" to put it back.
            • – minimizes every note. Tap the Mader Notes notification to bring them back.
            • Add the "New note" widget to your home screen (long-press the home screen, Widgets, Mader Notes) for a one-tap new note.
            • For a one-tap switch, add the "Sticky notes" tile: pull down Quick Settings, tap the pencil, and drag it in.
            • ⋯ on a note: change its color, choose "Over apps" or "Home screen only", close the tab, or delete the note.
            • Closing a tab only takes it off the screen. Open it again from "Your notes" above.
        """.trimIndent()
        root.addView(tips)

        styleChanged()
    }

    override fun onResume() {
        super.onResume()
        Repo.uiListener = { refreshNotes() }
        refreshStatus()
        refreshNotes()
        if (Settings.canDrawOverlays(this) && Repo.boards.isNotEmpty() && !NoteService.running) {
            NoteService.send(this, NoteService.ACTION_REFRESH)
        }
    }

    override fun onPause() {
        super.onPause()
        Repo.uiListener = null
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshStatus()
    }

    // ---------------- sections ----------------

    private fun ensureOverlay(): Boolean {
        if (Settings.canDrawOverlays(this)) return true
        Toast.makeText(this, "First allow \"Display over other apps\" for Mader Notes", Toast.LENGTH_LONG).show()
        openOverlaySettings()
        return false
    }

    private fun openOverlaySettings() {
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
    }

    private fun refreshStatus() {
        statusBox.removeAllViews()
        statusRow(
            "Display over other apps", Settings.canDrawOverlays(this),
            "Required. Lets notes sit on your home screen and over apps."
        ) { openOverlaySettings() }
        statusRow(
            "Usage access", HomeWatcher.hasAccess(this),
            "Only needed for \"Home screen only\" notes, so they hide when an app opens. Find Mader Notes in the list and turn it on."
        ) { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
    }

    private fun statusRow(name: String, ok: Boolean, desc: String, fix: () -> Unit) {
        val r = row()
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, dp(6), 0, dp(6))
        val t = TextView(this)
        t.textSize = 14f
        t.text = (if (ok) "✓ " else "○ ") + name + (if (ok) " (on)" else " (off)") + "\n" + desc
        t.setTextColor(if (ok) 0xFF2E7D32.toInt() else 0xFF444444.toInt())
        r.addView(t, weighted())
        if (!ok) r.addView(button("Allow") { fix() })
        statusBox.addView(r)
    }

    private fun refreshNotes() {
        notesBox.removeAllViews()
        if (Repo.notes.isEmpty()) {
            val t = TextView(this)
            t.text = "No notes yet. Tap New note to make one."
            t.setPadding(0, dp(4), 0, dp(4))
            notesBox.addView(t)
            return
        }
        for (n in Repo.notes.values.reversed()) {
            val r = row()
            r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(0, dp(4), 0, dp(4))
            val dot = View(this)
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(n.color)
                setStroke(1, 0x55000000)
            }
            r.addView(dot, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) })
            val t = TextView(this)
            t.textSize = 15f
            val onScreen = Repo.boardOf(n.id) != null
            t.text = n.title + if (onScreen) "  ·  on screen" else ""
            t.setSingleLine()
            r.addView(t, weighted())
            r.addView(button(if (onScreen) "Show" else "Open") {
                if (ensureOverlay()) {
                    Repo.openNote(n.id)
                    NoteService.send(this, NoteService.ACTION_REFRESH)
                }
            })
            r.addView(button("Pin") { pinToHome(n.id) })
            r.addView(button("Delete") {
                AlertDialog.Builder(this)
                    .setTitle("Delete this note?")
                    .setMessage("\"${n.title}\" will be gone for good.")
                    .setPositiveButton("Delete") { _, _ -> Repo.deleteNote(n.id); refreshNotes() }
                    .setNegativeButton("Cancel", null)
                    .show()
            })
            notesBox.addView(r)
        }
    }

    /** Ask the launcher to place a note widget for this note on the home screen. */
    private fun pinToHome(noteId: Long) {
        val mgr = AppWidgetManager.getInstance(this)
        if (!mgr.isRequestPinAppWidgetSupported) {
            Toast.makeText(this, "Long-press your home screen, tap Widgets, then drag in Mader Notes \"Pinned note\".", Toast.LENGTH_LONG).show()
            return
        }
        val cb = Intent(this, NoteWidget::class.java).setAction(NoteWidget.ACTION_PINNED).putExtra(NoteService.EXTRA_NOTE, noteId)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val pi = PendingIntent.getBroadcast(this, noteId.toInt(), cb, flags)
        mgr.requestPinAppWidget(ComponentName(this, NoteWidget::class.java), null, pi)
    }

    private fun styleChanged() {
        val c = Repo.defaultColor
        val fg = textColorFor(c)
        preview.background = GradientDrawable().apply {
            cornerRadius = dp(Repo.radiusDp).toFloat()
            setColor(withAlpha(c, Repo.opacity))
        }
        preview.setTextColor(fg)
        preview.textSize = Repo.fontSize
        preview.typeface = Typeface.create(Repo.font, if (Repo.bold) Typeface.BOLD else Typeface.NORMAL)
        for (i in 0 until swatchRow.childCount) {
            val v = swatchRow.getChildAt(i)
            val sc = v.tag as Int
            val sel = sc == c
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(sc)
                setStroke(dp(if (sel) 3 else 1), if (sel) 0xFF222222.toInt() else 0x44000000)
            }
        }
        Repo.styleChanged()
    }

    // ---------------- small builders ----------------

    private fun row(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

    private fun weighted() = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

    private fun button(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun section(text: String) {
        val t = TextView(this)
        t.text = text
        t.textSize = 19f
        t.typeface = Typeface.DEFAULT_BOLD
        t.setTextColor(0xFF2F3A4A.toInt())
        t.setPadding(0, dp(22), 0, dp(6))
        root.addView(t)
    }

    private fun label(text: String) {
        val t = TextView(this)
        t.text = text
        t.textSize = 15f
        t.setPadding(0, dp(10), 0, dp(2))
        root.addView(t)
    }

    private fun seek(name: String, min: Int, max: Int, value: Int, fmt: (Int) -> String, onChange: (Int) -> Unit) {
        val t = TextView(this)
        t.textSize = 15f
        t.setPadding(0, dp(10), 0, 0)
        t.text = "$name: ${fmt(value)}"
        val sb = SeekBar(this)
        sb.max = max - min
        sb.progress = (value - min).coerceIn(0, max - min)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                t.text = "$name: ${fmt(p + min)}"
                if (fromUser) onChange(p + min)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        root.addView(t)
        root.addView(sb)
    }

    private fun choice(name: String, options: Array<String>, selected: Int, onPick: (Int) -> Unit) {
        label(name)
        val sp = Spinner(this)
        sp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, options)
        sp.setSelection(selected)
        sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = onPick(pos)
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        root.addView(sp)
    }

    private fun toggle(name: String, value: Boolean, onChange: (Boolean) -> Unit) {
        val s = Switch(this)
        s.text = name
        s.textSize = 15f
        s.isChecked = value
        s.setPadding(0, dp(12), 0, dp(4))
        s.setOnCheckedChangeListener { _, on -> onChange(on) }
        root.addView(s)
    }
}
