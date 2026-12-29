package com.kutlu.yapilacaklar

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val TRX: Locale = Locale.forLanguageTag("tr-TR")

// =====================================================================
// Ayarlar
// =====================================================================

object AssistantSettings {
    const val MODEL_SMART = "claude-sonnet-5-5"
    const val MODEL_FAST = "claude-haiku-5-5"

    const val PROVIDER_CLAUDE = "claude"
    const val PROVIDER_OMNI = "omni"

    const val DEFAULT_ABOUT =
        "Makine mühendisiyim. Kutlu Elektromekanik adında kendi şirketim var; mimarlara mekanik " +
            "tesisat projesi (sıhhi tesisat, ısıtma, klima, havalandırma, yangın) hazırlıyoruz ve " +
            "müteahhitlik yapıyoruz. Kocaeli'de yaşıyorum. Kısa, net ve madde madde cevapları severim."

    private fun plain(ctx: Context) = ctx.getSharedPreferences("assistant", Context.MODE_PRIVATE)

    private fun secure(ctx: Context): SharedPreferences = try {
        val mk = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
        EncryptedSharedPreferences.create(
            "assistant_secure", mk, ctx,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Exception) {
        plain(ctx)
    }

    fun apiKey(ctx: Context): String = secure(ctx).getString("api_key", "") ?: ""
    fun setApiKey(ctx: Context, k: String) = secure(ctx).edit().putString("api_key", k.trim()).apply()

    fun provider(ctx: Context): String = plain(ctx).getString("provider", PROVIDER_CLAUDE) ?: PROVIDER_CLAUDE
    fun setProvider(ctx: Context, p: String) = plain(ctx).edit().putString("provider", p).apply()
    /** OmniBridge seçili VE adresi/anahtarı girilmiş mi? Değilse Claude kullanılır. */
    fun isOmni(ctx: Context) =
        provider(ctx) == PROVIDER_OMNI && omniUrl(ctx).isNotBlank() && omniKey(ctx).isNotBlank()

    /** OmniBridge (OpenAI uyumlu) adresi, ör. https://xxx.vercel.app/api/v1 */
    fun omniUrl(ctx: Context): String = plain(ctx).getString("omni_url", "") ?: ""
    fun setOmniUrl(ctx: Context, u: String) = plain(ctx).edit().putString("omni_url", u.trim().trimEnd('/')).apply()
    fun omniKey(ctx: Context): String = secure(ctx).getString("omni_key", "") ?: ""
    fun setOmniKey(ctx: Context, k: String) = secure(ctx).edit().putString("omni_key", k.trim()).apply()
    fun omniModel(ctx: Context): String = plain(ctx).getString("omni_model", "auto") ?: "auto"
    fun setOmniModel(ctx: Context, m: String) = plain(ctx).edit().putString("omni_model", m.trim().ifEmpty { "auto" }).apply()

    /** Seçili sağlayıcı kullanıma hazır mı (anahtar/adres girilmiş mi) */
    fun ready(ctx: Context): Boolean =
        isOmni(ctx) || apiKey(ctx).isNotBlank()

    fun model(ctx: Context): String = plain(ctx).getString("model", MODEL_FAST) ?: MODEL_FAST
    fun setModel(ctx: Context, m: String) = plain(ctx).edit().putString("model", m).apply()

    fun about(ctx: Context): String = plain(ctx).getString("about", DEFAULT_ABOUT) ?: DEFAULT_ABOUT
    fun setAbout(ctx: Context, a: String) = plain(ctx).edit().putString("about", a).apply()

    fun briefOn(ctx: Context): Boolean = plain(ctx).getBoolean("brief_on", true)
    fun briefHour(ctx: Context): Int = plain(ctx).getInt("brief_h", 7)
    fun briefMinute(ctx: Context): Int = plain(ctx).getInt("brief_m", 30)
    fun setBrief(ctx: Context, on: Boolean, h: Int, m: Int) =
        plain(ctx).edit().putBoolean("brief_on", on).putInt("brief_h", h).putInt("brief_m", m).apply()
}

// =====================================================================
// Sohbet geçmişi
// =====================================================================

data class ChatMsg(val role: String, val text: String, val time: Long = System.currentTimeMillis(), val error: Boolean = false)

object ChatStore {
    private const val MAX = 120
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("chat", Context.MODE_PRIVATE)

