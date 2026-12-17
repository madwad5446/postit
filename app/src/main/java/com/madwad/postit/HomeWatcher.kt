package com.madwad.postit

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process

/**
 * Tells whether the home screen (launcher) is in front, so "Home screen only" notes
 * can step aside when an app opens. Needs Usage access.
 */
class HomeWatcher(private val ctx: Context, private val onChange: (Boolean) -> Unit) {

    companion object {
        @Suppress("DEPRECATION")
        fun hasAccess(ctx: Context): Boolean {
            return try {
                val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
                val mode = if (Build.VERSION.SDK_INT >= 29) {
                    ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
                } else {
                    ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
                }
                if (mode == AppOpsManager.MODE_DEFAULT) {
                    ctx.checkCallingOrSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
                } else {
                    mode == AppOpsManager.MODE_ALLOWED
                }
            } catch (_: Exception) {
                false
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var active = false
    private var since = 0L
    private var home = true
    private val ignored = setOf("com.android.systemui", "android")

    private val homePkgs: Set<String> by lazy {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val found = ctx.packageManager.queryIntentActivities(i, PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo.packageName }.toMutableSet()
        found.add(ctx.packageName) // our own settings screen counts as "home" so you can see style changes
        found
    }

    private val tick = object : Runnable {
        override fun run() {
            poll()
            if (active) handler.postDelayed(this, 700)
        }
    }

    fun setActive(on: Boolean) {
        if (on == active) return
        active = on
        handler.removeCallbacks(tick)
        if (on) {
            since = System.currentTimeMillis() - 6 * 3600_000L
            handler.post(tick)
        }
    }

    private fun poll() {
        try {
            if (!hasAccess(ctx)) return
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isInteractive) return
            val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(since, now)
            val e = UsageEvents.Event()
            var last: String? = null
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND && e.packageName !in ignored) {
                    last = e.packageName
                }
            }
            since = now - 4000
            if (last != null) {
                val h = last in homePkgs
                if (h != home) {
                    home = h
                    onChange(h)
                }
            }
        } catch (_: Exception) {
        }
    }
}
