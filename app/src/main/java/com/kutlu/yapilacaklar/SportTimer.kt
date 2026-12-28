package com.kutlu.yapilacaklar

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject
import java.time.LocalDate

/**
 * Antrenman sayacı: setler arası dinlenme veya plank gibi hareketlerde tutma süresi.
 * Bildirim panelinde sıradaki seti, geri sayımı ve düğmeleri gösteren sabit bir kart tutar;
 * süre başlarken ve dolunca ayrıca kısa uyarı gönderir (akıllı saate yansıyan budur).
 */
object SportTimer {
    val REST_SECONDS = listOf(60, 75, 90)

    private const val ACTION = "com.kutlu.yapilacaklar.TIMER_"
    private const val ACTION_EXPIRE = ACTION + "EXPIRE"
    private const val ACTION_STOP = ACTION + "STOP"
    private const val ACTION_HOLD = ACTION + "HOLD"
    private const val ACTION_REST = ACTION + "REST_"

    private const val CHANNEL_CARD = "training"
    private const val CHANNEL_ALERT = "rest"
    private const val NOTIF_CARD = 777201
    private const val NOTIF_ALERT = 777202

    /** Tutmaya başlamadan önce yerini alma süresi. */
    private const val PREPARE_MS = 5_000L
    private const val CARD_TIMEOUT_MS = 3 * 60 * 60_000L
    private const val ALERT_TIMEOUT_MS = 20_000L

    /** Çalışan sayaç. [hold]: tutulan hareket, null ise dinlenme; [day]: kaydın yazılacağı gün. */
    data class Run(val startAt: Long, val endAt: Long, val hold: String?, val day: String)

    /** Ekranın izlediği sayaç; kalıcı kopyası uygulama kapansa da sürenin işlenmesini sağlar. */
    var run by mutableStateOf<Run?>(null)
        private set

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sport", Context.MODE_PRIVATE)

    private fun load(ctx: Context): Run? = run ?: prefs(ctx).getString("timer", null)?.let { text ->
        JSONObject(text).let { Run(it.getLong("start"), it.getLong("end"), it.optString("hold").ifBlank { null }, it.getString("day")) }
    }

    private fun set(ctx: Context, r: Run?) {
        run = r
        val text = r?.let { JSONObject().put("start", it.startAt).put("end", it.endAt).put("hold", it.hold ?: "").put("day", it.day).toString() }
        prefs(ctx).edit().putString("timer", text).apply()
    }

    private fun exercises(ctx: Context) = SportStore.loadPlan(ctx).day(LocalDate.now())?.exercises.orEmpty()

    /** Biten seti sayar ve dinlenmeyi başlatır. */
    fun rest(ctx: Context, seconds: Int) {
        SportSession.save(ctx, SportSession.load(ctx).rested(exercises(ctx)))
        start(ctx, seconds, null)
        val next = SportSession.step(ctx)?.let { "${it.title} · ${it.detail}" } ?: "kardiyo"
        alert(ctx, "Dinlen: $seconds sn", "Sonra: $next")
    }

    /** Süreli hareketi başlatır. */
    fun hold(ctx: Context, exercise: String, seconds: Int) = start(ctx, seconds, exercise)

    private fun start(ctx: Context, seconds: Int, hold: String?) {
        val startAt = System.currentTimeMillis() + if (hold == null) 0L else PREPARE_MS
        val r = Run(startAt, startAt + seconds * 1000L, hold, TrackStore.dayKey())
        set(ctx, r)
        Reminders.alarmAt(ctx, r.endAt, sportBroadcast(ctx, ACTION_EXPIRE))
        changed(ctx)
    }

    /** Süre dolmadan bırakır; tutulan süre kaydedilir. */
    fun stop(ctx: Context) {
        val r = load(ctx) ?: return
        clear(ctx)
        record(ctx, r, System.currentTimeMillis())
        changed(ctx)
    }

    /** Süre dolunca hem alarmdan hem açık ekrandan çağrılır; ilk çağrı işler. */
    fun expire(ctx: Context) {
        val r = load(ctx) ?: return
        clear(ctx)
        record(ctx, r, r.endAt)
        changed(ctx)
        val step = SportSession.step(ctx)
        when {
            r.hold != null -> alert(ctx, "${r.hold}: süre doldu", "Bırak ve dinlen 💪")
            step != null -> alert(ctx, step.title, "Başla: ${step.detail}")
            else -> alert(ctx, "Ağırlıklar bitti 💪", "Sırada kardiyo var")
        }
    }

    private fun clear(ctx: Context) {
        set(ctx, null)
        Reminders.cancel(ctx, sportBroadcast(ctx, ACTION_EXPIRE))
        NotificationManagerCompat.from(ctx).cancel(NOTIF_ALERT)
    }

