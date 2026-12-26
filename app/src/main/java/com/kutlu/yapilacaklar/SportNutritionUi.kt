@file:OptIn(ExperimentalLayoutApi::class)

package com.kutlu.yapilacaklar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AssistChip
import androidx.compose.material3.OutlinedButton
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

/** Hazır besinler ve yaklaşık protein (g). */
private val FOODS = listOf(
    "Yumurta (1 adet)" to 6, "Tavuk (150 g)" to 45, "Kırmızı et (150 g)" to 38, "Balık (150 g)" to 33,
    "Ton balığı (1 kutu)" to 20, "Peynir (50 g)" to 8, "Yoğurt (1 kase)" to 8, "Süt (1 bardak)" to 7,
    "Mercimek çorbası (1 kase)" to 8, "Kuru baklagil (1 tabak)" to 12, "Badem (1 avuç)" to 6,
)

private enum class NutritionDialog { FOOD, PROTEIN_GOAL, WATER_GOAL }

@Composable
internal fun NutritionScreen() {
    val ctx = LocalContext.current
    val today = TrackStore.dayKey()
    var protein by remember { mutableStateOf(SportStore.loadProtein(ctx)) }
    var proteinGoal by remember { mutableIntStateOf(SportStore.loadProteinGoal(ctx)) }
    var water by remember { mutableStateOf(TrackStore.loadMap(ctx, SportStore.WATER)) }
    var waterGoal by remember { mutableIntStateOf(SportStore.loadWaterGoal(ctx)) }
    var dialog by remember { mutableStateOf<NutritionDialog?>(null) }

    val eaten = protein.filter { it.date == today }
    val total = eaten.sumOf { it.grams }
    val glasses = water[today] ?: 0

    fun setProtein(list: List<ProteinLog>) {
        protein = list
        SportStore.saveProtein(ctx, list)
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
                Text("Bugünkü protein", fontWeight = FontWeight.SemiBold)
                Text("$total / $proteinGoal g", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                SportProgress(total, proteinGoal)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FOODS.forEach { (name, grams) ->
                        AssistChip(
                            onClick = { setProtein(protein + ProteinLog(today, name, grams)) },
                            label = { Text("$name +$grams") },
                        )
                    }
                }
                Row {
                    TextButton(onClick = { dialog = NutritionDialog.FOOD }) { Text("+ Başka besin") }
                    TextButton(onClick = { dialog = NutritionDialog.PROTEIN_GOAL }) { Text("Hedefi değiştir") }
                }
                Text("Gramlar yaklaşık değerlerdir.", fontSize = 12.sp, color = dimColor())
            }
        }

        if (eaten.isNotEmpty()) item {
            SectionCard {
                Text("Bugün yediklerim", fontWeight = FontWeight.SemiBold)
                eaten.forEach { log ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(log.name, modifier = Modifier.weight(1f), fontSize = 14.sp)
                        Text("${log.grams} g", fontSize = 14.sp)
                        TextButton(onClick = { setProtein(protein.filterNot { it === log }) }) { Text("Sil", color = DEL_RED) }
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

    when (dialog) {
        NutritionDialog.FOOD -> FieldsDialog(
            title = "Besin ekle",
            fields = listOf(
                Field("Besin", keyboard = KeyboardType.Text, maxLength = 40),
                Field("Protein (g)", keyboard = KeyboardType.Number, maxLength = 3),
            ),
            valid = { (name, grams) -> name.isNotBlank() && (grams.toIntOrNull() ?: 0) > 0 },
            onDismiss = { dialog = null },
            onSave = { (name, grams) -> setProtein(protein + ProteinLog(today, name.trim(), grams.toInt())); dialog = null },
        )
        NutritionDialog.PROTEIN_GOAL -> GoalDialog("Günlük protein hedefi (g)", proteinGoal, { dialog = null }) {
            proteinGoal = it
            SportStore.saveProteinGoal(ctx, it)
        }
        NutritionDialog.WATER_GOAL -> GoalDialog("Günlük su hedefi (bardak)", waterGoal, { dialog = null }) {
            waterGoal = it
            SportStore.saveWaterGoal(ctx, it)
        }
        null -> Unit
    }
}

@Composable
private fun GoalDialog(title: String, value: Int, onClose: () -> Unit, onSave: (Int) -> Unit) = FieldsDialog(
    title = title,
    fields = listOf(Field("Hedef", value.toString(), KeyboardType.Number, 3)),
    valid = { (goal) -> (goal.toIntOrNull() ?: 0) > 0 },
    onDismiss = onClose,
    onSave = { (goal) -> onSave(goal.toInt()); onClose() },
)
