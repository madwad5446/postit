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
            NoteService.send(this, action, intent?.getLongExtra(NoteService.EXTRA_NOTE, -1L) ?: -1L)
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
