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

/** Lügat kartı: kelime, anlamı, geçtiği cümle ve aralıklı tekrar durumu. */
data class WordCard(
    val id: String = UUID.randomUUID().toString(),
    val word: String,
    val meaning: String,
    val sentence: String = "",
    val box: Int = 0,
    val due: Long = System.currentTimeMillis(),
    val added: Long = System.currentTimeMillis(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("word", word); put("meaning", meaning); put("sentence", sentence)
        put("box", box); put("due", due); put("added", added)
    }

    companion object {
        fun fromJson(o: JSONObject) = WordCard(
            id = o.getString("id"),
            word = o.optString("word"),
            meaning = o.optString("meaning"),
            sentence = o.optString("sentence"),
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
    const val LEARNED_BOX = 5
    private const val SAME_DAY_MS = 4 * 3_600_000L
    private const val PREFS = "lugat"
    private val TR: Locale = Locale.forLanguageTag("tr-TR")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------------- kartlar ----------------

    fun load(ctx: Context): List<WordCard> {
        val raw = prefs(ctx).getString("cards", null) ?: return emptyList()
        return try {
            val a = JSONArray(raw)
            List(a.length()) { WordCard.fromJson(a.getJSONObject(it)) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(ctx: Context, cards: List<WordCard>) {
        val a = JSONArray()
        cards.forEach { a.put(it.toJson()) }
        prefs(ctx).edit().putString("cards", a.toString()).apply()
    }

    fun loadPage(ctx: Context): String = prefs(ctx).getString("page", "") ?: ""
    fun savePage(ctx: Context, text: String) = prefs(ctx).edit().putString("page", text).apply()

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

    private const val DAY = 86_400_000L

    // ---------------- sözlük ----------------

    fun norm(s: String): String {
        val sb = StringBuilder()
        for (ch in s.lowercase(TR)) {
            val c = when (ch) { 'â' -> 'a'; 'î' -> 'i'; 'û' -> 'u'; else -> ch }
            if (c.isLetter() || c == '-' || c == ' ') sb.append(c)
        }
        return sb.toString().trim()
    }

    @Volatile private var dict: Map<String, Pair<String, String>>? = null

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
        dict = m
        return m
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
                            val t = l.text.trim()
                            if (sb.isNotEmpty() && !sb.endsWith("-")) sb.append(' ')
                            sb.append(t)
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
