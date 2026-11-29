package com.kutlu.yapilacaklar

import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    var revTick by remember { mutableIntStateOf(0) }

    // Türkçe sesli okuma
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(ctx.applicationContext) { st ->
            if (st == TextToSpeech.SUCCESS) { engine?.language = TRL; tts = engine }
        }
        onDispose { engine?.shutdown(); tts = null }
    }
    val speak: (String) -> Unit = { s -> tts?.speak(s, TextToSpeech.QUEUE_FLUSH, null, "lugat") }

    // Başka uygulamadan paylaşılan metin/görsel gelince Sayfa'ya geç
    LaunchedEffect(LugatNav.sharedText, LugatNav.sharedImage) {
        if (LugatNav.sharedText != null || LugatNav.sharedImage != null) mode = 2
    }

    fun upsert(list: List<WordCard>) {
        val m = Lugat.load(ctx).associateBy { it.id }.toMutableMap()
        list.forEach { m[it.id] = it }
        cards = m.values.toList()
        Lugat.save(ctx, cards)
    }

    fun reviewed(c: WordCard) {
        upsert(listOf(c))
        Lugat.logReview(ctx)
        revTick++
    }

    fun remove(list: List<WordCard>) {
        Lugat.removeCards(ctx, list.map { it.id }.toSet())
        cards = Lugat.load(ctx)
    }

    // Okuma programında kopyalanan kelimeyi yakala
    val focused = LocalWindowInfo.current.isWindowFocused
    var clip by remember { mutableStateOf<String?>(null) }
    var showBubble by remember { mutableStateOf(false) }
    LaunchedEffect(focused) {
        if (!focused) return@LaunchedEffect
        cards = Lugat.load(ctx) // balondan eklenenler
        clip = Lugat.clipCandidate(ctx, cards)
    }

    val dueN = Lugat.due(cards).size
    val streak = remember(revTick) { Lugat.streak(ctx) }
    val today = remember(revTick) { Lugat.todayReviews(ctx) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("Tekrar ($dueN)", "Test", "Sayfa", "Kartlar (${cards.size})").forEachIndexed { i, s ->
                FilterChip(selected = mode == i, onClick = { mode = i }, label = { Text(s) })
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("🔥 $streak · bugün $today", fontSize = 13.sp, color = dim(), modifier = Modifier.weight(1f))
            Text(
                if (BubbleService.running) "🫧 açık" else "🫧 balon",
                fontSize = 13.sp, color = if (BubbleService.running) L_GOLD else dim(),
                modifier = Modifier.clickable { showBubble = true }.padding(vertical = 4.dp, horizontal = 10.dp),
            )
            Text(
                if (remOn && slots.any { it.on }) "🔔 " + slots.filter { it.on }.joinToString(" · ") { LugatReminder.hhmm(it.minute) }
                else "🔕 kapalı",
                fontSize = 13.sp, color = dim(),
                modifier = Modifier.clickable { showRem = true }.padding(vertical = 4.dp),
            )
        }
        clip?.let { c ->
            ClipBanner(
                text = c,
                meaning = remember(c) { Lugat.lookup(ctx, c) },
                onAdd = { Lugat.setLastClip(ctx, Lugat.norm(c)); clip = null; LugatNav.sharedText = c },
                onClose = { Lugat.setLastClip(ctx, Lugat.norm(c)); clip = null },
            )
        }
        Box(Modifier.weight(1f)) {
            when (mode) {
                0 -> ReviewPane(cards, speak, onRate = ::reviewed, onGoPage = { mode = 2 })
                1 -> QuizPane(cards, speak, onRate = ::reviewed)
                2 -> PagePane(cards, onAdd = { upsert(it); mode = 0 })
                else -> CardsPane(
                    cards,
                    onSave = { upsert(listOf(it)) },
                    onDelete = ::remove,
                    onAdd = { upsert(listOf(it)) },
                    onReload = { cards = Lugat.load(ctx) },
                )
            }
        }
    }
    if (showBubble) BubbleDialog(onDismiss = { showBubble = false })
    if (showRem) {
        ReminderDialog(remOn, slots, onDismiss = { showRem = false }) { o, s ->
            remOn = o; slots = s
            LugatReminder.save(ctx, o, s)
            showRem = false
        }
    }
}

