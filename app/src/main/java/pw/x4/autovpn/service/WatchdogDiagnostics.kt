package pw.x4.autovpn.service

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Small bounded diagnostic journal; no database and no periodic disk writes per poll. */
object WatchdogDiagnostics {
    private const val PREFS = "watchdog_diagnostics"
    private const val KEY_LAST_CHECK = "last_check"
    private const val KEY_LAST_WAKE = "last_wake"
    private const val KEY_RECOVERIES = "recoveries"
    private const val KEY_EVENTS = "events"
    private const val MAX_EVENTS = 40
    private const val CHECK_PERSIST_INTERVAL_MS = 30_000L

    @Volatile private var lastPersistedCheck = 0L

    data class Snapshot(
        val lastCheckAt: Long,
        val lastWakeAt: Long,
        val recoveries: Int,
        val events: List<String>,
    )

    fun recordCheck(context: Context) {
        val now = System.currentTimeMillis()
        if (now - lastPersistedCheck < CHECK_PERSIST_INTERVAL_MS) return
        synchronized(this) {
            if (now - lastPersistedCheck < CHECK_PERSIST_INTERVAL_MS) return
            prefs(context).edit().putLong(KEY_LAST_CHECK, now).apply()
            lastPersistedCheck = now
        }
    }

    fun recordWake(context: Context) {
        prefs(context).edit().putLong(KEY_LAST_WAKE, System.currentTimeMillis()).apply()
        recordEvent(context, "Отримано подію пробудження")
    }

    fun recordRecovery(context: Context) {
        val p = prefs(context)
        p.edit().putInt(KEY_RECOVERIES, p.getInt(KEY_RECOVERIES, 0) + 1).apply()
    }

    fun recordEvent(context: Context, message: String) {
        val p = prefs(context)
        val stamp = SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()).format(Date())
        val old = p.getString(KEY_EVENTS, "").orEmpty()
        val events = (listOf("$stamp  $message") + old.split('\n').filter { it.isNotBlank() })
            .take(MAX_EVENTS)
        p.edit().putString(KEY_EVENTS, events.joinToString("\n")).apply()
    }

    fun snapshot(context: Context): Snapshot {
        val p = prefs(context)
        return Snapshot(
            lastCheckAt = p.getLong(KEY_LAST_CHECK, 0L),
            lastWakeAt = p.getLong(KEY_LAST_WAKE, 0L),
            recoveries = p.getInt(KEY_RECOVERIES, 0),
            events = p.getString(KEY_EVENTS, "").orEmpty().lines().filter { it.isNotBlank() },
        )
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY_EVENTS).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
