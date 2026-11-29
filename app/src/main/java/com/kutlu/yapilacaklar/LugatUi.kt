package com.kutlu.yapilacaklar

import android.app.TimePickerDialog
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale

private val L_GOLD = Color(0xFFB8862B)
private val L_GREEN = Color(0xFF2F9E6A)
private val L_RED = Color(0xFFD64545)
private val TRL: Locale = Locale.forLanguageTag("tr-TR")

@Composable
private fun dim() = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)

/** Kitap sekmesi: kitap takibi ve lügat kartları. */
@Composable
fun BookTabs() {
    var sub by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(LugatNav.open) { if (LugatNav.open) { sub = 1; LugatNav.open = false } }
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = sub, containerColor = MaterialTheme.colorScheme.background) {
            Tab(selected = sub == 0, onClick = { sub = 0 }, text = { Text("📖 Kitaplar") })
            Tab(selected = sub == 1, onClick = { sub = 1 }, text = { Text("📚 Lügat") })
        }
        Box(Modifier.weight(1f)) {
            if (sub == 0) BookScreen() else LugatScreen()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LugatScreen() {
    val ctx = LocalContext.current
    var cards by remember { mutableStateOf(Lugat.load(ctx)) }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var remOn by remember { mutableStateOf(LugatReminder.enabled(ctx)) }
    var slots by remember { mutableStateOf(LugatReminder.slots(ctx)) }
    var showRem by remember { mutableStateOf(false) }

    fun upsert(list: List<WordCard>) {
        val m = cards.associateBy { it.id }.toMutableMap()
        list.forEach { m[it.id] = it }
        cards = m.values.toList()
        Lugat.save(ctx, cards)
    }

    fun remove(c: WordCard) {
        cards = cards.filterNot { it.id == c.id }
        Lugat.save(ctx, cards)
    }

    val dueN = Lugat.due(cards).size
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("Tekrar ($dueN)", "Sayfa", "Kartlar (${cards.size})").forEachIndexed { i, s ->
                FilterChip(selected = mode == i, onClick = { mode = i }, label = { Text(s) })
            }
        }
        Text(
            if (remOn && slots.any { it.on }) "🔔 Hatırlatma: " + slots.filter { it.on }.joinToString(" · ") { LugatReminder.hhmm(it.minute) }
            else "🔕 Hatırlatma kapalı",
            fontSize = 13.sp, color = dim(),
            modifier = Modifier.fillMaxWidth().clickable { showRem = true }.padding(horizontal = 18.dp, vertical = 4.dp),
        )
        Box(Modifier.weight(1f)) {
            when (mode) {
                0 -> ReviewPane(cards, onRate = { upsert(listOf(it)) }, onGoPage = { mode = 1 })
                1 -> PagePane(cards, onAdd = { upsert(it); mode = 0 })
                else -> CardsPane(cards, onSave = { upsert(listOf(it)) }, onDelete = ::remove, onAdd = { upsert(listOf(it)) })
            }
        }
    }
    if (showRem) {
        ReminderDialog(remOn, slots, onDismiss = { showRem = false }) { o, s ->
            remOn = o; slots = s
            LugatReminder.save(ctx, o, s)
            showRem = false
        }
    }
}

