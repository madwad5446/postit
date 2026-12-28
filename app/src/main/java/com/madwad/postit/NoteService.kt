package com.madwad.postit

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager

/**
 * Keeps the floating notes on screen. No notification: while notes are on screen Android
 * keeps the app alive because it is showing them. When everything is minimized the service
 * stops itself; the tile, widgets or app bring the notes back.
 */
class NoteService : Service() {

    companion object {
        const val ACTION_REFRESH = "com.madwad.postit.REFRESH"
        const val ACTION_TOGGLE = "com.madwad.postit.TOGGLE"
        const val ACTION_SHOW = "com.madwad.postit.SHOW"
        const val ACTION_HIDE = "com.madwad.postit.HIDE"
        const val ACTION_NEW = "com.madwad.postit.NEW"
        const val ACTION_EDIT = "com.madwad.postit.EDIT"
        const val ACTION_STOP = "com.madwad.postit.STOP"
        const val ACTION_INPLACE = "com.madwad.postit.INPLACE"
        const val EXTRA_NOTE = "note"

        @Volatile
        var running = false
            private set

        /** Use from the app's own screen (or a trampoline activity), where starting a service is allowed. */
        fun send(ctx: Context, action: String, noteId: Long = -1L) {
            val i = Intent(ctx, NoteService::class.java).setAction(action).putExtra(EXTRA_NOTE, noteId)
            try {
                ctx.startService(i)
            } catch (_: Exception) {
            }
        }
    }

    lateinit var wm: WindowManager
        private set
    private val views = HashMap<Long, NoteWindow>()
    private lateinit var watcher: HomeWatcher
    private var onHome = true
    private val handler = Handler(Looper.getMainLooper())
    private var inPlace: InPlaceEditor? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Repo.init(this)
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        watcher = HomeWatcher(this) { home ->
            if (home != onHome) {
                onHome = home
                applyVisibility()
            }
        }
        Repo.serviceListener = { render() }
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val noteId = intent?.getLongExtra(EXTRA_NOTE, -1L) ?: -1L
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
                } else {
                    val n = Repo.newNote()
                    editSoon(n.id)
                }
            }
            ACTION_EDIT -> {
                if (Repo.notes.containsKey(noteId)) {
                    Repo.openNote(noteId)
                    editSoon(noteId)
                } else render()
            }
            ACTION_INPLACE -> {
                val l = intent.getIntExtra("bl", 0)
                val t = intent.getIntExtra("bt", 0)
                val r = intent.getIntExtra("br", 0)
                val b = intent.getIntExtra("bb", 0)
                if (Repo.notes.containsKey(noteId) && r > l && b > t && Settings.canDrawOverlays(this)) {
                    inPlace?.close()
                    val ed = InPlaceEditor(this, noteId, android.graphics.Rect(l, t, r, b)) {
                        inPlace = null
                        render()
                    }
                    inPlace = ed
                    try {
                        ed.show()
                    } catch (_: Exception) {
                        inPlace = null
                    }
                } else if (Repo.notes.containsKey(noteId)) {
                    Repo.openNote(noteId)
                    editSoon(noteId)
                }
            }
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            else -> render()
        }
        return START_STICKY
    }

    private fun editSoon(noteId: Long) {
        handler.postDelayed({
            Repo.boardOf(noteId)?.let { b -> views[b.id] }?.let { startEditing(it) }
        }, 300)
    }

    fun render() {
        if (!running) return
        if (!Settings.canDrawOverlays(this) || Repo.minimized || Repo.boards.isEmpty()) {
            if (inPlace != null) {
                // Typing into a pinned note: keep running, just take the floating notes down.
                for (v in views.values) v.setShown(false)
                views.clear()
                watcher.setActive(false)
                return
            }
            // Nothing to show: take everything down and stop until called again.
            for (v in views.values) v.setShown(false)
            views.clear()
            watcher.setActive(false)
            NotesTile.refresh(this)
            stopSelf()
            return
        }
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
        watcher.setActive(Repo.boards.any { it.mode == Repo.MODE_HOME })
        NotesTile.refresh(this)
    }

    private fun applyVisibility() {
        val canWatch = HomeWatcher.hasAccess(this)
        for (v in views.values) {
            v.setShown(true)
            // Home-screen-only notes turn invisible (not removed) inside apps, so the app stays alive.
            v.setHidden(v.board.mode == Repo.MODE_HOME && canWatch && !onHome)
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
        try {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        handler.postDelayed({ views.values.forEach { it.onScreenChanged() }; Repo.saveSoon() }, 250)
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        inPlace?.close()
        inPlace = null
        for (v in views.values) v.setShown(false)
        views.clear()
        watcher.setActive(false)
        Repo.serviceListener = null
        Repo.saveNow()
        NotesTile.refresh(this)
        super.onDestroy()
    }
}
