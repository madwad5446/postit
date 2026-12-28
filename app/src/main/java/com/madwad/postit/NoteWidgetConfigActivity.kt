package com.madwad.postit

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Opens when a note widget is added (or reconfigured): pick which note it shows. */
class NoteWidgetConfigActivity : Activity() {

    private var wid = AppWidgetManager.INVALID_APPWIDGET_ID
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Repo.init(this)
        wid = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, wid))
        if (wid == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        title = "Pin a note here"

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(18), dp(12), dp(18), dp(24))
        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)

        val newBtn = Button(this)
        newBtn.text = "New note"
        newBtn.isAllCaps = false
        newBtn.setOnClickListener {
            val n = Repo.createNote()
            choose(n.id)
            NoteService.send(this, NoteService.ACTION_EDIT, n.id)
        }
        root.addView(newBtn)

        val head = TextView(this)
        head.text = if (Repo.notes.isEmpty()) "No saved notes yet." else "Or pin one of your notes:"
        head.textSize = 15f
        head.setPadding(0, dp(14), 0, dp(6))
        root.addView(head)

        for (n in Repo.notes.values.reversed()) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(0, dp(10), 0, dp(10))
            val dot = View(this)
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(n.color)
                setStroke(1, 0x55000000)
            }
            row.addView(dot, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(12) })
            val t = TextView(this)
            t.text = n.title
            t.textSize = 16f
            t.typeface = Typeface.DEFAULT_BOLD
            row.addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.setOnClickListener { choose(n.id) }
            root.addView(row)
        }
    }

    private fun choose(noteId: Long) {
        Repo.setWidgetNote(wid, noteId)
        NoteWidget.update(this, AppWidgetManager.getInstance(this), wid)
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, wid))
        finish()
    }
}
