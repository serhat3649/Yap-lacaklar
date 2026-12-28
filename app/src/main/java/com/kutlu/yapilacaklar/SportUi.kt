@file:OptIn(ExperimentalMaterial3Api::class)

package com.kutlu.yapilacaklar

import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateValue
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val MOTION_FRAMES = 20
private const val MOTION_COLUMNS = 4
private val MONTH_FORMAT = DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("tr-TR"))
internal val DAY_FORMAT = DateTimeFormatter.ofPattern("d MMMM EEEE", Locale.forLanguageTag("tr-TR"))

@Composable
fun SportScreen(onAsk: (String) -> Unit) {
    var sub by rememberSaveable { mutableIntStateOf(0) }
    // Yol haritasından seçilen gün; antrenman sayfası bu günle açılır
    var opened by remember { mutableStateOf<LocalDate?>(null) }
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = sub, containerColor = MaterialTheme.colorScheme.background) {
            listOf("Antrenman", "Beslenme", "İlerleme", "Yol haritası").forEachIndexed { i, label ->
                Tab(selected = sub == i, onClick = { sub = i; opened = null }) {
                    Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(vertical = 14.dp))
                }
            }
        }
        Box(Modifier.weight(1f)) {
            when (sub) {
                0 -> WorkoutScreen(opened)
                1 -> NutritionScreen(onAsk)
                2 -> ProgressScreen()
                else -> RoadmapScreen(onOpen = { opened = it; sub = 0 })
            }
        }
    }
}

