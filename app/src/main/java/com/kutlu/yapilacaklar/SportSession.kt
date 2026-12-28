package com.kutlu.yapilacaklar

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate

/** Antrenmanda sıradaki set. */
data class SportStep(val exercise: Exercise, val set: Int, val kg: Double?) {
    /** "Seated row 25 kg" */
    val title: String get() = exercise.name + (kg?.let { " ${decimal(it)} kg" } ?: "")

    /** "2/3. set · 12 tekrar" */
    val detail: String get() = "$set/${exercise.setCount}. set · ${exercise.goalText}"
}

/** Bugünkü antrenmanın durumu. [restDue]: süreli hareket bitti, sıradaki dinlenme yeni set saymaz. */
data class SportSession(val done: Map<String, Int> = emptyMap(), val current: String? = null, val restDue: Boolean = false) {

    fun setCount(name: String, count: Int) = copy(done = done + (name to count.coerceAtLeast(0)))

    /** Sıradaki hareket: seçili olan bitmediyse o, bittiyse listede ondan sonraki ilk bitmemiş hareket. */
    fun next(exercises: List<Exercise>): Exercise? {
        val start = exercises.indexOfFirst { it.name == current }.coerceAtLeast(0)
        return (exercises.drop(start) + exercises.take(start)).firstOrNull { (done[it.name] ?: 0) < it.setCount }
    }

    /** Dinlenmeye geçerken biten seti sayar; süreli hareketler kendi sayacıyla sayılır. */
    fun rested(exercises: List<Exercise>): SportSession {
        val e = next(exercises)
        return if (restDue || e == null || e.holdSeconds != null) copy(restDue = false) else finished(e.name)
    }

    /** Hareketin bir setini bitmiş sayar ve o hareketi seçili yapar. */
    fun finished(name: String) = setCount(name, (done[name] ?: 0) + 1).copy(current = name)

    companion object {
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("sport", Context.MODE_PRIVATE)

        /** Bugünün kaydı; başka günden kaldıysa boş. */
        fun load(ctx: Context): SportSession = try {
            val o = JSONObject(prefs(ctx).getString("session", "{}") ?: "{}")
            if (o.optString("day") != TrackStore.dayKey()) SportSession()
            else {
                val sets = o.getJSONObject("done")
                SportSession(
                    sets.keys().asSequence().associateWith { sets.getInt(it) }, o.optString("current").ifBlank { null }, o.optBoolean("restDue"),
                )
            }
        } catch (e: Exception) {
            SportSession()
        }

        fun save(ctx: Context, s: SportSession) {
            val sets = JSONObject()
            s.done.forEach { (name, count) -> sets.put(name, count) }
            val o = JSONObject().put("day", TrackStore.dayKey()).put("done", sets).put("current", s.current ?: "").put("restDue", s.restDue)
            prefs(ctx).edit().putString("session", o.toString()).apply()
        }

        /** Bugün yapılacak sıradaki set; ağırlık bugün girilen, yoksa önerilen kilodur. Hepsi bittiyse null. */
        fun step(ctx: Context): SportStep? {
            val plan = SportStore.loadPlan(ctx)
            val session = load(ctx)
            val e = session.next(plan.day(LocalDate.now())?.exercises.orEmpty()) ?: return null
            val today = TrackStore.dayKey()
            val lifts = SportStore.loadLifts(ctx)
            val kg = lifts[today]?.get(e.name)?.kg?.takeIf { it > 0 }
                ?: SportStore.suggest(plan, e.name, SportStore.previous(lifts, e.name, today))?.kg
            return SportStep(e, (session.done[e.name] ?: 0) + 1, kg)
        }
    }
}
