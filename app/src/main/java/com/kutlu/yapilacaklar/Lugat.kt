package com.kutlu.yapilacaklar

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import java.util.UUID

/** Lügat kartı: kelime, anlamı, geçtiği cümle, kitabı ve aralıklı tekrar durumu. */
data class WordCard(
    val id: String = UUID.randomUUID().toString(),
    val word: String,
    val meaning: String,
    val sentence: String = "",
    val book: String = "",
    val box: Int = 0,
    val due: Long = System.currentTimeMillis(),
    val added: Long = System.currentTimeMillis(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("word", word); put("meaning", meaning); put("sentence", sentence)
        put("book", book); put("box", box); put("due", due); put("added", added)
    }

    companion object {
        fun fromJson(o: JSONObject) = WordCard(
            id = o.getString("id"),
            word = o.optString("word"),
            meaning = o.optString("meaning"),
            sentence = o.optString("sentence"),
            book = o.optString("book"),
            box = o.optInt("box", 0),
            due = o.optLong("due", 0L),
            added = o.optLong("added", 0L),
        )
    }
}

object Lugat {
    /** Kutulara göre tekrar aralığı (gün). Kutu 1 aynı gün, 4 saat sonra sorulur. */
    val INTERVALS = intArrayOf(0, 0, 1, 3, 7, 15, 30, 60)
    val LABELS = listOf("yeni", "4 sa", "1 g", "3 g", "1 hf", "15 g", "1 ay", "2 ay")
    private const val SAME_DAY_MS = 4 * 3_600_000L
    private const val DAY = 86_400_000L
    private const val PREFS = "lugat"
    private val TR: Locale = Locale.forLanguageTag("tr-TR")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------------- kartlar ----------------

    private fun parseCards(a: JSONArray) = List(a.length()) { WordCard.fromJson(a.getJSONObject(it)) }

    fun load(ctx: Context): List<WordCard> {
        val raw = prefs(ctx).getString("cards", null) ?: return emptyList()
        return try { parseCards(JSONArray(raw)) } catch (e: Exception) { emptyList() }
    }

    fun save(ctx: Context, cards: List<WordCard>) {
        val a = JSONArray()
        cards.forEach { a.put(it.toJson()) }
        prefs(ctx).edit().putString("cards", a.toString()).apply()
    }

    fun loadPage(ctx: Context): String = prefs(ctx).getString("page", "") ?: ""
    fun savePage(ctx: Context, text: String) = prefs(ctx).edit().putString("page", text).apply()

    fun lastClip(ctx: Context) = prefs(ctx).getString("last_clip", "") ?: ""
    fun setLastClip(ctx: Context, v: String) = prefs(ctx).edit().putString("last_clip", v).apply()

    /** Panodaki kısa metin (en fazla 6 kelime, noktalama temizlenmiş); yoksa null. Pencere odaktayken çağrılmalı. */
    fun clipText(ctx: Context): String? {
        val cm = ctx.getSystemService(android.content.ClipboardManager::class.java) ?: return null
        val t = try {
            cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
        } catch (e: Exception) {
            null
        }
        return shortText(t)
    }

    /** Kısa metni (en fazla 6 kelime) temizleyip döner; uzunsa null. */
    fun shortText(raw: String?): String? {
        val t = raw?.let(::clean)
        if (t.isNullOrBlank() || t.length > 80 || t.split(Regex("\\s+")).size > 6) return null
        return t
    }

    /** Panoda yeni ve henüz kart olmayan kısa bir metin varsa döner. */
    fun clipCandidate(ctx: Context, cards: List<WordCard>): String? {
        val t = clipText(ctx) ?: return null
        val n = norm(t)
        if (n.length < 2 || n == lastClip(ctx) || cards.any { norm(it.word) == n }) return null
        return t
    }

    /** Baştaki/sondaki noktalama ve boşlukları atar. */
    fun clean(s: String) = s.trim { !it.isLetter() }

    fun currentBook(ctx: Context): String =
        TrackStore.loadBooks(ctx).filter { !it.done }.maxByOrNull { it.started }?.title ?: ""

