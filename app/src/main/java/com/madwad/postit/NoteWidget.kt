package com.madwad.postit

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.util.TypedValue
import android.widget.RemoteViews

/**
 * A note pinned to one home screen panel. Long-press and drag it like any widget to move it
 * to another panel. Tap it to edit the note.
 */
class NoteWidget : AppWidgetProvider() {

    companion object {
        const val ACTION_PINNED = "com.madwad.postit.WIDGET_PINNED"

        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx) ?: return
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, NoteWidget::class.java))
            for (id in ids) update(ctx, mgr, id)
        }

        fun update(ctx: Context, mgr: AppWidgetManager, wid: Int) {
            Repo.init(ctx)
            val noteId = Repo.widgetNote(wid)
            val n = Repo.notes[noteId]
            val v = RemoteViews(ctx.packageName, R.layout.widget_note)
            val color = n?.color ?: Repo.defaultColor
            v.setInt(R.id.note_bg, "setColorFilter", color)
            v.setInt(R.id.note_bg, "setImageAlpha", (Repo.opacity * 255).toInt().coerceIn(0, 255))
            v.setTextColor(R.id.note_text, textColorFor(color))
            v.setTextViewTextSize(R.id.note_text, TypedValue.COMPLEX_UNIT_SP, Repo.fontSize)
            val txt = when {
                n == null -> "Tap to choose a note to pin here."
                n.text.isBlank() -> "Empty note. Tap to write."
                else -> n.text
            }
            val sp = SpannableString(txt)
            sp.setSpan(TypefaceSpan(Repo.font), 0, sp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (Repo.bold) sp.setSpan(StyleSpan(Typeface.BOLD), 0, sp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            v.setTextViewText(R.id.note_text, sp)
            val pi = if (n != null) {
                trampoline(ctx, NoteService.ACTION_INPLACE, 1000 + wid, n.id)
            } else {
                val i = Intent(ctx, NoteWidgetConfigActivity::class.java)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, wid)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                PendingIntent.getActivity(ctx, 5000 + wid, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            }
            v.setOnClickPendingIntent(R.id.widget_note_root, pi)
            mgr.updateAppWidget(wid, v)
        }
    }

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        for (id in ids) update(ctx, mgr, id)
    }

    override fun onDeleted(ctx: Context, ids: IntArray) {
        Repo.init(ctx)
        for (id in ids) Repo.forgetWidget(id)
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == ACTION_PINNED) {
            // Sent by Android after "Pin to home screen" from the app.
            Repo.init(ctx)
            val wid = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            val noteId = intent.getLongExtra(NoteService.EXTRA_NOTE, -1L)
            if (wid != AppWidgetManager.INVALID_APPWIDGET_ID && noteId >= 0) {
                Repo.setWidgetNote(wid, noteId)
                update(ctx, AppWidgetManager.getInstance(ctx), wid)
            }
            return
        }
        super.onReceive(ctx, intent)
    }
}