@Composable
private fun WorkoutScreen(initial: LocalDate?) {
    val ctx = LocalContext.current
    var program by remember { mutableStateOf(SportStore.loadPlan(ctx)) }
    var done by remember(SportNav.version) { mutableStateOf(SportStore.loadDone(ctx)) }
    var lifts by remember { mutableStateOf(SportStore.loadLifts(ctx)) }
    var date by remember { mutableStateOf(initial ?: maxOf(LocalDate.now(), program.firstDay)) }

    var liftFor by remember { mutableStateOf<Exercise?>(null) }
    var guideFor by remember { mutableStateOf<String?>(null) }
    var showReminder by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }

    val key = date.toString()
    val plan = program.day(date) ?: return
    val current = program.program(date) ?: return
    val isDone = key in done

    fun toggleDone() {
        SportStore.setDone(ctx, key, !isDone)
        done = SportStore.loadDone(ctx)
    }

    fun saveLift(name: String, log: LiftLog?) {
        SportStore.saveLift(ctx, key, name, log)
        lifts = SportStore.loadLifts(ctx)
        liftFor = null
    }

    // Salon gününde antrenman bitene kadar ekran açık kalır
    val training = plan.kind == SportKind.GYM && date == LocalDate.now()
    val view = LocalView.current
    DisposableEffect(training && !isDone) {
        view.keepScreenOn = training && !isDone
        onDispose { view.keepScreenOn = false }
    }

    Column(Modifier.fillMaxSize()) {
        if (training) TimerBar(plan.exercises, lifts) { run, held ->
            val log = lifts[run.day]?.get(run.hold)
            val reps = listOfNotNull(log?.reps?.ifBlank { null }, "$held").joinToString("-")
            SportStore.saveLift(ctx, run.day, run.hold ?: return@TimerBar, LiftLog(log?.kg ?: 0.0, reps))
            lifts = SportStore.loadLifts(ctx)
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${plan.week}. hafta", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        current.name.ifBlank { null }?.let { Text(it, fontSize = 12.sp, color = dimColor()) }
                    }
                    TextButton(onClick = { showReminder = true }) { Text("🔔 Saat") }
                    TextButton(onClick = { showEditor = true }) { Text("Programı düzenle") }
                }
            }

            // Gün seçici
            item {
                DaySelector(date, from = program.firstDay) { date = it }
            }

            // Günün programı
            item {
                SectionCard {
                    Text(plan.title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    if (plan.kind == SportKind.GYM) {
                        Text(
                            "Önce 5-10 dk ısın. Kardiyo en sonda: koşu bandı, eliptik veya bisiklet. Ağırlık girmek için harekete dokun.",
                            fontSize = 12.sp, color = dimColor(),
                        )
                    }
                    if (plan.kind == SportKind.WALK) {
                        TrackStore.loadMap(ctx, SportStore.STEPS)[key]?.let {
                            Text("👟 $it adım", fontSize = 14.sp, color = dimColor())
                        }
                    }
                    plan.exercises.forEach { e ->
                        ExerciseRow(
                            exercise = e,
                            log = lifts[key]?.get(e.name),
                            previous = SportStore.previous(lifts, e.name, key),
                            suggestion = SportStore.suggest(program, e.name, SportStore.previous(lifts, e.name, key)),
                            onClick = { liftFor = e },
                            onHold = e.holdSeconds?.takeIf { training }?.let { { SportTimer.start(ctx, it, e.name) } },
                            onGuide = { guideFor = e.name },
                        )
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
                val active = program.block(date).filter { program.day(it)?.kind != SportKind.REST }
                val count = active.count { it.toString() in done }
                SectionCard {
                    Text("$count / ${active.size} gün tamamlandı", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    SportProgress(count, active.size)
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    // ---- pencereler ----
    liftFor?.let { e ->
        val log = lifts[key]?.get(e.name)
        val suggested = SportStore.suggest(program, e.name, SportStore.previous(lifts, e.name, key))?.kg
        FieldsDialog(
            title = e.name,
            hint = "Hedef: ${e.target}. Ağırlığı istediğin gibi değiştir, tekrarları set set yaz. Sonraki öneri buna göre çıkar.",
            fields = listOf(
                Field("Ağırlık (kg), yoksa boş bırak", (if (log != null) log.kg.takeIf { it > 0 } else suggested)?.let { decimal(it) } ?: ""),
                Field("Yapılan (ör. 12-12-10)", log?.reps ?: "", KeyboardType.Phone, 20),
            ),
            valid = { (kg, reps) -> (kg.isBlank() || parseDecimal(kg) != null) && (kg.isNotBlank() || reps.isNotBlank()) },
            onDismiss = { liftFor = null },
            onDelete = if (log != null) ({ saveLift(e.name, null) }) else null,
            onSave = { (kg, reps) -> saveLift(e.name, LiftLog(parseDecimal(kg) ?: 0.0, reps.trim())) },
        )
    }

    guideFor?.let { name ->
        val guide = SPORT_GUIDES.getValue(name)
        AlertDialog(
            onDismissRequest = { guideFor = null },
            title = { Text(name) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MotionView(name)
                    Text("Kırmızı: çalışan kas", fontSize = 12.sp, color = dimColor())
                    Text("Nasıl yapılır", fontWeight = FontWeight.SemiBold)
                    Text(guide.how)
                    Text("Sık yapılan hatalar", fontWeight = FontWeight.SemiBold)
                    Text(guide.mistakes)
                    Text("Eklemde keskin ağrı olursa bırak.", fontSize = 12.sp, color = dimColor())
                }
            },
            confirmButton = { TextButton(onClick = { guideFor = null }) { Text("Tamam") } },
            dismissButton = {
                TextButton(onClick = {
                    val query = Uri.encode("$name nasıl yapılır")
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$query")))
                }) { Text("Gerçek video") }
            },
        )
    }

    if (showReminder) ReminderDialog(onDismiss = { showReminder = false })

    if (showEditor) {
        ProgramEditor(
            initial = program.program(maxOf(LocalDate.now(), program.firstDay)) ?: return,
            onDismiss = { showEditor = false },
            onSave = { changed, restart ->
                program = program.changed(changed, restart)
                SportStore.savePlan(ctx, program)
                showEditor = false
            },
        )
    }
}

/** Oklarla gün değiştirir; [from] ve [to] dışına çıkmaz. */
@Composable
internal fun DaySelector(date: LocalDate, from: LocalDate? = null, to: LocalDate? = null, onChange: (LocalDate) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onChange(date.minusDays(1)) }, enabled = from == null || date > from) { Text("‹", fontSize = 26.sp) }
        Text(
            (if (date == LocalDate.now()) "Bugün · " else "") + date.format(DAY_FORMAT),
            modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
            fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
        )
        TextButton(onClick = { onChange(date.plusDays(1)) }, enabled = to == null || date < to) { Text("›", fontSize = 26.sp) }
    }
}

/** Programın dönemleri; dokununca o dönemin ilk günü açılır. */
@Composable
private fun RoadmapScreen(onOpen: (LocalDate) -> Unit) {
    val ctx = LocalContext.current
    val plan = remember { SportStore.loadPlan(ctx) }
    val current = plan.program(maxOf(LocalDate.now(), plan.firstDay))
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(plan.programs.distinctBy { it.start }) { p ->
            Box(Modifier.clickable { onOpen(p.start) }) {
                SectionCard {
                    Row {
                        Text(
                            p.name.ifBlank { "Kendi programım" }, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                            color = if (p.start == current?.start) OK_GREEN else Color.Unspecified,
                        )
                        Text(p.start.format(MONTH_FORMAT), fontSize = 13.sp, color = dimColor())
                    }
                    if (p.note.isNotBlank()) Text(p.note, fontSize = 13.sp)
                }
            }
        }
        item { Text("Programını görmek için bir döneme dokun.", fontSize = 12.sp, color = dimColor()) }
    }
}