    /** Süreli harekette tutulan saniyeyi seti sayarak günün kaydına ekler. */
    private fun record(ctx: Context, r: Run, until: Long) {
        val seconds = (until - r.startAt) / 1000
        if (r.hold == null || seconds <= 0) return
        val log = SportStore.loadLifts(ctx)[r.day]?.get(r.hold)
        val reps = listOfNotNull(log?.reps?.ifBlank { null }, "$seconds").joinToString("-")
        SportStore.saveLift(ctx, r.day, r.hold, LiftLog(log?.kg ?: 0.0, reps))
        SportSession.save(ctx, SportSession.load(ctx).finished(r.hold).copy(restDue = true))
    }

    private fun changed(ctx: Context) {
        SportNav.version++
        refresh(ctx)
    }

    /** Bildirimdeki düğmeler ve alarm. */
    fun onAction(ctx: Context, action: String) {
        when {
            action == ACTION_EXPIRE -> expire(ctx)
            action == ACTION_STOP -> stop(ctx)
            action == ACTION_HOLD -> SportSession.step(ctx)?.exercise?.let { e -> e.holdSeconds?.let { hold(ctx, e.name, it) } }
            action.startsWith(ACTION_REST) -> rest(ctx, action.removePrefix(ACTION_REST).toInt())
        }
    }

    /** Bildirim kartında ve widget'ta gösterilen durum. [until]: geri sayımın bittiği an. */
    class Card(val title: String, val text: String, val until: Long? = null, val buttons: List<Pair<String, PendingIntent>> = emptyList())

    /** Bugünkü antrenmanın durumu; salon günü değilse veya gün bittiyse null. */
    fun card(ctx: Context): Card? {
        val today = TrackStore.dayKey()
        if (exercises(ctx).isEmpty() || today in SportStore.loadDone(ctx)) return null
        val r = load(ctx)
        val step = SportSession.step(ctx)
        val hold = step?.exercise?.holdSeconds
        fun button(label: String, action: String) = label to sportBroadcast(ctx, action)
        return when {
            r?.hold != null -> Card(r.hold, "Tut, süre dolunca haber veririm", r.endAt, listOf(button("Bıraktım", ACTION_STOP)))
            r != null -> Card(
                "Dinlenme", "Sonra: " + (step?.let { "${it.title} · ${it.detail}" } ?: "kardiyo"), r.endAt,
                listOf(button("Dinlenmeyi bitir", ACTION_STOP)),
            )
            step == null -> Card(
                "Ağırlıklar bitti 💪", "Sırada kardiyo var",
                buttons = listOf("Antrenman bitti" to sportBroadcast(ctx, ACTION_DONE, today)),
            )
            hold != null && !SportSession.load(ctx).restDue -> Card(step.title, step.detail, buttons = listOf(button("$hold sn tut", ACTION_HOLD)))
            else -> Card(
                step.title, "${step.detail} · set bitince dinlen:",
                buttons = REST_SECONDS.map { button("$it sn", ACTION_REST + it) },
            )
        }
    }

    /** Bildirim panelindeki kartı ve ana ekran widget'ını günceller. */
    fun refresh(ctx: Context) {
        run = load(ctx)
        SportWidget.update(ctx)
        val card = card(ctx)
        if (card == null) {
            NotificationManagerCompat.from(ctx).cancel(NOTIF_CARD)
            return
        }
        // Panelin üst bölümünde dursun diye normal önemde, ama sessiz
        channel(ctx, CHANNEL_CARD, "Antrenman kartı", NotificationManager.IMPORTANCE_DEFAULT) { setSound(null, null) }
        val n = NotificationCompat.Builder(ctx, CHANNEL_CARD)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(card.title)
            .setContentText(card.text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setTimeoutAfter(CARD_TIMEOUT_MS)
            .setContentIntent(openSport(ctx))
            .setShowWhen(card.until != null)
        if (card.until != null) n.setWhen(card.until).setUsesChronometer(true).setChronometerCountDown(true)
        card.buttons.forEach { (label, intent) -> n.addAction(0, label, intent) }
        sportNotify(ctx, NOTIF_CARD, n)
    }

    /** Titreşimli kısa uyarı. */
    private fun alert(ctx: Context, title: String, text: String) {
        channel(ctx, CHANNEL_ALERT, "Antrenman uyarıları", NotificationManager.IMPORTANCE_HIGH) {
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 500, 200, 500)
        }
        // Önce silinir ki saat her uyarıyı yeni bildirim olarak alsın
        NotificationManagerCompat.from(ctx).cancel(NOTIF_ALERT)
        sportNotify(
            ctx, NOTIF_ALERT,
            NotificationCompat.Builder(ctx, CHANNEL_ALERT)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(title)
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setTimeoutAfter(ALERT_TIMEOUT_MS)
                .setContentIntent(openSport(ctx))
        )
    }

    private fun channel(ctx: Context, id: String, name: String, importance: Int, setup: NotificationChannel.() -> Unit = {}) =
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(id, name, importance).apply(setup))
}
