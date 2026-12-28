package com.kutlu.yapilacaklar

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Bildirimden "Yapıldı" basılınca açık Spor ekranını yeniler. */
object SportNav {
    var version by mutableIntStateOf(0)
}

enum class SportKind(val label: String) { GYM("Salon"), WALK("Yürüyüş"), REST("Dinlenme") }

/** Programdaki hareket. targets boşsa programın genel set hedefi geçerlidir. */
data class Move(val name: String, val targets: String = "")

/** Hareket ve o günkü hedefi. */
data class Exercise(val name: String, val target: String) {
    /** "3x20 sn" gibi süreli hedefte tutulacak saniye; diğerlerinde null. */
    val holdSeconds: Int? get() = Regex("\\d+x(\\d+) sn").find(target)?.groupValues?.get(1)?.toInt()

    /** Set sayısı; süreli hareketlerde her taraf ayrı sayılır. */
    val setCount: Int
        get() = (Regex("(\\d+)x").find(target)?.groupValues?.get(1)?.toInt() ?: 1) *
            if (holdSeconds != null && "her taraf" in target) 2 else 1

    /** Bir setin hedefi: "12 tekrar", "20 sn", "30 m". */
    val goalText: String
        get() = target.substringAfter('x').trim().let { if (it.toIntOrNull() != null) "$it tekrar" else it }
}

data class SportDay(val week: Int, val kind: SportKind, val title: String, val exercises: List<Exercise> = emptyList())

/**
 * Bir program sürümü. Hafta hafta değişen hedefler "/" ile ayrılır; son değer sonraki haftalarda sürer.
 * [from]: sürümün geçerli olduğu ilk gün, [start]: haftaların sayılmaya başladığı gün.
 */
data class Program(
    val from: LocalDate,
    val start: LocalDate,
    /** Pazartesiden pazara 7 gün. */
    val days: List<SportKind>,
    val gymA: List<Move>,
    val gymB: List<Move>,
    val sets: String,
    val cardio: String,
    val walk: String,
    val name: String = "",
    /** Dönemin odağı. */
    val note: String = "",
) {
    fun kind(date: LocalDate): SportKind = days[date.dayOfWeek.value - 1]

    fun toJson(): JSONObject = JSONObject().apply {
        put("from", from.toString()); put("start", start.toString())
        put("days", days.joinToString(",") { it.name })
        put("gymA", movesJson(gymA)); put("gymB", movesJson(gymB))
        put("sets", sets); put("cardio", cardio); put("walk", walk)
        put("name", name)
    }

    companion object {
        private fun movesJson(moves: List<Move>) = JSONArray().apply {
            moves.forEach { put(JSONObject().put("name", it.name).put("targets", it.targets)) }
        }

        private fun moves(a: JSONArray) = List(a.length()) { i ->
            a.getJSONObject(i).let { Move(it.getString("name"), it.optString("targets")) }
        }

        fun fromJson(o: JSONObject) = Program(
            from = LocalDate.parse(o.getString("from")),
            start = LocalDate.parse(o.getString("start")),
            days = o.getString("days").split(',').map { SportKind.valueOf(it) },
            gymA = moves(o.getJSONArray("gymA")),
            gymB = moves(o.getJSONArray("gymB")),
            sets = o.getString("sets"),
            cardio = o.getString("cardio"),
            walk = o.getString("walk"),
            name = o.optString("name"),
            note = SPORT_PROGRAMS.firstOrNull { it.name == o.optString("name") }?.note.orEmpty(),
        )
    }
}

/** Program sürümleri (tarihe göre sıralı). Değişiklikler geçmiş günleri etkilemez. */
class SportPlan(val programs: List<Program>) {
    val firstDay: LocalDate get() = programs.first().from

    fun program(date: LocalDate): Program? = programs.lastOrNull { it.from <= date }