@Composable
private fun ExerciseRow(
    exercise: Exercise,
    log: LiftLog?,
    previous: Pair<String, LiftLog>?,
    suggestion: Suggestion?,
    onClick: () -> Unit,
    onHold: (() -> Unit)?,
    onGuide: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(exercise.name, fontSize = 16.sp)
            Text(
                listOfNotNull(
                    exercise.target, SPORT_GUIDES[exercise.name]?.area, previous?.let { "geçen: ${it.second.text}" },
                ).joinToString(" · "),
                fontSize = 12.sp, color = dimColor(),
            )
            if (log == null && suggestion != null) {
                Text("Önerilen: ${decimal(suggestion.kg)} kg (${suggestion.reason})", fontSize = 12.sp, color = OK_GREEN)
            }
            if (onHold != null) {
                OutlinedButton(onClick = onHold, enabled = SportTimer.run == null) { Text("⏱ ${exercise.holdSeconds} sn tut") }
            }
        }
        if (exercise.name in SPORT_GUIDES) TextButton(onClick = onGuide) { Text("▶ Nasıl?") }
        Text(
            log?.text ?: "Gir", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            color = if (log != null) OK_GREEN else MaterialTheme.colorScheme.primary,
        )
    }
}

/** Hareketin hazır karelerini (assets/sport, 4x5 dizilim) ileri geri oynatır. */
@Composable
private fun MotionView(name: String) {
    val ctx = LocalContext.current
    val sheet by produceState<ImageBitmap?>(null, name) {
        value = withContext(Dispatchers.IO) {
            val file = "sport/${name.lowercase(Locale.ROOT).replace(' ', '_')}.webp"
            ctx.assets.open(file).use { BitmapFactory.decodeStream(it) }.asImageBitmap()
        }
    }
    val frame by rememberInfiniteTransition(label = "hareket").animateValue(
        initialValue = 0, targetValue = MOTION_FRAMES - 1, typeConverter = Int.VectorConverter, label = "kare",
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Reverse),
    )
    Canvas(Modifier.fillMaxWidth().aspectRatio(440f / 418f).clip(RoundedCornerShape(12.dp))) {
        val image = sheet ?: return@Canvas
        val cell = IntSize(image.width / MOTION_COLUMNS, image.height * MOTION_COLUMNS / MOTION_FRAMES)
        drawImage(
            image,
            srcOffset = IntOffset(frame % MOTION_COLUMNS * cell.width, frame / MOTION_COLUMNS * cell.height),
            srcSize = cell,
            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
        )
    }
}

