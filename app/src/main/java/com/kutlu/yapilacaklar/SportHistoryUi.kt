package com.kutlu.yapilacaklar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private const val DAYS = 7
private const val WEEKS = 6
private const val BAR_HEIGHT = 80
private val TR: Locale = Locale.forLanguageTag("tr-TR")
private val DAY_LABEL = DateTimeFormatter.ofPattern("EEE", TR)
private val WEEK_LABEL = DateTimeFormatter.ofPattern("d MMM", TR)

/** Son 7 günün değerleri. */
private fun daily(values: Map<String, Int>, today: LocalDate): List<Pair<String, Int>> =
    (DAYS - 1 downTo 0).map { today.minusDays(it.toLong()) }.map { it.format(DAY_LABEL) to (values[it.toString()] ?: 0) }

/** Son 6 haftanın (pazartesi başlar) kayıt girilen günlere göre günlük ortalaması. */
private fun weekly(values: Map<String, Int>, today: LocalDate): List<Pair<String, Int>> {
    val monday = today.minusDays(today.dayOfWeek.value - 1L)
    return (WEEKS - 1 downTo 0).map { monday.minusWeeks(it.toLong()) }.map { start ->
        val logged = (0L..6L).mapNotNull { values[start.plusDays(it).toString()] }.filter { it > 0 }
        start.format(WEEK_LABEL) to if (logged.isEmpty()) 0 else logged.average().roundToInt()
    }
}

/** Günlük/haftalık çubuk grafik; hedefe ulaşan çubuk koyu yeşildir. [values]: gün → değer. */
@Composable
internal fun HistoryChart(values: Map<String, Int>, goal: Int, format: (Int) -> String) {
    var byWeek by rememberSaveable { mutableStateOf(false) }
    val bars = if (byWeek) weekly(values, LocalDate.now()) else daily(values, LocalDate.now())
    val max = maxOf(bars.maxOf { it.second }, goal, 1)

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !byWeek, onClick = { byWeek = false }, label = { Text("Günlük") })
        FilterChip(selected = byWeek, onClick = { byWeek = true }, label = { Text("Haftalık") })
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        bars.forEach { (label, value) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                if (value > 0) Text(format(value), fontSize = 10.sp, color = dimColor(), maxLines = 1)
                Box(
                    Modifier.width(22.dp).height(maxOf(BAR_HEIGHT * value / max, 3).dp).background(
                        when {
                            value >= goal -> OK_GREEN
                            value > 0 -> OK_GREEN.copy(alpha = 0.45f)
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        },
                        RoundedCornerShape(4.dp),
                    )
                )
                Text(label, fontSize = 10.sp, color = dimColor(), maxLines = 1)
            }
        }
    }
    Text(
        (if (byWeek) "Haftanın günlük ortalaması" else "Son 7 gün") + " · hedef ${format(goal)}",
        fontSize = 12.sp, color = dimColor(),
    )
}
