package com.madwad.postit

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject

class Note(val id: Long, var text: String, var color: Int) {
    val title: String
        get() {
            val line = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
                ?: return "New note"
            return if (line.length > 22) line.substring(0, 22) + "…" else line
        }
}

/** A floating window on screen. It holds one or more notes, shown as tabs. */
class Board(
    val id: Long,
    val noteIds: MutableList<Long>,
    var activeId: Long,
    var x: Int,
    var y: Int,
    var w: Int,
    var h: Int,
    var mode: String
)

fun withAlpha(c: Int, a: Float): Int =
    Color.argb((a.coerceIn(0f, 1f) * 255).toInt(), Color.red(c), Color.green(c), Color.blue(c))

fun shade(c: Int, f: Float): Int = Color.rgb(
    (Color.red(c) * f).toInt().coerceIn(0, 255),
    (Color.green(c) * f).toInt().coerceIn(0, 255),
    (Color.blue(c) * f).toInt().coerceIn(0, 255)
)

fun textColorFor(c: Int): Int = when (Repo.textColorMode) {
    "dark" -> 0xFF1E1E1E.toInt()
    "light" -> 0xFFF7F7F7.toInt()
    else -> if (Color.luminance(c) > 0.4f) 0xFF1E1E1E.toInt() else 0xFFF7F7F7.toInt()
}

object Repo {
    const val MODE_OVER = "over"
    const val MODE_HOME = "home"

    val PALETTE = intArrayOf(
        0xFFFFE873.toInt(), // yellow
        0xFFFFC48A.toInt(), // orange
        0xFFFFB3C7.toInt(), // pink
        0xFFD4B8FF.toInt(), // purple
        0xFFA7D8FF.toInt(), // blue
        0xFFA8EFE0.toInt(), // mint
        0xFFB9F2A1.toInt(), // green
        0xFFF4F4F4.toInt(), // white
        0xFF8C8C8C.toInt(), // gray
        0xFF2B2B2B.toInt()  // charcoal
    )

    val FONTS = arrayOf(
        "sans-serif", "serif", "monospace", "casual", "cursive",
        "sans-serif-condensed", "sans-serif-light", "sans-serif-medium"
    )
    val FONT_NAMES = arrayOf(
        "Clean (sans)", "Classic (serif)", "Typewriter (mono)", "Casual", "Handwritten (cursive)",
        "Condensed", "Light", "Medium"
    )

    private lateinit var appCtx: Context
    private lateinit var prefs: SharedPreferences
    private var loaded = false
    private var lastId = 0L

    val notes = LinkedHashMap<Long, Note>()
    val boards = ArrayList<Board>()
    var minimized = false
        private set

    /** Set by the floating-note service; called whenever notes or boards change. */
    var serviceListener: (() -> Unit)? = null
    /** Set by the settings screen while it is open. */
    var uiListener: (() -> Unit)? = null

    private val handler = Handler(Looper.getMainLooper())
    private val saveRunnable = Runnable { saveNow() }

    fun init(ctx: Context) {
        if (loaded) return
        appCtx = ctx.applicationContext
        prefs = appCtx.getSharedPreferences("postit", Context.MODE_PRIVATE)
        load()
        loaded = true
    }

    // ---------------- settings ----------------

    var opacity: Float
        get() = prefs.getFloat("opacity", 0.72f)
        set(v) = prefs.edit().putFloat("opacity", v).apply()
    var font: String
        get() = prefs.getString("font", "sans-serif") ?: "sans-serif"
        set(v) = prefs.edit().putString("font", v).apply()
    var fontSize: Float
        get() = prefs.getFloat("fontSize", 17f)
        set(v) = prefs.edit().putFloat("fontSize", v).apply()
    var textColorMode: String
        get() = prefs.getString("textColor", "auto") ?: "auto"
        set(v) = prefs.edit().putString("textColor", v).apply()
    var bold: Boolean
        get() = prefs.getBoolean("bold", false)
        set(v) = prefs.edit().putBoolean("bold", v).apply()
    var defaultColor: Int
        get() = prefs.getInt("defaultColor", PALETTE[0])
        set(v) = prefs.edit().putInt("defaultColor", v).apply()
    var defaultMode: String
        get() = prefs.getString("defaultMode", MODE_OVER) ?: MODE_OVER
        set(v) = prefs.edit().putString("defaultMode", v).apply()
    var radiusDp: Int
        get() = prefs.getInt("radius", 14)
        set(v) = prefs.edit().putInt("radius", v).apply()
    var startOnBoot: Boolean
        get() = prefs.getBoolean("boot", true)
        set(v) = prefs.edit().putBoolean("boot", v).apply()

    // ---------------- storage ----------------

    private fun load() {
        val raw = prefs.getString("data", null) ?: return
        try {
            val o = JSONObject(raw)
            val na = o.optJSONArray("notes") ?: JSONArray()
            for (i in 0 until na.length()) {
                val n = na.getJSONObject(i)
                val id = n.getLong("id")
                notes[id] = Note(id, n.optString("text", ""), n.optInt("color", PALETTE[0]))
                if (id > lastId) lastId = id
            }
            val ba = o.optJSONArray("boards") ?: JSONArray()
            for (i in 0 until ba.length()) {
                val b = ba.getJSONObject(i)
                val arr = b.optJSONArray("notes") ?: JSONArray()
                val ids = ArrayList<Long>()
                for (j in 0 until arr.length()) {
                    val id = arr.getLong(j)
                    if (notes.containsKey(id) && boards.none { id in it.noteIds } && id !in ids) ids.add(id)
                }
                if (ids.isEmpty()) continue
                var active = b.optLong("active", ids[0])
                if (active !in ids) active = ids[0]
                val bid = b.getLong("id")
                if (bid > lastId) lastId = bid
                boards.add(
                    Board(
                        bid, ids, active,
                        b.optInt("x"), b.optInt("y"), b.optInt("w", dp(230)), b.optInt("h", dp(210)),
                        b.optString("mode", MODE_OVER)
                    )
                )
            }
            minimized = o.optBoolean("min", false)
        } catch (_: Exception) {
        }
    }

