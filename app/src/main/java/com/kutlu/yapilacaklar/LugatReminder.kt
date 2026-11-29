package com.kutlu.yapilacaklar

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.Calendar

/** Bildirimden ya da başka uygulamadan paylaşımla gelince Lügat'ı açmak için. */
object LugatNav {
    var open by mutableStateOf(false)
    var sharedText by mutableStateOf<String?>(null)
    var sharedImage by mutableStateOf<Uri?>(null)
}

/** Günde birkaç kez, sırası gelen lügat kartı varsa hatırlatır. */
object LugatReminder {
    private const val ACTION = "com.kutlu.yapilacaklar.LUGAT"
    private const val NOTIF_ID = 777100
    const val EXTRA_OPEN = "open_lugat"
    private const val PREFS = "lugat"
    val DEFAULT = listOf(9 * 60, 14 * 60, 21 * 60)

    data class Slot(val minute: Int, val on: Boolean)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("rem_on", true)

    fun slots(ctx: Context): List<Slot> {
        val raw = prefs(ctx).getString("rem_slots", null)
        val parsed = raw?.split(',')?.mapNotNull { s ->
            val p = s.split(':')
            p.getOrNull(0)?.toIntOrNull()?.let { Slot(it, p.getOrNull(1) != "0") }
        }
        return if (parsed == null || parsed.size != 3) DEFAULT.map { Slot(it, true) } else parsed
    }

    fun save(ctx: Context, on: Boolean, slots: List<Slot>) {
        prefs(ctx).edit()
            .putBoolean("rem_on", on)
            .putString("rem_slots", slots.joinToString(",") { "${it.minute}:${if (it.on) 1 else 0}" })
            .apply()
        schedule(ctx)
    }

    fun hhmm(m: Int) = "%02d:%02d".format(m / 60, m % 60)

    private fun pending(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, NOTIF_ID, Intent(ctx, LugatReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Seçili saatlerden bir sonrakine alarm kurar. */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = pending(ctx)
        am.cancel(pi)
        if (!enabled(ctx)) return
        val mins = slots(ctx).filter { it.on }.map { it.minute }
        if (mins.isEmpty()) return
        val now = System.currentTimeMillis() + 5_000
        val next = (0..1).flatMap { day ->
            mins.map { m ->
                Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, m / 60); set(Calendar.MINUTE, m % 60)
                    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                    add(Calendar.DAY_OF_MONTH, day)
                }.timeInMillis
            }
        }.filter { it > now }.min()
        val exactOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        try {
            if (exactOk) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
        }
    }

    fun show(ctx: Context) {
        val n = Lugat.dueCount(ctx)
        if (n == 0) return
        Reminders.ensureChannel(ctx)
        if (!Reminders.canNotify(ctx)) return
        val open = PendingIntent.getActivity(
            ctx, NOTIF_ID,
            Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(Brief.EXTRA_TAB, 3)
                .putExtra(EXTRA_OPEN, true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val words = Lugat.due(Lugat.load(ctx)).take(3).joinToString(", ") { it.word }
        val notif = NotificationCompat.Builder(ctx, Reminders.CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("📚 $n kelime tekrar bekliyor")
            .setContentText(words + if (n > 3) "…" else "")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(NOTIF_ID, notif)
        } catch (e: SecurityException) {
        }
    }
}

class LugatReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        LugatReminder.show(ctx)
        LugatReminder.schedule(ctx)
    }
}
