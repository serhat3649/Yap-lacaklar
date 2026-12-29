package com.kutlu.yapilacaklar

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

// =====================================================================
// OmniBridge — OpenAI uyumlu yapay zekâ proxy'si (ücretsiz modeller)
// İnternet araması yok; uygulama araçları (işler, namaz, harcama...) çalışır.
// =====================================================================

object OmniBridge {

    private fun post(ctx: Context, body: JSONObject): JSONObject {
        val base = AssistantSettings.omniUrl(ctx)
        val key = AssistantSettings.omniKey(ctx)
        if (base.isBlank() || key.isBlank()) throw AssistantException("Ayarlardan OmniBridge adresini ve anahtarını gir.")
        val c = URL("$base/chat/completions").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 20_000
            c.readTimeout = 120_000
            c.doOutput = true
            c.setRequestProperty("Authorization", "Bearer $key")
            c.setRequestProperty("content-type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val msg = try {
                    JSONObject(text).let { o -> o.optJSONObject("error")?.optString("message") ?: o.optString("message") }
                } catch (e: Exception) { text.take(200) }
                throw AssistantException(
                    when (code) {
                        401, 403 -> "OmniBridge anahtarı geçersiz. Ayarlardan kontrol et."
                        404 -> "OmniBridge adresi bulunamadı. Adres …/api/v1 ile bitmeli."
                        429 -> "Ücretsiz kotalar doldu, biraz sonra tekrar dene."
                        else -> "OmniBridge hatası ($code): $msg"
                    }
                )
            }
            return JSONObject(text)
        } catch (e: IOException) {
            throw AssistantException("OmniBridge'e bağlanılamadı.")
        } finally {
            c.disconnect()
        }
    }

    /** Claude biçimindeki araç tanımlarını OpenAI "function" biçimine çevirir. */
    private fun openAiTools(ctx: Context): JSONArray {
        val src = Assistant.tools(ctx, web = false)
        return JSONArray().apply {
            for (i in 0 until src.length()) {
                val t = src.getJSONObject(i)
                put(JSONObject().put("type", "function").put("function", JSONObject().apply {
                    put("name", t.getString("name"))
                    put("description", t.optString("description"))
                    put("parameters", t.getJSONObject("input_schema"))
                }))
            }
        }
    }

    /** Asistan sohbeti: araç çağrılarını telefonda çalıştırır, son cevabı döndürür. Arka planda çağrılmalı. */
    fun ask(ctx: Context, turns: List<Pair<String, String>>): Pair<String, Boolean> {
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", Assistant.systemPrompt(ctx, web = false)))
        turns.forEach { (r, t) -> msgs.put(JSONObject().put("role", r).put("content", t)) }
        val tools = openAiTools(ctx)
        val model = AssistantSettings.omniModel(ctx)
        var changed = false

        repeat(8) {
            val resp = post(ctx, JSONObject().apply {
                put("model", model)
                put("max_tokens", 4096)
                put("messages", msgs)
                put("tools", tools)
            })
            val msg = resp.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
                ?: throw AssistantException("OmniBridge'den cevap alınamadı.")
            val calls = msg.optJSONArray("tool_calls")
            if (calls == null || calls.length() == 0) {
                return msg.optString("content").trim().ifEmpty { "Tamam." } to changed
            }
            // Asistanın araç çağrısını geçmişe koy, sonra her çağrının sonucunu ekle
            msgs.put(JSONObject().put("role", "assistant").put("content", msg.opt("content") ?: JSONObject.NULL).put("tool_calls", calls))
            for (i in 0 until calls.length()) {
                val call = calls.getJSONObject(i)
                val fn = call.getJSONObject("function")
                val (out, mod) = try {
                    val args = fn.optString("arguments").ifBlank { "{}" }
                    Tools.run(ctx, fn.getString("name"), JSONObject(args))
                } catch (e: Exception) {
                    ("Hata: ${e.message}") to false
                }
                if (mod) changed = true
                msgs.put(JSONObject().put("role", "tool").put("tool_call_id", call.optString("id")).put("content", out))
            }
        }
        return "İşlem çok uzun sürdü, isteğini biraz daha basit yazar mısın?" to changed
    }

    /** Araçsız tek soru. [content]: metin veya OpenAI biçiminde metin/fotoğraf parçaları. */
    fun quick(ctx: Context, content: Any, maxTokens: Int): String {
        val resp = post(ctx, JSONObject().apply {
            put("model", AssistantSettings.omniModel(ctx))
            put("max_tokens", maxTokens)
            put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        })
        return resp.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
    }
}