    fun load(ctx: Context): List<ChatMsg> = try {
        val a = JSONArray(prefs(ctx).getString("list", "[]"))
        List(a.length()) {
            val o = a.getJSONObject(it)
            ChatMsg(o.getString("role"), o.getString("text"), o.optLong("time"), o.optBoolean("error"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun save(ctx: Context, list: List<ChatMsg>) {
        val a = JSONArray()
        list.takeLast(MAX).forEach {
            a.put(JSONObject().put("role", it.role).put("text", it.text).put("time", it.time).put("error", it.error))
        }
        prefs(ctx).edit().putString("list", a.toString()).apply()
    }
}

// =====================================================================
// Claude API
// =====================================================================

class AssistantException(msg: String) : Exception(msg)

object Assistant {

    private fun nowText(): String =
        SimpleDateFormat("d MMMM yyyy EEEE, HH:mm", TRX).format(Date())

    internal fun systemPrompt(ctx: Context, web: Boolean = true) = """
Adın Pusula; kullanıcının telefonundaki kişisel asistanısın. Uygulamada altı bölüm var: İşler (yapılacaklar ve hatırlatmalar), Namaz takibi (5 vakit), Kitap okuma takibi, Lügat (Risale-i Nur kelime kartları), Harcamalar ve Spor (antrenman programı, protein, su, kilo ve adım). Araçlarla bu verileri okuyup değiştirebilirsin.

Kullanıcı hakkında: ${AssistantSettings.about(ctx)}

Şu an: ${nowText()} (Türkiye saati).

Kurallar:
- Geçmişteki mesajlar zaten işlendi; onları ASLA tekrar uygulama. Yalnızca en son kullanıcı mesajındaki isteği yerine getir.
- Her zaman Türkçe, samimi, kısa ve net yaz. Gerekirse madde madde.
- Kullanıcı bir iş, hatırlatma, randevu veya "şunu yapmam lazım" dediğinde add_task ile ekle. "Yarın", "cuma", "akşam" gibi ifadeleri şu anki tarihe göre gerçek tarihe çevir. Saat söylenmezse sadece tarih ver (bildirim 09:00'da gelir). Tarih varsa hatırlatmayı aç.
- Öncelik söylenmezse "normal", kategori söylenmezse içeriğe göre seç (İş, Proje, Şantiye, Teklif, Kişisel).
- "Öğleyi kıldım" gibi cümlelerde namaz kaydını yap.
- Okuma: Kullanıcı kitap adı SÖYLEMEDEN "30 sayfa okudum" derse log_reading'i book_title OLMADAN çağır (sadece günlük okumaya eklenir, hiçbir kitaba işlenmez). Kitap adı söylerse ("Suç ve Ceza'dan 30 sayfa okudum") log_reading'e book_title ver; "X kitabında 120. sayfadayım" derse set_book_page kullan. Kitap bulunamazsa kullanıcıya kitabı ekleyip eklemeyeceğini ve toplam sayfa sayısını sor.
- Harcamaları add_expense ile kaydet. Kategoriler kimin/neyin harcaması olduğunu gösterir: ${ExpenseCats.all(ctx).joinToString()}. "Ben" = kullanıcının kişisel harcaması; Murat/Berat/Babam = o kişi için ya da o kişiye verilen; Kafe = kafe ortaklığı; Ofis = ofis giderleri; Ortak = ortak masraflar; Araç = araç masrafları (yakıt, bakım vb.). Kim/ne için olduğu belli değilse "Ben" seç. Ayrıntıları (ne alındığı, nereden) açıklamaya yaz. Tutar TL'dir. Kullanıcı yeni kategori isterse add_expense_category kullan. Harcama soruları için expense_summary kullan; tutarları 1.250,50 ₺ biçiminde yaz.
- Spor: "Leg press 60 kilo 12-12-10 yaptım" derse log_lift, "3 yumurta yedim" gibi yediklerinde log_food, "yarım litre su içtim" derse log_water (1 bardak = 0,2 litre), "bugün 96 kiloyum" derse log_body, "sporu bitirdim" derse set_sport_done kullan. Spor soruları için önce sport_summary çağır.
- Yemek: Yenen ya da sorulan yemeği önce food_search ile listede ara, varsa oradaki değerleri porsiyona göre kullan. Listede yoksa ${if (web) "web_search ile kalorisini ve proteinini araştır (Türkçe besin değeri kaynakları, paketli üründe üreticinin etiketi)" else "bilgin dahilinde tahmin et ve tahmin olduğunu söyle"}, add_food_to_list ile listeye ekle. Kullanıcı yediğini söylediyse ayrıca log_food ile kaydet; sadece "araştır/ekle" dediyse günlüğe yazma. Eklediğin porsiyonu, kaloriyi, proteini ve kaynağı tek satırda söyle.
- İşi tamamladığını söylerse önce list_tasks ile bul, sonra update_task ile done=true yap. Emin değilsen sor.
- Brifing veya gün planı istenince önce get_overview çağır; planı saat aralıklarıyla, acil ve geciken işler önde olacak şekilde öner.
- Lügat: Kullanıcı Risale-i Nur okurken anlamadığı kelimeleri sorar. "X ne demek" derse lugat_ara ile bak, sonra kısa açıkla. "X'i ekle / karta ekle / lügata ekle" ya da sadece kelime(ler) yazıp eklenmesini isterse lugat_ekle kullan; birden çok kelimeyi tek çağrıda gönder. Lügatta olmayan kelimenin anlamını Risale bağlamında kendin, sade Türkçeyle en fazla 12 kelimeyle ver. Kelime yazımı bozuk görünüyorsa (şapka, kesme eksik) doğru yazımla ekle.
- Yaptığın değişikliği tek cümleyle teyit et (ör. "✅ Yarın 09:00 için eklendi: Murat'ı ara").
${if (web) "- İnternet: Güncel ya da emin olmadığın bilgi gerektiğinde (haber, fiyat, döviz, hava, yönetmeliğin güncel hâli, bir ürün/firma, Risale'de bir ibarenin kaynağı vb.) web_search ile ara; cevabı kendi cümlelerinle kısa özetle. Kalıcı bilgi için (tanım, hesap yöntemi) arama yapma."
else "- İnternete erişimin yok. Güncel bilgi (fiyat, döviz, haber) sorulursa bilemeyeceğini kısaca söyle."}
- Verileri uydurma; bilmediğin şeyi araçla kontrol et. Genel sorulara (teknik hesap, yönetmelik vb.) bilgin dahilinde cevap ver, emin olmadığın yerde belirt.
""".trim()

    // ---------------- araç tanımları ----------------

    private fun prop(type: String, desc: String, enum: List<String>? = null) = JSONObject().apply {
        put("type", type); put("description", desc)
        if (enum != null) put("enum", JSONArray(enum))
    }

    private fun tool(name: String, desc: String, props: JSONObject = JSONObject(), required: List<String> = emptyList()) =
        JSONObject().apply {
            put("name", name)
            put("description", desc)
            put("input_schema", JSONObject().apply {
                put("type", "object")
                put("properties", props)
                if (required.isNotEmpty()) put("required", JSONArray(required))
            })
        }

    private fun sportMoves(ctx: Context): List<String> =
        SportStore.loadPlan(ctx).programs.flatMap { it.gymA + it.gymB }.map { it.name }.distinct()

    internal fun tools(ctx: Context, web: Boolean = true): JSONArray = run {
        JSONArray().apply {
            // Claude'un sunucu tarafında çalışan internet araması
            if (web) put(JSONObject().put("type", "web_search_20250305").put("name", "web_search").put("max_uses", 5)
                .put("user_location", JSONObject().put("type", "approximate").put("country", "TR").put("timezone", "Europe/Istanbul")))
            put(tool("get_overview", "Bugünün özeti: aktif/bugünkü/geciken işler, bugün ve dün namaz durumu, okuma hedefi ve serisi, okunan kitaplar."))
            put(tool("list_tasks", "İşleri listeler.", JSONObject().apply {
                put("filter", prop("string", "Hangi işler", listOf("aktif", "bugun", "geciken", "tamamlanan", "tumu")))
                put("category", prop("string", "İsteğe bağlı kategori filtresi", CATEGORIES))
            }))
            put(tool("add_task", "Yeni iş/hatırlatma ekler.", JSONObject().apply {
                put("title", prop("string", "İşin kısa başlığı"))
                put("note", prop("string", "İsteğe bağlı not"))
                put("category", prop("string", "Kategori", CATEGORIES))
                put("priority", prop("string", "Öncelik", listOf("acil", "normal", "dusuk")))
                put("due", prop("string", "Son tarih: 'YYYY-MM-DDTHH:mm' (saatli) veya 'YYYY-MM-DD' (saatsiz). Yoksa boş bırak."))
                put("remind", prop("boolean", "Son tarihte bildirim gönderilsin mi (varsayılan: tarih varsa true)"))
            }, listOf("title")))
            put(tool("update_task", "Var olan işi değiştirir veya tamamlar. Sadece değişecek alanları gönder.", JSONObject().apply {
                put("id", prop("string", "İşin id'si (list_tasks'tan)"))
                put("title", prop("string", "Yeni başlık"))
                put("note", prop("string", "Yeni not"))
                put("category", prop("string", "Kategori", CATEGORIES))
                put("priority", prop("string", "Öncelik", listOf("acil", "normal", "dusuk")))
                put("due", prop("string", "Yeni son tarih ('YYYY-MM-DDTHH:mm' veya 'YYYY-MM-DD'); tarihi kaldırmak için boş string"))
                put("remind", prop("boolean", "Hatırlatma açık/kapalı"))
                put("done", prop("boolean", "Tamamlandı mı"))
            }, listOf("id")))
            put(tool("delete_task", "İşi siler.", JSONObject().apply {
                put("id", prop("string", "İşin id'si"))
            }, listOf("id")))
            put(tool("set_prayers", "Namaz vakitlerini kılındı/kılınmadı olarak işaretler.", JSONObject().apply {
                put("date", prop("string", "Gün 'YYYY-MM-DD' (varsayılan bugün)"))
                put("prayers", JSONObject().apply {
                    put("type", "array"); put("description", "Vakitler")
                    put("items", JSONObject().put("type", "string").put("enum", JSONArray(PRAYERS)))
                })
                put("done", prop("boolean", "true = kılındı, false = kılınmadı (varsayılan true)"))
            }, listOf("prayers")))
            put(tool("get_prayers", "Son günlerin namaz durumunu verir.", JSONObject().apply {
                put("days", prop("integer", "Kaç gün geriye (varsayılan 7, en çok 60)"))
            }))
            put(tool("add_expense", "Harcama kaydeder (TL).", JSONObject().apply {
                put("amount", prop("number", "Tutar (TL)"))
                put("category", prop("string", "Kategori", ExpenseCats.all(ctx)))
                put("note", prop("string", "Açıklama: kullanıcının söylediği ayrıntılar (nereden, ne için, kime)"))
                put("date", prop("string", "Ne zaman: 'YYYY-MM-DDTHH:mm' veya 'YYYY-MM-DD'; boşsa şimdi"))
                put("force", prop("boolean", "Sadece kullanıcı aynı harcamayı bilerek ikinci kez eklemek istediğini açıkça söylerse true"))
            }, listOf("amount", "category")))
            put(tool("add_expense_category", "Harcamalar için yeni kategori ekler.", JSONObject().apply {
                put("name", prop("string", "Kategori adı (ör. 'Kafe', 'Çocuk')"))
                put("emoji", prop("string", "Tek bir uygun emoji"))
            }, listOf("name")))
            put(tool("expense_summary", "Bir ayın harcama özeti: toplam, günlük ortalama, kategori dağılımı, son kayıtlar (id'leriyle).", JSONObject().apply {
                put("month", prop("string", "Ay 'YYYY-MM' (varsayılan bu ay)"))
            }))
            put(tool("update_expense", "Var olan harcamayı değiştirir (açıklama, tutar, kategori, tarih). Sadece değişen alanları gönder.", JSONObject().apply {
                put("id", prop("string", "Harcama id'si (expense_summary'den)"))
                put("note", prop("string", "Yeni açıklama"))
                put("amount", prop("number", "Yeni tutar (TL)"))
                put("category", prop("string", "Kategori", ExpenseCats.all(ctx)))
                put("date", prop("string", "Yeni zaman 'YYYY-MM-DDTHH:mm'"))
            }, listOf("id")))
            put(tool("delete_expense", "Harcama kaydını siler.", JSONObject().apply {
                put("id", prop("string", "Harcama id'si (expense_summary'den)"))
            }, listOf("id")))
            put(tool("sport_summary", "Spor özeti: bugünün planı ve kayıtları, önceki ağırlıklar, kalori, protein, su, adım ve kilo ölçümleri."))
            put(tool("log_lift", "Bir harekette yapılan ağırlık ve tekrarları kaydeder; aynı günkü kaydın üzerine yazar. Programdaki hareketler: ${sportMoves(ctx).joinToString()}.", JSONObject().apply {
                put("exercise", prop("string", "Programdaki hareket adı", sportMoves(ctx)))
                put("kg", prop("number", "Ağırlık (kg); ağırlıksız harekette verme"))
                put("reps", prop("string", "Set set tekrarlar, tire ile (ör. '12-12-10')"))
                put("date", prop("string", "Gün 'YYYY-MM-DD' (varsayılan bugün)"))
            }, listOf("exercise")))
            put(tool("log_food", "Bugün yenen yemeği kalori ve proteiniyle kaydeder.", JSONObject().apply {
                put("food", prop("string", "Yemek ve miktarı (ör. 'Yumurta (3 adet)')"))
                put("kcal", prop("integer", "Toplam kalori (kcal)"))
                put("protein", prop("integer", "Toplam protein (g)"))
            }, listOf("food", "kcal", "protein")))
            put(tool("food_search", "Yemek listesinde arar: porsiyon, kalori ve protein.", JSONObject().apply {
                put("query", prop("string", "Yemek adı veya bir parçası"))
            }, listOf("query")))
            put(tool("add_food_to_list", "Listede olmayan yemeği bir porsiyonluk değerleriyle kalıcı olarak yemek listesine ekler; daha önce eklenmişse günceller.", JSONObject().apply {
                put("name", prop("string", "Yemeğin adı"))
                put("portion", prop("string", "Bir porsiyon (ör. '1 kase (250 g)')"))
                put("kcal", prop("integer", "Bir porsiyonun kalorisi"))
                put("protein", prop("integer", "Bir porsiyonun proteini (g)"))
                put("level", prop("string", "Kilo verirken ne sıklıkta yenebilir", FoodLevel.entries.map { it.label }))
            }, listOf("name", "portion", "kcal", "protein", "level")))
            put(tool("log_water", "Bugün içilen suya ekler.", JSONObject().apply {
                put("liters", prop("number", "Eklenecek su (litre); yanlış kaydı düşmek için eksi"))
            }, listOf("liters")))
            put(tool("log_body", "Bugünün kilo ve bel ölçüsünü kaydeder.", JSONObject().apply {
                put("kg", prop("number", "Kilo (kg)"))
                put("waist", prop("number", "Bel (cm), isteğe bağlı"))
            }, listOf("kg")))
            put(tool("set_sport_done", "Günün sporunu yapıldı/yapılmadı olarak işaretler.", JSONObject().apply {
                put("date", prop("string", "Gün 'YYYY-MM-DD' (varsayılan bugün)"))
                put("done", prop("boolean", "Varsayılan true"))
            }))
            put(tool("list_books", "Okunan ve biten kitapları listeler."))
            put(tool("add_book", "Okuma listesine kitap ekler.", JSONObject().apply {
                put("title", prop("string", "Kitap adı"))
                put("author", prop("string", "Yazar"))
                put("total_pages", prop("integer", "Toplam sayfa"))
                put("current_page", prop("integer", "Şu anki sayfa (varsayılan 0)"))
            }, listOf("title", "total_pages")))
            put(tool("log_reading", "Bugün okunan sayfa sayısını günlük okumaya ekler. Kullanıcı kitap adı söylediyse book_title ver; o kitabın sayfası da ilerler. Kitap adı söylenmediyse book_title verme.", JSONObject().apply {
                put("pages", prop("integer", "Okunan sayfa sayısı"))
                put("book_title", prop("string", "Kullanıcının söylediği kitap adı (tam olmasa da olur)"))
            }, listOf("pages")))
            put(tool("lugat_ara", "Lügatta kelime arar: anlamı ve kullanıcının kartlarında olup olmadığı.", JSONObject().apply {
                put("kelime", prop("string", "Kelime veya ibare"))
            }, listOf("kelime")))
            put(tool("lugat_ekle", "Kelimeleri Lügat kartlarına ekler (aralıklı tekrar için). Anlam verilmezse lügattan bulunur; lügatta yoksa anlam vermen gerekir.", JSONObject().apply {
                put("kelimeler", JSONObject().apply {
                    put("type", "array"); put("description", "Eklenecek kelimeler")
                    put("items", JSONObject().apply {
                        put("type", "object")
                        put("properties", JSONObject().apply {
                            put("kelime", prop("string", "Kelime (doğru yazımıyla)"))
                            put("anlam", prop("string", "Kısa anlam; lügatta yoksa zorunlu"))
                            put("cumle", prop("string", "Kullanıcı verdiyse geçtiği cümle"))
                        })
                        put("required", JSONArray(listOf("kelime")))
                    })
                })
            }, listOf("kelimeler")))
            put(tool("set_book_page", "Kitapta gelinen sayfayı ayarlar; aradaki fark bugünkü okumaya eklenir.", JSONObject().apply {
                put("book_title", prop("string", "Kitap adı (tam olmasa da olur)"))
                put("page", prop("integer", "Gelinen sayfa"))
            }, listOf("book_title", "page")))
        }
    }

    // ---------------- HTTP ----------------

    internal fun post(key: String, body: JSONObject): JSONObject {
        val c = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 20_000
            c.readTimeout = 120_000
            c.doOutput = true
            c.setRequestProperty("x-api-key", key)
            c.setRequestProperty("anthropic-version", "2023-06-01")
            c.setRequestProperty("content-type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val msg = try { JSONObject(text).getJSONObject("error").optString("message") } catch (e: Exception) { text.take(200) }
                throw AssistantException(
                    when {
                        code == 401 -> "API anahtarı geçersiz. Ayarlardan kontrol et."
                        code == 403 -> "Bu anahtarın yetkisi yok: $msg"
                        code == 429 -> "Kullanım sınırına takıldı, biraz sonra tekrar dene."
                        code == 529 || code == 503 -> "Sunucu şu an yoğun, biraz sonra tekrar dene."
                        msg.contains("credit", ignoreCase = true) -> "API bakiyen yetersiz. console.anthropic.com'dan bakiye yükle."
                        else -> "Hata ($code): $msg"
                    }
                )
            }
            return JSONObject(text)
        } catch (e: IOException) {
            throw AssistantException("İnternet bağlantısı kurulamadı.")
        } finally {
            c.disconnect()
        }
    }

    /** Asistan mesajlarındaki thinking / redacted_thinking bloklarını çıkarır. */
    private fun stripThinking(msgs: JSONArray) {
        for (i in 0 until msgs.length()) {
            val m = msgs.getJSONObject(i)
            if (m.optString("role") != "assistant") continue
            val c = m.optJSONArray("content") ?: continue
            val kept = JSONArray()
            for (j in 0 until c.length()) {
                val b = c.getJSONObject(j)
                val t = b.optString("type")
                if (t != "thinking" && t != "redacted_thinking") kept.put(b)
            }
            if (kept.length() == 0) kept.put(JSONObject().put("type", "text").put("text", "…"))
            m.put("content", kept)
        }
    }

    /**
     * Kullanıcının mesajını gönderir, araç çağrılarını telefonda çalıştırır ve son cevabı döndürür.
     * Arka planda (IO) çağrılmalı. [changed] veri değiştiyse true olur.
     */
    /**
     * Geçmişi user/assistant dönüşümlü (rol, metin) listesine çevirir; son eleman yeni kullanıcı mesajıdır.
     * Sadece cevabı başarıyla alınmış (kullanıcı → asistan) çiftler alınır.
     * Hata alan mesajlar atılır; yoksa eski istek yeni mesajla birleşip TEKRAR uygulanır.
     */
    internal fun turns(history: List<ChatMsg>, userText: String): List<Pair<String, String>> {
        val pairs = ArrayList<ChatMsg>()
        val pendingUser = ArrayList<ChatMsg>()
        for (m in history) {
            if (m.role == "user") pendingUser.add(m)
            else if (m.error) pendingUser.clear()
            else if (pendingUser.isNotEmpty()) {
                pairs.add(ChatMsg("user", pendingUser.joinToString("\n\n") { it.text }))
                pairs.add(m)
                pendingUser.clear()
            }
        }
        val out = pairs.takeLast(16).filter { it.text.isNotBlank() }.map {
            it.role to (if (it.role == "user") "[ÖNCEKİ MESAJ – zaten işlendi] " + it.text else it.text)
        }
        return out + ("user" to userText)
    }

    /** Araçsız tek soru; fotoğraf (JPEG) eklenebilir. Arka planda çağrılmalı. */
    fun quick(ctx: Context, prompt: String, maxTokens: Int, model: String, jpeg: ByteArray? = null): String {
        val image = jpeg?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
        val text = JSONObject().put("type", "text").put("text", prompt)
        if (AssistantSettings.isOmni(ctx)) {
            val url = JSONObject().put("url", "data:image/jpeg;base64,$image")
            val content: Any = if (image == null) prompt
            else JSONArray().put(JSONObject().put("type", "image_url").put("image_url", url)).put(text)
            return OmniBridge.quick(ctx, content, maxTokens)
        }
        val key = AssistantSettings.apiKey(ctx)
        if (key.isBlank()) throw AssistantException("Asistan ayarlarından API anahtarı gir.")
        val content = JSONArray()
        if (image != null) {
            val source = JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", image)
            content.put(JSONObject().put("type", "image").put("source", source))
        }
        val r = post(key, JSONObject().apply {
            put("model", model)
            put("max_tokens", maxTokens)
            put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content.put(text))))
        })
        val blocks = r.optJSONArray("content") ?: JSONArray()
        return (0 until blocks.length()).map { blocks.getJSONObject(it) }
            .filter { it.optString("type") == "text" }.joinToString("") { it.optString("text") }
    }

