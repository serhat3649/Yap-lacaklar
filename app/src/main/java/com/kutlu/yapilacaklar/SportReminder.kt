package com.kutlu.yapilacaklar

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private const val ACTION_MORNING = "com.kutlu.yapilacaklar.SPORT_MORNING"
private const val ACTION_EVENING = "com.kutlu.yapilacaklar.SPORT_EVENING"
private const val ACTION_DONE = "com.kutlu.yapilacaklar.SPORT_DONE"
private const val ACTION_REST = "com.kutlu.yapilacaklar.SPORT_REST"
private const val EXTRA_DAY = "day"
private const val EXTRA_EXERCISE = "exercise"
private const val NOTIF_SPORT = 777200
private const val NOTIF_REST = 777201
private const val NOTIF_NEXT = 777202

private fun broadcast(ctx: Context, action: String, day: String? = null, exercise: String? = null): PendingIntent = PendingIntent.getBroadcast(
    ctx, NOTIF_SPORT,
    Intent(ctx, SportReceiver::class.java).setAction(action).putExtra(EXTRA_DAY, day).putExtra(EXTRA_EXERCISE, exercise),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
)

private fun openSport(ctx: Context): PendingIntent = PendingIntent.getActivity(
    ctx, NOTIF_SPORT,
    Intent(ctx, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(Brief.EXTRA_TAB, 5),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
)

private fun notify(ctx: Context, id: Int, n: NotificationCompat.Builder) {
    if (!Reminders.canNotify(ctx)) return
    try {
        NotificationManagerCompat.from(ctx).notify(id, n.build())
    } catch (e: SecurityException) {
        // izin yoksa sessizce geç
    }
}

/** Salon ve yürüyüş günlerinde sabah, pazarları tartılmayı da hatırlatır; akşam hâlâ işaretlenmediyse bir kez daha sorar. */
object SportReminder {
    /** Saatler gün içi dakika olarak tutulur. */
    data class Settings(val on: Boolean, val morning: Int, val evening: Int)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sport", Context.MODE_PRIVATE)

    fun load(ctx: Context) = prefs(ctx).let {
        Settings(it.getBoolean("rem_on", true), it.getInt("rem_morning", 7 * 60), it.getInt("rem_evening", 20 * 60))
    }

    fun save(ctx: Context, s: Settings) {
        prefs(ctx).edit().putBoolean("rem_on", s.on).putInt("rem_morning", s.morning).putInt("rem_evening", s.evening).apply()
        schedule(ctx)
    }

    fun schedule(ctx: Context) {
        val s = load(ctx)
        listOf(ACTION_MORNING to s.morning, ACTION_EVENING to s.evening).forEach { (action, minute) ->
            val pi = broadcast(ctx, action)
            if (s.on) Reminders.alarmAt(ctx, next(minute), pi) else Reminders.cancel(ctx, pi)
        }
    }

    private fun next(minute: Int): Long {
        val now = LocalDateTime.now()
        val today = now.toLocalDate().atTime(LocalTime.of(minute / 60, minute % 60))
        val at = if (today.isAfter(now.plusSeconds(5))) today else today.plusDays(1)
        return at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    fun show(ctx: Context, evening: Boolean) {
        val day = LocalDate.now()
        val plan = SportStore.loadPlan(ctx).day(day) ?: return
        val sport = plan.kind != SportKind.REST && day.toString() !in SportStore.loadDone(ctx)
        // Pazar sabahı, o gün kilo girilmediyse tartılma da hatırlatılır
        val weigh = !evening && day.dayOfWeek == DayOfWeek.SUNDAY && SportStore.loadBody(ctx).none { it.date == day.toString() }
        if (!sport && !weigh) return
        val text = listOfNotNull(
            "Aç karnına tartıl, belini ölç ve İlerleme'ye yaz.".takeIf { weigh }, plan.title.takeIf { sport },
        ).joinToString("\n")
        Reminders.ensureChannel(ctx)
        val n = NotificationCompat.Builder(ctx, Reminders.CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(
                when {
                    weigh -> "⚖️ Bugün tartılma günü"
                    evening -> "🏋️ Bugünkü sporu yaptın mı?"
                    else -> "🏋️ Bugün spor var"
                }
            )
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openSport(ctx))
        if (sport) n.addAction(0, "Spor yapıldı", broadcast(ctx, ACTION_DONE, day.toString()))
        notify(ctx, NOTIF_SPORT, n)
    }
}

/**
 * Antrenman sayacı: setler arası dinlenme veya plank gibi hareketlerde tutma süresi.
 * Dinlenme başlarken ve bitince sıradaki seti bildirir; bildirimler akıllı saatten de takip edilir.
 */
object SportTimer {
    private const val CHANNEL = "rest"

    /** Tutmaya başlamadan önce yerini alma süresi. */
    private const val PREPARE_MS = 5_000L

    /** Çalışan sayaç. [hold]: tutulan hareket, null ise dinlenme; [day]: kaydın yazılacağı gün. */
    data class Run(val startAt: Long, val endAt: Long, val hold: String?, val day: String)

    var run by mutableStateOf<Run?>(null)

    fun start(ctx: Context, seconds: Int, hold: String? = null) {
        clear(ctx)
        val startAt = System.currentTimeMillis() + if (hold == null) 0L else PREPARE_MS
        val r = Run(startAt, startAt + seconds * 1000L, hold, TrackStore.dayKey())
        run = r
        Reminders.alarmAt(ctx, r.endAt, broadcast(ctx, ACTION_REST, exercise = hold))
        if (hold == null) post(ctx, NOTIF_NEXT, "Dinlen: $seconds sn", "Sonra: " + (SportSession.step(ctx)?.let { "${it.title} · ${it.detail}" } ?: "kardiyo"))
    }

    fun stop(ctx: Context) {
        run = null
        Reminders.cancel(ctx, broadcast(ctx, ACTION_REST))
        clear(ctx)
    }

    private fun clear(ctx: Context) = NotificationManagerCompat.from(ctx).run { cancel(NOTIF_NEXT); cancel(NOTIF_REST) }

    /** Süre dolunca çağrılır. */
    fun show(ctx: Context, hold: String?) {
        clear(ctx)
        val step = SportSession.step(ctx)
        when {
            hold != null -> post(ctx, NOTIF_REST, "$hold: süre doldu", "Bırak ve dinlen 💪")
            step != null -> post(ctx, NOTIF_REST, step.title, "Başla: ${step.detail}")
            else -> post(ctx, NOTIF_REST, "Ağırlıklar bitti 💪", "Sırada kardiyo var")
        }
    }

    private fun post(ctx: Context, id: Int, title: String, text: String) {
        val channel = NotificationChannel(CHANNEL, "Antrenman sayacı", NotificationManager.IMPORTANCE_HIGH)
        channel.enableVibration(true)
        channel.vibrationPattern = longArrayOf(0, 500, 200, 500)
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        notify(
            ctx, id,
            NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(title)
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setTimeoutAfter(5 * 60_000L)
                .setContentIntent(openSport(ctx))
        )
    }
}

class SportReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            ACTION_MORNING, ACTION_EVENING -> {
                SportReminder.show(ctx, evening = intent.action == ACTION_EVENING)
                SportReminder.schedule(ctx)
            }
            ACTION_DONE -> {
                SportStore.setDone(ctx, intent.getStringExtra(EXTRA_DAY) ?: return, true)
                SportNav.version++
                NotificationManagerCompat.from(ctx).cancel(NOTIF_SPORT)
            }
            ACTION_REST -> SportTimer.show(ctx, intent.getStringExtra(EXTRA_EXERCISE))
        }
    }
}
