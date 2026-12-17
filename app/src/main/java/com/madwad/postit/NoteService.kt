package com.madwad.postit

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager

/** Keeps the floating notes on screen and owns the "minimize / recall" notification. */
class NoteService : Service() {

    companion object {
        const val ACTION_REFRESH = "com.madwad.postit.REFRESH"
        const val ACTION_TOGGLE = "com.madwad.postit.TOGGLE"
        const val ACTION_SHOW = "com.madwad.postit.SHOW"
        const val ACTION_HIDE = "com.madwad.postit.HIDE"
        const val ACTION_NEW = "com.madwad.postit.NEW"
        const val ACTION_STOP = "com.madwad.postit.STOP"
        private const val CHANNEL = "notes"
        private const val NOTIF_ID = 7

        @Volatile
        var running = false
            private set

        fun send(ctx: Context, action: String) {
            val i = Intent(ctx, NoteService::class.java).setAction(action)
            try {
                ctx.startForegroundService(i)
            } catch (_: Exception) {
                try {
                    ctx.startService(i)
                } catch (_: Exception) {
                }
            }
        }
    }

    lateinit var wm: WindowManager
        private set
    private val views = HashMap<Long, NoteWindow>()
    private lateinit var watcher: HomeWatcher
    private var onHome = true
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Repo.init(this)
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Sticky notes", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Minimize and recall your floating notes"
                setShowBadge(false)
            }
        )
        if (!goForeground()) return
        watcher = HomeWatcher(this) { home ->
            if (home != onHome) {
                onHome = home
                applyVisibility()
            }
        }
        Repo.serviceListener = { render() }
        running = true
        render()
    }

    private fun goForeground(): Boolean {
        return try {
            val n = buildNotification()
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, n)
            }
            true
        } catch (_: Exception) {
            stopSelf()
            false
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!goForeground()) return START_NOT_STICKY
        when (intent?.action) {
            ACTION_TOGGLE -> {
                if (Repo.boards.isEmpty()) Repo.newNote()
                else Repo.setMinimized(!Repo.minimized)
            }
            ACTION_SHOW -> {
                if (Repo.boards.isEmpty()) Repo.newNote() else Repo.setMinimized(false)
            }
            ACTION_HIDE -> Repo.setMinimized(true)
            ACTION_NEW -> {
                if (!Settings.canDrawOverlays(this)) {
                    openSettings()
                    return START_NOT_STICKY
                }
                val n = Repo.newNote()
                handler.postDelayed({
                    Repo.boardOf(n.id)?.let { b -> views[b.id] }?.let { startEditing(it) }
                }, 300)
            }
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            else -> render()
        }
        return START_STICKY
    }

    fun render() {
        if (!running) return
        if (Settings.canDrawOverlays(this)) {
            val ids = Repo.boards.map { it.id }.toSet()
            val iter = views.entries.iterator()
            while (iter.hasNext()) {
                val e = iter.next()
                if (e.key !in ids) {
                    e.value.setShown(false)
                    iter.remove()
                }
            }
            for (b in Repo.boards) {
                val v = views.getOrPut(b.id) { NoteWindow(this, b) }
                v.bind(b)
            }
            applyVisibility()
        }
        watcher.setActive(!Repo.minimized && Repo.boards.any { it.mode == Repo.MODE_HOME })
        updateNotification()
        NotesTile.refresh(this)
    }

    private fun applyVisibility() {
        val canWatch = HomeWatcher.hasAccess(this)
        for (v in views.values) {
            val b = v.board
            v.setShown(!Repo.minimized && (b.mode == Repo.MODE_OVER || onHome || !canWatch))
        }
    }

    fun startEditing(w: NoteWindow) {
        if (!w.attached) return
        for (o in views.values) if (o !== w) o.setEditing(false)
        w.setEditing(true)
    }

    fun stopEditing(w: NoteWindow) = w.setEditing(false)

    fun bringToFront(w: NoteWindow) {
        if (!w.attached) return
        try {
            wm.removeViewImmediate(w)
            wm.addView(w, w.lp)
        } catch (_: Exception) {
        }
    }

    fun openSettings() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        handler.postDelayed({ views.values.forEach { it.onScreenChanged() }; Repo.saveSoon() }, 250)
    }

    private fun buildNotification(): Notification {
        val count = Repo.openCount
        val text = when {
            count == 0 -> "No notes on screen. Tap to add one."
            Repo.minimized -> if (count == 1) "1 note minimized. Tap to show." else "$count notes minimized. Tap to show."
            else -> if (count == 1) "1 note on screen. Tap to minimize." else "$count notes on screen. Tap to minimize."
        }
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val toggle = PendingIntent.getService(
            this, 1, Intent(this, NoteService::class.java).setAction(ACTION_TOGGLE), flags
        )
        val newNote = PendingIntent.getService(
            this, 2, Intent(this, NoteService::class.java).setAction(ACTION_NEW), flags
        )
        val settings = PendingIntent.getActivity(
            this, 3, Intent(this, MainActivity::class.java), flags
        )
        val icon = Icon.createWithResource(this, R.drawable.ic_note)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_note)
            .setContentTitle(if (Repo.minimized) "Notes minimized" else "Mader Notes")
            .setContentText(text)
            .setContentIntent(toggle)
            .setOngoing(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(icon, if (Repo.minimized || count == 0) "Show" else "Minimize", toggle).build())
            .addAction(Notification.Action.Builder(icon, "New note", newNote).build())
            .addAction(Notification.Action.Builder(icon, "Settings", settings).build())
            .build()
    }

    private fun updateNotification() {
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        running = false
        for (v in views.values) v.setShown(false)
        views.clear()
        if (::watcher.isInitialized) watcher.setActive(false)
        Repo.serviceListener = null
        Repo.saveNow()
        NotesTile.refresh(this)
        super.onDestroy()
    }
}
