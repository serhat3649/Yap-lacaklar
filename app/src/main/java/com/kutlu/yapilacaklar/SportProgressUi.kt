package com.kutlu.yapilacaklar

import android.Manifest
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SHORT_FORMAT = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("tr-TR"))

/** Hedef çizgisinin eğimi. */
private const val KG_PER_WEEK = 0.75
private const val KG_PER_DAY = KG_PER_WEEK / 7

@Composable
internal fun ProgressScreen() {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { WeightCard() }
        item { StepsCard() }
        item { PhotosCard() }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

// ---------------- Kilo ----------------

@Composable
private fun WeightCard() {
    val ctx = LocalContext.current
    var body by remember { mutableStateOf(SportStore.loadBody(ctx)) }
    var goal by remember { mutableStateOf(SportStore.loadGoal(ctx)) }
    var editing by remember { mutableStateOf<String?>(null) }
    var showGoal by remember { mutableStateOf(false) }

    fun save(day: String, log: BodyLog?) {
        SportStore.saveBody(ctx, day, log)
        body = SportStore.loadBody(ctx)
        editing = null
    }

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
            WeightChart(body, goal)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { editing = LocalDate.now().toString() }) { Text("+ Kilo gir") }
            TextButton(onClick = { showGoal = true }) {
                Text(if (goal > 0) "Hedef: ${decimal(goal)} kg" else "Hedef belirle")
            }
        }
        body.takeLast(8).reversed().forEach { b ->
            Row(Modifier.fillMaxWidth().clickable { editing = b.date }.padding(vertical = 8.dp)) {
                Text(LocalDate.parse(b.date).format(SHORT_FORMAT), modifier = Modifier.weight(1f), fontSize = 14.sp)
                Text("${decimal(b.kg)} kg" + if (b.waist > 0) " · bel ${decimal(b.waist)} cm" else "", fontSize = 14.sp)
            }
        }
    }

    editing?.let { day ->
        val log = body.firstOrNull { it.date == day }
        FieldsDialog(
            title = LocalDate.parse(day).format(DAY_FORMAT),
            hint = "Bel ölçüsü isteğe bağlı.",
            fields = listOf(
                Field("Kilo (kg)", log?.let { decimal(it.kg) } ?: ""),
                Field("Bel (cm)", log?.waist?.takeIf { it > 0 }?.let { decimal(it) } ?: ""),
            ),
            valid = { (kg, waist) -> parseDecimal(kg) != null && (waist.isBlank() || parseDecimal(waist) != null) },
            onDismiss = { editing = null },
            onDelete = if (log != null) ({ save(day, null) }) else null,
            onSave = { (kg, waist) -> save(day, BodyLog(day, parseDecimal(kg) ?: 0.0, parseDecimal(waist) ?: 0.0)) },
        )
    }

    if (showGoal) {
        FieldsDialog(
            title = "Hedef kilo",
            fields = listOf(Field("Kilo (kg)", if (goal > 0) decimal(goal) else "")),
            valid = { (kg) -> parseDecimal(kg) != null },
            onDismiss = { showGoal = false },
            onSave = { (kg) ->
                goal = parseDecimal(kg) ?: 0.0
                SportStore.saveGoal(ctx, goal)
                showGoal = false
            },
        )
    }
}

/** Düz çizgi: ölçülen kilo. Kesik çizgi: ilk ölçümden hedefe haftada KG_PER_WEEK. */
@Composable
private fun WeightChart(body: List<BodyLog>, goal: Double) {
    val firstDay = LocalDate.parse(body.first().date).toEpochDay()
    val points = body.map { (LocalDate.parse(it.date).toEpochDay() - firstDay).toFloat() to it.kg.toFloat() }
    val days = maxOf(points.last().first, 28f)
    val start = points.first().second
    val hasTarget = goal > 0 && goal < start
    val goalDay = if (hasTarget) ((start - goal) / KG_PER_DAY).toFloat() else 0f
    fun target(day: Float) = maxOf(start - day * KG_PER_DAY.toFloat(), goal.toFloat())

    val top = points.maxOf { it.second } + 0.5f
    val bottom = minOf(points.minOf { it.second }, if (hasTarget) target(days) else start) - 0.5f
    val line = MaterialTheme.colorScheme.primary
    val dashed = OK_GREEN

    Column(Modifier.padding(vertical = 8.dp)) {
        Text("${decimal(top.toDouble())} kg", fontSize = 11.sp, color = dimColor())
        Canvas(Modifier.fillMaxWidth().height(140.dp)) {
            fun at(day: Float, kg: Float) = Offset(day / days * size.width, (top - kg) / (top - bottom) * size.height)
            if (hasTarget) {
                val effect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                val bend = minOf(goalDay, days)
                drawLine(dashed, at(0f, start), at(bend, target(bend)), 2.dp.toPx(), pathEffect = effect)
                if (bend < days) drawLine(dashed, at(bend, target(bend)), at(days, target(days)), 2.dp.toPx(), pathEffect = effect)
            }
            points.zipWithNext { a, b -> drawLine(line, at(a.first, a.second), at(b.first, b.second), 3.dp.toPx()) }
            points.forEach { (day, kg) -> drawCircle(line, 4.dp.toPx(), at(day, kg)) }
        }
        Row {
            Text("${decimal(bottom.toDouble())} kg", fontSize = 11.sp, color = dimColor(), modifier = Modifier.weight(1f))
            Text(LocalDate.ofEpochDay(firstDay + days.toLong()).format(SHORT_FORMAT), fontSize = 11.sp, color = dimColor())
        }
        if (hasTarget) Text("Kesik çizgi: haftada ${decimal(KG_PER_WEEK)} kg hedefi", fontSize = 11.sp, color = dashed)
    }
}