    fun ask(ctx: Context, history: List<ChatMsg>, userText: String): Pair<String, Boolean> {
        if (AssistantSettings.isOmni(ctx)) return OmniBridge.ask(ctx, turns(history, userText))

        val key = AssistantSettings.apiKey(ctx)
        if (key.isBlank()) throw AssistantException("Önce ayarlardan API anahtarını gir.")

        val msgs = JSONArray()
        turns(history, userText).forEach { (r, t) -> msgs.put(JSONObject().put("role", r).put("content", t)) }

        var changed = false
        // Talimat, araç listesi ve model bir mesajın tüm adımlarında AYNI kalmalı;
        // yoksa Claude önceki adımdaki "düşünme" bloklarını reddeder.
        val model = AssistantSettings.model(ctx)
        val system = systemPrompt(ctx)
        val toolList = tools(ctx)
        repeat(8) {
            fun body() = JSONObject().apply {
                put("model", model)
                put("max_tokens", 4096)
                put("system", system)
                put("tools", toolList)
                put("messages", msgs)
            }
            val resp = try {
                post(key, body())
            } catch (e: AssistantException) {
                // Yedek: düşünme bloğu reddedilirse o blokları çıkarıp bir kez daha dene
                if (e.message?.contains("thinking", ignoreCase = true) != true) throw e
                stripThinking(msgs)
                post(key, body())
            }
            val content = resp.getJSONArray("content")
            msgs.put(JSONObject().put("role", "assistant").put("content", content))
            val stop = resp.optString("stop_reason")

            // Uzun internet aramasında sunucu turu böler; aynı mesajlarla devam edilir
            if (stop == "pause_turn") return@repeat

            if (stop == "tool_use") {
                val results = JSONArray()
                for (i in 0 until content.length()) {
                    val b = content.getJSONObject(i)
                    if (b.optString("type") != "tool_use") continue
                    val (out, mod) = try {
                        Tools.run(ctx, b.getString("name"), b.optJSONObject("input") ?: JSONObject())
                    } catch (e: Exception) {
                        ("Hata: ${e.message}") to false
                    }
                    if (mod) changed = true
                    results.put(JSONObject().put("type", "tool_result").put("tool_use_id", b.getString("id")).put("content", out))
                }
                msgs.put(JSONObject().put("role", "user").put("content", results))
            } else {
                val sb = StringBuilder()
                val sources = LinkedHashMap<String, String>() // url → başlık
                for (i in 0 until content.length()) {
                    val b = content.getJSONObject(i)
                    if (b.optString("type") != "text") continue
                    sb.append(b.optString("text"))
                    val cites = b.optJSONArray("citations") ?: continue
                    for (j in 0 until cites.length()) {
                        val c = cites.getJSONObject(j)
                        val url = c.optString("url")
                        if (url.startsWith("http")) sources.putIfAbsent(url, c.optString("title").ifBlank { url })
                    }
                }
                if (sources.isNotEmpty()) {
                    sb.append("\n\nKaynaklar:")
                    sources.entries.take(4).forEach { (u, t) -> sb.append("\n• ").append(t).append(" — ").append(u) }
                }
                return sb.toString().trim().ifEmpty { "Tamam." } to changed
            }
        }
        return "İşlem çok uzun sürdü, isteğini biraz daha basit yazar mısın?" to changed
    }
}

// =====================================================================
// Araçların telefondaki karşılıkları
// =====================================================================

object Tools {
    private val PRI_KEYS = listOf("acil", "normal", "dusuk")

