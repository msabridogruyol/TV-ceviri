package com.msabri.tvceviri

import android.os.Handler
import android.os.Looper
import com.metallic.chiaki.lib.DiscoveryService
import com.metallic.chiaki.lib.DiscoveryServiceOptions
import java.net.InetSocketAddress

/**
 * PS5'te o an açık oyunu tanır: PS5 ağda "şu an çalışan uygulama" adını yayınlar (ör. "Grand Theft Auto V").
 * Oyun değişince eşleşen paket bulunur ve bildirilir. Yalnızca oyun DEĞİŞTİĞİNDE tetiklenir; kullanıcı
 * sarı tuşla başka paket seçerse aynı oyun sürdükçe ona dokunulmaz.
 */
class OyunTanima(private val adres: String, private val degisti: (String) -> Unit) {
    private val ana = Handler(Looper.getMainLooper())
    private var servis: DiscoveryService? = null
    @Volatile private var sonUygulama: String? = null

    fun baslat() {
        if (servis != null) return
        runCatching {
            servis = DiscoveryService(
                DiscoveryServiceOptions(4U, 6U, 4000U, InetSocketAddress("255.255.255.255", 987))
            ) { liste ->
                val h = liste.firstOrNull { it.hostAddr == adres } ?: return@DiscoveryService
                val uyg = h.runningAppName?.trim()?.takeIf { it.isNotEmpty() } ?: return@DiscoveryService
                if (uyg == sonUygulama) return@DiscoveryService
                sonUygulama = uyg
                ana.post { degisti(uyg) }
            }
        }
    }

    fun durdur() {
        val s = servis ?: return
        servis = null
        Thread { runCatching { s.dispose() } }.start()
    }

    companion object {
        /** Sık kullanılan uzun/kısa adlar → paket kimliği. */
        private val TAKMA = mapOf(
            "grandtheftautov" to "gta5", "gtav" to "gta5", "gta5" to "gta5",
            "callofdutymodernwarfareii" to "mw2", "modernwarfareii" to "mw2", "callofdutymw2" to "mw2",
            "thesims4" to "sims4", "sims4" to "sims4",
            "ittakestwo" to "it_takes_two", "splitfiction" to "split_fiction",
            "callofduty" to "mw2" // PS5'te CoD HQ tek uygulama olarak görünür
        )

        private fun sade(s: String) = s.lowercase()
            .replace("™", "").replace("®", "")
            .filter { it.isLetterOrDigit() }

        /** PS5'in bildirdiği uygulama adına uyan paket kimliği (yoksa null). */
        fun eslestir(uygulama: String): String? {
            val u = sade(uygulama)
            TAKMA.entries.firstOrNull { u.startsWith(it.key) }?.let { return it.value }
            val adaylar = PaketYonetici.tumOyunlar()
            return adaylar.firstOrNull { val a = sade(it.ad.removeSuffix("✨").trim()); a.length >= 4 && (u.startsWith(a) || a.startsWith(u)) }?.id
        }
    }
}
