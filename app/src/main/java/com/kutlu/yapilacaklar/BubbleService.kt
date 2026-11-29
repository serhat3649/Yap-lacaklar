package com.kutlu.yapilacaklar

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import kotlin.math.abs

/**
 * Okuma programının üstünde duran 📚 balonu.
 * Kelime kopyalanıp balona dokunulunca pano okunur; lügatta varsa kart anında eklenir.
 */
class BubbleService : Service() {

    companion object {
        private const val CHANNEL = "bubble"
        private const val NOTIF_ID = 777200
        private const val ACTION_STOP = "com.kutlu.yapilacaklar.BUBBLE_STOP"
        var running by mutableStateOf(false)
            private set

        fun start(ctx: Context) {
            if (!Settings.canDrawOverlays(ctx)) return
            val i = Intent(ctx, BubbleService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, BubbleService::class.java))

        /** Ayarlar açık ve izinler tamamsa başlatır, değilse durdurur. */
        fun apply(ctx: Context) {
            if (BubbleSettings.ready(ctx)) start(ctx) else stop(ctx)
        }
    }

    private lateinit var wm: WindowManager
    private var bubble: View? = null
    private var panel: View? = null
    private val ui = Handler(Looper.getMainLooper())
    private val panelUi = Handler(Looper.getMainLooper())
    private var lastFg: String? = null

    /** Önde hangi program varsa ona göre balonu gösterir/gizler. */
    private val tick = object : Runnable {
        override fun run() {
            if (getSystemService(PowerManager::class.java).isInteractive) {
                currentApp()?.let { lastFg = it }
                val show = lastFg != null && lastFg in BubbleSettings.pkgs(this@BubbleService)
                bubble?.visibility = if (show) View.VISIBLE else View.GONE
                if (!show) closePanel()
            }
            ui.postDelayed(this, 1500)
        }
    }

