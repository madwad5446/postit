package com.madwad.postit

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings tile: one tap to minimize or recall every note. */
class NotesTile : TileService() {

    companion object {
        fun refresh(ctx: Context) {
            try {
                requestListeningState(ctx, ComponentName(ctx, NotesTile::class.java))
            } catch (_: Exception) {
            }
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        Repo.init(this)
        val t = qsTile ?: return
        val showing = NoteService.running && !Repo.minimized && Repo.boards.isNotEmpty()
        t.state = if (showing) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "Sticky notes"
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (showing) "Showing" else "Minimized"
        t.updateTile()
    }

    override fun onClick() {
        super.onClick()
        Repo.init(this)
        if (!Settings.canDrawOverlays(this)) {
            openApp()
            return
        }
        if (NoteService.running) NoteService.send(this, NoteService.ACTION_TOGGLE)
        else NoteService.send(this, NoteService.ACTION_SHOW)
    }

    @Suppress("DEPRECATION")
    private fun openApp() {
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
        } else {
            startActivityAndCollapse(i)
        }
    }
}

/** Brings notes back after a restart or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val a = intent.action
        if (a != Intent.ACTION_BOOT_COMPLETED && a != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Repo.init(ctx)
        if (Repo.startOnBoot && Settings.canDrawOverlays(ctx) && Repo.boards.isNotEmpty()) {
            NoteService.send(ctx, NoteService.ACTION_REFRESH)
        }
    }
}
