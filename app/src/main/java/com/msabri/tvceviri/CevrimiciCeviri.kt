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
    private val havuz = Executors.newFixedThreadPool(3)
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

    private fun istek(metin: String): String? {
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=tr&dt=t&q=" +
            URLEncoder.encode(metin, "UTF-8")
        val b = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 2500
            readTimeout = 2500
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        try {
            if (b.responseCode != 200) return null
            val govde = b.inputStream.bufferedReader(Charsets.UTF_8).readText()
            val parcalar = JSONArray(govde).getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until parcalar.length()) {
                val p = parcalar.optJSONArray(i) ?: continue
                sb.append(p.optString(0, ""))
            }
            return sb.toString().trim().ifEmpty { null }
        } finally {
            b.disconnect()
        }
    }
}
