@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.kutlu.yapilacaklar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate
import kotlin.math.roundToInt

private enum class NutritionDialog { PICKER, PHOTO, CUSTOM, GOALS, WATER_ADD, WATER_FIX, WATER_GOAL }

/** Hızlı eklenen su miktarları (ml). */
private val WATER_SIZES = listOf(200, 330, 500, 1000, 1500)

@Composable
internal fun NutritionScreen(onAsk: (String) -> Unit) {
    val ctx = LocalContext.current
    var date by remember { mutableStateOf(LocalDate.now()) }
    val day = date.toString()
    var foods by remember { mutableStateOf(SportStore.loadFood(ctx)) }
    var kcalGoal by remember { mutableIntStateOf(SportStore.loadKcalGoal(ctx)) }
    var proteinGoal by remember { mutableIntStateOf(SportStore.loadProteinGoal(ctx)) }
    var water by remember { mutableStateOf(TrackStore.loadMap(ctx, SportStore.WATER)) }
    var waterGoal by remember { mutableIntStateOf(SportStore.loadWaterGoal(ctx)) }
    var dialog by remember { mutableStateOf<NutritionDialog?>(null) }

    val eaten = foods.filter { it.date == day }
    val kcal = eaten.sumOf { it.kcal }
    val protein = eaten.sumOf { it.protein }
    val drunk = water[day] ?: 0

    fun setFoods(list: List<FoodLog>) {
        foods = list
        SportStore.saveFood(ctx, list)
    }

    fun setWater(ml: Int) {
        water = water + (day to ml)
        TrackStore.saveMap(ctx, SportStore.WATER, water)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { DaySelector(date, to = LocalDate.now()) { date = it } }

        item {
            SectionCard {
                Text("$kcal / $kcalGoal kcal", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                SportProgress(kcal, kcalGoal)
                Spacer(Modifier.height(8.dp))
                Text("$protein / $proteinGoal g protein", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                SportProgress(protein, proteinGoal)
                Spacer(Modifier.height(10.dp))
                Button(onClick = { dialog = NutritionDialog.PICKER }, modifier = Modifier.fillMaxWidth()) { Text("🍽 Listeden yemek ekle") }
                OutlinedButton(onClick = { dialog = NutritionDialog.PHOTO }, modifier = Modifier.fillMaxWidth()) { Text("📷 Fotoğraftan ekle") }
                Row {
                    TextButton(onClick = { dialog = NutritionDialog.CUSTOM }) { Text("+ Listede yok") }
                    TextButton(onClick = { dialog = NutritionDialog.GOALS }) { Text("Hedefleri değiştir") }
                }
            }
        }

        if (eaten.isNotEmpty()) item {
            SectionCard {
                Text("Yediklerim", fontWeight = FontWeight.SemiBold)
                eaten.forEach { log ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(log.name, fontSize = 14.sp)
                            Text("${log.kcal} kcal · ${log.protein} g protein", fontSize = 12.sp, color = dimColor())
                        }
                        TextButton(onClick = { setFoods(foods.filterNot { it === log }) }) { Text("Sil", color = DEL_RED) }
                    }
                }
            }
        }

        item {
            SectionCard {
                Text("Su", fontWeight = FontWeight.SemiBold)
                Text("💧 ${liters(drunk)} / ${liters(waterGoal)}", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                SportProgress(drunk, waterGoal)
                Text("Dokununca eklenir:", fontSize = 12.sp, color = dimColor(), modifier = Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WATER_SIZES.forEach { ml ->
                        AssistChip(onClick = { setWater(drunk + ml) }, label = { Text("+ ${liters(ml)}") })
                    }
                }
                Row {
                    TextButton(onClick = { dialog = NutritionDialog.WATER_ADD }) { Text("Elle ekle") }
                    TextButton(onClick = { dialog = NutritionDialog.WATER_FIX }) { Text("Düzelt veya sıfırla") }
                    TextButton(onClick = { dialog = NutritionDialog.WATER_GOAL }) { Text("Hedef") }
                }
                HistoryChart(water, waterGoal) { liters(it) }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    fun number(s: String) = s.toIntOrNull() ?: 0

    when (dialog) {
        NutritionDialog.PICKER -> FoodPicker(
            summary = "$kcal / $kcalGoal kcal · $protein / $proteinGoal g protein",
            onDismiss = { dialog = null },
            onAsk = onAsk,
            onPick = { food, portions ->
                val name = food.name + " · " + (if (portions == 1.0) "" else "${decimal(portions)} x ") + food.portion
                setFoods(foods + FoodLog(day, name, (food.kcal * portions).roundToInt(), (food.protein * portions).roundToInt()))
            },
        )
        NutritionDialog.PHOTO -> FoodPhotoDialog(
            onDismiss = { dialog = null },
            onAdd = { meals ->
                setFoods(foods + meals.map { FoodLog(day, "${it.name} · ${it.portion}", it.kcal, it.protein) })
                dialog = null
            },
        )
        NutritionDialog.CUSTOM -> FieldsDialog(
            title = "Yemek ekle",
            fields = listOf(
                Field("Yemek", keyboard = KeyboardType.Text, maxLength = 60),
                Field("Kalori (kcal)", keyboard = KeyboardType.Number, maxLength = 4),
                Field("Protein (g), bilmiyorsan boş bırak", keyboard = KeyboardType.Number, maxLength = 3),
            ),
            valid = { (name, kcalText) -> name.isNotBlank() && number(kcalText) > 0 },
            onDismiss = { dialog = null },
            onSave = { (name, kcalText, proteinText) ->
                setFoods(foods + FoodLog(day, name.trim(), number(kcalText), number(proteinText)))
                dialog = null
            },
        )
        NutritionDialog.GOALS -> FieldsDialog(
            title = "Günlük hedefler",
            fields = listOf(
                Field("Kalori (kcal)", kcalGoal.toString(), KeyboardType.Number, 4),
                Field("Protein (g)", proteinGoal.toString(), KeyboardType.Number, 3),
            ),
            hint = "1900 kcal altına inmeden önce diyetisyene danış.",
            valid = { (k, p) -> number(k) >= 1500 && number(p) > 0 },
            onDismiss = { dialog = null },
            onSave = { (k, p) ->
                kcalGoal = number(k)
                proteinGoal = number(p)
                SportStore.saveKcalGoal(ctx, kcalGoal)
                SportStore.saveProteinGoal(ctx, proteinGoal)
                dialog = null
            },
        )
        NutritionDialog.WATER_ADD -> LiterDialog("Ne kadar içtin?", 0, { dialog = null }) { setWater(drunk + it) }
        NutritionDialog.WATER_FIX -> LiterDialog("Bu günün toplam suyu", drunk, { dialog = null }, onReset = { setWater(0) }) { setWater(it) }
        NutritionDialog.WATER_GOAL -> LiterDialog("Günlük su hedefi", waterGoal, { dialog = null }) {
            waterGoal = it
            SportStore.saveWaterGoal(ctx, it)
        }
        null -> Unit
    }
}

/** Litre girilen pencere; değeri mililitre olarak verir. */
@Composable
private fun LiterDialog(title: String, ml: Int, onClose: () -> Unit, onReset: (() -> Unit)? = null, onSave: (Int) -> Unit) = FieldsDialog(
    title = title,
    fields = listOf(Field("Litre (ör. 0,75)", if (ml > 0) decimal(ml / 1000.0) else "")),
    valid = { (l) -> (parseDecimal(l) ?: 0.0) in 0.01..10.0 },
    onDismiss = onClose,
    onDelete = onReset?.let { { it(); onClose() } },
    onSave = { (l) -> onSave(((parseDecimal(l) ?: 0.0) * 1000).roundToInt()); onClose() },
)

/** Aranabilir yemek listesi; seçilen yemek porsiyon sayısıyla eklenir, liste açık kalır. */
@Composable
private fun FoodPicker(summary: String, onDismiss: () -> Unit, onAsk: (String) -> Unit, onPick: (Food, Double) -> Unit) {
    val ctx = LocalContext.current
    var all by remember { mutableStateOf(Foods.all(ctx)) }
    val categories = remember(all) { all.map { it.category }.distinct() }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<Food?>(null) }
    val shown = remember(all, query, category) { Foods.search(all, query).filter { category == null || it.category == category } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.systemBarsPadding().imePadding().padding(horizontal = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Yemek listesi", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(summary, fontSize = 12.sp, color = dimColor())
                    }
                    TextButton(onClick = onDismiss) { Text("Bitti") }
                }
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text("Yemek ara") }, modifier = Modifier.fillMaxWidth(),
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(categories) { c ->
                        FilterChip(selected = category == c, onClick = { category = if (category == c) null else c }, label = { Text(c) })
                    }
                }
                Text(
                    FoodLevel.entries.joinToString(" · ") { "${it.mark} ${it.label}" } + " · değerler yaklaşıktır",
                    fontSize = 12.sp, color = dimColor(),
                )
                if (query.isNotBlank()) {
                    TextButton(onClick = {
                        onAsk("\"${query.trim()}\" yemeğinin bir porsiyonunun kalorisini ve proteinini araştır, yemek listeme ekle. Günlüğe yazma.")
                    }) { Text("🤖 \"${query.trim()}\" listede yoksa asistana araştırt") }
                }
                LazyColumn(Modifier.weight(1f)) {
                    items(shown, key = { it.name }) { food ->
                        Row(Modifier.fillMaxWidth().clickable { picked = food }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${food.level.mark} ${food.name}", fontSize = 15.sp)
                                Text(food.portion, fontSize = 12.sp, color = dimColor())
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("${food.kcal} kcal", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text("${food.protein} g protein", fontSize = 12.sp, color = dimColor())
                            }
                        }
                    }
                }
            }
        }
    }

    picked?.let { food ->
        FieldsDialog(
            title = food.name,
            hint = "1 porsiyon = ${food.portion}, ${food.kcal} kcal",
            fields = listOf(Field("Kaç porsiyon? (ör. 0,5 veya 2)", "1")),
            valid = { (n) -> (parseDecimal(n) ?: 0.0) in 0.1..20.0 },
            onDismiss = { picked = null },
            onDelete = if (food.category == Foods.ADDED) ({ Foods.remove(ctx, food); all = Foods.all(ctx); picked = null }) else null,
            onSave = { (n) -> onPick(food, parseDecimal(n) ?: 1.0); picked = null },
        )
    }
}
