package com.msabri.tvceviri

import android.content.Context
import java.io.File

/**
 * Kullanıcının telefondan yaptığı düzeltmeler (oyuna özel). Çeviri zincirinde EN ÖNCE bakılır:
 * sözlük, paket ve hafızadan önce gelir. Anahtar: İngilizcenin yalnızca harf/rakamları (küçük harf).
 */
class Duzeltmeler(context: Context, val oyunId: String) {
    private val dosya = File(context.filesDir, "duzeltme_$oyunId.tsv")
    private val harita = LinkedHashMap<String, Pair<String, String>>() // anahtar → (ingilizce, türkçe)

    init {
        runCatching {
            if (dosya.exists()) dosya.readLines().forEach { l ->
                val p = l.split('\t')
                if (p.size >= 3) harita[p[0]] = p[1] to p[2]
            }
        }
    }

    fun bul(ingilizce: String): String? = synchronized(harita) { harita[anahtar(ingilizce)]?.second }

    fun ekle(ingilizce: String, turkce: String) = synchronized(harita) {
        val k = anahtar(ingilizce)
        if (k.length < 2) return
        harita.remove(k)
        harita[k] = ingilizce.replace('\t', ' ').replace('\n', ' ') to turkce.replace('\t', ' ').replace('\n', ' ')
        yaz()
    }

    fun sil(ingilizce: String) = synchronized(harita) { if (harita.remove(anahtar(ingilizce)) != null) yaz() }

    fun liste(): List<Pair<String, String>> = synchronized(harita) { harita.values.toList().reversed() }

    private fun yaz() {
        runCatching { dosya.writeText(harita.entries.joinToString("") { "${it.key}\t${it.value.first}\t${it.value.second}\n" }) }
    }

    companion object {
        fun anahtar(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    }
}