    fun find(ctx: Context, word: String): WordCard? = norm(word).let { n -> load(ctx).firstOrNull { norm(it.word) == n } }

    /** Kartı doğrudan kaydeder (balondan ekleme). */
    fun addCard(ctx: Context, card: WordCard) = save(ctx, load(ctx) + card)

    fun removeCard(ctx: Context, id: String) = removeCards(ctx, setOf(id))
    fun removeCards(ctx: Context, ids: Set<String>) = save(ctx, load(ctx).filterNot { it.id in ids })

    fun reverse(ctx: Context) = prefs(ctx).getBoolean("reverse", false)
    fun setReverse(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("reverse", v).apply()

    fun due(cards: List<WordCard>, now: Long = System.currentTimeMillis()): List<WordCard> =
        cards.filter { it.due <= now }.sortedBy { it.due }

    fun dueCount(ctx: Context): Int = due(load(ctx)).size

    private fun startOfToday(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun hardBox(c: WordCard) = maxOf(1, c.box)
    fun nextBox(c: WordCard) = minOf(INTERVALS.size - 1, c.box + 1)

    /** 0 = bilmedim (hemen tekrar), 1 = zor (aynı aralık), 2 = bildim (bir sonraki aralık). */
    fun rate(c: WordCard, grade: Int): WordCard = when (grade) {
        0 -> c.copy(box = 0, due = System.currentTimeMillis())
        1 -> hardBox(c).let { b -> c.copy(box = b, due = dueFor(b)) }
        else -> nextBox(c).let { b -> c.copy(box = b, due = dueFor(b)) }
    }

    private fun dueFor(box: Int): Long =
        if (box == 1) System.currentTimeMillis() + SAME_DAY_MS else startOfToday() + INTERVALS[box] * DAY

    fun label(box: Int): String = if (box == 1) "4 saat" else "${INTERVALS[box]} gün"

    fun whenText(due: Long): String {
        val d = ((due - startOfToday()) / DAY).toInt()
        return when {
            d <= 0 && due > System.currentTimeMillis() -> "bugün " + LugatReminder.hhmm(
                Calendar.getInstance().apply { timeInMillis = due }.let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) })
            d <= 0 -> "şimdi"
            d == 1 -> "yarın"
            else -> "$d gün sonra"
        }
    }

    // ---------------- tekrar serisi ----------------

    private fun revLog(ctx: Context): Map<String, Int> = try {
        val o = JSONObject(prefs(ctx).getString("revlog", "{}") ?: "{}")
        o.keys().asSequence().associateWith { o.optInt(it, 0) }
    } catch (e: Exception) {
        emptyMap()
    }

    fun logReview(ctx: Context) {
        val m = revLog(ctx).toMutableMap()
        val k = TrackStore.dayKey()
        m[k] = (m[k] ?: 0) + 1
        val o = JSONObject()
        m.forEach { (key, v) -> o.put(key, v) }
        prefs(ctx).edit().putString("revlog", o.toString()).apply()
    }

    fun todayReviews(ctx: Context) = revLog(ctx)[TrackStore.dayKey()] ?: 0
    fun streak(ctx: Context) = TrackStore.streak(revLog(ctx)) { it > 0 }

    // ---------------- sözlük ----------------

    fun norm(s: String): String {
        val sb = StringBuilder()
        for (ch in s.lowercase(TR)) {
            val c = when (ch) { 'â' -> 'a'; 'î' -> 'i'; 'û' -> 'u'; else -> ch }
            if (c.isLetter() || c == '-' || c == ' ') sb.append(c)
        }
        return sb.toString().trim()
    }

    @Volatile private var dict: HashMap<String, Pair<String, String>>? = null

