package com.example.textsearcher

import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object LogManager {
    data class Entry(
        val timestamp: Long,
        val level: Level,
        val tag: String,
        val message: String
    ) {
        val formattedTime: String
            get() = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date(timestamp))
    }

    enum class Level(val label: String) {
        DEBUG("D"), INFO("I"), WARN("W"), ERROR("E")
    }

    private val entries = mutableListOf<Entry>()
    private var listener: (() -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())
    private const val MAX_ENTRIES = 2000

    @Synchronized
    fun add(level: Level, tag: String, message: String) {
        entries.add(Entry(System.currentTimeMillis(), level, tag, message))
        if (entries.size > MAX_ENTRIES) {
            entries.subList(0, entries.size - MAX_ENTRIES).clear()
        }
        notifyListener()
    }

    fun d(tag: String, msg: String) = add(Level.DEBUG, tag, msg)
    fun i(tag: String, msg: String) = add(Level.INFO, tag, msg)
    fun w(tag: String, msg: String) = add(Level.WARN, tag, msg)
    fun e(tag: String, msg: String) = add(Level.ERROR, tag, msg)

    @Synchronized
    fun getEntries(): List<Entry> = entries.toList()

    @Synchronized
    fun clear() {
        entries.clear()
        notifyListener()
    }

    fun setOnChangeListener(l: (() -> Unit)?) {
        listener = l
    }

    private fun notifyListener() {
        val cb = listener ?: return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cb.invoke()
        } else {
            handler.post(cb)
        }
    }
}
