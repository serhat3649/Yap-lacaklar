package com.kutlu.yapilacaklar

import android.content.Context
import java.util.Locale

/** Kilo verirken ne sıklıkta yenebileceği; [code] yemekler.txt'deki harf. */
enum class FoodLevel(val code: String, val mark: String, val label: String) {
    OFTEN("S", "🟢", "sık"), MEASURED("O", "🟡", "ölçülü"), RARE("A", "🔴", "arada")
}

data class Food(
    val category: String, val name: String, val portion: String, val kcal: Int, val protein: Int, val level: FoodLevel,
)

/** Hazır yemek listesi (assets/yemekler.txt) ve sonradan eklenenler; değerler bir porsiyon için yaklaşıktır. */
object Foods {
    /** Asistanın araştırıp eklediği yemeklerin grubu. */
    const val ADDED = "Eklenenler"

    private var cache: List<Food>? = null

    /** Eklenenler başta olmak üzere bütün liste. */
    fun all(ctx: Context): List<Food> = SportStore.loadAddedFoods(ctx) + builtIn(ctx)

    private fun builtIn(ctx: Context): List<Food> = cache ?: ctx.assets.open("yemekler.txt").bufferedReader().useLines { lines ->
        lines.map { it.split('|') }.map { f ->
            Food(f[0], f[1], f[2], f[3].toInt(), f[4].toInt(), FoodLevel.entries.first { it.code == f[5] })
        }.toList()
    }.also { cache = it }

    /** Büyük/küçük harf ve Türkçe karakter farkını gözetmeden arar. */
    fun search(foods: List<Food>, query: String): List<Food> {
        val q = fold(query.trim())
        return foods.filter { q in fold(it.name) }
    }

    /** Listeye yemek ekler; eklenenlerde aynı adlı varsa günceller. Hazır listede varsa false. */
    fun add(ctx: Context, food: Food): Boolean {
        if (builtIn(ctx).any { fold(it.name) == fold(food.name) }) return false
        SportStore.saveAddedFoods(ctx, SportStore.loadAddedFoods(ctx).filterNot { fold(it.name) == fold(food.name) } + food)
        return true
    }

    fun remove(ctx: Context, food: Food) = SportStore.saveAddedFoods(ctx, SportStore.loadAddedFoods(ctx) - food)

    private fun fold(s: String) = s.lowercase(Locale.forLanguageTag("tr-TR")).map { FOLD[it] ?: it }.joinToString("")

    private val FOLD = mapOf('ı' to 'i', 'ş' to 's', 'ğ' to 'g', 'ü' to 'u', 'ö' to 'o', 'ç' to 'c')
}
