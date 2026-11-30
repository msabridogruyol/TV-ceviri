package com.msabri.tvceviri

import android.content.Context
import java.io.File
import java.util.concurrent.Executors

/**
 * Kullanıcının kendi yüklediği dil paketi (oyunun İngilizce metni → Türkçe çevirisi).
 * Dosya yalnızca bu TV'de saklanır; uygulamayla dağıtılmaz.
 *
 * Biçim: her satırda  İngilizce <TAB> Türkçe   (UTF-8). '#' ile başlayan satırlar yok sayılır.
 * Eşleştirme:
 *  1) Tam eşleşme (harf/rakam dışındaki her şey ve büyük/küçük harf yok sayılır)
 *  2) Benzer eşleşme: nadir kelimelerden aday bulunur, %85+ benzerlikte kabul edilir
 *     (OCR'ın tek tük harf hatası ya da satır bölünmesi çeviriyi kaçırmasın diye)
 */
class DilPaketi(private val context: Context, private val oyunId: String) {

    private val dosya get() = File(context.filesDir, "paket_$oyunId.tsv")
    private val tam = HashMap<String, String>()
    private val anahtarlar = ArrayList<String>()
    private val kelimeDizini = HashMap<String, MutableList<Int>>()
    private val kelimeSikligi = HashMap<String, Int>()
    @Volatile var yuklendi = false
        private set
    val boyut: Int get() = synchronized(tam) { tam.size }

    companion object {
        private val havuz = Executors.newSingleThreadExecutor()
        fun sade(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        private fun kelimeler(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }

        /** Yüklenen ham dosyayı doğrular ve oyunun paket dosyası olarak kaydeder. Dönüş: satır sayısı. */
        fun kaydet(context: Context, oyunId: String, icerik: ByteArray): Int {
            val metin = icerik.toString(Charsets.UTF_8).removePrefix("﻿")
            var gecerli = 0
            val sb = StringBuilder()
            for (satir in metin.lineSequence()) {
                if (satir.isBlank() || satir.startsWith("#")) continue
                val p = satir.split('\t')
                if (p.size < 2) continue
                val en = p[0].trim(); val tr = p[1].trim()
                if (en.isEmpty() || tr.isEmpty()) continue
                sb.append(en).append('\t').append(tr).append('\n')
                gecerli++
            }
            if (gecerli == 0) return 0
            File(context.filesDir, "paket_$oyunId.tsv").writeText(sb.toString(), Charsets.UTF_8)
            return gecerli
        }

        fun sil(context: Context, oyunId: String) = File(context.filesDir, "paket_$oyunId.tsv").delete()
    }

    fun yukle(bitti: (() -> Unit)? = null) {
        havuz.execute {
            synchronized(tam) {
                tam.clear(); anahtarlar.clear(); kelimeDizini.clear(); kelimeSikligi.clear()
                try {
                    if (dosya.exists()) dosya.forEachLine(Charsets.UTF_8) { satir ->
                        val p = satir.split('\t')
                        if (p.size >= 2) {
                            val k = sade(p[0])
                            if (k.length >= 2 && !tam.containsKey(k)) {
                                tam[k] = p[1]
                                val i = anahtarlar.size
                                anahtarlar.add(k)
                                for (w in kelimeler(p[0]).toSet()) {
                                    kelimeDizini.getOrPut(w) { ArrayList() }.add(i)
                                    kelimeSikligi[w] = (kelimeSikligi[w] ?: 0) + 1
                                }
                            }
                        }
                    }
                } catch (_: Throwable) { }
            }
            yuklendi = true
            bitti?.invoke()
        }
    }

    /** İngilizce metnin paketteki Türkçesi (yoksa null). */
    fun bul(ingilizce: String): String? {
        if (!yuklendi) return null
        val k = sade(ingilizce)
        if (k.length < 2) return null
        synchronized(tam) {
            tam[k]?.let { return it }
            if (k.length < 12) return null // kısa metinlerde benzer eşleşme yanıltıcı olur
            // Adaylar: metindeki en nadir 3 kelimeyi içeren satırlar
            val ws = kelimeler(ingilizce).toSet().sortedBy { kelimeSikligi[it] ?: Int.MAX_VALUE }.take(3)
            val adaylar = HashSet<Int>()
            for (w in ws) kelimeDizini[w]?.let { if (it.size < 400) adaylar.addAll(it) }
            var enIyi: String? = null
            var enIyiSkor = 0.85
            for (i in adaylar) {
                val a = anahtarlar[i]
                if (kotlin.math.abs(a.length - k.length) > k.length / 5) continue
                val s = benzerlik(a, k)
                if (s > enIyiSkor) { enIyiSkor = s; enIyi = a }
            }
            return enIyi?.let { tam[it] }
        }
    }

    private fun benzerlik(a: String, b: String): Double {
        val onceki = IntArray(b.length + 1) { it }
        val simdiki = IntArray(b.length + 1)
        for (i in 1..a.length) {
            simdiki[0] = i
            for (j in 1..b.length) {
                val m = if (a[i - 1] == b[j - 1]) 0 else 1
                simdiki[j] = minOf(simdiki[j - 1] + 1, onceki[j] + 1, onceki[j - 1] + m)
            }
            System.arraycopy(simdiki, 0, onceki, 0, simdiki.size)
        }
        return 1.0 - onceki[b.length].toDouble() / maxOf(a.length, b.length)
    }
}
