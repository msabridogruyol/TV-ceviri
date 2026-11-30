package com.msabri.tvceviri

import android.content.Context
import android.util.LruCache
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.Executors

/**
 * Genel cümle paketi: Tatoeba (tatoeba.org, CC BY 2.0 FR) topluluğunun insan çevirisi kısa, günlük
 * İngilizce-Türkçe cümleleri. Oyunlardaki "Ne yapıyorsun burada?" tarzı kısa replikler için.
 *
 * Bellek dostu: paket TV'de sıralı bir dosya olarak durur; her 64 satırda bir anahtar bellekte tutulur
 * (seyrek dizin). Arama: ikili arama → ilgili blok TEK okumayla (~3 KB) alınır → bellekte taranır.
 * Son sorgular (bulunan/bulunamayan) küçük bir önbellekte tutulur, tekrar eden altyazıda diske hiç gidilmez.
 */
object GenelPaket {
    private const val VARLIK = "tatoeba_entr.tsv"
    private const val ADIM = 64
    private const val YOK = "\u0000"
    private val havuz = Executors.newSingleThreadExecutor()
    private val onbellek = LruCache<String, String>(512)

    @Volatile private var dosya: RandomAccessFile? = null
    private var dosyaBoyu = 0L
    private var dizinAnahtar: Array<String> = emptyArray()
    private var dizinKonum: LongArray = LongArray(0)
    private var blokTampon = ByteArray(8192)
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
                    val gecici = File(context.filesDir, "$VARLIK.tmp")
                    context.assets.open(VARLIK).use { g -> gecici.outputStream().use { g.copyTo(it, 1 shl 16) } }
                    hedef.delete(); gecici.renameTo(hedef)
                    surum.writeText(beklenen)
                }
                dizinKur(hedef)
                dosya = RandomAccessFile(hedef, "r")
                dosyaBoyu = hedef.length()
                hazir = true
            } catch (_: Throwable) {
                // Paket yoksa ya da okunamazsa uygulama onsuz çalışmaya devam eder
            }
        }
    }

    /** Dosyayı 64 KB'lık parçalarla tarar (bayt bayt okumaktan ~50 kat hızlı). */
    private fun dizinKur(f: File) {
        val anahtarlar = ArrayList<String>(16384)
        val konumlar = ArrayList<Long>(16384)
        val tampon = ByteArray(1 shl 16)
        var satirNo = 0
        var satirBasi = 0L          // geçerli satırın dosyadaki başlangıcı
        var toplam = 0L             // okunan bayt
        val anahtarBayt = java.io.ByteArrayOutputStream(64)
        var anahtarBitti = false
        f.inputStream().use { g ->
            while (true) {
                val n = g.read(tampon)
                if (n <= 0) break
                for (i in 0 until n) {
                    val b = tampon[i].toInt()
                    if (b == '\n'.code) {
                        if (satirNo % ADIM == 0) {
                            anahtarlar.add(anahtarBayt.toString("UTF-8")); konumlar.add(satirBasi)
                        }
                        satirNo++
                        satirBasi = toplam + i + 1
                        anahtarBayt.reset(); anahtarBitti = false
                    } else if (satirNo % ADIM == 0 && !anahtarBitti) {
                        if (b == '\t'.code) anahtarBitti = true else anahtarBayt.write(b)
                    }
                }
                toplam += n
            }
        }
        dizinAnahtar = anahtarlar.toTypedArray()
        dizinKonum = konumlar.toLongArray()
        boyut = satirNo
    }

    /** İngilizce cümlenin paketteki Türkçesi (yoksa null). */
    fun bul(ingilizce: String): String? {
        if (!hazir) return null
        val k = ingilizce.lowercase().filter { it.isLetterOrDigit() }
        if (k.length < 4) return null
        onbellek.get(k)?.let { return if (it == YOK) null else it }
        val sonuc = diskteBul(k)
        onbellek.put(k, sonuc ?: YOK)
        return sonuc
    }

    private fun diskteBul(k: String): String? {
        val raf = dosya ?: return null
        var lo = 0
        var hi = dizinAnahtar.size - 1
        var blok = -1
        while (lo <= hi) {
            val orta = (lo + hi) ushr 1
            if (dizinAnahtar[orta] <= k) { blok = orta; lo = orta + 1 } else hi = orta - 1
        }
        if (blok < 0) return null
        val bas = dizinKonum[blok]
        val son = if (blok + 1 < dizinKonum.size) dizinKonum[blok + 1] else dosyaBoyu
        val uzunluk = (son - bas).toInt()
        if (uzunluk <= 0 || uzunluk > (1 shl 20)) return null
        synchronized(this) {
            if (blokTampon.size < uzunluk) blokTampon = ByteArray(uzunluk)
            val t = blokTampon
            try {
                raf.seek(bas); raf.readFully(t, 0, uzunluk)
            } catch (_: Throwable) { return null }
            val metin = String(t, 0, uzunluk, Charsets.UTF_8)
            for (satir in metin.split('\n')) {
                val sekme = satir.indexOf('\t')
                if (sekme <= 0) continue
                val a = satir.substring(0, sekme)
                if (a == k) return satir.substring(sekme + 1)
                if (a > k) return null
            }
        }
        return null
    }
}
