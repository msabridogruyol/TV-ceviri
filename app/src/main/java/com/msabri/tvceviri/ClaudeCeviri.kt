package com.msabri.tvceviri

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Yapay zekâ çevirisi: Anthropic Claude (kullanıcının kendi API anahtarıyla, ücretli ama çok ucuz).
 * Talimat ve bağlam Gemini ile aynıdır (GeminiCeviri.talimat / icerik).
 */
object ClaudeCeviri {
    private const val MODEL = "claude-haiku-5-5"
    private val havuz = Executors.newSingleThreadExecutor()
    private val ana = Handler(Looper.getMainLooper())
    @Volatile private var bekleBitis = 0L
    @Volatile var sonHata: String? = null
        private set

    val kullanilabilir: Boolean get() = SystemClock.uptimeMillis() > bekleBitis

    fun cevir(anahtar: String, profil: OyunProfili, onceki: List<String>, satirlar: List<String>, sonuc: (List<String>?) -> Unit) {
        havuz.execute {
            val tr = try { istek(anahtar, profil, onceki, satirlar) } catch (e: Throwable) { sonHata = e.message; null }
            ana.post { sonuc(tr) }
        }
    }

    private fun istek(anahtar: String, profil: OyunProfili, onceki: List<String>, satirlar: List<String>): List<String>? {
        val govde = JSONObject()
            .put("model", MODEL)
            .put("max_tokens", 512)
            .put("temperature", 0.2)
            .put("system", GeminiCeviri.talimat(profil))
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", GeminiCeviri.icerik(onceki, satirlar))))
        val b = (URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 4000
            readTimeout = 8000
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-api-key", anahtar)
            setRequestProperty("anthropic-version", "2023-06-01")
        }
        try {
            b.outputStream.use { it.write(govde.toString().toByteArray(Charsets.UTF_8)) }
            val kod = b.responseCode
            when {
                kod == 429 || kod == 529 -> { bekleBitis = SystemClock.uptimeMillis() + 30_000; sonHata = "Claude yoğun ya da sınıra ulaşıldı (30 sn bekleniyor)"; return null }
                kod == 401 || kod == 403 -> { bekleBitis = SystemClock.uptimeMillis() + 10 * 60_000; sonHata = "Claude anahtarı geçersiz (HTTP $kod)"; return null }
                kod == 400 -> {
                    val hata = runCatching { b.errorStream?.bufferedReader()?.readText() }.getOrNull() ?: ""
                    sonHata = if (hata.contains("credit", true)) "Claude hesabında kredi yok (console.anthropic.com → Billing)" else "Claude HTTP 400"
                    bekleBitis = SystemClock.uptimeMillis() + 5 * 60_000
                    return null
                }
                kod != 200 -> { sonHata = "Claude HTTP $kod"; return null }
            }
            val yanit = JSONObject(b.inputStream.bufferedReader(Charsets.UTF_8).readText())
            val parcalar = yanit.getJSONArray("content")
            val metin = StringBuilder()
            for (i in 0 until parcalar.length()) {
                val p = parcalar.getJSONObject(i)
                if (p.optString("type") == "text") metin.append(p.optString("text", ""))
            }
            sonHata = null
            return GeminiCeviri.satirlara(metin.toString(), satirlar.size)
        } finally {
            b.disconnect()
        }
    }
}