    fun saveNow() {
        handler.removeCallbacks(saveRunnable)
        val o = JSONObject()
        val na = JSONArray()
        for (n in notes.values) {
            na.put(JSONObject().put("id", n.id).put("text", n.text).put("color", n.color))
        }
        val ba = JSONArray()
        for (b in boards) {
            val arr = JSONArray()
            b.noteIds.forEach { arr.put(it) }
            ba.put(
                JSONObject().put("id", b.id).put("notes", arr).put("active", b.activeId)
                    .put("x", b.x).put("y", b.y).put("w", b.w).put("h", b.h).put("mode", b.mode)
            )
        }
        o.put("notes", na).put("boards", ba).put("min", minimized)
        prefs.edit().putString("data", o.toString()).apply()
        refreshWidgets()
    }

    private fun refreshWidgets() {
        try {
            NoteWidget.updateAll(appCtx)
        } catch (_: Exception) {
        }
    }

    // ---------------- pinned note widgets ----------------

    fun widgetNote(widgetId: Int): Long = prefs.getLong("w_$widgetId", -1L)
    fun setWidgetNote(widgetId: Int, noteId: Long) = prefs.edit().putLong("w_$widgetId", noteId).apply()
    fun forgetWidget(widgetId: Int) = prefs.edit().remove("w_$widgetId").apply()

    fun saveSoon() {
        handler.removeCallbacks(saveRunnable)
        handler.postDelayed(saveRunnable, 400)
    }

    /** Save and tell the service and settings screen to redraw. */
    fun changed() {
        saveNow()
        serviceListener?.invoke()
        uiListener?.invoke()
    }

    /** Only the look changed (settings screen); redraw notes on screen. */
    fun styleChanged() {
        serviceListener?.invoke()
        refreshWidgets()
    }

    // ---------------- operations ----------------

    private fun dp(v: Int): Int = (v * appCtx.resources.displayMetrics.density).toInt()

    private fun newId(): Long {
        var id = System.currentTimeMillis()
        if (id <= lastId) id = lastId + 1
        lastId = id
        return id
    }

    private fun newBoard(near: Board? = null): Board {
        val dm = appCtx.resources.displayMetrics
        val w = near?.w ?: dp(230)
        val h = near?.h ?: dp(210)
        val x = if (near != null) near.x + dp(28) else (dm.widthPixels - w) / 2
        val y = if (near != null) near.y + dp(28) else dp(150)
        val b = Board(newId(), ArrayList(), 0L, x, y, w, h, near?.mode ?: defaultMode)
        boards.add(b)
        return b
    }

    fun mainBoard(): Board = boards.firstOrNull() ?: newBoard()

    fun boardOf(noteId: Long): Board? = boards.firstOrNull { noteId in it.noteIds }

    val openCount: Int get() = boards.sumOf { it.noteIds.size }

    fun newNote(target: Board? = null): Note {
        val n = Note(newId(), "", defaultColor)
        notes[n.id] = n
        val b = if (target != null && target in boards) target else mainBoard()
        b.noteIds.add(n.id)
        b.activeId = n.id
        minimized = false
        changed()
        return n
    }

    /** A saved note that is not put on screen (used when pinning a new note widget). */
    fun createNote(): Note {
        val n = Note(newId(), "", defaultColor)
        notes[n.id] = n
        saveNow()
        uiListener?.invoke()
        return n
    }

    fun openNote(id: Long) {
        if (!notes.containsKey(id)) return
        val b = boardOf(id) ?: mainBoard().also { it.noteIds.add(id) }
        b.activeId = id
        minimized = false
        changed()
    }

    fun activate(b: Board, id: Long) {
        b.activeId = id
        changed()
    }

    private fun detach(b: Board, id: Long) {
        val idx = b.noteIds.indexOf(id)
        if (idx < 0) return
        b.noteIds.removeAt(idx)
        if (b.noteIds.isEmpty()) boards.remove(b)
        else if (b.activeId == id) b.activeId = b.noteIds[minOf(idx, b.noteIds.size - 1)]
    }

    /** Take a note off the screen. It stays saved in the app. */
    fun closeNote(b: Board, id: Long) {
        detach(b, id)
        changed()
    }

    fun closeAll() {
        boards.clear()
        changed()
    }

    fun deleteNote(id: Long) {
        for (b in boards.toList()) detach(b, id)
        notes.remove(id)
        changed()
    }

    /** Move a tab into its own floating window. */
    fun popOut(b: Board, id: Long) {
        if (b.noteIds.size <= 1) return
        detach(b, id)
        val nb = newBoard(b)
        nb.noteIds.add(id)
        nb.activeId = id
        changed()
    }

    /** Merge a popped-out window back into the main window as tabs. */
    fun dock(b: Board) {
        val main = boards.firstOrNull() ?: return
        if (main === b) return
        main.noteIds.addAll(b.noteIds)
        main.activeId = b.activeId
        boards.remove(b)
        changed()
    }

    fun setMinimized(v: Boolean) {
        minimized = v
        changed()
    }

    fun setColor(id: Long, c: Int) {
        notes[id]?.color = c
        changed()
    }

    fun setMode(b: Board, mode: String) {
        b.mode = mode
        changed()
    }

    fun updateText(id: Long, text: String) {
        notes[id]?.text = text
        saveSoon()
    }
}