    /** Gömülü lügat + kullanıcının öğrettiği anlamlar (kullanıcınınki önce gelir). */
    fun dict(ctx: Context): Map<String, Pair<String, String>> {
        dict?.let { return it }
        val m = HashMap<String, Pair<String, String>>()
        try {
            ctx.assets.open("lugat.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { line ->
                    val i = line.indexOf('|')
                    if (i > 0) {
                        val w = line.substring(0, i).trim()
                        val k = norm(w)
                        if (k.isNotEmpty() && !m.containsKey(k)) m[k] = w to line.substring(i + 1).trim()
                    }
                }
            }
        } catch (e: Exception) {
        }
        userDict(ctx).forEach { (k, v) -> m[k] = v }
        dict = m
        return m
    }

    private fun userDict(ctx: Context): Map<String, Pair<String, String>> = try {
        val o = JSONObject(prefs(ctx).getString("mydict", "{}") ?: "{}")
        o.keys().asSequence().associateWith { k -> o.getJSONArray(k).let { it.getString(0) to it.getString(1) } }
    } catch (e: Exception) {
        emptyMap()
    }

    private fun saveUserDict(ctx: Context, m: Map<String, Pair<String, String>>) {
        val o = JSONObject()
        m.forEach { (k, v) -> o.put(k, JSONArray().put(v.first).put(v.second)) }
        prefs(ctx).edit().putString("mydict", o.toString()).apply()
    }

    /** Lügatta olmayan ya da farklı anlamı kullanıcı lügatına ekler; sonraki aramalarda bulunur. */
    fun learn(ctx: Context, word: String, meaning: String) {
        val k = norm(word)
        val m = meaning.trim()
        if (k.length < 2 || m.isEmpty()) return
        dict(ctx)
        if (dict?.get(k)?.second == m) return
        saveUserDict(ctx, userDict(ctx) + (k to (word.trim() to m)))
        dict?.put(k, word.trim() to m)
    }

    /** Ekli kelimede en uzun sözlük kökünü arar: "muallimler" → "muallim". */
    private fun stem(d: Map<String, Pair<String, String>>, n: String): Pair<String, String>? {
        d[n]?.let { return it }
        val min = maxOf(3, (n.length * 0.4).toInt())
        var k = n.length - 1
        while (k >= min) {
            d[n.substring(0, k)]?.let { return it }
            k--
        }
        return null
    }

    /** Kelime veya terkibin anlamı; bulunamazsa null. */
    fun lookup(ctx: Context, term: String): String? {
        val d = dict(ctx)
        val n = norm(term)
        if (n.length < 2) return null
        stem(d, n)?.let { return it.second }
        val parts = n.split('-', ' ').filter { it.length >= 3 }
        if (parts.size > 1) {
            val found = parts.mapNotNull { p -> stem(d, p) }
            if (found.isNotEmpty()) return found.joinToString(" · ") { "${it.first}: ${it.second}" }
        }
        return null
    }

    fun inDict(ctx: Context, word: String): Boolean {
        val n = norm(word)
        return n.length >= 3 && stem(dict(ctx), n) != null
    }

    /** Sözlükte arama: önce başı eşleşenler, sonra anlamında geçenler. */
    fun search(ctx: Context, q: String, limit: Int = 30): List<Pair<String, String>> {
        val n = norm(q)
        if (n.length < 2) return emptyList()
        val all = dict(ctx).entries
        val starts = all.filter { it.key.startsWith(n) }.sortedBy { it.key }.map { it.value }
        val inMeaning = if (starts.size >= limit) emptyList()
        else all.filter { !it.key.startsWith(n) && norm(it.value.second).contains(n) }.map { it.value }
        return (starts + inMeaning).take(limit)
    }

    // ---------------- asistana sorma ----------------

    fun hasAssistant(ctx: Context) = AssistantSettings.ready(ctx)

    /** Kelimenin cümledeki anlamını asistana sorar. İnternet ister; arka planda çağrılmalı. */
    fun askAssistant(ctx: Context, word: String, sentence: String): String {
        val prompt = buildString {
            append("Risale-i Nur'da geçen \"").append(word).append("\" kelimesinin/ibaresinin anlamını ver.")
            if (sentence.isNotBlank()) append(" Geçtiği cümle: \"").append(sentence).append("\".")
            append(" Bu cümledeki anlamını sade Türkçeyle en fazla 12 kelimeyle yaz. Sadece anlamı yaz; tırnak, açıklama, giriş ekleme.")
        }
        if (AssistantSettings.isOmni(ctx)) {
            return OmniBridge.quick(ctx, prompt, 120).trim().trim('"').ifBlank { throw AssistantException("Cevap alınamadı.") }
        }
        val key = AssistantSettings.apiKey(ctx)
        if (key.isBlank()) throw AssistantException("Asistan ayarlarından API anahtarı gir.")
        val body = JSONObject().apply {
            put("model", AssistantSettings.MODEL_FAST)
            put("max_tokens", 120)
            put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        }
        val r = Assistant.post(key, body)
        val content = r.optJSONArray("content") ?: JSONArray()
        val text = (0 until content.length()).map { content.getJSONObject(it) }
            .filter { it.optString("type") == "text" }.joinToString("") { it.optString("text") }
        return text.trim().trim('"').ifBlank { throw AssistantException("Cevap alınamadı.") }
    }

    // ---------------- test ----------------

    /** Doğru anlam + 3 yanlış anlam, karışık. Yanlışlar önce diğer kartlardan, yetmezse lügattan. */
    fun options(ctx: Context, card: WordCard, cards: List<WordCard>): List<String> {
        val wrong = LinkedHashSet<String>()
        cards.filter { it.id != card.id && it.meaning != card.meaning }.shuffled()
            .forEach { if (wrong.size < 3) wrong.add(it.meaning) }
        if (wrong.size < 3) dict(ctx).values.shuffled()
            .forEach { if (wrong.size < 3 && it.second != card.meaning) wrong.add(it.second) }
        return (wrong.toList() + card.meaning).shuffled()
    }

    // ---------------- yedek ----------------

    fun exportJson(ctx: Context): String = JSONObject().apply {
        put("app", "Pusula Lügat"); put("version", 1)
        put("cards", JSONArray().apply { load(ctx).forEach { put(it.toJson()) } })
        put("mydict", JSONObject(prefs(ctx).getString("mydict", "{}") ?: "{}"))
    }.toString(1)

    /** Yedeği mevcut kartlarla birleştirir; aynı kelime iki kez eklenmez. Eklenen kart sayısını döner. */
    fun importJson(ctx: Context, raw: String): Int {
        val o = JSONObject(raw)
        val cur = load(ctx)
        val have = cur.map { norm(it.word) }.toMutableSet()
        val fresh = parseCards(o.getJSONArray("cards")).filter { have.add(norm(it.word)) }
        save(ctx, cur + fresh)
        o.optJSONObject("mydict")?.let { md ->
            val m = userDict(ctx).toMutableMap()
            md.keys().forEach { k -> md.optJSONArray(k)?.let { a -> m[k] = a.getString(0) to a.getString(1) } }
            saveUserDict(ctx, m)
            dict = null
        }
        return fresh.size
    }

    // ---------------- fotoğraftan metin ----------------

    /** Cihaz üzerinde (internetsiz) metin tanıma. */
    fun readImage(ctx: Context, uri: Uri, onDone: (String?) -> Unit) {
        try {
            val img = InputImage.fromFilePath(ctx, uri)
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                .process(img)
                .addOnSuccessListener { r ->
                    val text = r.textBlocks.joinToString("\n\n") { b ->
                        val sb = StringBuilder()
                        b.lines.forEach { l ->
                            if (sb.isNotEmpty() && !sb.endsWith("-")) sb.append(' ')
                            sb.append(l.text.trim())
                        }
                        sb.toString()
                    }
                    onDone(text.trim())
                }
                .addOnFailureListener { onDone(null) }
        } catch (e: Exception) {
            onDone(null)
        }
    }

    /** Metinde kelimenin geçtiği cümle. */
    fun sentenceOf(text: String, term: String): String {
        val flat = text.replace(Regex("\\s+"), " ")
        val t = term.lowercase(TR)
        val s = flat.split(Regex("(?<=[.!?;:])\\s+")).firstOrNull { it.lowercase(TR).contains(t) } ?: return ""
        if (s.length <= 220) return s
        val i = s.lowercase(TR).indexOf(t).coerceAtLeast(0)
        val a = (i - 100).coerceAtLeast(0)
        val b = (i + 120).coerceAtMost(s.length)
        return (if (a > 0) "…" else "") + s.substring(a, b) + (if (b < s.length) "…" else "")
    }
}
