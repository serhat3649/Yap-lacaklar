package com.kutlu.yapilacaklar

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class SportKind { GYM, WALK, REST }

/** Hareket ve o günkü hedefi. weighted = false ise ağırlık girilmez (plank, dead bug). */
data class Exercise(val name: String, val target: String, val weighted: Boolean = true)

data class SportDay(val week: Int, val kind: SportKind, val title: String, val exercises: List<Exercise> = emptyList())

/** 4 haftalık program: Pazar-Salı-Perşembe salon, Pazartesi-Cuma yürüyüş, diğer günler dinlenme. */
object SportPlan {
    val START: LocalDate = LocalDate.of(2026, 12, 27)
    const val BLOCK_DAYS = 28
    private const val WEEKS = 4

    private val SETS = listOf("2x12", "3x10", "3x12", "3x12, ağırlık +1 kademe")
    private val PLANK = listOf("2x20 sn", "3x20 sn", "3x30 sn", "3x40 sn")
    private val DEAD_BUG = listOf("2x8 her taraf", "3x8 her taraf", "3x10 her taraf", "3x10 her taraf")
    private val CARDIO = listOf(10, 15, 20, 25)
    private val WALK = listOf(30, 30, 35, 40)

    private val GYM_A = listOf("Leg press", "Chest press", "Seated row", "Leg curl")
    private val GYM_B = listOf("Goblet squat", "Lat pulldown", "Shoulder press", "Hip thrust")

    /** O günün planı; program başlamadıysa null. 4. haftadan sonra 4. haftanın hedefleri sürer. */
    fun day(date: LocalDate): SportDay? {
        val index = ChronoUnit.DAYS.between(START, date).toInt()
        if (index < 0) return null
        val week = index / 7
        val level = week.coerceAtMost(WEEKS - 1)
        return when (val dow = index % 7) {
            0, 2, 4 -> {
                val isA = (week * 3 + dow / 2) % 2 == 0
                val core = if (isA) Exercise("Plank", PLANK[level], false) else Exercise("Dead bug", DEAD_BUG[level], false)
                SportDay(
                    week + 1, SportKind.GYM,
                    "${if (isA) "A" else "B"} antrenmanı + ${CARDIO[level]} dk kardiyo",
                    (if (isA) GYM_A else GYM_B).map { Exercise(it, SETS[level]) } + core,
                )
            }
            1, 5 -> SportDay(week + 1, SportKind.WALK, "${WALK[level]} dk tempolu yürüyüş")
            else -> SportDay(week + 1, SportKind.REST, "Dinlenme")
        }
    }

    /** Tarihin içinde bulunduğu 4 haftalık bloğun günleri. */
    fun block(date: LocalDate): List<LocalDate> {
        val index = ChronoUnit.DAYS.between(START, date).coerceAtLeast(0)
        val first = START.plusDays(index / BLOCK_DAYS * BLOCK_DAYS)
        return List(BLOCK_DAYS) { first.plusDays(it.toLong()) }
    }
}

/** Bir harekette kullanılan ağırlık (0 = girilmedi) ve yapılan tekrarlar. */
data class LiftLog(val kg: Double, val reps: String)

data class BodyLog(val date: String, val kg: Double, val waist: Double)

/** Spor verileri (telefonda saklanır). Tarih anahtarı: yyyy-MM-dd */
object SportStore {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sport", Context.MODE_PRIVATE)

    fun loadDone(ctx: Context): Set<String> = prefs(ctx).getStringSet("done", null)?.toSet() ?: emptySet()
    fun saveDone(ctx: Context, days: Set<String>) = prefs(ctx).edit().putStringSet("done", days).apply()

    /** gün → (hareket → kayıt) */
    fun loadLifts(ctx: Context): Map<String, Map<String, LiftLog>> = try {
        val o = JSONObject(prefs(ctx).getString("lifts", "{}") ?: "{}")
        o.keys().asSequence().associateWith { day ->
            val d = o.getJSONObject(day)
            d.keys().asSequence().associateWith { name ->
                d.getJSONObject(name).let { LiftLog(it.optDouble("kg", 0.0), it.optString("reps")) }
            }
        }
    } catch (e: Exception) {
        emptyMap()
    }

    fun saveLifts(ctx: Context, lifts: Map<String, Map<String, LiftLog>>) {
        val o = JSONObject()
        lifts.forEach { (day, logs) ->
            val d = JSONObject()
            logs.forEach { (name, l) -> d.put(name, JSONObject().put("kg", l.kg).put("reps", l.reps)) }
            o.put(day, d)
        }
        prefs(ctx).edit().putString("lifts", o.toString()).apply()
    }

    /** Hareketin verilen günden önceki son kaydı. */
    fun previous(lifts: Map<String, Map<String, LiftLog>>, name: String, before: String): LiftLog? =
        lifts.filter { it.key < before && name in it.value }.maxByOrNull { it.key }?.value?.get(name)

    /** Tarihe göre sıralı kilo ve bel ölçümleri. */
    fun loadBody(ctx: Context): List<BodyLog> = try {
        val a = JSONArray(prefs(ctx).getString("body", "[]"))
        List(a.length()) { i ->
            a.getJSONObject(i).let { BodyLog(it.getString("date"), it.optDouble("kg", 0.0), it.optDouble("waist", 0.0)) }
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun saveBody(ctx: Context, list: List<BodyLog>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("date", it.date).put("kg", it.kg).put("waist", it.waist)) }
        prefs(ctx).edit().putString("body", a.toString()).apply()
    }

    /** Hedef kilo; 0 = girilmedi. */
    fun loadGoal(ctx: Context): Double = prefs(ctx).getFloat("goal", 0f).toDouble()
    fun saveGoal(ctx: Context, kg: Double) = prefs(ctx).edit().putFloat("goal", kg.toFloat()).apply()

    /** Brifing ve asistan için bugünün özeti; program başlamadıysa null. */
    fun todayText(ctx: Context): String? {
        val today = LocalDate.now()
        val plan = SportPlan.day(today) ?: return null
        return plan.title + if (today.toString() in loadDone(ctx)) " (yapıldı)" else ""
    }
}

private val DECIMAL_FORMAT = DecimalFormat("0.##", DecimalFormatSymbols(Locale.forLanguageTag("tr-TR")))

fun decimal(v: Double): String = DECIMAL_FORMAT.format(v)

/** "42,5" veya "42.5" → 42.5 */
fun parseDecimal(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
