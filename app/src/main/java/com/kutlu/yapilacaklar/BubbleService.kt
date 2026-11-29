package com.kutlu.yapilacaklar

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.math.abs

/**
 * Okuma programının üstünde duran 📚 balonu.
 * Dokununca ekrandaki sayfa telefonda okunur; kelimeye dokununca lügat kartı eklenir.
 * Ekran görüntüsü için okuma oturumu başında bir kez "ekran paylaşımı" izni istenir.
 */
class BubbleService : Service() {

    companion object {
        private const val CHANNEL = "bubble"
        private const val NOTIF_ID = 777200
        private const val ACTION_STOP = "com.kutlu.yapilacaklar.BUBBLE_STOP"
        const val ACTION_PROJ = "com.kutlu.yapilacaklar.BUBBLE_PROJ"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"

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
    private var hiddenSince = 0L

    // ekran yakalama
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var held: Image? = null
    private val lock = Any()
    private val imgThread = HandlerThread("lugat-ekran").apply { start() }
    private val imgUi = Handler(imgThread.looper)
    private var captureWhenReady = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val prefs by lazy { getSharedPreferences("lugat", Context.MODE_PRIVATE) }

    /** Önde hangi program varsa ona göre balonu gösterir/gizler; programdan çıkınca ekran paylaşımını bitirir. */
    private val tick = object : Runnable {
        override fun run() {
            if (getSystemService(PowerManager::class.java).isInteractive) {
                currentApp()?.let { lastFg = it }
                val show = lastFg != null && lastFg in BubbleSettings.pkgs(this@BubbleService)
                bubble?.visibility = if (show) View.VISIBLE else View.GONE
                if (show) hiddenSince = 0L
                else {
                    closePanel()
                    // İzin penceresi gibi kısa geçişlerde paylaşımı kesme; programdan gerçekten çıkınca bitir
                    if (hiddenSince == 0L) hiddenSince = System.currentTimeMillis()
                    else if (System.currentTimeMillis() - hiddenSince > 30_000) stopProjection()
                }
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
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND && e.packageName != packageName) last = e.packageName
        }
        return last
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_PROJ -> {
                startInForeground(withProjection = true)
                val code = intent.getIntExtra(EXTRA_CODE, 0)
                @Suppress("DEPRECATION")
                val data: Intent? = intent.getParcelableExtra(EXTRA_DATA)
                if (code == Activity.RESULT_OK && data != null) startProjection(code, data)
                else showMessage("Ekran paylaşımına izin verilmedi. Kelimeleri okuyabilmem için izin gerekiyor.")
                return START_STICKY
            }
        }
        startInForeground(withProjection = projection != null)
        if (bubble == null) { showBubble(); ui.post(tick) }
        running = true
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        ui.removeCallbacksAndMessages(null)
        closePanel()
        stopProjection()
        imgThread.quitSafely()
        bubble?.let { runCatching { wm.removeView(it) } }
        bubble = null
        super.onDestroy()
    }

