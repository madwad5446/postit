package com.madwad.postit

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings

/**
 * Invisible screen that the tile and home screen widgets open. Starting notes from an
 * activity is always allowed, so the app needs no ongoing notification.
 */
class TrampolineActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Repo.init(this)
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(this, MainActivity::class.java))
        } else {
            val showing = NoteService.running && !Repo.minimized && Repo.boards.isNotEmpty()
            val action = when (val a = intent?.action) {
                NoteService.ACTION_TOGGLE -> if (showing) NoteService.ACTION_HIDE else NoteService.ACTION_SHOW
                null -> NoteService.ACTION_SHOW
                else -> a
            }
            val noteId = intent?.getLongExtra(NoteService.EXTRA_NOTE, -1L) ?: -1L
            if (action == NoteService.ACTION_INPLACE) {
                // The launcher tells us where on screen the tapped widget is.
                val r = intent?.sourceBounds
                val i = android.content.Intent(this, NoteService::class.java)
                    .setAction(if (r != null) NoteService.ACTION_INPLACE else NoteService.ACTION_EDIT)
                    .putExtra(NoteService.EXTRA_NOTE, noteId)
                if (r != null) i.putExtra("bl", r.left).putExtra("bt", r.top).putExtra("br", r.right).putExtra("bb", r.bottom)
                try {
                    startService(i)
                } catch (_: Exception) {
                }
            } else {
                NoteService.send(this, action, noteId)
            }
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
