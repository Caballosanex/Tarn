package dev.asanchezbl.tarn.system

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.glance.appwidget.updateAll
import dev.asanchezbl.tarn.widget.TarnWidget
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object Alarms {
    /** The next alarm the system knows about, such as "7:00", or "Mon 7:00" when it is more than a day away. Null when there is none. */
    fun next(context: Context, now: ZonedDateTime = ZonedDateTime.now()): String? {
        val at = context.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime ?: return null
        return text(context, Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()), now)
    }

    internal fun text(context: Context, at: ZonedDateTime, now: ZonedDateTime): String? {
        if (at.isBefore(now)) return null
        val locale = context.resources.configuration.locales[0]
        val time = at.format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm a", locale)).lowercase(locale)
        if (Duration.between(now, at) < Duration.ofHours(24)) return time
        return at.format(DateTimeFormatter.ofPattern("EEE", locale)).trimEnd('.') + " " + time
    }
}

/** Redraws the widget when an alarm, the clock, the time zone or the language changes. The system wakes it for these. */
class SystemChanges : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                TarnWidget().updateAll(context)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val ACTIONS = setOf(
            AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED,
        )
    }
}
