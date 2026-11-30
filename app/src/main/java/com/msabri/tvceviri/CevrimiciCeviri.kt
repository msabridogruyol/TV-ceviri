package com.msabri.tvceviri

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * İnternet varken daha kaliteli İngilizce→Türkçe çeviri (Google Çeviri'nin herkese açık web uç noktası).
 * Hata ya da yavaşlıkta çağıran taraf çevrimdışı ML Kit modeline döner. Art arda hata olursa
 * bir süre hiç denenmez (her altyazıda boşuna beklenmesin).
 */
object CevrimiciCeviri {
    private val havuz = Executors.newFixedThreadPool(4)
    private val ana = Handler(Looper.getMainLooper())
    @Volatile private var hataSayisi = 0
    @Volatile private var bekleBitis = 0L

    val kullanilabilir: Boolean get() = SystemClock.uptimeMillis() > bekleBitis

    /** Sonuç ana iş parçacığında döner: çeviri ya da null (hata → çevrimdışına dön). */
    fun cevir(metin: String, sonuc: (String?) -> Unit) {
        havuz.execute {
            val tr = try {
                istek(metin)
            } catch (e: Throwable) {
                null
            }
            if (tr == null) {
                hataSayisi++
                if (hataSayisi >= 3) { bekleBitis = SystemClock.uptimeMillis() + 60_000; hataSayisi = 0 }
            } else {
                hataSayisi = 0
            }
            ana.post { sonuc(tr) }
        }
    }

    /**
     * Birden çok satırı TEK istekte çevirir (yeşil tuş: menüde 20-40 satır tek tek gönderilince sırada bekliyordu).
     * Satır sayısı tutmazsa null döner; çağıran taraf satır satır çeviriye düşer.
     */
    fun cevirToplu(satirlar: List<String>, sonuc: (List<String>?) -> Unit) {
        havuz.execute {
            val liste = try {
                istekHam(satirlar.joinToString("\n"))
                    ?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() }
                    ?.takeIf { it.size == satirlar.size }
            } catch (e: Throwable) { null }
            ana.post { sonuc(liste) }
        }
    }

    /** Servis başlarken bağlantıyı önceden kur (ilk altyazıda TLS el sıkışması beklenmesin). */
    fun isit() {
        havuz.execute { runCatching { istekHam("ok") } }
    }

    @Volatile private var sonIstek = 0L

    /** Son 40 sn'de hiç istek yapılmadıysa küçük bir istekle bağlantıyı açık tut. */
    fun sicakTut() {
        if (System.currentTimeMillis() - sonIstek < 40_000) return
        isit()
    }

    private fun istek(metin: String): String? = istekHam(metin)?.trim()?.ifEmpty { null }

    private fun istekHam(metin: String): String? {
        sonIstek = System.currentTimeMillis()
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=tr&dt=t&q=" +
            URLEncoder.encode(metin, "UTF-8")
        val b = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 2500
            readTimeout = 2500
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        // disconnect() ÇAĞRILMAZ: akışı sonuna kadar okuyup kapatmak bağlantıyı yeniden kullanılabilir bırakır
        // (keep-alive). Böylece her altyazıda yeniden TLS bağlantısı kurulmaz.
        val kod = b.responseCode
        if (kod != 200) {
            runCatching { b.errorStream?.use { it.readBytes() } }
            return null
        }
        val govde = b.inputStream.use { it.bufferedReader(Charsets.UTF_8).readText() }
        val parcalar = JSONArray(govde).getJSONArray(0)
        val sb = StringBuilder()
        for (i in 0 until parcalar.length()) {
            val p = parcalar.optJSONArray(i) ?: continue
            sb.append(p.optString(0, ""))
        }
        return sb.toString().ifBlank { null }
    }
}
