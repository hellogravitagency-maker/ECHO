package com.spotify.clone.core.recommendation

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.IsoFields
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Coordinates ECHO's automatic daily home refresh across calendar-day rollovers,
 * foreground resumes, and midnight timers.
 */
object DailyFeedCoordinator {

    private const val PREFS_NAME = "echo_daily_feed_prefs"
    private const val KEY_LAST_DATE = "last_daily_refresh_date"
    private const val KEY_LAST_TS = "last_daily_refresh_ts"
    private const val WEEKLY_SEP = "\u001F"

    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var inMemoryLastDate: String? = null
    @Volatile private var inMemoryLastTs: Long = 0L

    private val _currentDateKey = MutableStateFlow(formatDateKey(System.currentTimeMillis()))
    val currentDateKeyFlow: StateFlow<String> = _currentDateKey.asStateFlow()

    private val _lastUpdatedTimestampMs = MutableStateFlow(0L)
    val lastUpdatedTimestampMs: StateFlow<Long> = _lastUpdatedTimestampMs.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs == null) {
            val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = p
            loadFromPrefsLocked(p)
        }
    }

    @Synchronized
    fun reload(context: Context) {
        val p = prefs ?: context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).also {
            prefs = it
        }
        loadFromPrefsLocked(p)
    }

    private fun loadFromPrefsLocked(p: SharedPreferences) {
        inMemoryLastDate = p.getString(KEY_LAST_DATE, null)
        inMemoryLastTs = p.getLong(KEY_LAST_TS, 0L)
        _lastUpdatedTimestampMs.value = inMemoryLastTs
        _currentDateKey.value = formatDateKey(System.currentTimeMillis())
    }

    fun formatDateKey(nowMs: Long = System.currentTimeMillis()): String =
        Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).toLocalDate().toString()

    /** ISO week id such as "2026-W49". Weekly shelves (Discover Weekly, Release Radar) are keyed by it. */
    fun weekKey(nowMs: Long = System.currentTimeMillis()): String {
        val d = Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).toLocalDate()
        return "%04d-W%02d".format(Locale.US, d.get(IsoFields.WEEK_BASED_YEAR), d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
    }

    /** Persisted track ids of a weekly list, so it survives a restart without re-rolling. */
    fun storedWeekly(kind: String, week: String): List<String>? =
        prefs?.getString("weekly_$kind", null)?.split(WEEKLY_SEP)?.takeIf { it.firstOrNull() == week }?.drop(1)

    fun storeWeekly(kind: String, week: String, ids: List<String>) {
        prefs?.edit()?.putString("weekly_$kind", (listOf(week) + ids).joinToString(WEEKLY_SEP))?.apply()
    }

    fun friendlyDateLabel(nowMs: Long = System.currentTimeMillis()): String {
        return SimpleDateFormat("EEE, MMM d", Locale.US).format(Date(nowMs))
    }

    fun dailySeed(dateKey: String = formatDateKey()): Long = seedOf(dateKey)

    /** Stable seed of a week id, see [weekKey]. */
    fun weeklySeed(week: String = weekKey()): Long = seedOf(week)

    private fun seedOf(key: String): Long {
        var h = 1125899906842597L
        for (ch in key) h = 31L * h + ch.code.toLong()
        return h
    }

    fun needsDailyRefresh(nowMs: Long = System.currentTimeMillis()): Boolean {
        val today = formatDateKey(nowMs)
        val lastDate = prefs?.getString(KEY_LAST_DATE, inMemoryLastDate) ?: inMemoryLastDate
        if (lastDate != today) return true
        val lastTs = prefs?.getLong(KEY_LAST_TS, inMemoryLastTs) ?: inMemoryLastTs
        return lastTs <= 0L || (nowMs - lastTs) >= 12L * 60L * 60L * 1000L
    }

    fun checkDayRollover(nowMs: Long = System.currentTimeMillis()): Boolean {
        val today = formatDateKey(nowMs)
        val changed = _currentDateKey.value != today
        if (changed) {
            _currentDateKey.value = today
        }
        return changed || needsDailyRefresh(nowMs)
    }

    fun markDailyRefreshed(nowMs: Long = System.currentTimeMillis()) {
        val today = formatDateKey(nowMs)
        inMemoryLastDate = today
        inMemoryLastTs = nowMs
        _currentDateKey.value = today
        _lastUpdatedTimestampMs.value = nowMs
        prefs?.edit()
            ?.putString(KEY_LAST_DATE, today)
            ?.putLong(KEY_LAST_TS, nowMs)
            ?.apply()
    }

    fun msUntilNextMidnight(nowMs: Long = System.currentTimeMillis()): Long {
        val nextMidnight = Calendar.getInstance().apply {
            timeInMillis = nowMs
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 5)
            set(Calendar.MILLISECOND, 0)
        }
        return (nextMidnight.timeInMillis - nowMs).coerceAtLeast(60_000L)
    }

    fun resetForTests() {
        prefs?.edit()?.clear()?.apply()
        inMemoryLastDate = null
        inMemoryLastTs = 0L
        _lastUpdatedTimestampMs.value = 0L
        _currentDateKey.value = formatDateKey(System.currentTimeMillis())
    }
}