@Composable
private fun ReminderDialog(
    on: Boolean,
    slots: List<LugatReminder.Slot>,
    onDismiss: () -> Unit,
    onSave: (Boolean, List<LugatReminder.Slot>) -> Unit,
) {
    val ctx = LocalContext.current
    var o by remember { mutableStateOf(on) }
    var s by remember { mutableStateOf(slots) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lügat hatırlatması") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Hatırlat", modifier = Modifier.weight(1f))
                    Switch(checked = o, onCheckedChange = { o = it })
                }
                Text("Sırası gelen kart varsa bu saatlerde bildirim gelir.", fontSize = 13.sp, color = dim())
                s.forEachIndexed { i, sl ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = sl.on, enabled = o,
                            onCheckedChange = { v -> s = s.toMutableList().also { it[i] = sl.copy(on = v) } })
                        TextButton(enabled = o && sl.on, onClick = {
                            TimePickerDialog(ctx, { _, h, m ->
                                s = s.toMutableList().also { it[i] = sl.copy(minute = h * 60 + m) }
                            }, sl.minute / 60, sl.minute % 60, true).show()
                        }) { Text(LugatReminder.hhmm(sl.minute), fontSize = 20.sp) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(o, s) }) { Text("Kaydet") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

// =====================================================================
// TEKRAR
// =====================================================================

@Composable
private fun ReviewPane(cards: List<WordCard>, onRate: (WordCard) -> Unit, onGoPage: () -> Unit) {
    val due = Lugat.due(cards)
    val cur = due.firstOrNull()
    var shown by remember(cur?.id, cur?.due) { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (cur == null) {
            WordCardBox {
                Text(if (cards.isEmpty()) "Henüz kart yok" else "Bugünlük bitti 🎉",
                    fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif)
                Spacer(Modifier.height(8.dp))
                val next = cards.minByOrNull { it.due }
                Text(
                    if (cards.isEmpty()) "Okuduğun sayfanın fotoğrafını çek, bilmediğin kelimelere dokun; kartlar burada birikir."
                    else "Sıradaki tekrar: ${Lugat.whenText(next!!.due)}",
                    color = dim(), textAlign = TextAlign.Center,
                )
                if (cards.isEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onGoPage) { Text("Sayfa ekle") }
                }
            }
        } else {
            Text("Kalan: ${due.size}", fontSize = 13.sp, color = dim())
            WordCardBox {
                Text(cur.word, fontSize = 36.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif,
                    textAlign = TextAlign.Center)
                if (cur.sentence.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(highlight(cur.sentence, cur.word), fontSize = 16.sp, fontFamily = FontFamily.Serif,
                        color = dim(), textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(16.dp))
                if (shown) {
                    Text(cur.meaning, fontSize = 21.sp, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
                } else {
                    Button(onClick = { shown = true }) { Text("Anlamı göster") }
                }
            }
            if (shown) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RateButton("Bilmedim", "yine sor", L_RED, Modifier.weight(1f)) { onRate(Lugat.rate(cur, 0)) }
                    RateButton("Zor", Lugat.label(Lugat.hardBox(cur)), L_GOLD, Modifier.weight(1f)) { onRate(Lugat.rate(cur, 1)) }
                    RateButton("Bildim", Lugat.label(Lugat.nextBox(cur)), L_GREEN, Modifier.weight(1f)) { onRate(Lugat.rate(cur, 2)) }
                }
            }
        }
        if (cards.isNotEmpty()) BoxChart(cards)
    }
}

@Composable
private fun WordCardBox(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().heightIn(min = 260.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, L_GOLD.copy(alpha = 0.5f)),
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 260.dp).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) { content() }
    }
}

@Composable
private fun RateButton(title: String, sub: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, modifier = modifier.height(58.dp),
        border = BorderStroke(1.dp, color),
        contentPadding = PaddingValues(4.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = color, fontWeight = FontWeight.SemiBold)
            Text(sub, fontSize = 11.sp, color = dim())
        }
    }
}

@Composable
private fun BoxChart(cards: List<WordCard>) {
    val n = Lugat.INTERVALS.indices.map { i -> cards.count { it.box == i } }
    val mx = maxOf(1, n.maxOrNull() ?: 1)
    Column {
        Text("Kutular", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().height(80.dp), verticalAlignment = Alignment.Bottom) {
            n.forEachIndexed { i, v ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (v > 0) Text("$v", fontSize = 10.sp, color = dim())
                    Box(
                        Modifier.width(20.dp).height(maxOf(50f * v / mx, 3f).dp)
                            .background(if (v > 0) L_GOLD else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(4.dp))
                    )
                    Text(Lugat.LABELS[i], fontSize = 10.sp, color = dim())
                }
            }
        }
        Text("Bildikçe kart sağa geçer, tekrar aralığı uzar. Yeni kelime aynı gün bir kez daha sorulur.",
            fontSize = 12.sp, color = dim())
    }
}

private fun highlight(sentence: String, word: String) = buildAnnotatedString {
    val i = sentence.lowercase(TRL).indexOf(word.lowercase(TRL))
    if (i < 0) { append(sentence); return@buildAnnotatedString }
    append(sentence.substring(0, i))
    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = L_GOLD)) { append(sentence.substring(i, i + word.length)) }
    append(sentence.substring(i + word.length))
}

// =====================================================================
// SAYFA: fotoğraf → metin → kelime seç
// =====================================================================

private data class Tok(val text: String, val w: Int, val para: Int)
private data class Draft(val word: String, val meaning: String, val sentence: String, val on: Boolean = true)

