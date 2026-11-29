package com.msabri.tvceviri

import android.content.Context
import java.io.File
import java.util.concurrent.Executors

/**
 * Kendini büyüten çeviri belleği (her oyun için ayrı dosya).
 * Çevrilen her cümle TV'ye kaydedilir; aynı cümle tekrar geldiğinde ağ beklenmeden anında gösterilir.
 * Oynadıkça her oyunun "dil paketi" kendiliğinden büyür; uygulama kapansa da silinmez.
 *
 * Dosya biçimi (satır başına): kaynak \t anahtar \t çeviri   (kaynak: G = Google/cihaz, A = yapay zekâ)
 */
class CeviriBellegi(context: Context, oyunId: String) {

    private val dosya = File(context.filesDir, "bellek_$oyunId.tsv")
    private val harita = HashMap<String, String>()
    private val yzAnahtarlar = HashSet<String>()
    private val yazici = Executors.newSingleThreadExecutor()
    @Volatile private var yuklendi = false
    private var bekleyen = 0

    companion object {
        private const val MAKS = 30_000
    }

    /** Dosyayı arka planda yükler (ilk açılışta TV'yi bekletmemek için). */
    fun yukle(bitti: (() -> Unit)? = null) {
        yazici.execute {
            try {
                if (dosya.exists()) {
                    dosya.forEachLine(Charsets.UTF_8) { satir ->
                        val p = satir.split('\t')
                        if (p.size == 3 && p[1].isNotEmpty()) {
                            synchronized(harita) { harita[p[1]] = p[2] }
                            if (p[0] == "A") synchronized(yzAnahtarlar) { yzAnahtarlar.add(p[1]) }
                        }
                    }
                }
            } catch (_: Throwable) { }
            yuklendi = true
            bitti?.invoke()
        }
    }

    val boyut: Int get() = synchronized(harita) { harita.size }

    fun bul(anahtar: String): String? = synchronized(harita) { harita[anahtar] }

    fun yapayZekayla(anahtar: String): Boolean = synchronized(yzAnahtarlar) { anahtar in yzAnahtarlar }

    /** Ekle (yapay zekâ çevirisi Google çevirisinin üstüne yazar, tersi olmaz). */
    fun ekle(anahtar: String, ceviri: String, yapayZeka: Boolean) {
        if (anahtar.isEmpty() || ceviri.isEmpty() || ceviri.contains('\t') || ceviri.contains('\n')) return
        synchronized(harita) {
            if (!yapayZeka && harita.containsKey(anahtar)) return
            if (harita.size >= MAKS && !harita.containsKey(anahtar)) return
            harita[anahtar] = ceviri
        }
        if (yapayZeka) synchronized(yzAnahtarlar) { yzAnahtarlar.add(anahtar) }
        val satir = (if (yapayZeka) "A" else "G") + "\t" + anahtar + "\t" + ceviri + "\n"
        yazici.execute {
            try {
                dosya.appendText(satir, Charsets.UTF_8)
                bekleyen++
                // Aynı anahtar birden çok kez eklendiyse dosyayı ara sıra sadeleştir
                if (bekleyen >= 500) { sadelestir(); bekleyen = 0 }
            } catch (_: Throwable) { }
        }
    }

    private fun sadelestir() {
        val kopya = synchronized(harita) { HashMap(harita) }
        val yz = synchronized(yzAnahtarlar) { HashSet(yzAnahtarlar) }
        val gecici = File(dosya.parentFile, dosya.name + ".tmp")
        gecici.bufferedWriter(Charsets.UTF_8).use { w ->
            for ((k, v) in kopya) w.append(if (k in yz) "A" else "G").append('\t').append(k).append('\t').append(v).append('\n')
        }
        gecici.renameTo(dosya)
    }

    fun temizle() {
        synchronized(harita) { harita.clear() }
        synchronized(yzAnahtarlar) { yzAnahtarlar.clear() }
        yazici.execute { runCatching { dosya.delete() } }
    }
}
