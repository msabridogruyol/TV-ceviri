package com.msabri.tvceviri

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Listede olmayan oyun için yapay zekâyla paket oluşturur (kullanıcının ücretsiz Gemini anahtarıyla).
 * Gemini, Google aramasıyla oyunun wiki/rehber sayfalarına bakar ve yalnızca ad/terim paketi üretir
 * (oyun metni değil): karakter-mekân-eşya adları, menü/arayüz terimlerinin Türkçesi, üslup bilgisi, altyazı yeri.
 * Arama aracı kullanılamazsa (kota/model) aramasız, kendi bilgisiyle dener.
 */
object PaketOlusturucu {
    private val MODELLER = listOf(
        "gemini-3.5-flash", "gemini-3-flash", "gemini-flash-latest",
        "gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-flash-lite-latest"
    )
    private val havuz = Executors.newSingleThreadExecutor()
    private val ana = Handler(Looper.getMainLooper())

    /** Sonuç ana iş parçacığında: (paket JSON, null) ya da (null, hata mesajı). */
    fun olustur(anahtar: String, oyunAdi: String, sonuc: (JSONObject?, String?) -> Unit) {
        havuz.execute {
            var hata = "Paket oluşturulamadı."
            var paket: JSONObject? = null
            try {
                paket = dene(anahtar, oyunAdi, aramali = true) ?: dene(anahtar, oyunAdi, aramali = false)
            } catch (e: HataMesaji) { hata = e.message ?: hata } catch (e: Throwable) { hata = "Bağlantı hatası: ${e.message ?: ""}" }
            val p = paket
            ana.post { if (p != null) sonuc(p, null) else sonuc(null, hata) }
        }
    }

    private class HataMesaji(m: String) : Exception(m)

    private fun talimat(oyunAdi: String) = """
Sen bir oyun yerelleştirme uzmanısın. "$oyunAdi" oyunu için, ekrandaki İngilizce yazıları anlık Türkçeye çeviren bir TV uygulamasına
çeviri paketi hazırla. Önce Google'da oyunun wiki/rehber sayfalarını ara ve gerçek adları kullan. Oyunun diyalog ya da altyazı
metinlerini KOPYALAMA; yalnızca adlar ve kısa arayüz/oynanış terimleri.

YALNIZCA şu biçimde geçerli bir JSON nesnesi döndür (açıklama, markdown, ``` yok):
{
 "ad": "oyunun resmi adı",
 "isimler": ["çevrilmemesi gereken özel adlar: karakterler, mekânlar, gruplar/çeteler, markalar, araç/silah/eşya model adları, görev/bölüm adları (100-250 adet)"],
 "sozluk": {"küçük harfle kısa İngilizce terim (1-6 kelime)": "oyunun resmi Türkçe sürümü varmış gibi doğal, kısa Türkçe karşılık"},
 "baglam": "Türkçe 2-4 cümle: oyunun türü, dünyası, ana karakterler ve çeviride kullanılacak üslup",
 "bolgeUst": altyazının ekranda başladığı yükseklik yüzdesi (tam sayı, örn. 74),
 "bolgeAlt": altyazının bittiği yükseklik yüzdesi (tam sayı, örn. 96)
}
sozluk 100-250 terim içersin: ana menü, duraklatma menüsü ve ayarlar, HUD ve buton istemleri ("hold to revive", "press to continue"),
görev/hedef bildirimleri, beceriler, eşya ve kaynak türleri, oyuna özgü mekanikler. Anahtarlar küçük harf, tekrar yok.
Adları isimler listesine koy, sözlüğe koyma. Sıradan İngilizce kelimeleri (ör. "Control", "Home") isimlere koyma.
""".trimIndent()

    private fun dene(anahtar: String, oyunAdi: String, aramali: Boolean): JSONObject? {
        val govde = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", talimat(oyunAdi))))))
            .put("generationConfig", JSONObject().put("temperature", 0.3).put("maxOutputTokens", 16000))
        if (aramali) govde.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))

        var sonKod = 0
        for (model in MODELLER) {
            val b = (URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true
                connectTimeout = 8000; readTimeout = 120_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", anahtar)
            }
            try {
                b.outputStream.use { it.write(govde.toString().toByteArray(Charsets.UTF_8)) }
                sonKod = b.responseCode
                when (sonKod) {
                    200 -> {}
                    401, 403 -> throw HataMesaji("Gemini anahtarı geçersiz. Ayarlar > Yapay zekâ kartından anahtarı kontrol edin.")
                    404 -> continue                       // model adı yok: sıradaki
                    400 -> { if (aramali) return null else continue } // arama aracı desteklenmiyor: aramasız dene
                    429 -> continue                       // bu modelin kotası doldu: sıradaki model
                    else -> continue
                }
                val yanit = JSONObject(b.inputStream.bufferedReader(Charsets.UTF_8).readText())
                val parcalar = yanit.optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts") ?: continue
                val metin = StringBuilder()
                for (i in 0 until parcalar.length()) metin.append(parcalar.getJSONObject(i).optString("text", ""))
                val paket = ayikla(metin.toString(), oyunAdi) ?: continue
                return paket
            } finally {
                b.disconnect()
            }
        }
        if (sonKod == 429) throw HataMesaji("Gemini'nin ücretsiz kotası şu an dolu. Birkaç dakika sonra tekrar deneyin.")
        return null
    }

    /** Yanıttaki JSON'u ayıklar, temizler ve doğrular. */
    private fun ayikla(metin: String, oyunAdi: String): JSONObject? {
        val bas = metin.indexOf('{'); val son = metin.lastIndexOf('}')
        if (bas < 0 || son <= bas) return null
        val o = runCatching { JSONObject(metin.substring(bas, son + 1)) }.getOrNull() ?: return null
        val ad = o.optString("ad").ifBlank { oyunAdi }.take(60)
        val isimHam = o.optJSONArray("isimler") ?: JSONArray()
        val isimler = LinkedHashSet<String>()
        for (i in 0 until isimHam.length()) isimHam.optString(i).trim().takeIf { it.length in 2..60 }?.let { isimler.add(it) }
        val sozHam = o.optJSONObject("sozluk") ?: JSONObject()
        val sozluk = JSONObject()
        sozHam.keys().forEach { k ->
            val anahtar = k.trim().lowercase()
            val deger = sozHam.optString(k).trim()
            if (anahtar.length in 2..60 && deger.isNotEmpty() && deger.length <= 80) sozluk.put(anahtar, deger)
        }
        if (isimler.size < 5 && sozluk.length() < 10) return null
        val ust = o.optInt("bolgeUst", 74).coerceIn(40, 90)
        val alt = o.optInt("bolgeAlt", 96).coerceIn(ust + 8, 100)
        val id = "yz_" + ad.lowercase().map { if (it.isLetterOrDigit()) it else '_' }.joinToString("")
            .replace(Regex("_+"), "_").trim('_').take(40)
        return JSONObject()
            .put("id", id).put("ad", ad).put("surum", 1)
            .put("isimler", JSONArray(isimler.toList())).put("sozluk", sozluk)
            .put("baglam", o.optString("baglam", "Bir video oyunu.").take(800))
            .put("bolgeUst", ust).put("bolgeAlt", alt)
            .put("kaynak", "yapay_zeka")
    }
}