// ---------------- Adım ----------------

@Composable
private fun StepsCard() {
    val ctx = LocalContext.current
    var steps by remember { mutableStateOf(TrackStore.loadMap(ctx, SportStore.STEPS)) }
    var permitted by remember { mutableStateOf(StepCounter.permitted(ctx)) }
    val supported = remember { StepCounter.supported(ctx) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permitted = it }
    LaunchedEffect(permitted) { StepCounter.sync(ctx) { steps = it } }

    SectionCard {
        Text("Adım sayısı", fontWeight = FontWeight.SemiBold)
        when {
            !supported -> Text(
                "Bu telefonda adım okunamıyor. Google Play hizmetlerini güncelleyip tekrar dene.",
                fontSize = 13.sp, color = dimColor(),
            )
            !permitted -> {
                Text("Adımların telefondan otomatik okunması için izin gerekiyor.", fontSize = 13.sp, color = dimColor())
                // İzin yalnızca Android 10 ve sonrasında istenir; öncesinde permitted hep true
                OutlinedButton(onClick = { ask.launch(Manifest.permission.ACTIVITY_RECOGNITION) }) { Text("İzin ver") }
            }
            else -> {
                val week = (-6..0).map { TrackStore.dayMs(it) }.map { it to (steps[TrackStore.dayKey(it)] ?: 0) }
                Text("Bugün ${week.last().second} / ${SportStore.STEP_GOAL}", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                SportProgress(week.last().second, SportStore.STEP_GOAL)
                week.reversed().drop(1).forEach { (ms, count) ->
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(LocalDate.parse(TrackStore.dayKey(ms)).format(SHORT_FORMAT), fontSize = 13.sp, modifier = Modifier.width(64.dp))
                        Column(Modifier.weight(1f)) { SportProgress(count, SportStore.STEP_GOAL) }
                        Text("$count", fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp))
                    }
                }
                Text("Sayım izin verdiğin andan itibaren başlar.", fontSize = 12.sp, color = dimColor())
            }
        }
    }
}

// ---------------- Fotoğraf ----------------

@Composable
private fun rememberPhoto(file: File): ImageBitmap? {
    val bitmap by produceState<ImageBitmap?>(null, file, file.lastModified()) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }
    }
    return bitmap
}

@Composable
private fun PhotosCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var photos by remember { mutableStateOf(SportPhotos.list(ctx)) }
    var opened by remember { mutableStateOf<File?>(null) }
    val shot = remember { File(File(ctx.cacheDir, "cam").apply { mkdirs() }, "ilerleme.jpg") }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) scope.launch {
            withContext(Dispatchers.IO) { SportPhotos.save(ctx, shot) }
            photos = SportPhotos.list(ctx)
        }
    }

    SectionCard {
        Text("İlerleme fotoğrafı", fontWeight = FontWeight.SemiBold)
        Text(
            "Ayda bir, aynı yerde ve aynı ışıkta çek. Yalnızca bu telefonda saklanır; uygulamayı silersen fotoğraflar da silinir.",
            fontSize = 13.sp, color = dimColor(),
        )
        OutlinedButton(onClick = {
            camera.launch(FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", shot))
        }) { Text("📷 Fotoğraf çek") }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(photos, key = { it.name }) { file ->
                Column(Modifier.width(110.dp).clickable { opened = file }) {
                    rememberPhoto(file)?.let {
                        Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(150.dp))
                    }
                    Text(SportPhotos.date(file).format(SHORT_FORMAT), fontSize = 12.sp)
                }
            }
        }
    }

    opened?.let { file ->
        AlertDialog(
            onDismissRequest = { opened = null },
            title = { Text(SportPhotos.date(file).format(DAY_FORMAT)) },
            text = { rememberPhoto(file)?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxWidth()) } },
            confirmButton = { TextButton(onClick = { opened = null }) { Text("Kapat") } },
            dismissButton = {
                TextButton(onClick = { file.delete(); photos = SportPhotos.list(ctx); opened = null }) {
                    Text("Sil", color = DEL_RED)
                }
            },
        )
    }
}