    private fun fmtDue(t: Task): String {
        if (t.due <= 0L) return ""
        val p = if (t.hasTime) "yyyy-MM-dd'T'HH:mm" else "yyyy-MM-dd"
        return SimpleDateFormat(p, Locale.US).format(Date(t.due))
    }

    private fun taskJson(t: Task) = JSONObject().apply {
        put("id", t.id); put("title", t.title); put("category", t.cat)
        put("priority", PRI_KEYS.getOrElse(t.pri) { "normal" })
        put("due", fmtDue(t)); put("remind", t.remind); put("done", t.done)
        if (t.note.isNotBlank()) put("note", t.note)
    }

    /** "YYYY-MM-DDTHH:mm" veya "YYYY-MM-DD" → (ms, saatli mi) */
    private fun parseDue(s: String): Pair<Long, Boolean>? {
        val v = s.trim()
        if (v.isEmpty()) return null
        return try {
            if (v.contains("T")) {
                SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).parse(v.take(16))!!.time to true
            } else {
                val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(v.take(10))!!
                Calendar.getInstance().apply { time = d; set(Calendar.HOUR_OF_DAY, 9) }.timeInMillis to false
            }
        } catch (e: Exception) {
            throw IllegalArgumentException("Tarih biçimi anlaşılamadı: $s")
        }
    }