    private fun startInForeground(withProjection: Boolean) {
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
            .setContentText("Okuma programında balona dokun, bilmediğin kelimeye dokun.")
            .setOngoing(true)
            .addAction(0, "Kapat", stop)
            .build()
        when {
            Build.VERSION.SDK_INT >= 34 -> startForeground(NOTIF_ID, n,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                    (if (withProjection) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0))
            Build.VERSION.SDK_INT >= 29 && withProjection ->
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            else -> startForeground(NOTIF_ID, n)
        }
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
                    else onBubbleTap()
                }
            }
            true
        }
        wm.addView(v, lp)
        bubble = v
    }

    private fun onBubbleTap() {
        if (panel != null) { closePanel(); return }
        if (projection == null) {
            // Okuma oturumunda bir kez ekran paylaşımı izni
            startActivity(Intent(this, ProjectionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        capture()
    }

    // ---------------- ekran yakalama ----------------

    @Suppress("DEPRECATION")
    private fun startProjection(code: Int, data: Intent) {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = runCatching { mpm.getMediaProjection(code, data) }.getOrNull()
        if (mp == null) { showMessage("Ekran paylaşımı başlatılamadı."); return }
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { ui.post { releaseCapture() } }
        }, ui)
        val dm = DisplayMetrics().also { wm.defaultDisplay.getRealMetrics(it) }
        val r = ImageReader.newInstance(dm.widthPixels, dm.heightPixels, PixelFormat.RGBA_8888, 3)
        r.setOnImageAvailableListener({ rd ->
            val img = runCatching { rd.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            synchronized(lock) { held?.close(); held = img }
            if (captureWhenReady) { captureWhenReady = false; ui.postDelayed({ capture() }, 150) }
        }, imgUi)
        reader = r
        display = mp.createVirtualDisplay(
            "lugat-ekran", dm.widthPixels, dm.heightPixels, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null,
        )
        // İzin penceresi kapanıp sayfa yeniden çizilince ilk okuma
        captureWhenReady = true
    }

    private fun releaseCapture() {
        display?.release(); display = null
        synchronized(lock) { held?.close(); held = null }
        reader?.close(); reader = null
        projection = null
        if (running) startInForeground(withProjection = false)
    }

    private fun stopProjection() {
        val p = projection ?: return
        runCatching { p.stop() }
        releaseCapture()
    }

    private fun heldBitmap(): Bitmap? = synchronized(lock) {
        val img = held ?: return null
        val plane = img.planes[0]
        val w = img.width; val h = img.height
        val rowPad = plane.rowStride - plane.pixelStride * w
        val full = Bitmap.createBitmap(w + rowPad / plane.pixelStride, h, Bitmap.Config.ARGB_8888)
        plane.buffer.rewind()
        full.copyPixelsFromBuffer(plane.buffer)
        if (full.width == w) full else Bitmap.createBitmap(full, 0, 0, w, h)
    }

    private fun capture() {
        val bmp = heldBitmap()
        if (bmp == null) { captureWhenReady = true; return }
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            .process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { r ->
                val paras = r.textBlocks.map { b -> b.lines.flatMap { l -> l.elements.map { it.text } } }
                    .filter { it.isNotEmpty() }
                if (paras.isEmpty()) showMessage("Ekranda okunacak metin bulamadım.") else showWords(paras)
            }
            .addOnFailureListener { showMessage("Sayfa okunamadı.") }
    }

    // ---------------- panel ----------------

    private fun closePanel() {
        panelUi.removeCallbacksAndMessages(null)
        panel?.let { runCatching { wm.removeView(it) } }
        panel = null
    }

    private val dark get() = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES
    private val fg get() = if (dark) Color.WHITE else 0xFF1A1F2B.toInt()
    private val sub get() = if (dark) 0xFFB0B8C8.toInt() else 0xFF5D6577.toInt()

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        setOnClickListener { onClick() }
    }

    /** Panel kutusu; odaklanabilir olduğu için içine anlam yazılabilir. */
    @SuppressLint("ClickableViewAccessibility")
    private fun showPanel(content: LinearLayout) {
        closePanel()
        content.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(10), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(if (dark) 0xFF1A1F25.toInt() else Color.WHITE)
                setStroke(dp(1), 0xFFB8862B.toInt())
            }
            elevation = dp(10).toFloat()
            setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE) closePanel(); false }
        }
        val lp = WindowManager.LayoutParams(
            resources.displayMetrics.widthPixels - dp(24),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(24)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        wm.addView(content, lp)
        panel = content
    }

    private fun showMessage(msg: String) {
        val box = LinearLayout(this)
        box.addView(TextView(this).apply { text = "📚 Lügat"; textSize = 18f; setTypeface(Typeface.SERIF, Typeface.BOLD); setTextColor(fg) })
        box.addView(TextView(this).apply { text = msg; textSize = 15f; setTextColor(sub); setPadding(0, dp(4), 0, dp(6)) })
        box.addView(LinearLayout(this).apply { gravity = Gravity.END; addView(button("Tamam") { closePanel() }) })
        showPanel(box)
    }

    /** Ekrandaki kelimeler; dokunulan kelime lügatta varsa anında kart olur, tekrar dokununca geri alınır. */
    private fun showWords(paras: List<List<String>>) {
        val known = Lugat.load(this).map { Lugat.norm(it.word) }.toMutableSet()
        val added = HashMap<String, String>() // norm → kart id (bu panelde eklenenler)
        val pending = HashSet<String>() // asistana sorulmakta olanlar
        val book = Lugat.currentBook(this)
        val ssb = SpannableStringBuilder()
        val pageView = TextView(this).apply {
            textSize = 18f; setTextColor(fg); typeface = Typeface.SERIF
            setLineSpacing(dp(4).toFloat(), 1f)
            movementMethod = LinkMovementMethod.getInstance()
            highlightColor = Color.TRANSPARENT
        }
        val status = TextView(this).apply { textSize = 15f; setTextColor(sub); setPadding(0, dp(8), 0, dp(4)) }
        val input = EditText(this).apply {
            hint = "Anlamını yaz"; textSize = 15f; setTextColor(fg); setHintTextColor(sub)
            imeOptions = EditorInfo.IME_ACTION_DONE; isSingleLine = true; visibility = View.GONE
        }
        val actions = LinearLayout(this).apply { gravity = Gravity.END }
        val bg = 0x552F9E6A
        val waitBg = 0x55B8862B
        val dictColor = 0xFF3B7DD8.toInt()
        val cardColor = 0xFF2F9E6A.toInt()

        lateinit var typeWord: () -> Unit

        fun resetActions() {
            actions.removeAllViews(); input.visibility = View.GONE; input.setText(""); input.hint = "Anlamını yaz"
            actions.addView(button("✍️ Kelime yaz") { typeWord() })
            actions.addView(button("Kapat") { closePanel() })
        }

        /** start/end -1 ise kelime elle yazılmıştır, sayfada işaretlenmez. */
        fun onWord(raw: String, start: Int, end: Int, sentence: String) {
            val w = Lugat.clean(raw)
            if (w.length < 2) return
            val n = Lugat.norm(w)
            resetActions()
            added[n]?.let { id ->
                Lugat.removeCard(this, id); added.remove(n); known.remove(n)
                if (start >= 0) ssb.getSpans(start, end, BackgroundColorSpan::class.java).forEach { ssb.removeSpan(it) }
                pageView.text = ssb
                status.text = "↩ $w geri alındı"
                return
            }
            if (n in known) {
                status.text = "$w zaten kartında: " + (Lugat.find(this, w)?.meaning ?: "")
                return
            }
            fun add(meaning: String) {
                val c = WordCard(word = w, meaning = meaning, sentence = Lugat.sentenceOf(sentence, w), book = book)
                Lugat.addCard(this, c)
                added[n] = c.id; known.add(n)
                if (start >= 0) {
                    ssb.setSpan(BackgroundColorSpan(bg), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    pageView.text = ssb
                }
                status.text = if (start >= 0) "✓ $w: $meaning   (geri almak için tekrar dokun)" else "✓ $w: $meaning"
                resetActions()
            }
            val meaning = Lugat.lookup(this, w)
            if (meaning != null) { add(meaning); return }

            // Lügatta yok: anlamı elle yazma (asistan yoksa ya da cevap alınamazsa)
            fun typeMeaning(msg: String) {
                status.text = msg
                input.visibility = View.VISIBLE
                actions.removeAllViews()
                fun addTyped() {
                    val m = input.text.toString().trim()
                    if (m.isEmpty()) return
                    Lugat.learn(this, w, m)
                    add(m)
                }
                input.setOnEditorActionListener { _, _, _ -> addTyped(); true }
                actions.addView(button("Ekle") { addTyped() })
                actions.addView(button("Vazgeç") { resetActions(); status.text = "" })
            }
            if (!Lugat.hasAssistant(this)) { typeMeaning("$w lügatta yok — anlamını yaz"); return }

            // Asistan anlamı bulup kartı kendisi ekler; panel kapansa da eklenir
            if (!pending.add(n)) return
            if (start >= 0) { ssb.setSpan(BackgroundColorSpan(waitBg), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); pageView.text = ssb }
            status.text = "🤖 $w asistana soruluyor…"
            Thread {
                val r = runCatching { Lugat.askAssistant(applicationContext, w, Lugat.sentenceOf(sentence, w)) }
                ui.post {
                    pending.remove(n)
                    if (start >= 0) { ssb.getSpans(start, end, BackgroundColorSpan::class.java).forEach { ssb.removeSpan(it) }; pageView.text = ssb }
                    r.onSuccess { m -> Lugat.learn(this, w, m); add(m) }
                        .onFailure { e -> typeMeaning("$w: ${e.message ?: "asistana ulaşılamadı"} — anlamını yaz") }
                }
            }.start()
        }

        val pageText = paras.joinToString(" ") { it.joinToString(" ") }
        typeWord = {
            resetActions()
            actions.removeAllViews()
            status.text = "Seçemediğin kelimeyi ya da ibareyi yaz"
            input.hint = "Kelime"; input.visibility = View.VISIBLE
            fun find() {
                val w = input.text.toString().trim()
                if (w.isNotEmpty()) { input.setText(""); onWord(w, -1, -1, pageText) }
            }
            input.setOnEditorActionListener { _, _, _ -> find(); true }
            actions.addView(button("Bul") { find() })
            actions.addView(button("Vazgeç") { resetActions(); status.text = "" })
        }

        paras.forEachIndexed { pi, words ->
            if (pi > 0) ssb.append("\n\n")
            val sentence = words.joinToString(" ")
            words.forEachIndexed { wi, word ->
                if (wi > 0) ssb.append(' ')
                val s = ssb.length
                ssb.append(word)
                val e = ssb.length
                val n = Lugat.norm(Lugat.clean(word))
                when {
                    n in known -> ssb.setSpan(ForegroundColorSpan(cardColor), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    Lugat.inDict(this, word) -> ssb.setSpan(ForegroundColorSpan(dictColor), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                ssb.setSpan(object : ClickableSpan() {
                    override fun onClick(v: View) = onWord(word, s, e, sentence)
                    override fun updateDrawState(ds: TextPaint) { ds.isUnderlineText = false }
                }, s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        pageView.text = ssb

        val box = LinearLayout(this)
        box.addView(TextView(this).apply {
            text = "Bilmediğin kelimeye dokun · mavi: lügatta var · yeşil: kartında · diğerlerini asistan bulur"
            textSize = 12f; setTextColor(sub)
        })
        box.addView(ScrollView(this).apply {
            addView(pageView)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.45f).toInt())
        })
        box.addView(status)
        box.addView(input)
        box.addView(actions)
        resetActions()
        showPanel(box)
    }
}

/** Ekran paylaşımı iznini isteyen görünmez ekran. */
class ProjectionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mpm = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), 1)
    }

    @Deprecated("Activity sonuç API'si")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        startService(
            Intent(this, BubbleService::class.java)
                .setAction(BubbleService.ACTION_PROJ)
                .putExtra(BubbleService.EXTRA_CODE, resultCode)
                .putExtra(BubbleService.EXTRA_DATA, data)
        )
        finish()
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
