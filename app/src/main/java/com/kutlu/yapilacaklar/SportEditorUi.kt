package com.kutlu.yapilacaklar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val DAY_NAMES = listOf("Pazartesi", "Salı", "Çarşamba", "Perşembe", "Cuma", "Cumartesi", "Pazar")

/** "10 / 15 / 20" biçiminde, boş parça içermeyen hedef listesi mi? */
private fun validLevels(s: String, part: Regex) = s.split('/').all { it.trim().matches(part) }

private val ANY = Regex(".+")
private val MINUTES = Regex("\\d{1,3}")

/** Program düzenleyici. onSave'in ikinci değeri: haftalar yeniden 1'den başlasın mı? */
@Composable
internal fun ProgramEditor(initial: Program, onDismiss: () -> Unit, onSave: (Program, Boolean) -> Unit) {
    var p by remember { mutableStateOf(initial) }
    val valid = p.days.any { it != SportKind.REST } && p.gymA.isNotEmpty() &&
        validLevels(p.sets, ANY) && validLevels(p.cardio, MINUTES) && validLevels(p.walk, MINUTES)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ScreenTitle("Programı düzenle", "Bugünden itibaren geçerli olur. Günler sonraki aylara da uygulanır, diğer değişiklikler yalnızca bu dönem içindir.")

                SectionCard {
                    Text("Günler", fontWeight = FontWeight.SemiBold)
                    DAY_NAMES.forEachIndexed { i, name ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                val kinds = SportKind.entries
                                p = p.copy(days = p.days.toMutableList().also { it[i] = kinds[(it[i].ordinal + 1) % kinds.size] })
                            }) { Text(p.days[i].label) }
                        }
                    }
                    Text("Değiştirmek için güne dokun.", fontSize = 12.sp, color = dimColor())
                }

                SectionCard {
                    Text("Haftalık hedefler", fontWeight = FontWeight.SemiBold)
                    Text("Haftaları / ile ayır. Son değer sonraki haftalarda da sürer.", fontSize = 12.sp, color = dimColor())
                    LevelField("Set x tekrar", p.sets, KeyboardType.Text) { p = p.copy(sets = it) }
                    LevelField("Salon kardiyosu (dk)", p.cardio, KeyboardType.Phone) { p = p.copy(cardio = it) }
                    LevelField("Yürüyüş (dk)", p.walk, KeyboardType.Phone) { p = p.copy(walk = it) }
                }

                MoveList("A antrenmanı", p.gymA) { p = p.copy(gymA = it) }
                MoveList("B antrenmanı", p.gymB) { p = p.copy(gymB = it) }

                Button(onClick = { onSave(p, false) }, enabled = valid, modifier = Modifier.fillMaxWidth()) { Text("Kaydet") }
                OutlinedButton(onClick = { onSave(p, true) }, enabled = valid, modifier = Modifier.fillMaxWidth()) {
                    Text("Kaydet ve 1. haftadan başlat")
                }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Vazgeç") }
            }
        }
    }
}

@Composable
private fun LevelField(label: String, value: String, keyboard: KeyboardType, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    )
}

@Composable
private fun MoveList(title: String, moves: List<Move>, onChange: (List<Move>) -> Unit) {
    // Düzenlenen hareketin sırası; moves.size = yeni hareket
    var editing by remember { mutableStateOf<Int?>(null) }
    var picking by remember { mutableStateOf(false) }

    SectionCard {
        Text(title, fontWeight = FontWeight.SemiBold)
        moves.forEachIndexed { i, m ->
            Column(Modifier.fillMaxWidth().clickable { editing = i }.padding(vertical = 8.dp)) {
                Text(m.name)
                if (m.targets.isNotBlank()) Text(m.targets, fontSize = 12.sp, color = dimColor())
            }
        }
        Row {
            TextButton(onClick = { picking = true }) { Text("+ Listeden seç") }
            TextButton(onClick = { editing = moves.size }) { Text("+ Kendim yazayım") }
        }
    }

    if (picking) {
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text("Hareket seç") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SPORT_GUIDES.filterKeys { name -> moves.none { it.name == name } }.forEach { (name, guide) ->
                        Column(
                            Modifier.fillMaxWidth().clickable { onChange(moves + Move(name)); picking = false }.padding(vertical = 8.dp),
                        ) {
                            Text(name)
                            Text(guide.area, fontSize = 12.sp, color = dimColor())
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = false }) { Text("Vazgeç") } },
        )
    }

    editing?.let { i ->
        val move = moves.getOrNull(i)
        FieldsDialog(
            title = if (move == null) "Hareket ekle" else "Hareketi düzenle",
            hint = "Özel hedef boşsa programın genel set hedefi kullanılır.",
            fields = listOf(
                Field("Hareket adı", move?.name ?: "", KeyboardType.Text, 40),
                Field("Özel hedef (ör. 3x20 sn / 3x30 sn)", move?.targets ?: "", KeyboardType.Text, 120),
            ),
            valid = { (name, targets) ->
                name.isNotBlank() && moves.none { it !== move && it.name.equals(name.trim(), ignoreCase = true) } &&
                    (targets.isBlank() || validLevels(targets, ANY))
            },
            onDismiss = { editing = null },
            onDelete = if (move != null) ({ onChange(moves - move); editing = null }) else null,
            onSave = { (name, targets) ->
                val new = Move(name.trim(), targets.trim())
                onChange(if (move == null) moves + new else moves.map { if (it === move) new else it })
                editing = null
            },
        )
    }
}