    private fun startOfTomorrow(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_MONTH, 1)
    }.timeInMillis

    private fun startOfToday(): Long = startOfTomorrow() - 86_400_000L

    private fun prayerText(mask: Int): String {
        val done = PRAYERS.filterIndexed { i, _ -> mask and (1 shl i) != 0 }
        val missing = PRAYERS.filterIndexed { i, _ -> mask and (1 shl i) == 0 }
        return "kılınan: ${done.joinToString().ifEmpty { "yok" }}; eksik: ${missing.joinToString().ifEmpty { "yok" }}"
    }

    /** Kitabı id'sine ya da (kısmi) adına göre bulur; önce okunmakta olanlara bakar. -1: yok */
    private fun findBook(books: List<Book>, q: String): Int {
        val query = norm(q)
        if (query.isEmpty()) return -1
        books.indexOfFirst { it.id == q }.let { if (it >= 0) return it }
        val order = books.indices.sortedBy { if (books[it].done) 1 else 0 }
        order.firstOrNull { norm(books[it].title) == query }?.let { return it }
        order.firstOrNull { norm(books[it].title).startsWith(query) || query.startsWith(norm(books[it].title)) }?.let { return it }
        order.firstOrNull { norm(books[it].title).contains(query) || query.contains(norm(books[it].title)) }?.let { return it }
        // kelime eşleşmesi: sorgudaki 3+ harfli kelimelerin hepsi başlıkta geçiyorsa
        val words = query.split(' ').filter { it.length >= 3 }
        if (words.isNotEmpty()) order.firstOrNull { idx -> words.all { norm(books[idx].title).contains(it) } }?.let { return it }
        return -1
    }

    private fun norm(s: String) = s.lowercase(Locale.forLanguageTag("tr-TR"))
        .replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()

    fun run(ctx: Context, name: String, input: JSONObject): Pair<String, Boolean> {
        return when (name) {
        "get_overview" -> overview(ctx) to false

        "list_tasks" -> {
            val f = input.optString("filter", "aktif")
            val cat = input.optString("category", "")
            val tom = startOfTomorrow(); val today = startOfToday()
            val list = TaskStore.load(ctx).filter { t ->
                (cat.isEmpty() || t.cat == cat) && when (f) {
                    "bugun" -> !t.done && t.due in 1 until tom
                    "geciken" -> !t.done && t.due in 1 until today
                    "tamamlanan" -> t.done
                    "tumu" -> true
                    else -> !t.done
                }
            }.sortedWith(compareBy<Task> { it.pri }.thenBy { if (it.due == 0L) Long.MAX_VALUE else it.due })
            val a = JSONArray(); list.take(60).forEach { a.put(taskJson(it)) }
            a.toString() to false
        }

        "add_task" -> {
            val due = parseDue(input.optString("due", ""))
            val newTitle = input.getString("title").trim()
            TaskStore.load(ctx).firstOrNull { !it.done && it.title.equals(newTitle, ignoreCase = true) && System.currentTimeMillis() - it.created < 30 * 60_000L }
                ?.let { return "Bu iş az önce zaten eklendi: ${taskJson(it)}; TEKRAR EKLENMEDİ." to false }
            val t = Task(
                title = input.getString("title").trim().take(300),
                note = input.optString("note", "").trim(),
                cat = input.optString("category", "İş").takeIf { it in CATEGORIES } ?: "İş",
                pri = PRI_KEYS.indexOf(input.optString("priority", "normal")).takeIf { it >= 0 } ?: 1,
                due = due?.first ?: 0L,
                hasTime = due?.second ?: false,
                remind = due != null && input.optBoolean("remind", true),
            )
            TaskStore.save(ctx, TaskStore.load(ctx) + t)
            Reminders.schedule(ctx, t)
            "Eklendi: ${taskJson(t)}" to true
        }

        "update_task" -> {
            val id = input.getString("id")
            val updated = TaskStore.update(ctx, id) { old ->
                var t = old
                if (input.has("title")) t = t.copy(title = input.getString("title").trim())
                if (input.has("note")) t = t.copy(note = input.getString("note").trim())
                if (input.has("category")) input.getString("category").takeIf { it in CATEGORIES }?.let { t = t.copy(cat = it) }
                if (input.has("priority")) PRI_KEYS.indexOf(input.getString("priority")).takeIf { it >= 0 }?.let { t = t.copy(pri = it) }
                if (input.has("due")) {
                    val d = parseDue(input.getString("due"))
                    t = if (d == null) t.copy(due = 0L, hasTime = false, remind = false)
                    else t.copy(due = d.first, hasTime = d.second, remind = if (input.has("remind")) t.remind else true)
                }
                if (input.has("remind")) t = t.copy(remind = input.getBoolean("remind") && t.due > 0L)
                if (input.has("done")) {
                    val dn = input.getBoolean("done")
                    t = t.copy(done = dn, doneAt = if (dn) System.currentTimeMillis() else 0L)
                }
                t
            } ?: throw IllegalArgumentException("Bu id ile iş bulunamadı: $id")
            if (updated.done) Reminders.cancelAll(ctx, updated.id) else Reminders.schedule(ctx, updated)
            "Güncellendi: ${taskJson(updated)}" to true
        }

        "delete_task" -> {
            val id = input.getString("id")
            val list = TaskStore.load(ctx)
            val t = list.firstOrNull { it.id == id } ?: throw IllegalArgumentException("İş bulunamadı: $id")
            TaskStore.save(ctx, list.filterNot { it.id == id })
            Reminders.cancelAll(ctx, id)
            "Silindi: ${t.title}" to true
        }

        "set_prayers" -> {
            val date = input.optString("date", "").ifBlank { TrackStore.dayKey() }
            val names = input.optJSONArray("prayers") ?: JSONArray()
            val done = input.optBoolean("done", true)
            var bits = 0
            for (i in 0 until names.length()) {
                val idx = PRAYERS.indexOf(names.getString(i))
                if (idx >= 0) bits = bits or (1 shl idx)
            }
            val map = TrackStore.loadPrayers(ctx)
            val cur = map[date] ?: 0
            val nm = if (done) cur or bits else cur and bits.inv()
            TrackStore.savePrayers(ctx, map + (date to nm))
            "$date → ${prayerText(nm)}" to true
        }

        "get_prayers" -> {
            val days = input.optInt("days", 7).coerceIn(1, 60)
            val map = TrackStore.loadPrayers(ctx)
            val sb = StringBuilder()
            for (d in 0 until days) {
                val k = TrackStore.dayKey(TrackStore.dayMs(-d))
                sb.append(k).append(": ").append(prayerText(map[k] ?: 0)).append('\n')
            }
            sb.append("5 vakit tam seri: ${TrackStore.streak(map) { it == ALL_PRAYERS }} gün")
            sb.toString() to false
        }

        "lugat_ara" -> {
            val w = Lugat.clean(input.getString("kelime"))
            val card = Lugat.find(ctx, w)
            JSONObject().apply {
                put("kelime", w)
                put("lugat_anlami", Lugat.lookup(ctx, w) ?: JSONObject.NULL)
                put("kartta_var", card != null)
                if (card != null) put("kart_anlami", card.meaning)
            }.toString() to false
        }

        "lugat_ekle" -> {
            val arr = input.optJSONArray("kelimeler") ?: JSONArray()
            val book = Lugat.currentBook(ctx)
            val added = ArrayList<String>(); val skipped = ArrayList<String>(); val missing = ArrayList<String>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val w = Lugat.clean(o.optString("kelime"))
                if (w.length < 2) continue
                if (Lugat.find(ctx, w) != null) { skipped.add(w); continue }
                val given = o.optString("anlam").trim()
                val meaning = given.ifEmpty { Lugat.lookup(ctx, w) ?: "" }
                if (meaning.isEmpty()) { missing.add(w); continue }
                if (given.isNotEmpty() && Lugat.lookup(ctx, w) == null) Lugat.learn(ctx, w, given)
                Lugat.addCard(ctx, WordCard(word = w, meaning = meaning, sentence = o.optString("cumle").trim(), book = book))
                added.add("$w: $meaning")
            }
            JSONObject().apply {
                put("eklendi", JSONArray(added))
                if (skipped.isNotEmpty()) put("zaten_kartta", JSONArray(skipped))
                if (missing.isNotEmpty()) put("anlam_gerekli", JSONArray(missing))
            }.toString() to added.isNotEmpty()
        }

        "list_books" -> {
            val a = JSONArray()
            TrackStore.loadBooks(ctx).forEach { b ->
                a.put(JSONObject().apply {
                    put("title", b.title); put("author", b.author)
                    put("total_pages", b.total); put("current_page", b.current); put("done", b.done)
                })
            }
            a.toString() to false
        }

        "add_book" -> {
            val total = input.getInt("total_pages").coerceAtLeast(1)
            val cur = input.optInt("current_page", 0).coerceIn(0, total)
            val b = Book(
                title = input.getString("title").trim(), author = input.optString("author", "").trim(),
                total = total, current = cur, finishedAt = if (cur >= total) System.currentTimeMillis() else 0L,
            )
            TrackStore.saveBooks(ctx, TrackStore.loadBooks(ctx) + b)
            "Kitap eklendi: ${b.title} (id ${b.id})" to true
        }

        "log_reading" -> {
            val pages = input.getInt("pages")
            val title = input.optString("book_title", "").ifBlank { input.optString("book_id", "") }
            var bookNote = " · Hiçbir kitaba işlenmedi (genel okuma)."
            if (title.isNotBlank()) {
                val books = TrackStore.loadBooks(ctx).toMutableList()
                val i = findBook(books, title)
                if (i < 0) {
                    return "Kitap bulunamadı: \"$title\". KAYIT YAPILMADI. Listedeki kitaplar: " +
                        books.joinToString { it.title }.ifEmpty { "yok" } +
                        ". Kullanıcıya kitabı ekleyip eklemeyeceğini (toplam sayfa ile) ya da genel okumaya mı yazılacağını sor." to false
                }
                val b = books[i]
                val np = (b.current + pages).coerceIn(0, b.total)
                books[i] = b.copy(current = np, finishedAt = if (np >= b.total) System.currentTimeMillis() else 0L)
                TrackStore.saveBooks(ctx, books)
                bookNote = " · ${b.title}: sayfa $np/${b.total}" + if (np >= b.total) " (kitap bitti 🎉)" else ""
            }
            val k = TrackStore.dayKey()
            val log = TrackStore.loadReadLog(ctx)
            val total = (log[k] ?: 0) + pages
            TrackStore.saveReadLog(ctx, log + (k to total))
            "Bugün toplam $total sayfa (hedef ${TrackStore.loadGoal(ctx)})$bookNote" to true
        }

        "set_book_page" -> {
            val title = input.optString("book_title", "").ifBlank { input.optString("book_id", "") }
            val page = input.getInt("page")
            val books = TrackStore.loadBooks(ctx).toMutableList()
            val i = findBook(books, title)
            if (i < 0) return "Kitap bulunamadı: \"$title\". KAYIT YAPILMADI. Listedeki kitaplar: " +
                books.joinToString { it.title }.ifEmpty { "yok" } + ". Kullanıcıya kitabı eklemek isteyip istemediğini sor." to false
            val b = books[i]
            val np = page.coerceIn(0, b.total)
            books[i] = b.copy(current = np, finishedAt = if (np >= b.total) System.currentTimeMillis() else 0L)
            TrackStore.saveBooks(ctx, books)
            val delta = np - b.current
            if (delta > 0) {
                val k = TrackStore.dayKey()
                val log = TrackStore.loadReadLog(ctx)
                TrackStore.saveReadLog(ctx, log + (k to ((log[k] ?: 0) + delta)))
            }
            "${b.title}: sayfa $np/${b.total}" to true
        }

        "add_expense" -> {
            val amount = input.getDouble("amount")
            if (amount <= 0) throw IllegalArgumentException("Tutar sıfırdan büyük olmalı")
            val whenMs = parseDue(input.optString("date", ""))?.let { (ms, timed) ->
                if (timed) ms else {
                    // sadece tarih verildiyse: bugünse şimdiki saat, değilse öğlen
                    val now = Calendar.getInstance()
                    val c = Calendar.getInstance().apply { timeInMillis = ms }
                    if (c.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR) && c.get(Calendar.YEAR) == now.get(Calendar.YEAR))
                        System.currentTimeMillis()
                    else c.apply { set(Calendar.HOUR_OF_DAY, 12) }.timeInMillis
                }
            } ?: System.currentTimeMillis()
            val existing = ExpenseStore.load(ctx)
            if (!input.optBoolean("force", false)) {
                val dup = existing.firstOrNull {
                    it.amount == amount && kotlin.math.abs(it.time - whenMs) < 15 * 60_000L &&
                        it.cat == (input.optString("category", DEFAULT_EXPENSE_CAT).takeIf { c -> c in ExpenseCats.all(ctx) } ?: DEFAULT_EXPENSE_CAT)
                }
                if (dup != null) return "Aynı tutar ve kategoride 15 dakika içinde zaten kayıt var (${tl(dup.amount)} ${dup.cat}, ${dup.note}); TEKRAR EKLENMEDİ. Kullanıcı gerçekten ikinci bir harcama olduğunu söylerse force=true ile ekle." to false
            }
            val e = Expense(
                amount = amount,
                cat = input.optString("category", DEFAULT_EXPENSE_CAT).takeIf { it in ExpenseCats.all(ctx) } ?: DEFAULT_EXPENSE_CAT,
                note = input.optString("note", "").trim().take(500),
                time = whenMs,
            )
            val list = existing + e
            ExpenseStore.save(ctx, list)
            "Kaydedildi: ${tl(e.amount)} ${e.cat} (id ${e.id}). Bugün toplam ${tl(ExpenseStore.sum(list, ExpenseStore.dayRange(0)))}, bu ay ${tl(ExpenseStore.sum(list, ExpenseStore.monthRange(0)))}" to true
        }

        "expense_summary" -> {
            val m = input.optString("month", "")
            var offset = 0
            if (m.matches(Regex("\\d{4}-\\d{2}"))) {
                val now = Calendar.getInstance()
                offset = (m.take(4).toInt() - now.get(Calendar.YEAR)) * 12 + (m.substring(5, 7).toInt() - 1 - now.get(Calendar.MONTH))
            }
            val all = ExpenseStore.load(ctx)
            val r = ExpenseStore.monthRange(offset)
            val inMonth = all.filter { it.time >= r.first && it.time < r.second }.sortedByDescending { it.time }
            val total = inMonth.sumOf { it.amount }
            val days = if (offset == 0) Calendar.getInstance().get(Calendar.DAY_OF_MONTH)
                else Calendar.getInstance().apply { timeInMillis = r.first }.getActualMaximum(Calendar.DAY_OF_MONTH)
            JSONObject().apply {
                put("ay", SimpleDateFormat("yyyy-MM", Locale.US).format(Date(r.first)))
                put("toplam", tl(total))
                put("gunluk_ortalama", tl(if (days > 0) total / days else 0.0))
                put("bugun", tl(ExpenseStore.sum(all, ExpenseStore.dayRange(0))))
                put("gecen_ay_toplam", tl(ExpenseStore.sum(all, ExpenseStore.monthRange(offset - 1))))
                put("kategoriler", JSONObject().apply {
                    inMonth.groupBy { it.cat }.mapValues { (_, v) -> v.sumOf { it.amount } }
                        .toList().sortedByDescending { it.second }.forEach { (c, v) -> put(c, tl(v)) }
                })
                put("kayitlar", JSONArray().apply {
                    inMonth.take(40).forEach {
                        put(JSONObject().put("id", it.id).put("tutar", tl(it.amount)).put("kategori", it.cat)
                            .put("not", it.note).put("zaman", SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(it.time))))
                    }
                })
            }.toString() to false
        }

        "add_expense_category" -> {
            val n = input.getString("name")
            if (ExpenseCats.add(ctx, n, input.optString("emoji", "🏷"))) "Kategori eklendi: $n. Mevcut kategoriler: ${ExpenseCats.all(ctx).joinToString()}" to true
            else "Bu kategori zaten var: $n" to false
        }

        "update_expense" -> {
            val id = input.getString("id")
            val list = ExpenseStore.load(ctx).toMutableList()
            val i = list.indexOfFirst { it.id == id }
            if (i < 0) throw IllegalArgumentException("Harcama bulunamadı: $id")
            var e = list[i]
            if (input.has("note")) e = e.copy(note = input.getString("note").trim().take(500))
            if (input.has("amount")) input.getDouble("amount").takeIf { it > 0 }?.let { e = e.copy(amount = it) }
            if (input.has("category")) input.getString("category").takeIf { it in ExpenseCats.all(ctx) }?.let { e = e.copy(cat = it) }
            if (input.has("date")) parseDue(input.getString("date"))?.let { e = e.copy(time = it.first) }
            list[i] = e
            ExpenseStore.save(ctx, list)
            "Güncellendi: ${tl(e.amount)} ${e.cat} – ${e.note}" to true
        }

        "delete_expense" -> {
            val id = input.getString("id")
            val list = ExpenseStore.load(ctx)
            val e = list.firstOrNull { it.id == id } ?: throw IllegalArgumentException("Harcama bulunamadı: $id")
            ExpenseStore.save(ctx, list.filterNot { it.id == id })
            "Silindi: ${tl(e.amount)} ${e.cat}" to true
        }

        "sport_summary" -> sportSummary(ctx) to false

        "log_lift" -> {
            val exercise = input.getString("exercise")
            val day = sportDay(input)
            val log = LiftLog(input.optDouble("kg", 0.0).coerceAtLeast(0.0), input.optString("reps", "").trim().take(20))
            if (log.text.isEmpty()) throw IllegalArgumentException("Ağırlık veya tekrar gerekli")
            SportStore.saveLift(ctx, day, exercise, log)
            "Kaydedildi: $exercise ${log.text} ($day)" to true
        }

        "log_food" -> {
            val log = FoodLog(TrackStore.dayKey(), input.getString("food").trim().take(60), input.getInt("kcal"), input.getInt("protein"))
            if (log.kcal !in 0..5000 || log.protein !in 0..300) throw IllegalArgumentException("Kalori veya protein değeri hatalı")
            SportStore.saveFood(ctx, SportStore.loadFood(ctx) + log)
            "Kaydedildi: ${log.name} ${log.kcal} kcal, ${log.protein} g protein. Bugün ${foodToday(ctx)}" to true
        }

        "food_search" -> {
            val found = Foods.search(Foods.all(ctx), input.getString("query")).take(15)
            (if (found.isEmpty()) "Listede yok" else found.joinToString("\n") { "${it.name}, ${it.portion}: ${it.kcal} kcal, ${it.protein} g protein" }) to false
        }

        "add_food_to_list" -> {
            val food = Food(
                Foods.ADDED, input.getString("name").trim().take(60), input.getString("portion").trim().take(40),
                input.getInt("kcal"), input.getInt("protein"),
                FoodLevel.entries.firstOrNull { it.label == input.optString("level") } ?: FoodLevel.MEASURED,
            )
            if (food.name.isEmpty() || food.kcal !in 0..3000 || food.protein !in 0..200 || food.protein * 4 > food.kcal + 20)
                throw IllegalArgumentException("Değerler tutarsız: ${food.kcal} kcal, ${food.protein} g protein")
            if (Foods.add(ctx, food)) "Listeye eklendi: ${food.name}, ${food.portion}, ${food.kcal} kcal, ${food.protein} g protein" to true
            else "Bu yemek hazır listede zaten var, food_search ile değerlerine bak" to false
        }

        "log_water" -> {
            val water = TrackStore.loadMap(ctx, SportStore.WATER)
            val total = ((water[TrackStore.dayKey()] ?: 0) + (input.getDouble("liters") * 1000).toInt()).coerceAtLeast(0)
            TrackStore.saveMap(ctx, SportStore.WATER, water + (TrackStore.dayKey() to total))
            "Bugün ${liters(total)} / ${liters(SportStore.loadWaterGoal(ctx))}" to true
        }

        "log_body" -> {
            val log = BodyLog(TrackStore.dayKey(), input.getDouble("kg"), input.optDouble("waist", 0.0))
            if (log.kg !in 30.0..300.0) throw IllegalArgumentException("Kilo 30-300 kg arasında olmalı")
            SportStore.saveBody(ctx, log.date, log)
            "Kaydedildi: ${decimal(log.kg)} kg" to true
        }

        "set_sport_done" -> {
            val day = sportDay(input)
            val done = input.optBoolean("done", true)
            SportStore.setDone(ctx, day, done)
            "$day sporu ${if (done) "yapıldı" else "yapılmadı"} olarak işaretlendi" to true
        }

        else -> "Bilinmeyen araç: $name" to false
        }
    }

    /** Araçtaki gün; boşsa bugün. Geçersiz tarih hata verir. */
    private fun sportDay(input: JSONObject): String =
        input.optString("date", "").ifBlank { TrackStore.dayKey() }.let { LocalDate.parse(it).toString() }

    private fun foodToday(ctx: Context): String {
        val eaten = SportStore.loadFood(ctx).filter { it.date == TrackStore.dayKey() }
        return "${eaten.sumOf { it.kcal }} / ${SportStore.loadKcalGoal(ctx)} kcal, " +
            "${eaten.sumOf { it.protein }} / ${SportStore.loadProteinGoal(ctx)} g protein"
    }

    private fun sportSummary(ctx: Context): String {
        val today = TrackStore.dayKey()
        val lifts = SportStore.loadLifts(ctx)
        return JSONObject().apply {
            put("bugun", SportStore.todayText(ctx) ?: "Program henüz başlamadı")
            put("hareketler", JSONArray().apply {
                val plan = SportStore.loadPlan(ctx)
                plan.day(LocalDate.now())?.exercises?.forEach { e ->
                    val last = SportStore.previous(lifts, e.name, today)
                    put(JSONObject().put("ad", e.name).put("hedef", e.target)
                        .put("bugun", lifts[today]?.get(e.name)?.text ?: "girilmedi")
                        .put("onceki", last?.let { "${it.first}: ${it.second.text}" } ?: "yok")
                        .put("onerilen_kg", SportStore.suggest(plan, e.name, last)?.let { decimal(it.kg) } ?: "ağırlıksız"))
                }
            })
            put("beslenme", foodToday(ctx))
            put("su", "${liters(TrackStore.loadMap(ctx, SportStore.WATER)[today] ?: 0)} / ${liters(SportStore.loadWaterGoal(ctx))}")
            put("adim", "${TrackStore.loadMap(ctx, SportStore.STEPS)[today] ?: 0} / ${SportStore.STEP_GOAL}")
            put("kilo_olcumleri", JSONArray().apply {
                SportStore.loadBody(ctx).takeLast(8).forEach { put("${it.date}: ${decimal(it.kg)} kg") }
            })
            SportStore.loadGoal(ctx).takeIf { it > 0 }?.let { put("hedef_kilo", decimal(it)) }
        }.toString()
    }

    fun overview(ctx: Context): String {
        val tasks = TaskStore.load(ctx)
        val tom = startOfTomorrow(); val today = startOfToday()
        val active = tasks.filter { !it.done }
        val todays = active.filter { it.due in today until tom }
        val late = active.filter { it.due in 1 until today }
        val noDate = active.filter { it.due == 0L }
        val upcoming = active.filter { it.due >= tom }.sortedBy { it.due }.take(10)
        val prayers = TrackStore.loadPrayers(ctx)
        val log = TrackStore.loadReadLog(ctx)
        val books = TrackStore.loadBooks(ctx).filter { !it.done }

        fun arr(l: List<Task>) = JSONArray().apply { l.forEach { put(taskJson(it)) } }
        return JSONObject().apply {
            put("simdi", SimpleDateFormat("yyyy-MM-dd HH:mm EEEE", TRX).format(Date()))
            put("bugunku_isler", arr(todays))
            put("geciken_isler", arr(late))
            put("tarihsiz_aktif_isler", arr(noDate.take(20)))
            put("yaklasan_isler", arr(upcoming))
            put("aktif_is_sayisi", active.size)
            put("namaz_bugun", prayerText(prayers[TrackStore.dayKey()] ?: 0))
            put("namaz_dun", prayerText(prayers[TrackStore.dayKey(TrackStore.dayMs(-1))] ?: 0))
            put("namaz_seri_gun", TrackStore.streak(prayers) { it == ALL_PRAYERS })
            put("okuma_bugun_sayfa", log[TrackStore.dayKey()] ?: 0)
            put("okuma_hedef_sayfa", TrackStore.loadGoal(ctx))
            put("okuma_seri_gun", TrackStore.streak(log) { it > 0 })
            SportStore.todayText(ctx)?.let { put("spor_bugun", it) }
            val ex = ExpenseStore.load(ctx)
            put("harcama_bugun", tl(ExpenseStore.sum(ex, ExpenseStore.dayRange(0))))
            put("harcama_dun", tl(ExpenseStore.sum(ex, ExpenseStore.dayRange(-1))))
            put("harcama_bu_ay", tl(ExpenseStore.sum(ex, ExpenseStore.monthRange(0))))
            put("okunan_kitaplar", JSONArray().apply {
                books.forEach { put("${it.title} (${it.current}/${it.total}, id ${it.id})") }
            })
        }.toString()
    }
}
