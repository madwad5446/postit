package com.madwad.postit

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

fun trampoline(ctx: Context, action: String, requestCode: Int, noteId: Long = -1L): PendingIntent {
    val i = Intent(ctx, TrampolineActivity::class.java)
        .setAction(action)
        .putExtra(NoteService.EXTRA_NOTE, noteId)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    return PendingIntent.getActivity(ctx, requestCode, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

/** Home screen button: tap to create a new note, ready to type in. */
class NewNoteWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        val pi = trampoline(ctx, NoteService.ACTION_NEW, 10)
        for (id in ids) {
            val views = RemoteViews(ctx.packageName, R.layout.widget_new_note)
            views.setOnClickPendingIntent(R.id.widget_root, pi)
            mgr.updateAppWidget(id, views)
        }
    }
}

/** Home screen button: tap to show or minimize every floating note. */
class ToggleWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        val pi = trampoline(ctx, NoteService.ACTION_TOGGLE, 11)
        for (id in ids) {
            val views = RemoteViews(ctx.packageName, R.layout.widget_toggle)
            views.setOnClickPendingIntent(R.id.widget_root, pi)
            mgr.updateAppWidget(id, views)
        }
    }
}
