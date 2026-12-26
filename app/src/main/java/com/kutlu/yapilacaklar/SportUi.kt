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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DAY_FORMAT = DateTimeFormatter.ofPattern("d MMMM EEEE", Locale.forLanguageTag("tr-TR"))
private val SHORT_FORMAT = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("tr-TR"))

private fun liftText(l: LiftLog): String =
    listOfNotNull(l.kg.takeIf { it > 0 }?.let { "${decimal(it)} kg" }, l.reps.ifBlank { null }).joinToString(" · ")

@Composable
fun SportScreen() {
    val ctx = LocalContext.current
    var done by remember { mutableStateOf(SportStore.loadDone(ctx)) }
    var lifts by remember { mutableStateOf(SportStore.loadLifts(ctx)) }
    var body by remember { mutableStateOf(SportStore.loadBody(ctx)) }
    var goal by remember { mutableStateOf(SportStore.loadGoal(ctx)) }
    var date by remember { mutableStateOf(maxOf(LocalDate.now(), SportPlan.START)) }

    var liftFor by remember { mutableStateOf<Exercise?>(null) }
    var bodyFor by remember { mutableStateOf<String?>(null) }
    var showGoal by remember { mutableStateOf(false) }

    val key = date.toString()
    val plan = SportPlan.day(date) ?: return
    val isDone = key in done

    fun toggleDone() {
        done = if (isDone) done - key else done + key
        SportStore.saveDone(ctx, done)
    }

    fun saveLift(name: String, log: LiftLog?) {
        val day = lifts[key].orEmpty()
        lifts = lifts + (key to if (log == null) day - name else day + (name to log))
        SportStore.saveLifts(ctx, lifts)
    }

    fun saveBody(day: String, log: BodyLog?) {
        body = (body.filterNot { it.date == day } + listOfNotNull(log)).sortedBy { it.date }
        SportStore.saveBody(ctx, body)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ScreenTitle("Spor", "${plan.week}. hafta") }

        // Gün seçici
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { date = date.minusDays(1) }, enabled = date > SportPlan.START) {
                    Text("‹", fontSize = 26.sp)
                }
                Text(
                    (if (date == LocalDate.now()) "Bugün · " else "") + date.format(DAY_FORMAT),
                    modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = { date = date.plusDays(1) }) { Text("›", fontSize = 26.sp) }
            }
        }

        // Günün programı
        item {
            SectionCard {
                Text(plan.title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                if (plan.kind == SportKind.GYM) {
                    Text("Önce 5-10 dk ısın. Ağırlık girmek için harekete dokun.", fontSize = 12.sp, color = dimColor())
                }
                plan.exercises.forEach { e ->
                    val log = lifts[key]?.get(e.name)
                    val previous = SportStore.previous(lifts, e.name, key)
                    Row(
                        Modifier.fillMaxWidth().clickable { liftFor = e }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(e.name, fontSize = 16.sp)
                            Text(
                                e.target + (previous?.let { " · geçen: ${liftText(it)}" } ?: ""),
                                fontSize = 12.sp, color = dimColor(),
                            )
                        }
                        Text(
                            log?.let { liftText(it) } ?: "Gir", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            color = if (log != null) OK_GREEN else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (plan.kind != SportKind.REST) {
                    Spacer(Modifier.height(8.dp))
                    if (isDone) {
                        OutlinedButton(onClick = { toggleDone() }, modifier = Modifier.fillMaxWidth()) {
                            Text("✓ Yapıldı", color = OK_GREEN)
                        }
                    } else {
                        Button(
                            onClick = { toggleDone() }, modifier = Modifier.fillMaxWidth(),
                            enabled = date <= LocalDate.now(),
                        ) { Text("Yapıldı olarak işaretle") }
                    }
                }
            }
        }

        // 4 haftalık ilerleme
        item {
            val active = SportPlan.block(date).filter { SportPlan.day(it)?.kind != SportKind.REST }
            val count = active.count { it.toString() in done }
            SectionCard {
                Text("$count / ${active.size} gün tamamlandı", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { count.toFloat() / active.size },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = OK_GREEN,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }

        // Kilo takibi
        item {
            SectionCard {
                Text("Kilo takibi", fontWeight = FontWeight.SemiBold)
                val last = body.lastOrNull()
                if (last == null) {
                    Text("Haftada bir, sabah aç karnına tartılıp gir.", fontSize = 13.sp, color = dimColor())
                } else {
                    val change = last.kg - body.first().kg
                    Text("${decimal(last.kg)} kg", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Başlangıca göre ${if (change > 0) "+" else ""}${decimal(change)} kg" +
                            if (goal > 0 && last.kg > goal) " · hedefe ${decimal(last.kg - goal)} kg" else "",
                        fontSize = 13.sp, color = dimColor(),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { bodyFor = LocalDate.now().toString() }) { Text("+ Kilo gir") }
                    TextButton(onClick = { showGoal = true }) {
                        Text(if (goal > 0) "Hedef: ${decimal(goal)} kg" else "Hedef belirle")
                    }
                }
                body.takeLast(8).reversed().forEach { b ->
                    Row(Modifier.fillMaxWidth().clickable { bodyFor = b.date }.padding(vertical = 8.dp)) {
                        Text(LocalDate.parse(b.date).format(SHORT_FORMAT), modifier = Modifier.weight(1f), fontSize = 14.sp)
                        Text(
                            "${decimal(b.kg)} kg" + if (b.waist > 0) " · bel ${decimal(b.waist)} cm" else "",
                            fontSize = 14.sp,
                        )
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    // ---- pencereler ----
    liftFor?.let { e ->
        val log = lifts[key]?.get(e.name)
        TwoFieldDialog(
            title = e.name,
            hint = "Hedef: ${e.target}",
            first = if (e.weighted) "Ağırlık (kg)" else null,
            firstValue = log?.kg?.takeIf { it > 0 }?.let { decimal(it) } ?: "",
            second = if (e.weighted) "Yapılan tekrar (ör. 12-12-10)" else "Yapılan (ör. 20-20)",
            secondValue = log?.reps ?: "",
            valid = { kg, reps -> (kg.isBlank() || parseDecimal(kg) != null) && (kg.isNotBlank() || reps.isNotBlank()) },
            onDismiss = { liftFor = null },
            onDelete = if (log != null) ({ saveLift(e.name, null); liftFor = null }) else null,
            onSave = { kg, reps -> saveLift(e.name, LiftLog(parseDecimal(kg) ?: 0.0, reps.trim())); liftFor = null },
        )
    }

    bodyFor?.let { day ->
        val log = body.firstOrNull { it.date == day }
        TwoFieldDialog(
            title = LocalDate.parse(day).format(DAY_FORMAT),
            hint = "Bel ölçüsü isteğe bağlı.",
            first = "Kilo (kg)",
            firstValue = log?.let { decimal(it.kg) } ?: "",
            second = "Bel (cm)",
            secondValue = log?.waist?.takeIf { it > 0 }?.let { decimal(it) } ?: "",
            valid = { kg, waist -> parseDecimal(kg) != null && (waist.isBlank() || parseDecimal(waist) != null) },
            onDismiss = { bodyFor = null },
            onDelete = if (log != null) ({ saveBody(day, null); bodyFor = null }) else null,
            onSave = { kg, waist ->
                saveBody(day, BodyLog(day, parseDecimal(kg) ?: 0.0, parseDecimal(waist) ?: 0.0))
                bodyFor = null
            },
        )
    }

    if (showGoal) {
        TwoFieldDialog(
            title = "Hedef kilo",
            hint = null,
            first = "Kilo (kg)",
            firstValue = if (goal > 0) decimal(goal) else "",
            second = null,
            secondValue = "",
            valid = { kg, _ -> parseDecimal(kg) != null },
            onDismiss = { showGoal = false },
            onDelete = null,
            onSave = { kg, _ -> goal = parseDecimal(kg) ?: 0.0; SportStore.saveGoal(ctx, goal); showGoal = false },
        )
    }
}

/** En fazla iki alanlı giriş penceresi; etiketi null olan alan gösterilmez. */
@Composable
private fun TwoFieldDialog(
    title: String,
    hint: String?,
    first: String?,
    firstValue: String,
    second: String?,
    secondValue: String,
    valid: (String, String) -> Boolean,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)?,
    onSave: (String, String) -> Unit,
) {
    var a by remember { mutableStateOf(firstValue) }
    var b by remember { mutableStateOf(secondValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (hint != null) Text(hint, fontSize = 14.sp, color = dimColor())
                if (first != null) {
                    OutlinedTextField(
                        value = a, onValueChange = { a = it.take(6) }, singleLine = true,
                        label = { Text(first) }, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
                if (second != null) {
                    OutlinedTextField(
                        value = b, onValueChange = { b = it.take(20) }, singleLine = true,
                        label = { Text(second) }, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid(a, b), onClick = { onSave(a, b) }) { Text("Kaydet") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Sil", color = DEL_RED) }
                TextButton(onClick = onDismiss) { Text("Vazgeç") }
            }
        },
    )
}