@Composable
private fun ClipBanner(text: String, meaning: String?, onAdd: () -> Unit, onClose: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = L_GOLD.copy(alpha = 0.12f)),
        border = BorderStroke(1.dp, L_GOLD.copy(alpha = 0.6f)),
    ) {
        Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("📋 Kopyaladığın", fontSize = 12.sp, color = dim())
                Text(text, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, fontSize = 18.sp)
                Text(meaning ?: "Lügatta yok", fontSize = 13.sp, color = dim(), maxLines = 2)
            }
            Button(onClick = onAdd, colors = ButtonDefaults.buttonColors(containerColor = L_GOLD, contentColor = Color.White)) { Text("Ekle") }
            TextButton(onClick = onClose) { Text("✕") }
        }
    }
}

/** Balon ayarı: açık/kapalı, hangi okuma programında görüneceği ve gereken iki izin. */
@Composable
private fun BubbleDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val focused = LocalWindowInfo.current.isWindowFocused
    val apps = remember { BubbleSettings.apps(ctx) }
    var on by remember { mutableStateOf(BubbleSettings.on(ctx) || BubbleSettings.pkgs(ctx).isEmpty()) }
    var pkgs by remember {
        mutableStateOf(BubbleSettings.pkgs(ctx).ifEmpty {
            apps.filter { BubbleSettings.isRisale(it.first) }.map { it.second }.toSet()
        })
    }
    var overlayOk by remember { mutableStateOf(BubbleSettings.canOverlay(ctx)) }
    var usageOk by remember { mutableStateOf(BubbleSettings.canUsage(ctx)) }
    var showAll by remember { mutableStateOf(false) }
    LaunchedEffect(focused) {
        if (focused) { overlayOk = BubbleSettings.canOverlay(ctx); usageOk = BubbleSettings.canUsage(ctx) }
    }
    fun open(action: String, withPkg: Boolean) {
        val i = Intent(action)
        if (withPkg) i.data = Uri.parse("package:" + ctx.packageName)
        runCatching { ctx.startActivity(i) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("📚 Lügat balonu") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Balon", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    Switch(checked = on, onCheckedChange = { on = it })
                }
                Text("Sadece seçtiğin okuma programı açıkken ekranda görünür. Balona dokun, açılan sayfada bilmediğin kelimeye dokun. İlk dokunuşta bir kez ekran paylaşımı izni ister.",
                    fontSize = 13.sp, color = dim())
                PermRow("Diğer uygulamaların üstünde gösterme", overlayOk) {
                    open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true)
                }
                PermRow("Kullanım erişimi (hangi program açık)", usageOk) {
                    open(Settings.ACTION_USAGE_ACCESS_SETTINGS, false)
                }
                Text("Hangi programda görünsün?", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                val shown = if (showAll) apps else apps.filter { BubbleSettings.isRisale(it.first) || it.second in pkgs }
                if (shown.isEmpty()) Text("Risale programı bulunamadı; aşağıdan tüm programları göster.", fontSize = 13.sp, color = dim())
                shown.forEach { (label, pkg) ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()
                        .clickable { pkgs = if (pkg in pkgs) pkgs - pkg else pkgs + pkg }) {
                        Checkbox(checked = pkg in pkgs, onCheckedChange = { v -> pkgs = if (v) pkgs + pkg else pkgs - pkg })
                        Text(label)
                    }
                }
                if (!showAll) TextButton(onClick = { showAll = true }) { Text("Tüm programları göster") }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                BubbleSettings.save(ctx, on, pkgs)
                BubbleService.apply(ctx)
                onDismiss()
            }) { Text("Kaydet") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

@Composable
private fun PermRow(label: String, ok: Boolean, onGrant: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text((if (ok) "✅ " else "⚠️ ") + label, fontSize = 14.sp, modifier = Modifier.weight(1f))
        if (!ok) TextButton(onClick = onGrant) { Text("İzin ver") }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReviewPane(cards: List<WordCard>, speak: (String) -> Unit, onRate: (WordCard) -> Unit, onGoPage: () -> Unit) {
    val ctx = LocalContext.current
    var reverse by remember { mutableStateOf(Lugat.reverse(ctx)) }
    var book by rememberSaveable { mutableStateOf("") }
    val books = cards.map { it.book }.filter { it.isNotBlank() }.distinct()
    val due = Lugat.due(cards).filter { book.isEmpty() || it.book == book }
    val cur = due.firstOrNull()
    var shown by remember(cur?.id, cur?.due) { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = reverse, onClick = { reverse = !reverse; Lugat.setReverse(ctx, reverse) },
                label = { Text("⇄ Ters kart") })
            if (books.isNotEmpty()) {
                FilterChip(selected = book.isEmpty(), onClick = { book = "" }, label = { Text("Tüm kitaplar") })
                books.forEach { b -> FilterChip(selected = book == b, onClick = { book = b }, label = { Text(b) }) }
            }
        }
        if (cur == null) {
            WordCardBox {
                Text(if (cards.isEmpty()) "Henüz kart yok" else "Bugünlük bitti 🎉",
                    fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif)
                Spacer(Modifier.height(8.dp))
                val next = cards.filter { book.isEmpty() || it.book == book }.minByOrNull { it.due }
                Text(
                    when {
                        cards.isEmpty() -> "Okuduğun sayfanın fotoğrafını çek ya da okuma uygulamasından kelimeyi paylaş; kartlar burada birikir."
                        next != null -> "Sıradaki tekrar: ${Lugat.whenText(next.due)}"
                        else -> ""
                    },
                    color = dim(), textAlign = TextAlign.Center,
                )
                if (cards.isEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onGoPage) { Text("Sayfa ekle") }
                }
            }
        } else {
            Text("Kalan: ${due.size}" + if (cur.book.isNotBlank()) " · ${cur.book}" else "", fontSize = 13.sp, color = dim())
            val wordShown = !reverse || shown
            WordCardBox {
                if (reverse) {
                    Text(cur.meaning, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                }
                if (wordShown) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(cur.word, fontSize = 34.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif,
                            textAlign = TextAlign.Center, modifier = Modifier.weight(1f, fill = false))
                        TextButton(onClick = { speak(cur.word) }) { Text("🔊", fontSize = 20.sp) }
                    }
                    if (cur.sentence.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(highlight(cur.sentence, cur.word), fontSize = 16.sp, fontFamily = FontFamily.Serif,
                            color = dim(), textAlign = TextAlign.Center,
                            modifier = Modifier.clickable { speak(cur.sentence) })
                    }
                }
                if (!reverse) {
                    Spacer(Modifier.height(16.dp))
                    if (shown) Text(cur.meaning, fontSize = 21.sp, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
                }
                if (!shown) {
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { shown = true }) { Text(if (reverse) "Kelimeyi göster" else "Anlamı göster") }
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
// TEST: çoktan seçmeli
// =====================================================================

@Composable
private fun QuizPane(cards: List<WordCard>, speak: (String) -> Unit, onRate: (WordCard) -> Unit) {
    val ctx = LocalContext.current
    if (cards.isEmpty()) {
        Text("Test için önce kart ekle.", color = dim(), textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 40.dp))
        return
    }
    var round by remember { mutableIntStateOf(0) }
    var right by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    val card = remember(round) { Lugat.due(cards).ifEmpty { cards }.random() }
    val opts = remember(round) { Lugat.options(ctx, card, cards) }
    var picked by remember(round) { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Doğru: $right / $total", fontSize = 13.sp, color = dim())
        WordCardBox {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(card.word, fontSize = 32.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif,
                    textAlign = TextAlign.Center, modifier = Modifier.weight(1f, fill = false))
                TextButton(onClick = { speak(card.word) }) { Text("🔊", fontSize = 20.sp) }
            }
            if (card.sentence.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(highlight(card.sentence, card.word), fontSize = 15.sp, fontFamily = FontFamily.Serif,
                    color = dim(), textAlign = TextAlign.Center)
            }
        }
        opts.forEach { o ->
            val isRight = o == card.meaning
            val color = when {
                picked == null -> MaterialTheme.colorScheme.outline
                isRight -> L_GREEN
                o == picked -> L_RED
                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
            }
            OutlinedButton(
                onClick = {
                    if (picked != null) return@OutlinedButton
                    picked = o
                    total++
                    if (isRight) {
                        right++
                        if (card.due <= System.currentTimeMillis()) onRate(Lugat.rate(card, 2))
                    } else {
                        onRate(Lugat.rate(card, 0))
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                border = BorderStroke(if (picked != null && (isRight || o == picked)) 2.dp else 1.dp, color),
            ) {
                Text(o, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth())
            }
        }
        if (picked != null) {
            Button(onClick = { round++ }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("Sonraki →") }
        }
    }
}

// =====================================================================
// SAYFA: fotoğraf / paylaşım → metin → kelime seç
// =====================================================================

private data class Tok(val text: String, val w: Int, val para: Int)
private data class Draft(val word: String, val meaning: String, val sentence: String, val fromDict: Boolean, val on: Boolean = true)

private fun stripPunct(s: String) = Lugat.clean(s)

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

    fun draftOf(word: String, sentence: String): Draft {
        val m = Lugat.lookup(ctx, word)
        return Draft(word, m ?: "", sentence, fromDict = m != null)
    }

    fun setPage(t: String) {
        text = t
        Lugat.savePage(ctx, t)
        status = if (t.isBlank()) "Metin okunamadı. Daha net ve düz bir fotoğraf dene."
        else "Bilmediğin kelimelere dokun. Yan yana seçtiklerin tek ibare sayılır."
    }

    fun read(uri: Uri) {
        busy = true; status = "Sayfa okunuyor…"
        Lugat.readImage(ctx, uri) { t -> busy = false; if (t == null) status = "Fotoğraf okunamadı." else setPage(t) }
    }

    LaunchedEffect(LugatNav.sharedText, LugatNav.sharedImage) {
        LugatNav.sharedText?.let { t ->
            LugatNav.sharedText = null
            val clean = t.trim()
            if (clean.split(Regex("\\s+")).size <= 4) drafts = listOf(draftOf(stripPunct(clean), ""))
            else setPage(clean)
        }
        LugatNav.sharedImage?.let { u -> LugatNav.sharedImage = null; read(u) }
    }

    val camFile = remember { File(File(ctx.cacheDir, "cam").apply { mkdirs() }, "sayfa.jpg") }
    val camUri = remember { FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", camFile) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) read(camUri) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) read(uri) }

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
        val out = ArrayList<List<Int>>()
        var g = ArrayList<Int>()
        for (w in sel.sorted()) {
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
                    if (busy) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    Text(status, fontSize = 13.sp, color = dim())
                }
            }
            if (toks.isNotEmpty()) {
                item { Text("Renkli kelimeler lügatta var · yeşiller zaten kartında", fontSize = 12.sp, color = dim()) }
                toks.groupBy { it.para }.values.forEach { ptoks ->
                    item {
                        FlowRow(Modifier.fillMaxWidth()) {
                            ptoks.forEach { t ->
                                val on = t.w in sel
                                val color = when {
                                    on -> Color.White
                                    Lugat.norm(stripPunct(t.text)) in known -> L_GREEN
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
                    Text("Sayfanın fotoğrafını çek ya da okuma uygulamasında kelimeyi seçip Paylaş → Pusula de. Metin telefonda, internetsiz okunur.",
                        color = dim(), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 30.dp))
                }
            }
        }
        if (sel.isNotEmpty()) {
            val gs = groups()
            Button(
                onClick = { drafts = gs.map { g -> draftOf(g, Lugat.sentenceOf(text, g)) } },
                modifier = Modifier.fillMaxWidth().padding(14.dp).height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = L_GOLD, contentColor = Color.White),
            ) { Text("Anlamlarını getir (${gs.size})", fontSize = 16.sp) }
        }
    }

    drafts?.let { list ->
        DraftDialog(
            list = list,
            cards = cards,
            onDismiss = { drafts = null },
            onAdd = { fresh -> onAdd(fresh); drafts = null; sel = emptySet() },
        )
    }

    if (pasting) {
        var t by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pasting = false },
            title = { Text("Metni yapıştır") },
            text = { OutlinedTextField(value = t, onValueChange = { t = it }, minLines = 5, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { setPage(t.trim()); pasting = false }) { Text("Kullan") } },
            dismissButton = { TextButton(onClick = { pasting = false }) { Text("Vazgeç") } },
        )
    }
}