    /** O günün planı; program başlamadıysa null. */
    fun day(date: LocalDate): SportDay? {
        val p = program(date) ?: return null
        val index = ChronoUnit.DAYS.between(p.start, date).toInt()
        val week = index / 7
        fun level(values: String): String = values.split('/').map { it.trim() }.let { it[week.coerceAtMost(it.lastIndex)] }
        return when (val kind = p.kind(date)) {
            SportKind.GYM -> {
                val before = week * p.days.count { it == SportKind.GYM } +
                    (0 until index % 7).count { p.kind(p.start.plusDays(it.toLong())) == SportKind.GYM }
                val isA = before % 2 == 0 || p.gymB.isEmpty()
                SportDay(
                    week + 1, kind, "${if (isA) "A" else "B"} antrenmanı + ${level(p.cardio)} dk kardiyo",
                    (if (isA) p.gymA else p.gymB).map { Exercise(it.name, level(it.targets.ifBlank { p.sets })) },
                )
            }
            SportKind.WALK -> SportDay(week + 1, kind, "${level(p.walk)} dk tempolu yürüyüş")
            SportKind.REST -> SportDay(week + 1, kind, "Dinlenme")
        }
    }

    /** Tarihin içinde bulunduğu 4 haftalık bloğun günleri. */
    fun block(date: LocalDate): List<LocalDate> {
        val start = (program(date) ?: programs.first()).start
        val first = start.plusDays(ChronoUnit.DAYS.between(start, date).coerceAtLeast(0) / BLOCK_DAYS * BLOCK_DAYS)
        return List(BLOCK_DAYS) { first.plusDays(it.toLong()) }
    }

    /** İçinde bulunulan dönemi bugünden itibaren değiştirir; gün düzeni sonraki dönemlere de geçer. [restart] ise haftalar 1'den sayılır ve sonraki dönemler ileri kayar. */
    fun changed(p: Program, restart: Boolean): SportPlan {
        val from = maxOf(LocalDate.now(), firstDay)
        val shift = if (restart) ChronoUnit.DAYS.between(p.start, from) else 0L
        val later = programs.filter { it.from > from }
            .map { it.copy(from = it.from.plusDays(shift), start = it.start.plusDays(shift), days = p.days) }
        return SportPlan(programs.filter { it.from < from } + p.copy(from = from, start = p.start.plusDays(shift)) + later)
    }

    private companion object {
        const val BLOCK_DAYS = 28
    }
}

/** Bir harekette kullanılan ağırlık (0 = girilmedi) ve yapılan tekrarlar. */
data class LiftLog(val kg: Double, val reps: String) {
    val text: String
        get() = listOfNotNull(kg.takeIf { it > 0 }?.let { "${decimal(it)} kg" }, reps.ifBlank { null }).joinToString(" · ")

    /** Hedefe ("3x12") göre sonuç; tekrarlar yazılmadıysa KEEP. */
    fun result(target: String): Result {
        val (sets, goal) = Regex("(\\d+)x(\\d+)").find(target)?.destructured ?: return Result.KEEP
        val done = Regex("\\d+").findAll(reps).map { it.value.toInt() }.toList()
        return when {
            done.isEmpty() -> Result.KEEP
            done.size >= sets.toInt() && done.all { it >= goal.toInt() } -> Result.UP
            done.any { it < goal.toInt() * 0.6 } -> Result.DOWN
            else -> Result.KEEP
        }
    }

    enum class Result { UP, KEEP, DOWN }
}

/** Önerilen ağırlık ve nedeni. */
data class Suggestion(val kg: Double, val reason: String)

data class BodyLog(val date: String, val kg: Double, val waist: Double)

/** Yenen bir öğe; [protein] gram. */
data class FoodLog(val date: String, val name: String, val kcal: Int, val protein: Int)

typealias LiftDays = Map<String, Map<String, LiftLog>>

/** Spor verileri (telefonda saklanır). Tarih anahtarı: yyyy-MM-dd */
object SportStore {
    /** Günlük su, mililitre. */
    const val WATER = "water_ml"
    const val STEPS = "steps"
    const val STEP_GOAL = 8000

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sport", Context.MODE_PRIVATE)

    private fun <T> loadList(ctx: Context, key: String, read: (JSONObject) -> T): List<T> = try {
        val a = JSONArray(prefs(ctx).getString(key, "[]"))
        List(a.length()) { read(a.getJSONObject(it)) }
    } catch (e: Exception) {
        emptyList()
    }

    private fun <T> saveList(ctx: Context, key: String, list: List<T>, write: (T) -> JSONObject) {
        val a = JSONArray()
        list.forEach { a.put(write(it)) }
        prefs(ctx).edit().putString(key, a.toString()).apply()
    }

