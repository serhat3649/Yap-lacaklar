package com.kutlu.yapilacaklar

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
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
import kotlin.math.roundToInt

/** Bir yemek ve yenen payı (1 = tabaktakinin tamamı). */
private data class Eaten(val meal: PhotoMeal, val share: Double = 1.0) {
    val scaled: PhotoMeal
        get() = if (share == 1.0) meal else meal.copy(
            portion = "${decimal(share)} x ${meal.portion}",
            kcal = (meal.kcal * share).roundToInt(), protein = (meal.protein * share).roundToInt(),
        )
}

private const val SHARE_STEP = 0.25

/** Fotoğraf seçilir, tahmin gösterilir, kullanıcı düzeltip onaylayınca [onAdd] çağrılır. Fotoğraf pencere kapanınca silinir. */
@Composable
internal fun FoodPhotoDialog(onDismiss: () -> Unit, onAdd: (List<PhotoMeal>) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val photo = remember { File(File(ctx.cacheDir, "cam").apply { mkdirs() }, "yemek.jpg") }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    var hint by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var meals by remember { mutableStateOf<List<Eaten>?>(null) }
    DisposableEffect(Unit) { onDispose { photo.delete() } }

    /** Uzun işi arka planda çalıştırır, hatayı pencerede gösterir. */
    fun work(block: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (e: AssistantException) {
                error = e.message
            } catch (e: Exception) {
                error = "Fotoğraf işlenemedi: ${e.message}"
            }
            busy = false
        }
    }

    fun show(from: Uri?) = work {
        preview = withContext(Dispatchers.IO) {
            if (from != null) ctx.contentResolver.openInputStream(from)?.use { input -> photo.outputStream().use { input.copyTo(it) } }
            SportPhotos.decode(photo, 900).asImageBitmap()
        }
        meals = null
    }

    fun analyze() = work {
        val result = withContext(Dispatchers.IO) { FoodPhoto.analyze(ctx.applicationContext, photo, hint) }
        meals = result.meals.map { Eaten(it) }
        note = result.note
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) show(null) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) show(uri) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Fotoğraftan ekle") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                preview?.let {
                    Image(
                        it, contentDescription = "Yemek fotoğrafı", contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(12.dp)),
                    )
                }
                if (meals == null) {
                    if (preview == null) {
                        Text("Tabağı üstten çek, ölçek için yanında çatal veya kaşık görünsün. Fotoğraf tahmin için yapay zekâ servisine gönderilir.", fontSize = 13.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !busy, onClick = {
                            camera.launch(FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", photo))
                        }) { Text("📷 Çek") }
                        OutlinedButton(enabled = !busy, onClick = {
                            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }) { Text("Galeri") }
                    }
                }
                meals?.forEachIndexed { i, eaten ->
                    fun share(by: Double) {
                        val new = eaten.share + by
                        meals = meals?.mapIndexedNotNull { k, m -> if (k != i) m else if (new <= 0) null else m.copy(share = new) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(eaten.meal.name, fontWeight = FontWeight.SemiBold)
                            Text("${eaten.scaled.portion}\n${eaten.scaled.kcal} kcal · ${eaten.scaled.protein} g protein", fontSize = 12.sp, color = dimColor())
                        }
                        TextButton(onClick = { share(-SHARE_STEP) }) { Text("−", fontSize = 20.sp) }
                        TextButton(onClick = { share(SHARE_STEP) }) { Text("+", fontSize = 20.sp) }
                    }
                }
                meals?.let { list ->
                    if (list.isNotEmpty()) {
                        Text("Toplam: ${list.sumOf { it.scaled.kcal }} kcal · ${list.sumOf { it.scaled.protein }} g protein", fontWeight = FontWeight.Bold)
                    }
                    if (note.isNotBlank()) Text(note, fontSize = 13.sp)
                    Text("Tahmindir, %20-30 yanılabilir. − ve + yediğin payı değiştirir.", fontSize = 12.sp, color = dimColor())
                }
                if (preview != null) {
                    OutlinedTextField(
                        value = hint, onValueChange = { hint = it.take(200) }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                        label = { Text(if (meals == null) "Bildiğin bir şey (isteğe bağlı)" else "Yanlışı yaz") },
                        placeholder = { Text("Ör. 2 kaşık yağ var, bu bulgur") },
                    )
                    if (meals != null) TextButton(onClick = { analyze() }, enabled = !busy && hint.isNotBlank()) { Text("Yeniden hesapla") }
                }
                error?.let { Text(it, color = DEL_RED, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            val list = meals
            when {
                busy -> CircularProgressIndicator()
                list != null -> Button(onClick = { onAdd(list.map { it.scaled }) }, enabled = list.isNotEmpty()) { Text("Günlüğe ekle") }
                else -> Button(onClick = { analyze() }, enabled = preview != null) { Text("Hesapla") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Vazgeç") } },
    )
}