/** Sayfanın üstünde sabit duran sıradaki set ve sayaç. [onHeld]: tutma bitince veya bırakılınca (sayaç, tutulan saniye). */
@Composable
private fun TimerBar(exercises: List<Exercise>, lifts: LiftDays, onHeld: (SportTimer.Run, Int) -> Unit) {
    val ctx = LocalContext.current
    var session by remember { mutableStateOf(SportSession.load(ctx)) }
    var showOrder by remember { mutableStateOf(false) }

    fun update(s: SportSession) {
        SportSession.save(ctx, s)
        session = s
    }

    fun held(run: SportTimer.Run, seconds: Int) {
        update(session.finished(run.hold ?: return).copy(restDue = true))
        onHeld(run, seconds)
    }

    val run = SportTimer.run
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(run) {
        if (run == null) return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis()
            if (now >= run.endAt) break
            delay(100)
        }
        held(run, ((run.endAt - run.startAt) / 1000).toInt())
        SportTimer.run = null
    }

    fun seconds(ms: Long) = ((ms + 999) / 1000).coerceAtLeast(0)

    val step = remember(session, lifts, exercises) { SportSession.step(ctx) }
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).clickable { showOrder = true }
            .padding(start = 14.dp, end = 14.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(step?.title ?: "Ağırlıklar bitti", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(step?.detail ?: "Sırada kardiyo var", fontSize = 12.sp, color = dimColor())
        }
        Text("Sıra ▾", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
    }
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (run == null) {
            Text("Set bitti,\ndinlen:", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            listOf(60, 75, 90).forEach { s ->
                OutlinedButton(onClick = { update(session.rested(exercises)); SportTimer.start(ctx, s) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) {
                    Text("$s sn")
                }
            }
        } else {
            val preparing = now < run.startAt
            Column(Modifier.weight(1f)) {
                Text(if (preparing) "${run.hold}: yerini al" else run.hold ?: "Dinlenme", fontSize = 13.sp)
                Text(
                    "${seconds(if (preparing) run.startAt - now else run.endAt - now)} sn", fontSize = 34.sp, fontWeight = FontWeight.Bold,
                    color = if (preparing) MaterialTheme.colorScheme.onSurfaceVariant else OK_GREEN,
                )
            }
            Button(onClick = {
                val seconds = ((System.currentTimeMillis() - run.startAt) / 1000).toInt()
                SportTimer.stop(ctx)
                if (seconds > 0) held(run, seconds)
            }) { Text(if (run.hold == null) "Durdur" else "Bıraktım") }
        }
    }

    if (showOrder) OrderDialog(exercises, session, onChange = { update(it) }, onDismiss = { showOrder = false })
}

/** Hareket sırası: ada dokununca sıradaki o olur, − ve + biten set sayısını düzeltir. */
@Composable
private fun OrderDialog(exercises: List<Exercise>, session: SportSession, onChange: (SportSession) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sıradaki hareket") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Alet doluysa başka harekete dokun. Set sayısını − ve + ile düzelt.", fontSize = 12.sp, color = dimColor())
                exercises.forEach { e ->
                    val done = session.done[e.name] ?: 0
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            e.name, modifier = Modifier.weight(1f).clickable { onChange(session.copy(current = e.name)); onDismiss() }.padding(vertical = 10.dp),
                            color = if (done >= e.setCount) OK_GREEN else Color.Unspecified,
                            fontWeight = if (e == session.next(exercises)) FontWeight.Bold else null,
                        )
                        TextButton(onClick = { onChange(session.setCount(e.name, done - 1)) }, enabled = done > 0) { Text("−") }
                        Text("$done/${e.setCount}")
                        TextButton(onClick = { onChange(session.setCount(e.name, done + 1)) }) { Text("+") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tamam") } },
    )
}

@Composable
private fun ReminderDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var s by remember { mutableStateOf(SportReminder.load(ctx)) }

    @Composable
    fun timeRow(label: String, minute: Int, onPick: (Int) -> Unit) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f))
            TextButton(enabled = s.on, onClick = {
                TimePickerDialog(ctx, { _, h, m -> onPick(h * 60 + m) }, minute / 60, minute % 60, true).show()
            }) { Text(LugatReminder.hhmm(minute), fontSize = 20.sp) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Spor hatırlatması") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Açık", modifier = Modifier.weight(1f))
                    Switch(checked = s.on, onCheckedChange = { s = s.copy(on = it) })
                }
                timeRow("Hatırlat", s.morning) { s = s.copy(morning = it) }
                timeRow("Yapmadıysam tekrar sor", s.evening) { s = s.copy(evening = it) }
                Text("Pazar sabahı tartılmayı da hatırlatır. Dinlenme günlerinde bildirim gelmez.", fontSize = 12.sp, color = dimColor())
            }
        },
        confirmButton = { TextButton(onClick = { SportReminder.save(ctx, s); onDismiss() }) { Text("Kaydet") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

@Composable
internal fun SportProgress(value: Int, goal: Int) {
    LinearProgressIndicator(
        progress = { if (goal <= 0) 0f else (value.toFloat() / goal).coerceAtMost(1f) },
        modifier = Modifier.fillMaxWidth().height(6.dp),
        color = OK_GREEN,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
    )
}

internal data class Field(
    val label: String,
    val value: String = "",
    val keyboard: KeyboardType = KeyboardType.Decimal,
    val maxLength: Int = 6,
)

/** Bir veya birkaç alanlı giriş penceresi; değerler alan sırasıyla verilir. */
@Composable
internal fun FieldsDialog(
    title: String,
    fields: List<Field>,
    valid: (List<String>) -> Boolean,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
    hint: String? = null,
    onDelete: (() -> Unit)? = null,
) {
    var values by remember { mutableStateOf(fields.map { it.value }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (hint != null) Text(hint, fontSize = 14.sp, color = dimColor())
                fields.forEachIndexed { i, f ->
                    OutlinedTextField(
                        value = values[i],
                        onValueChange = { v -> values = values.toMutableList().also { it[i] = v.take(f.maxLength) } },
                        label = { Text(f.label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = f.keyboard),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid(values), onClick = { onSave(values) }) { Text("Kaydet") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Sil", color = DEL_RED) }
                TextButton(onClick = onDismiss) { Text("Vazgeç") }
            }
        },
    )
}