    /** Kullanıcının değiştirdiği programlar; yoksa hazır plan. Kayıttan sonraki hazır dönemler sona eklenir. */
    fun loadPlan(ctx: Context): SportPlan {
        val saved = loadList(ctx, "programs", Program::fromJson)
        val last = saved.lastOrNull() ?: return SportPlan(SPORT_PROGRAMS)
        return SportPlan(saved + SPORT_PROGRAMS.filter { it.from > last.from })
    }

    fun savePlan(ctx: Context, plan: SportPlan) = saveList(ctx, "programs", plan.programs) { it.toJson() }

    fun loadDone(ctx: Context): Set<String> = prefs(ctx).getStringSet("done", null)?.toSet() ?: emptySet()

    fun setDone(ctx: Context, day: String, done: Boolean) {
        val days = loadDone(ctx)
        prefs(ctx).edit().putStringSet("done", if (done) days + day else days - day).apply()
    }

    /** gün → (hareket → kayıt) */
    fun loadLifts(ctx: Context): LiftDays = try {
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

    /** Hareketin o günkü kaydını yazar; null ise siler. */
    fun saveLift(ctx: Context, day: String, name: String, log: LiftLog?) {
        val lifts = loadLifts(ctx)
        val logs = lifts[day].orEmpty()
        val o = JSONObject()
        (lifts + (day to if (log == null) logs - name else logs + (name to log))).forEach { (date, dayLogs) ->
            val d = JSONObject()
            dayLogs.forEach { (n, l) -> d.put(n, JSONObject().put("kg", l.kg).put("reps", l.reps)) }
            o.put(date, d)
        }
        prefs(ctx).edit().putString("lifts", o.toString()).apply()
    }

    /** Hareketin verilen günden önceki son kaydı (gün, kayıt). */
    fun previous(lifts: LiftDays, name: String, before: String): Pair<String, LiftLog>? =
        lifts.filter { it.key < before && name in it.value }.maxByOrNull { it.key }
            ?.let { it.key to it.value.getValue(name) }

    /** Son kayda göre ağırlık önerisi; ağırlıksız hareketlerde null. */
    fun suggest(plan: SportPlan, name: String, last: Pair<String, LiftLog>?): Suggestion? {
        val machine = SPORT_WEIGHTS[name]
        val (day, log) = last?.takeIf { it.second.kg > 0 }
            ?: return machine?.let { Suggestion(it.start, "başlangıç") }
        val step = machine?.step ?: 2.5
        val target = plan.day(LocalDate.parse(day))?.exercises?.firstOrNull { it.name == name }?.target.orEmpty()
        return when (log.result(target)) {
            LiftLog.Result.UP -> Suggestion(log.kg + step, "geçen setler tamamdı")
            LiftLog.Result.KEEP -> Suggestion(log.kg, "önce setleri tamamla")
            LiftLog.Result.DOWN -> Suggestion((log.kg - step).coerceAtLeast(step), "geçen ağır geldi")
        }
    }

    /** Tarihe göre sıralı kilo ve bel ölçümleri. */
    fun loadBody(ctx: Context): List<BodyLog> =
        loadList(ctx, "body") { BodyLog(it.getString("date"), it.optDouble("kg", 0.0), it.optDouble("waist", 0.0)) }

    /** O günün ölçümünü yazar; null ise siler. */
    fun saveBody(ctx: Context, day: String, log: BodyLog?) =
        saveList(ctx, "body", (loadBody(ctx).filterNot { it.date == day } + listOfNotNull(log)).sortedBy { it.date }) {
            JSONObject().put("date", it.date).put("kg", it.kg).put("waist", it.waist)
        }

    /** Hedef kilo; 0 = girilmedi. */
    fun loadGoal(ctx: Context): Double = prefs(ctx).getFloat("goal", 0f).toDouble()
    fun saveGoal(ctx: Context, kg: Double) = prefs(ctx).edit().putFloat("goal", kg.toFloat()).apply()

    fun loadFood(ctx: Context): List<FoodLog> =
        loadList(ctx, "protein") { FoodLog(it.getString("date"), it.optString("name"), it.optInt("kcal", 0), it.optInt("g", 0)) }

    fun saveFood(ctx: Context, list: List<FoodLog>) = saveList(ctx, "protein", list) {
        JSONObject().put("date", it.date).put("name", it.name).put("kcal", it.kcal).put("g", it.protein)
    }

    /** Hazır listeye sonradan eklenen yemekler. */
    fun loadAddedFoods(ctx: Context): List<Food> = loadList(ctx, "foods") { o ->
        Food(
            Foods.ADDED, o.getString("name"), o.getString("portion"), o.getInt("kcal"), o.getInt("protein"),
            FoodLevel.valueOf(o.getString("level")),
        )
    }

    fun saveAddedFoods(ctx: Context, foods: List<Food>) = saveList(ctx, "foods", foods) {
        JSONObject().put("name", it.name).put("portion", it.portion).put("kcal", it.kcal).put("protein", it.protein).put("level", it.level.name)
    }

    fun loadKcalGoal(ctx: Context): Int = prefs(ctx).getInt("kcal_goal", 1950)
    fun saveKcalGoal(ctx: Context, n: Int) = prefs(ctx).edit().putInt("kcal_goal", n).apply()

    fun loadProteinGoal(ctx: Context): Int = prefs(ctx).getInt("protein_goal", 135)
    fun saveProteinGoal(ctx: Context, g: Int) = prefs(ctx).edit().putInt("protein_goal", g).apply()

    fun loadWaterGoal(ctx: Context): Int = prefs(ctx).getInt("water_goal_ml", 2500)
    fun saveWaterGoal(ctx: Context, ml: Int) = prefs(ctx).edit().putInt("water_goal_ml", ml).apply()

    /** Brifing ve asistan için bugünün özeti; program başlamadıysa null. */
    fun todayText(ctx: Context): String? {
        val today = LocalDate.now()
        val plan = loadPlan(ctx).day(today) ?: return null
        return plan.title + if (today.toString() in loadDone(ctx)) " (yapıldı)" else ""
    }
}

private val DECIMAL_FORMAT = DecimalFormat("0.##", DecimalFormatSymbols(Locale.forLanguageTag("tr-TR")))

fun decimal(v: Double): String = DECIMAL_FORMAT.format(v)

fun liters(ml: Int): String = decimal(ml / 1000.0) + " L"

/** "42,5" veya "42.5" → 42.5 */
fun parseDecimal(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }

/** Yeni başlayan için temkinli ilk ağırlık ve artış adımı (kg). */
data class MachineWeight(val start: Double, val step: Double)

val SPORT_WEIGHTS = mapOf(
    "Leg press" to MachineWeight(40.0, 5.0),
    "Chest press" to MachineWeight(20.0, 2.5),
    "Seated row" to MachineWeight(25.0, 2.5),
    "Leg curl" to MachineWeight(20.0, 2.5),
    "Triceps pushdown" to MachineWeight(15.0, 2.5),
    "Leg extension" to MachineWeight(20.0, 2.5),
    "Lat pulldown" to MachineWeight(30.0, 2.5),
    "Shoulder press" to MachineWeight(15.0, 2.5),
    "Hip abduction" to MachineWeight(25.0, 5.0),
    "Hip adduction" to MachineWeight(25.0, 5.0),
    "Biceps curl" to MachineWeight(10.0, 2.5),
    "Ab crunch" to MachineWeight(15.0, 2.5),
    "Pec deck" to MachineWeight(15.0, 2.5),
    "Back extension" to MachineWeight(25.0, 5.0),
    "Calf raise" to MachineWeight(30.0, 5.0),
    "Goblet squat" to MachineWeight(10.0, 2.0),
    "Hip thrust" to MachineWeight(20.0, 5.0),
    "Dumbbell bench press" to MachineWeight(8.0, 2.0),
    "Romanian deadlift" to MachineWeight(10.0, 2.0),
    "Lunge" to MachineWeight(5.0, 1.0),
    "Face pull" to MachineWeight(10.0, 2.5),
    "Kettlebell swing" to MachineWeight(12.0, 4.0),
    "Farmer walk" to MachineWeight(14.0, 2.0),
)

/** [area]: çalışan bölge. */
data class Guide(val area: String, val how: String, val mistakes: String)

/** Hareket listesi ve kısa anlatımları; program düzenleyicide de buradan seçilir. */
val SPORT_GUIDES = mapOf(
    "Leg press" to Guide(
        "bacak ve kalça",
        "Sırtını ve kalçanı mindere yasla, ayaklarını omuz genişliğinde koy. Dizlerin yaklaşık 90 derece olana kadar indir, topuklarınla it.",
        "Dizleri sonuna kadar kilitlemek, inerken kalçayı minderden kaldırmak, dizleri içe çökertmek.",
    ),
    "Chest press" to Guide(
        "göğüs",
        "Tutacaklar göğüs ortası hizasında olsun. Kürek kemiklerini geriye çek, nefes vererek it, yavaşça geri getir.",
        "Omuzları öne düşürmek, beli minderden aşırı kaldırmak, ağırlığı bırakır gibi geri getirmek.",
    ),
    "Seated row" to Guide(
        "sırt",
        "Dik otur, dizlerin hafif bükülü olsun. Tutacağı karnına doğru çek, kürek kemiklerini birbirine yaklaştır, yavaşça uzat.",
        "Gövdeyi öne arkaya sallamak, omuzları kulağa kaldırmak, sırtı kamburlaştırmak.",
    ),
    "Leg curl" to Guide(
        "arka bacak",
        "Makinenin dönme ekseni dizinle aynı hizada, ped bileğinin hemen üstünde olsun. Topuğunu kalçana doğru çek, yavaşça bırak.",
        "Kalçayı minderden kaldırmak, ağırlığı savurmak, hareketi yarım yapmak.",
    ),
    "Plank" to Guide(
        "karın",
        "Dirseklerin omuz altında olsun. Baştan topuğa düz bir çizgi kur, karnını ve kalçanı sık, normal nefes al.",
        "Beli çökertmek, kalçayı havaya kaldırmak, nefesi tutmak.",
    ),
    "Goblet squat" to Guide(
        "bacak ve kalça",
        "Dambılı göğsünde dik tut, ayaklar omuz genişliğinde olsun. Kalçanı geriye verip rahat edebildiğin yere kadar çömel, topuklarınla kalk.",
        "Topukları kaldırmak, dizleri içe çökertmek, sırtı yuvarlamak.",
    ),
    "Lat pulldown" to Guide(
        "sırt",
        "Barı omuzdan biraz geniş tut, göğsünü hafif yukarı aç. Barı üst göğsüne doğru çek, yavaşça yukarı bırak.",
        "Barı enseye çekmek, geriye fazla yatıp gövdeyle çekmek, yukarıda ağırlığı bırakmak.",
    ),
    "Shoulder press" to Guide(
        "omuz",
        "Sırtını yasla, tutacaklar kulak hizasında başlasın. Nefes vererek yukarı it, kontrollü indir.",
        "Beli aşırı kavislendirmek, omuzları kulağa sıkıştırmak, çok ağır başlamak.",
    ),
    "Hip thrust" to Guide(
        "kalça",
        "Kürek kemiklerini sehpaya daya, ayaklar yerde olsun. Kalçanı gövden düz olana kadar kaldır, yukarıda 1 saniye sık.",
        "Beli kavislendirerek kaldırmak, ayakları çok uzağa koymak, başı geriye atmak.",
    ),
    "Dead bug" to Guide(
        "karın",
        "Sırtüstü yat, kollar yukarıda, dizler 90 derece olsun. Belini yere bastır, zıt kol ve bacağı yavaşça uzatıp geri getir.",
        "Belin yerden kalkması, hareketi hızlı yapmak, nefesi tutmak.",
    ),
    "Leg extension" to Guide(
        "ön bacak",
        "Dizini makinenin dönme eksenine hizala, ped ayak bileğinin önünde olsun. Bacağını yavaşça uzat, 1 saniye bekle, kontrollü indir.",
        "Ağırlığı savurmak, dizi sertçe kilitlemek, çok ağır başlamak.",
    ),
    "Hip abduction" to Guide(
        "dış kalça",
        "Sırtını yasla, pedler dizlerinin dışında olsun. Dizlerini yavaşça dışa aç, 1 saniye bekle, kontrollü kapat.",
        "Gövdeyi sallamak, ağırlığı çarparak kapatmak, hareketi yarım yapmak.",
    ),
    "Hip adduction" to Guide(
        "iç bacak",
        "Sırtını yasla, pedler dizlerinin içinde olsun. Dizlerini yavaşça birleştir, kontrollü aç.",
        "Başlangıç açıklığını fazla ayarlamak, ağırlığı hızla bırakmak.",
    ),
    "Triceps pushdown" to Guide(
        "arka kol",
        "Kablo makinesinin karşısında dik dur, dirseklerini gövdene sabitle. Barı kolların düz olana kadar aşağı it, yavaşça bırak.",
        "Dirsekleri öne arkaya oynatmak, gövdeyle bastırmak, bileği bükmek.",
    ),
    "Biceps curl" to Guide(
        "ön kol",
        "Makinede kollarını pede yasla, dirseğin dönme ekseniyle hizalı olsun. Tutacağı omzuna doğru çek, yavaşça indir.",
        "Omuzları kaldırmak, ağırlığı savurmak, aşağıda birden bırakmak.",
    ),
    "Ab crunch" to Guide(
        "karın",
        "Makinede sırtını yasla, tutacakları kavra. Nefes vererek göğsünü kalçana doğru kıvır, yavaşça dön.",
        "Kollarla çekmek, boynu zorlamak, hızlı yapmak.",
    ),
    "Pec deck" to Guide(
        "göğüs",
        "Sırtını yasla, dirseklerin omuz hizasının biraz altında olsun. Kolları önde birleştir, yavaşça aç.",
        "Kolları omuz gerilecek kadar geri açmak, omuzları öne düşürmek.",
    ),
    "Back extension" to Guide(
        "bel",
        "Makinede kalçanı sabitle, sırtını düz tut. Gövdeni yavaşça geriye it, dik konumda dur, kontrollü dön.",
        "Beli geriye fazla bükmek, hızlı yapmak, ağır başlamak.",
    ),
    "Calf raise" to Guide(
        "baldır",
        "Ayak uçlarını platforma koy. Topuklarını olabildiğince yükselt, 1 saniye bekle, yavaşça indir.",
        "Zıplar gibi yapmak, hareketi yarım bırakmak.",
    ),
    "Dumbbell bench press" to Guide(
        "göğüs",
        "Sıraya sırtüstü yat, ayakların yere tam bassın. Dambılları göğüs hizasından yukarı it, yavaşça indir. Yazdığın ağırlık tek dambıl için.",
        "Dirsekleri omuz hizasına kadar açmak, dambılları çarpıştırmak, kalçayı kaldırmak.",
    ),
    "Romanian deadlift" to Guide(
        "arka bacak ve kalça",
        "Dizler hafif bükülü, sırt düz. Kalçanı geriye iterek eğil, dambıllar bacağına yakın insin, arka bacak gerilince kalk. Yazdığın ağırlık tek dambıl için.",
        "Sırtı yuvarlamak, dizleri fazla bükmek, dambılları gövdeden uzaklaştırmak.",
    ),
    "Lunge" to Guide(
        "bacak ve kalça",
        "Bir adım önde dur, arka diz yere yaklaşana kadar dik in, ön topukla kalk. Tekrarlar her bacak için, ağırlık tek dambıl için.",
        "Ön dizi içe düşürmek, gövdeyi öne devirmek, adımı çok kısa atmak.",
    ),
    "Push up" to Guide(
        "göğüs ve arka kol",
        "Eller omuzdan biraz geniş, vücut düz bir çizgi. Göğsün yere yaklaşana kadar in, iterek kalk. Zorlanırsan ellerini yüksek bir sıraya koy.",
        "Beli çökertmek, yarım inmek, başı öne düşürmek.",
    ),
    "Face pull" to Guide(
        "sırt ve arka omuz",
        "Kabloyu yüz hizasına ayarla. Halatı alnına doğru çek, dirsekler yüksek ve açık olsun, 1 saniye bekle.",
        "Ağır seçip gövdeyle çekmek, dirsekleri düşürmek.",
    ),
    "Kettlebell swing" to Guide(
        "kalça ve arka bacak",
        "Kalçanı geriye it, ağırlık bacak arasından geçsin, kalçanı hızla öne iterek göğüs hizasına savur. Güç koldan değil kalçadan gelir.",
        "Çömelerek yapmak, kolla kaldırmak, sırtı yuvarlamak.",
    ),
    "Farmer walk" to Guide(
        "karın, omuz ve kavrama",
        "Dambılları yanlarda tut, dik dur, karnını sık ve kısa adımlarla yürü. Yapılan kısmına metreyi yaz (ör. 30-30-30). Ağırlık tek el için.",
        "Yana yatmak, omuzları kulağa kaldırmak, acele etmek.",
    ),
    "Side plank" to Guide(
        "yan karın",
        "Dirsek omzunun altında, vücut düz bir çizgi. Kalçanı yerden kaldır ve bekle, sonra taraf değiştir.",
        "Kalçayı düşürmek, omza çökmek, nefesi tutmak.",
    ),
)