    @Suppress("DEPRECATION")
    private fun currentApp(): String? {
        val usm = getSystemService(UsageStatsManager::class.java) ?: return null
        val now = System.currentTimeMillis()
        val ev = usm.queryEvents(now - if (lastFg == null) 3_600_000L else 10_000L, now) ?: return null
        val e = UsageEvents.Event()
        var last: String? = null
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) last = e.packageName
        }
        return last
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val prefs by lazy { getSharedPreferences("lugat", Context.MODE_PRIVATE) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        startInForeground()
        if (bubble == null) { showBubble(); ui.post(tick) }
        running = true
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        ui.removeCallbacksAndMessages(null)
        closePanel()
        bubble?.let { runCatching { wm.removeView(it) } }
        bubble = null
        super.onDestroy()
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Lügat balonu", NotificationManager.IMPORTANCE_MIN))
        }
        val stop = PendingIntent.getService(
            this, NOTIF_ID, Intent(this, BubbleService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("📚 Lügat balonu hazır")
            .setContentText("Seçtiğin okuma programında görünür. Kelimeyi kopyala, balona dokun.")
            .setOngoing(true)
            .addAction(0, "Kapat", stop)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIF_ID, n)
    }

    // ---------------- balon ----------------

    @SuppressLint("ClickableViewAccessibility")
    private fun showBubble() {
        wm = getSystemService(WindowManager::class.java)
        val size = dp(52)
        val v = TextView(this).apply {
            text = "📚"
            textSize = 22f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xE61F4E79.toInt()) }
            elevation = dp(6).toFloat()
            visibility = View.GONE
        }
        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("bubble_x", resources.displayMetrics.widthPixels - size - dp(8))
            y = prefs.getInt("bubble_y", resources.displayMetrics.heightPixels / 3)
        }
        var sx = 0f; var sy = 0f; var px = 0; var py = 0; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; px = lp.x; py = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - sx; val dy = e.rawY - sy
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    if (moved) { lp.x = px + dx.toInt(); lp.y = py + dy.toInt(); wm.updateViewLayout(v, lp) }
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) prefs.edit().putInt("bubble_x", lp.x).putInt("bubble_y", lp.y).apply()
                    else openPanel()
                }
            }
            true
        }
        wm.addView(v, lp)
        bubble = v
    }

    // ---------------- panel ----------------

    /** Odak alınca panoyu okuyabilmek için odak değişimini bildiren kutu. */
    private class FocusBox(ctx: Context, val onFocus: () -> Unit) : LinearLayout(ctx) {
        private var done = false
        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            super.onWindowFocusChanged(hasWindowFocus)
            if (hasWindowFocus && !done) { done = true; onFocus() }
        }
    }

    private fun closePanel() {
        panelUi.removeCallbacksAndMessages(null)
        panel?.let { runCatching { wm.removeView(it) } }
        panel = null
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun openPanel() {
        closePanel()
        // Panel odak almadan önce okuma programındaki seçimi yakala
        val selected = Lugat.shortText(LugatAccessibility.selection())
        if (selected == null) LugatAccessibility.copySelection()
        val dark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val fg = if (dark) Color.WHITE else 0xFF1A1F2B.toInt()
        val sub = if (dark) 0xFFB0B8C8.toInt() else 0xFF5D6577.toInt()

        val title = TextView(this).apply { textSize = 20f; setTypeface(Typeface.SERIF, Typeface.BOLD); setTextColor(fg) }
        val body = TextView(this).apply { textSize = 15f; setTextColor(sub); setPadding(0, dp(4), 0, dp(8)) }
        val input = EditText(this).apply {
            hint = "Anlamını yaz"; textSize = 15f; setTextColor(fg); setHintTextColor(sub)
            imeOptions = EditorInfo.IME_ACTION_DONE; isSingleLine = true; visibility = View.GONE
        }
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }

        val box = FocusBox(this) { onPanelFocus(selected, title, body, input, buttons) }.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(if (dark) 0xFF1A1F25.toInt() else Color.WHITE)
                setStroke(dp(1), 0xFFB8862B.toInt())
            }
            elevation = dp(10).toFloat()
            addView(title); addView(body); addView(input); addView(buttons)
            setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE) closePanel(); false }
        }
        title.text = "📚 Lügat"
        body.text = "Pano okunuyor…"

        val lp = WindowManager.LayoutParams(
            resources.displayMetrics.widthPixels - dp(32),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(90)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        wm.addView(box, lp)
        panel = box
    }

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        setOnClickListener { onClick() }
    }

    private fun onPanelFocus(selected: String?, title: TextView, body: TextView, input: EditText, buttons: LinearLayout) {
        val word = selected ?: Lugat.clipText(this)
        if (word == null) {
            title.text = "📚 Lügat"
            body.text = if (LugatAccessibility.enabled(this))
                "Seçili kelimeyi okuyamadım. Kelimeyi seç (en fazla 6 kelime) ya da Kopyala de, sonra balona dokun."
            else "Seçili kelimeyi okuyabilmem için Lügat → 🫧 balon ayarından \"Seçili kelimeyi okuma\" iznini aç. Şimdilik Kopyala ile de olur."
            buttons.addView(button("Tamam") { closePanel() })
            return
        }
        title.text = word
        Lugat.find(this, word)?.let { c ->
            body.text = "Zaten kartında: ${c.meaning}"
            buttons.addView(button("Tamam") { closePanel() })
            panelUi.postDelayed({ closePanel() }, 4000)
            return
        }
        val meaning = Lugat.lookup(this, word)
        if (meaning != null) {
            val card = WordCard(word = word, meaning = meaning, book = Lugat.currentBook(this))
            Lugat.addCard(this, card)
            body.text = "✓ Eklendi — $meaning"
            buttons.addView(button("Geri al") { Lugat.removeCard(this, card.id); closePanel() })
            buttons.addView(button("Tamam") { closePanel() })
            panelUi.postDelayed({ closePanel() }, 4000)
            return
        }
        // Lügatta yok: anlamı yaz ya da asistana sor
        body.text = "Lügatta yok."
        input.visibility = View.VISIBLE
        fun add() {
            val m = input.text.toString().trim()
            if (m.isEmpty()) return
            Lugat.learn(this, word, m)
            Lugat.addCard(this, WordCard(word = word, meaning = m, book = Lugat.currentBook(this)))
            closePanel()
        }
        input.setOnEditorActionListener { _, _, _ -> add(); true }
        if (Lugat.hasAssistant(this)) buttons.addView(button("🤖 Asistana sor") {
            body.text = "Asistana soruluyor…"
            Thread {
                val r = runCatching { Lugat.askAssistant(applicationContext, word, "") }
                panelUi.post {
                    r.onSuccess { input.setText(it); body.text = "Asistanın cevabı — düzeltebilirsin." }
                        .onFailure { body.text = it.message ?: "Asistana ulaşılamadı." }
                }
            }.start()
        })
        buttons.addView(button("Ekle") { add() })
        buttons.addView(button("Kapat") { closePanel() })
    }
}

/** Balon ayarları: açık mı, hangi okuma programlarında görünsün, izinler. */
object BubbleSettings {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("lugat", Context.MODE_PRIVATE)

    fun on(ctx: Context) = prefs(ctx).getBoolean("bubble_on", false)
    fun pkgs(ctx: Context): Set<String> = prefs(ctx).getStringSet("bubble_pkgs", emptySet()) ?: emptySet()

    fun save(ctx: Context, on: Boolean, pkgs: Set<String>) {
        prefs(ctx).edit().putBoolean("bubble_on", on).putStringSet("bubble_pkgs", HashSet(pkgs)).apply()
    }

    fun canOverlay(ctx: Context) = Settings.canDrawOverlays(ctx)

    @Suppress("DEPRECATION")
    fun canUsage(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun ready(ctx: Context) = on(ctx) && pkgs(ctx).isNotEmpty() && canOverlay(ctx) && canUsage(ctx)

    /** Telefondaki uygulamalar (ad, paket); Risale/Nur geçenler başta. */
    fun apps(ctx: Context): List<Pair<String, String>> {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(i, 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            .filter { it.second != ctx.packageName }
            .distinctBy { it.second }
            .sortedWith(compareBy<Pair<String, String>>({ !isRisale(it.first) }, { it.first.lowercase() }))
    }

    fun isRisale(label: String): Boolean {
        val l = label.lowercase()
        return "risale" in l || "nur" in l || "söz" in l || "lem'a" in l || "mektubat" in l
    }
}