private fun stripPunct(s: String) = s.trim { !it.isLetter() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PagePane(cards: List<WordCard>, onAdd: (List<WordCard>) -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf(Lugat.loadPage(ctx)) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var sel by remember(text) { mutableStateOf(setOf<Int>()) }
    var drafts by remember { mutableStateOf<List<Draft>?>(null) }
    var pasting by remember { mutableStateOf(false) }

    fun setPage(t: String) {
        text = t
        Lugat.savePage(ctx, t)
        status = if (t.isBlank()) "Metin okunamadı. Daha net ve düz bir fotoğraf dene." else "Bilmediğin kelimelere dokun. Yan yana seçtiklerin tek ibare sayılır."
    }

    fun read(uri: Uri?) {
        if (uri == null) return
        busy = true; status = "Sayfa okunuyor…"
        Lugat.readImage(ctx, uri) { t -> busy = false; if (t == null) status = "Fotoğraf okunamadı." else setPage(t) }
    }

    val camFile = remember { File(File(ctx.cacheDir, "cam").apply { mkdirs() }, "sayfa.jpg") }
    val camUri = remember { FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", camFile) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) read(camUri) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> read(uri) }

    val toks = remember(text) {
        val out = ArrayList<Tok>()
        var w = 0
        text.split(Regex("\\n\\s*\\n")).forEachIndexed { p, para ->
            para.split(Regex("\\s+")).filter { it.isNotBlank() }.forEach { out.add(Tok(it, w++, p)) }
        }
        out
    }
    val known = remember(cards) { cards.map { Lugat.norm(it.word) }.toSet() }
    val dictHit = remember(text) { toks.associate { it.w to Lugat.inDict(ctx, stripPunct(it.text)) } }

    fun groups(): List<String> {
        val ws = sel.sorted()
        val out = ArrayList<List<Int>>()
        var g = ArrayList<Int>()
        for (w in ws) {
            if (g.isNotEmpty() && w != g.last() + 1) { out.add(g); g = ArrayList() }
            g.add(w)
        }
        if (g.isNotEmpty()) out.add(g)
        return out.map { gr -> stripPunct(gr.joinToString(" ") { toks[it].text }) }.filter { it.isNotEmpty() }
    }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { takePhoto.launch(camUri) }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("📷 Fotoğraf çek") }
                    OutlinedButton(onClick = {
                        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("🖼 Galeri") }
                }
                TextButton(onClick = { pasting = true }) { Text("Metni yapıştır") }
            }
            if (busy || status.isNotEmpty()) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (busy) { CircularProgressIndicator(Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    Text(status, fontSize = 13.sp, color = dim())
                }
            }
            if (toks.isNotEmpty()) {
                item {
                    Text("Renkli kelimeler lügatta var · yeşiller zaten kartında", fontSize = 12.sp, color = dim())
                }
                val paras = toks.groupBy { it.para }
                paras.values.forEach { ptoks ->
                    item {
                        FlowRow(Modifier.fillMaxWidth()) {
                            ptoks.forEach { t ->
                                val on = t.w in sel
                                val isKnown = Lugat.norm(stripPunct(t.text)) in known
                                val color = when {
                                    on -> Color.White
                                    isKnown -> L_GREEN
                                    dictHit[t.w] == true -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                                Text(
                                    t.text,
                                    fontSize = 19.sp,
                                    fontFamily = FontFamily.Serif,
                                    color = color,
                                    modifier = Modifier
                                        .padding(end = 3.dp, bottom = 4.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(if (on) L_GOLD else Color.Transparent)
                                        .clickable { sel = if (on) sel - t.w else sel + t.w }
                                        .padding(horizontal = 3.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            } else if (!busy) {
                item {
                    Text("Okuduğun sayfanın fotoğrafını çek. Metin telefonda, internetsiz okunur.",
                        color = dim(), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 30.dp))
                }
            }
        }
        if (sel.isNotEmpty()) {
            val gs = groups()
            Button(
                onClick = {
                    drafts = gs.map { g -> Draft(g, Lugat.lookup(ctx, g) ?: "", Lugat.sentenceOf(text, g)) }
                },
                modifier = Modifier.fillMaxWidth().padding(14.dp).height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = L_GOLD, contentColor = Color.White),
            ) { Text("Anlamlarını getir (${gs.size})", fontSize = 16.sp) }
        }
    }

    drafts?.let { list ->
        var ds by remember(list) { mutableStateOf(list) }
        AlertDialog(
            onDismissRequest = { drafts = null },
            title = { Text("Kartlara ekle") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ds.forEachIndexed { i, d ->
                        Row(verticalAlignment = Alignment.Top) {
                            Checkbox(checked = d.on, onCheckedChange = { v -> ds = ds.toMutableList().also { it[i] = d.copy(on = v) } })
                            Column(Modifier.weight(1f)) {
                                Text(d.word, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, fontSize = 18.sp)
                                OutlinedTextField(
                                    value = d.meaning,
                                    onValueChange = { v -> ds = ds.toMutableList().also { it[i] = d.copy(meaning = v, on = true) } },
                                    placeholder = { Text("Lügatta yok — anlamını yaz") },
                                    modifier = Modifier.fillMaxWidth(),
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                val ok = ds.filter { it.on && it.meaning.isNotBlank() }
                TextButton(enabled = ok.isNotEmpty(), onClick = {
                    val have = cards.map { Lugat.norm(it.word) }.toSet()
                    val fresh = ok.filter { Lugat.norm(it.word) !in have }
                        .map { WordCard(word = it.word, meaning = it.meaning.trim(), sentence = it.sentence) }
                    onAdd(fresh)
                    drafts = null
                    sel = emptySet()
                }) { Text("Ekle (${ok.size})") }
            },
            dismissButton = { TextButton(onClick = { drafts = null }) { Text("Vazgeç") } },
        )
    }

    if (pasting) {
        var t by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pasting = false },
            title = { Text("Metni yapıştır") },
            text = {
                OutlinedTextField(value = t, onValueChange = { t = it }, minLines = 5, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = { TextButton(onClick = { setPage(t.trim()); pasting = false }) { Text("Kullan") } },
            dismissButton = { TextButton(onClick = { pasting = false }) { Text("Vazgeç") } },
        )
    }
}

// =====================================================================
// KARTLAR + LÜGATTA ARAMA
// =====================================================================

@Composable
private fun CardsPane(
    cards: List<WordCard>,
    onSave: (WordCard) -> Unit,
    onDelete: (WordCard) -> Unit,
    onAdd: (WordCard) -> Unit,
) {
    val ctx = LocalContext.current
    var q by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<WordCard?>(null) }
    val nq = Lugat.norm(q)
    val list = cards.filter { nq.isEmpty() || Lugat.norm(it.word + " " + it.meaning).contains(nq) }
        .sortedByDescending { it.added }
    val have = cards.map { Lugat.norm(it.word) }.toSet()
    val dictRes = remember(nq) { if (nq.length >= 2) Lugat.search(ctx, q) else emptyList() }
        .filter { Lugat.norm(it.first) !in have }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item {
            OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true,
                placeholder = { Text("Kartlarda ve lügatta ara") },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (list.isEmpty() && nq.isEmpty()) item {
            Text("Henüz kart yok. Yukarıdan lügatta arayıp da ekleyebilirsin.", color = dim(),
                modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp), textAlign = TextAlign.Center)
        }
        items(list, key = { it.id }) { c ->
            Column(Modifier.fillMaxWidth().clickable { editing = c }.padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.word, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, fontSize = 18.sp, modifier = Modifier.weight(1f))
                    Text(Lugat.whenText(c.due), fontSize = 12.sp, color = dim())
                }
                Text(c.meaning, fontSize = 14.sp)
            }
        }
        if (dictRes.isNotEmpty()) {
            item {
                Text("LÜGATTA", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = dim(),
                    modifier = Modifier.padding(top = 10.dp))
            }
            items(dictRes, key = { "d_" + it.first }) { (w, m) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(w, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, fontSize = 17.sp)
                        Text(m, fontSize = 14.sp, color = dim())
                    }
                    TextButton(onClick = { onAdd(WordCard(word = w, meaning = m)) }) { Text("+ Kart") }
                }
            }
        }
        if (nq.length >= 2 && dictRes.isEmpty() && list.isEmpty()) item {
            TextButton(onClick = { editing = WordCard(id = "", word = q.trim(), meaning = "") }) {
                Text("\"${q.trim()}\" için kendin kart yaz")
            }
        }
    }

    editing?.let { c ->
        var w by remember(c) { mutableStateOf(c.word) }
        var m by remember(c) { mutableStateOf(c.meaning) }
        var confirmDel by remember(c) { mutableStateOf(false) }
        val isNew = c.id.isEmpty()
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (isNew) "Yeni kart" else "Kartı düzenle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = w, onValueChange = { w = it }, label = { Text("Kelime") }, singleLine = true)
                    OutlinedTextField(value = m, onValueChange = { m = it }, label = { Text("Anlamı") })
                    if (!isNew) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { onSave(c.copy(box = 0, due = System.currentTimeMillis())); editing = null }) { Text("Baştan başlat") }
                        TextButton(onClick = {
                            if (confirmDel) { onDelete(c); editing = null } else confirmDel = true
                        }) { Text(if (confirmDel) "Emin misin?" else "Sil", color = L_RED) }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = w.isNotBlank() && m.isNotBlank(), onClick = {
                    if (isNew) onAdd(WordCard(word = w.trim(), meaning = m.trim()))
                    else onSave(c.copy(word = w.trim(), meaning = m.trim()))
                    editing = null
                }) { Text("Kaydet") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Vazgeç") } },
        )
    }
}
