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
 * Yapay zekâ çevirisi (Google Gemini, kullanıcının kendi ücretsiz API anahtarıyla).
 * Oyunun bağlamını, karakter isimlerini ve önceki altyazıları bilerek doğal Türkçe üretir.
 * Kota dolarsa (429) ya da hata olursa bir süre devre dışı kalır; uygulama Google Çeviri ile devam eder.
 */
object GeminiCeviri {
    // Ücretsiz katmandaki hafif modeller; ilki bulunamazsa sıradakine geçilir
    private val MODELLER = listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-3.1-flash-lite-preview")
    private val havuz = Executors.newSingleThreadExecutor()
    private val ana = Handler(Looper.getMainLooper())
    @Volatile private var modelSira = 0
    @Volatile private var dusunmeAyari = true
    @Volatile private var bekleBitis = 0L
    @Volatile var sonHata: String? = null
        private set

    val kullanilabilir: Boolean get() = SystemClock.uptimeMillis() > bekleBitis

    /**
     * satirlar: çevrilecek satırlar (sıra korunur). onceki: bağlam için son altyazılar.
     * Sonuç ana iş parçacığında: aynı sayıda Türkçe satır ya da null.
     */
    fun cevir(anahtar: String, profil: OyunProfili, onceki: List<String>, satirlar: List<String>, sonuc: (List<String>?) -> Unit) {
        havuz.execute {
            val tr = try { istek(anahtar, profil, onceki, satirlar) } catch (e: Throwable) { sonHata = e.message; null }
            ana.post { sonuc(tr) }
        }
    }

    private fun istek(anahtar: String, profil: OyunProfili, onceki: List<String>, satirlar: List<String>): List<String>? {
        val talimat = talimat(profil)
        val icerik = icerik(onceki, satirlar)
        val govde = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", talimat))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", icerik)))))
            .put("generationConfig", JSONObject().put("temperature", 0.2).put("maxOutputTokens", 512).apply {
                // Çeviri için "düşünme" gereksiz ve gecikme yaratır: en aza indir
                if (dusunmeAyari) put("thinkingConfig", JSONObject().put("thinkingLevel", "minimal"))
            })

        while (modelSira < MODELLER.size) {
            val model = MODELLER[modelSira]
            val b = (URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 4000
                readTimeout = 8000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", anahtar)
            }
            try {
                b.outputStream.use { it.write(govde.toString().toByteArray(Charsets.UTF_8)) }
                val kod = b.responseCode
                when {
                    kod == 404 -> { modelSira++; continue } // model adı yok: sıradakini dene
                    kod == 400 && dusunmeAyari -> {
                        // Model düşünme ayarını desteklemiyorsa ayarsız tekrar dene
                        val hata = runCatching { b.errorStream?.bufferedReader()?.readText() }.getOrNull() ?: ""
                        if (hata.contains("thinking", ignoreCase = true)) { dusunmeAyari = false; return istek(anahtar, profil, onceki, satirlar) }
                        sonHata = "Gemini HTTP 400"; return null
                    }
                    kod == 429 -> { bekleBitis = SystemClock.uptimeMillis() + 60_000; sonHata = "Gemini kotası doldu (1 dk bekleniyor)"; return null }
                    kod == 400 || kod == 401 || kod == 403 -> {
                        bekleBitis = SystemClock.uptimeMillis() + 10 * 60_000
                        sonHata = "Gemini anahtarı geçersiz ya da yetkisiz (HTTP $kod)"
                        return null
                    }
                    kod != 200 -> { sonHata = "Gemini HTTP $kod"; return null }
                }
                val yanit = JSONObject(b.inputStream.bufferedReader(Charsets.UTF_8).readText())
                val parcalar = yanit.getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts")
                val metin = StringBuilder()
                for (i in 0 until parcalar.length()) metin.append(parcalar.getJSONObject(i).optString("text", ""))
                sonHata = null
                return satirlara(metin.toString(), satirlar.size)
            } finally {
                b.disconnect()
            }
        }
        sonHata = "Uygun Gemini modeli bulunamadı"
        bekleBitis = SystemClock.uptimeMillis() + 10 * 60_000
        return null
    }

    /** Yapay zekâya verilen talimat (Gemini ve Claude ortak). */
    fun talimat(profil: OyunProfili): String = buildString {
        append("Sen bir oyun altyazısı çevirmenisin. İngilizce oyun metnini oyuncu için doğal, akıcı ve kısa Türkçeye çevir.\n")
        append("Oyun: ${profil.ad}. ${profil.baglam}\n")
        if (profil.isimler.isNotEmpty()) append("Şu isimleri ASLA çevirme, aynen bırak: ${profil.isimler.joinToString(", ")}.\n")
        if (profil.sozluk.isNotEmpty()) {
            append("Tercih edilen karşılıklar: ")
            append(profil.sozluk.entries.take(25).joinToString("; ") { "${it.key} = ${it.value}" })
            append(".\n")
        }
        append("Kurallar: Her giriş satırı için tam olarak bir çıkış satırı yaz, aynı sırayla. ")
        append("\"AD: konuşma\" biçiminde konuşmacı adını aynen bırak. Açıklama, tırnak ya da not ekleme; sadece çeviriyi yaz. ")
        append("Metin bozuk okunmuş görünüyorsa (OCR hatası) en olası anlamıyla çevir.")
    }

    fun icerik(onceki: List<String>, satirlar: List<String>): String = buildString {
        if (onceki.isNotEmpty()) {
            append("Önceki altyazılar (sadece bağlam için, ÇEVİRME):\n")
            onceki.takeLast(4).forEach { append("- ").append(it).append('\n') }
            append('\n')
        }
        append("Çevrilecek satırlar (${satirlar.size} satır):\n")
        satirlar.forEach { append(it).append('\n') }
    }

    /** Yanıt metnini satırlara ayırır; satır sayısı tutmazsa null. */
    fun satirlara(metin: String, beklenen: Int): List<String>? {
        val satir = metin.trim().lines().map { it.trim().removePrefix("- ").trim() }.filter { it.isNotEmpty() }
        return if (satir.size == beklenen) satir else null
    }
}
