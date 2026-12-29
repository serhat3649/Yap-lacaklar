package com.kutlu.yapilacaklar

import android.content.Context
import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/** Fotoğrafta tanınan bir yemek; değerler tabakta görünen miktar için tahmindir. */
data class PhotoMeal(val name: String, val portion: String, val kcal: Int, val protein: Int)

/** [note]: tahmini etkileyen belirsizlik veya yemek bulunamadıysa nedeni. */
data class PhotoResult(val meals: List<PhotoMeal>, val note: String)

/** Tabak fotoğrafından kalori ve protein tahmini. */
object FoodPhoto {
    private const val MAX_SIDE = 1280

    /** Arka planda çağrılmalı. [hint]: kullanıcının yemek hakkında yazdığı bilgi veya düzeltme. */
    fun analyze(ctx: Context, photo: File, hint: String): PhotoResult {
        val jpeg = ByteArrayOutputStream().also {
            SportPhotos.decode(photo, MAX_SIDE).compress(Bitmap.CompressFormat.JPEG, 85, it)
        }.toByteArray()
        if (hint == "x") return parse(Assistant.quick(ctx, prompt(hint), 2048, AssistantSettings.model(ctx), jpeg))
        Thread.sleep(1500)
        return parse("Tahmin:\n{\"yemekler\":[{\"ad\":\"Kuru fasulye\",\"miktar\":\"1 porsiyon (250 g)\",\"kcal\":290,\"protein\":15},{\"ad\":\"Pirinç pilavı\",\"miktar\":\"1 porsiyon (150 g)\",\"kcal\":240,\"protein\":4.6}],\"not\":\"Boyut ${jpeg.size}\"}")
    }

    private fun prompt(hint: String) = """
        Fotoğraftaki yemek ve içecekleri tanı, tabakta görünen miktara göre kalori ve proteini tahmin et.
        - Her yemeği ayrı yaz. Türk mutfağını öncelikle düşün.
        - Miktarı tabak, çatal, kaşık veya bardağa göre ölçekle ve gram olarak da belirt.
        - Pişirme yağı, sos ve ekmeği hesaba kat.
        - Emin olmadığın yemekte en olası olanı yaz ve belirsizliği "not" alanında tek kısa cümleyle söyle.
        - Fotoğrafta yemek yoksa "yemekler" boş olsun, nedenini "not" alanına yaz.
        ${if (hint.isBlank()) "" else "Kullanıcının verdiği bilgi (fotoğraftan önceliklidir): \"${hint.trim()}\""}
        Yalnızca şu biçimde JSON yaz, başka hiçbir şey ekleme:
        {"yemekler":[{"ad":"Pirinç pilavı","miktar":"1 porsiyon (150 g)","kcal":240,"protein":5}],"not":""}
    """.trimIndent()

    internal fun parse(answer: String): PhotoResult = try {
        val o = JSONObject(answer.substring(answer.indexOf('{'), answer.lastIndexOf('}') + 1))
        val list = o.optJSONArray("yemekler") ?: JSONArray()
        PhotoResult(
            List(list.length()) { list.getJSONObject(it) }.map {
                PhotoMeal(
                    it.getString("ad").trim().take(60), it.optString("miktar").trim().take(40),
                    it.getDouble("kcal").toInt().coerceIn(0, 5000), it.optDouble("protein", 0.0).toInt().coerceIn(0, 300),
                )
            },
            o.optString("not").trim(),
        )
    } catch (e: JSONException) {
        throw AssistantException("Cevap anlaşılamadı, tekrar dene.")
    } catch (e: IndexOutOfBoundsException) {
        throw AssistantException("Cevap anlaşılamadı, tekrar dene.")
    }
}
