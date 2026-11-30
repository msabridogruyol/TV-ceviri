package com.msabri.tvceviri

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.Executors

/**
 * Genel cümle paketi: Tatoeba (tatoeba.org, CC BY 2.0 FR) topluluğunun insan çevirisi kısa, günlük
 * İngilizce-Türkçe cümleleri. Oyunlardaki "Ne yapıyorsun burada?" tarzı kısa replikler için.
 *
 * Bellek dostu: paket TV'de sıralı bir dosya olarak durur; her 64 satırda bir anahtar bellekte tutulur
 * (seyrek dizin) ve arama ikili arama + kısa doğrusal tarama ile yapılır. Yüz binlerce cümlede bile
 * bellekte yalnızca birkaç MB yer kaplar.
 */
object GenelPaket {
    private const val VARLIK = "tatoeba_entr.tsv"
    private const val ADIM = 64
    private val havuz = Executors.newSingleThreadExecutor()

    @Volatile private var dosya: RandomAccessFile? = null
    private var dizinAnahtar: Array<String> = emptyArray()
    private var dizinKonum: LongArray = LongArray(0)
    @Volatile var hazir = false
        private set
    @Volatile var boyut = 0
        private set

    /** İlk açılışta paketi uygulama içinden TV'ye çıkarır ve dizini kurar (arka planda). */
    fun hazirla(context: Context) {
        if (hazir) return
        havuz.execute {
            if (hazir) return@execute
            try {
                val hedef = File(context.filesDir, VARLIK)
                val surum = File(context.filesDir, "$VARLIK.surum")
                val beklenen = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
                if (!hedef.exists() || !surum.exists() || surum.readText() != beklenen) {
                    context.assets.open(VARLIK).use { girdi -> hedef.outputStream().use { girdi.copyTo(it, 1 shl 16) } }
                    surum.writeText(beklenen)
                }
                val raf = RandomAccessFile(hedef, "r")
                val anahtarlar = ArrayList<String>()
                val konumlar = ArrayList<Long>()
                var satirNo = 0
                var konum = 0L
                // Satır satır oku, her ADIM satırda bir dizin kaydı
                val tampon = hedef.inputStream().buffered(1 shl 16)
                val sb = StringBuilder()
                var bayt = 0L
                tampon.use { g ->
                    val satirBayt = java.io.ByteArrayOutputStream()
                    while (true) {
                        val b = g.read()
                        if (b == -1) break
                        bayt++
                        if (b == '\n'.code) {
                            if (satirNo % ADIM == 0) {
                                val s = satirBayt.toString("UTF-8")
                                anahtarlar.add(s.substringBefore('\t'))
                                konumlar.add(konum)
                            }
                            satirNo++
                            konum = bayt
                            satirBayt.reset()
                        } else if (satirNo % ADIM == 0) {
                            satirBayt.write(b)
                        }
                    }
                }
                sb.setLength(0)
                dizinAnahtar = anahtarlar.toTypedArray()
                dizinKonum = konumlar.toLongArray()
                dosya = raf
                boyut = satirNo
                hazir = true
            } catch (_: Throwable) {
                // Paket yoksa ya da okunamazsa uygulama onsuz çalışmaya devam eder
            }
        }
    }

    /** İngilizce cümlenin paketteki Türkçesi (yoksa null). Çağıran iş parçacığında kısa sürer (~1 ms). */
    fun bul(ingilizce: String): String? {
        if (!hazir) return null
        val k = ingilizce.lowercase().filter { it.isLetterOrDigit() }
        if (k.length < 4) return null
        val raf = dosya ?: return null
        // Anahtarın düşebileceği bloğu ikili aramayla bul
        var lo = 0
        var hi = dizinAnahtar.size - 1
        var blok = -1
        while (lo <= hi) {
            val orta = (lo + hi) ushr 1
            if (dizinAnahtar[orta] <= k) { blok = orta; lo = orta + 1 } else hi = orta - 1
        }
        if (blok < 0) return null
        synchronized(raf) {
            raf.seek(dizinKonum[blok])
            repeat(ADIM) {
                val satir = raf.readLine() ?: return null
                // RandomAccessFile.readLine Latin-1 okur: UTF-8'e geri çevir
                val dogru = String(satir.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
                val sekme = dogru.indexOf('\t')
                if (sekme > 0) {
                    val a = dogru.substring(0, sekme)
                    if (a == k) return dogru.substring(sekme + 1)
                    if (a > k) return null
                }
            }
        }
        return null
    }
}
