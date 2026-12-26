@file:OptIn(ExperimentalMaterial3Api::class)

package com.kutlu.yapilacaklar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import kotlin.math.roundToInt

private enum class NutritionDialog { PICKER, CUSTOM, GOALS, WATER_GOAL }

@Composable
internal fun NutritionScreen() {
    val ctx = LocalContext.current
    val today = TrackStore.dayKey()
    var foods by remember { mutableStateOf(SportStore.loadFood(ctx)) }
    var kcalGoal by remember { mutableIntStateOf(SportStore.loadKcalGoal(ctx)) }
    var proteinGoal by remember { mutableIntStateOf(SportStore.loadProteinGoal(ctx)) }
    var water by remember { mutableStateOf(TrackStore.loadMap(ctx, SportStore.WATER)) }
    var waterGoal by remember { mutableIntStateOf(SportStore.loadWaterGoal(ctx)) }
    var dialog by remember { mutableStateOf<NutritionDialog?>(null) }

    val eaten = foods.filter { it.date == today }
    val kcal = eaten.sumOf { it.kcal }
    val protein = eaten.sumOf { it.protein }
    val glasses = water[today] ?: 0

    fun setFoods(list: List<FoodLog>) {
        foods = list
        SportStore.saveFood(ctx, list)
    }

    fun setWater(n: Int) {
        water = water + (today to n.coerceAtLeast(0))
        TrackStore.saveMap(ctx, SportStore.WATER, water)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            SectionCard {
                Text("Bugün", fontWeight = FontWeight.SemiBold)
                Text("$kcal / $kcalGoal kcal", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                SportProgress(kcal, kcalGoal)
                Spacer(Modifier.height(8.dp))
                Text("$protein / $proteinGoal g protein", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                SportProgress(protein, proteinGoal)
                Spacer(Modifier.height(10.dp))
                Button(onClick = { dialog = NutritionDialog.PICKER }, modifier = Modifier.fillMaxWidth()) { Text("🍽 Listeden yemek ekle") }
                Row {
                    TextButton(onClick = { dialog = NutritionDialog.CUSTOM }) { Text("+ Listede yok") }
                    TextButton(onClick = { dialog = NutritionDialog.GOALS }) { Text("Hedefleri değiştir") }
                }
            }
        }

        if (eaten.isNotEmpty()) item {
            SectionCard {
                Text("Bugün yediklerim", fontWeight = FontWeight.SemiBold)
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("💧 $glasses / $waterGoal bardak", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { setWater(glasses - 1) }, enabled = glasses > 0) { Text("−") }
                    OutlinedButton(onClick = { setWater(glasses + 1) }) { Text("+") }
                }
                SportProgress(glasses, waterGoal)
                TextButton(onClick = { dialog = NutritionDialog.WATER_GOAL }) { Text("Hedefi değiştir") }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    fun number(s: String) = s.toIntOrNull() ?: 0

    when (dialog) {
        NutritionDialog.PICKER -> FoodPicker(
            summary = "$kcal / $kcalGoal kcal · $protein / $proteinGoal g protein",
            onDismiss = { dialog = null },
            onPick = { food, portions ->
                val name = food.name + " · " + (if (portions == 1.0) "" else "${decimal(portions)} x ") + food.portion
                setFoods(foods + FoodLog(today, name, (food.kcal * portions).roundToInt(), (food.protein * portions).roundToInt()))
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
                setFoods(foods + FoodLog(today, name.trim(), number(kcalText), number(proteinText)))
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
        NutritionDialog.WATER_GOAL -> FieldsDialog(
            title = "Günlük su hedefi (bardak)",
            fields = listOf(Field("Hedef", waterGoal.toString(), KeyboardType.Number, 2)),
            valid = { (n) -> number(n) > 0 },
            onDismiss = { dialog = null },
            onSave = { (n) ->
                waterGoal = number(n)
                SportStore.saveWaterGoal(ctx, waterGoal)
                dialog = null
            },
        )
        null -> Unit
    }
}

/** Aranabilir yemek listesi; seçilen yemek porsiyon sayısıyla eklenir, liste açık kalır. */
@Composable
private fun FoodPicker(summary: String, onDismiss: () -> Unit, onPick: (Food, Double) -> Unit) {
    val ctx = LocalContext.current
    val all = remember { Foods.all(ctx) }
    val categories = remember { all.map { it.category }.distinct() }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<Food?>(null) }
    val shown = remember(query, category) { Foods.search(all, query).filter { category == null || it.category == category } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.systemBarsPadding().imePadding().padding(horizontal = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Yemek listesi", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("Bugün: $summary", fontSize = 12.sp, color = dimColor())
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
            onSave = { (n) -> onPick(food, parseDecimal(n) ?: 1.0); picked = null },
        )
    }
}