/** Seçilen kelimelerin anlamları: lügattan gelir, yoksa elle yazılır ya da asistana sorulur. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DraftDialog(list: List<Draft>, cards: List<WordCard>, onDismiss: () -> Unit, onAdd: (List<WordCard>) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ds by remember(list) { mutableStateOf(list) }
    var asking by remember { mutableStateOf(setOf<Int>()) }
    var err by remember { mutableStateOf("") }
    val hasAi = remember { Lugat.hasAssistant(ctx) }
    val books = remember {
        TrackStore.loadBooks(ctx).filter { !it.done }.sortedByDescending { it.started }.map { it.title }
    }
    var book by remember { mutableStateOf(books.firstOrNull() ?: "") }

    fun ask(i: Int) {
        if (i in asking) return
        val d = ds[i]
        asking = asking + i; err = ""
        scope.launch {
            val res = runCatching { withContext(Dispatchers.IO) { Lugat.askAssistant(ctx.applicationContext, d.word, d.sentence) } }
            asking = asking - i
            res.onSuccess { m -> ds = ds.toMutableList().also { it[i] = it[i].copy(meaning = m, on = true) } }
                .onFailure { err = it.message ?: "Asistana ulaşılamadı." }
        }
    }

    // Lügatta olmayanları asistana kendiliğinden sor
    LaunchedEffect(list) {
        if (hasAi) list.indices.filter { !list[it].fromDict && list[it].meaning.isBlank() }.forEach { ask(it) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Kartlara ekle") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (books.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = book.isEmpty(), onClick = { book = "" }, label = { Text("Kitapsız") })
                        books.forEach { b -> FilterChip(selected = book == b, onClick = { book = b }, label = { Text(b) }) }
                    }
                }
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
                            if (!d.fromDict && hasAi) {
                                if (i in asking) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Asistana soruluyor…", fontSize = 13.sp, color = dim())
                                } else TextButton(onClick = { ask(i) }) { Text("🤖 Asistana sor") }
                            }
                        }
                    }
                }
                if (!hasAi && ds.any { !it.fromDict }) {
                    Text("Lügatta olmayanları asistana sordurmak için Asistan sekmesinden API anahtarı gir.",
                        fontSize = 12.sp, color = dim())
                }
                if (err.isNotEmpty()) Text(err, fontSize = 13.sp, color = L_RED)
            }
        },
        confirmButton = {
            val ok = ds.filter { it.on && it.meaning.isNotBlank() }
            TextButton(enabled = ok.isNotEmpty(), onClick = {
                val have = cards.map { Lugat.norm(it.word) }.toSet()
                val fresh = ok.filter { Lugat.norm(it.word) !in have }.map {
                    if (!it.fromDict) Lugat.learn(ctx, it.word, it.meaning)
                    WordCard(word = it.word, meaning = it.meaning.trim(), sentence = it.sentence, book = book)
                }
                onAdd(fresh)
            }) { Text("Ekle (${ok.size})") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

// =====================================================================
// KARTLAR + LÜGATTA ARAMA + YEDEK
// =====================================================================

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CardsPane(
    cards: List<WordCard>,
    onSave: (WordCard) -> Unit,
    onDelete: (List<WordCard>) -> Unit,
    onAdd: (WordCard) -> Unit,
    onReload: () -> Unit,
) {
    val ctx = LocalContext.current
    var q by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<WordCard?>(null) }
    var msg by remember { mutableStateOf("") }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirmBulk by remember { mutableStateOf(false) }
    val nq = Lugat.norm(q)
    val list = cards.filter { nq.isEmpty() || Lugat.norm(it.word + " " + it.meaning + " " + it.book).contains(nq) }
        .sortedByDescending { it.added }
    val have = cards.map { Lugat.norm(it.word) }.toSet()
    val dictRes = remember(nq, cards.size) { if (nq.length >= 2) Lugat.search(ctx, q) else emptyList() }
        .filter { Lugat.norm(it.first) !in have }

    val exportDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) msg = try {
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(Lugat.exportJson(ctx).toByteArray(Charsets.UTF_8)) }
            "Yedek kaydedildi (${cards.size} kart)."
        } catch (e: Exception) {
            "Yedek kaydedilemedi."
        }
    }
    val importDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) msg = try {
            val raw = ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            val n = Lugat.importJson(ctx, raw)
            onReload()
            "Yedekten $n yeni kart eklendi."
        } catch (e: Exception) {
            "Bu dosya bir lügat yedeği değil."
        }
    }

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
        item {
            if (selecting) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${selected.size} seçili", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        val ids = list.map { it.id }.toSet()
                        selected = if (selected.containsAll(ids)) selected - ids else selected + ids
                    }) { Text("Tümü") }
                    TextButton(enabled = selected.isNotEmpty(), onClick = { confirmBulk = true }) { Text("Sil", color = L_RED) }
                    TextButton(onClick = { selecting = false; selected = emptySet() }) { Text("Bitti") }
                }
            } else {
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    if (cards.isNotEmpty()) TextButton(onClick = { selecting = true }) { Text("☑ Seç") }
                    TextButton(onClick = { exportDoc.launch("lugat-yedek-${TrackStore.dayKey()}.json") }) { Text("💾 Yedekle") }
                    TextButton(onClick = { importDoc.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text("📂 Yedekten yükle") }
                }
            }
            if (msg.isNotEmpty()) Text(msg, fontSize = 13.sp, color = dim())
        }
        if (list.isEmpty() && nq.isEmpty()) item {
            Text("Henüz kart yok. Yukarıdan lügatta arayıp da ekleyebilirsin.", color = dim(),
                modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp), textAlign = TextAlign.Center)
        }
        items(list, key = { it.id }) { c ->
            val on = c.id in selected
            fun toggle() { selected = if (on) selected - c.id else selected + c.id }
            Row(
                Modifier.fillMaxWidth()
                    .combinedClickable(
                        onClick = { if (selecting) toggle() else editing = c },
                        onLongClick = { selecting = true; toggle() },
                    )
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selecting) Checkbox(checked = on, onCheckedChange = { toggle() })
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.word, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, fontSize = 18.sp, modifier = Modifier.weight(1f))
                        Text(Lugat.whenText(c.due), fontSize = 12.sp, color = dim())
                    }
                    Text(c.meaning, fontSize = 14.sp)
                    if (c.book.isNotBlank()) Text("📖 ${c.book}", fontSize = 12.sp, color = dim())
                }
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
                Text("\"${q.trim()}\" için kart yaz")
            }
        }
    }

    editing?.let { c -> CardEditor(c, onDismiss = { editing = null }, onSave = onSave, onDelete = { onDelete(listOf(it)) }, onAdd = onAdd) }

    if (confirmBulk) {
        AlertDialog(
            onDismissRequest = { confirmBulk = false },
            title = { Text("${selected.size} kart silinsin mi?") },
            text = { Text("Silinen kartlar geri gelmez. Lügattaki anlamlar silinmez.") },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(cards.filter { it.id in selected })
                    msg = "${selected.size} kart silindi."
                    selected = emptySet(); selecting = false; confirmBulk = false
                }) { Text("Sil", color = L_RED) }
            },
            dismissButton = { TextButton(onClick = { confirmBulk = false }) { Text("Vazgeç") } },
        )
    }
}

@Composable
private fun CardEditor(
    c: WordCard,
    onDismiss: () -> Unit,
    onSave: (WordCard) -> Unit,
    onDelete: (WordCard) -> Unit,
    onAdd: (WordCard) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var w by remember { mutableStateOf(c.word) }
    var m by remember { mutableStateOf(c.meaning) }
    var confirmDel by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    val isNew = c.id.isEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Yeni kart" else "Kartı düzenle") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = w, onValueChange = { w = it }, label = { Text("Kelime") }, singleLine = true)
                OutlinedTextField(value = m, onValueChange = { m = it }, label = { Text("Anlamı") })
                if (Lugat.hasAssistant(ctx)) {
                    if (asking) Text("Asistana soruluyor…", fontSize = 13.sp, color = dim())
                    else TextButton(enabled = w.isNotBlank(), onClick = {
                        asking = true; err = ""
                        scope.launch {
                            val r = runCatching { withContext(Dispatchers.IO) { Lugat.askAssistant(ctx.applicationContext, w.trim(), c.sentence) } }
                            asking = false
                            r.onSuccess { m = it }.onFailure { err = it.message ?: "Asistana ulaşılamadı." }
                        }
                    }) { Text("🤖 Asistana sor") }
                }
                if (err.isNotEmpty()) Text(err, fontSize = 13.sp, color = L_RED)
                if (!isNew) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onSave(c.copy(box = 0, due = System.currentTimeMillis())); onDismiss() }) { Text("Baştan başlat") }
                    TextButton(onClick = {
                        if (confirmDel) { onDelete(c); onDismiss() } else confirmDel = true
                    }) { Text(if (confirmDel) "Emin misin?" else "Sil", color = L_RED) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = w.isNotBlank() && m.isNotBlank(), onClick = {
                if (Lugat.lookup(ctx, w) == null) Lugat.learn(ctx, w, m)
                if (isNew) onAdd(WordCard(word = w.trim(), meaning = m.trim()))
                else onSave(c.copy(word = w.trim(), meaning = m.trim()))
                onDismiss()
            }) { Text("Kaydet") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}
